package com.gytrinket.gytrinket.core.attack_mode.assault;

import com.gytrinket.gytrinket.core.attack_mode.PlayerAttackLockManager;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.modifier.player.attack.AttackSpeedManager;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.event.AttributeDynamicChangeEvent;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 强袭管理器
 * <p>
 * 对齐《新星漂移》(Nova Drift) 强袭武器（Siege Weaponry）原生逻辑（60 FPS 按 1 MC tick = 3 帧子步推进）：
 * <ul>
 *   <li>时间驱动攻速倍率（{@code siegeWeaponryBoost}）：
 *       {@code speedMultiplier = 1 + 1.9 * atan(frames * 0.004166)}（与武器基础攻速/攻击次数无关，渐近上限约 3.985×）</li>
 *   <li>时间驱动指数自伤（{@code siegeWeaponrySelfDamage} / {@code SelfDamageDOT}）：
 *       新星漂移基础 0.02 船体/帧（1.2/秒），按 MC 1:5 血量折算默认 0.24 HP/秒（0.004 HP/帧），
 *       每 60 FPS 帧按 {@code × 1.006} 指数攀升，无视护盾与常规减伤（双子协议可按规则分摊）</li>
 *   <li>持续攻击或充能期间按 tick 推进，松开后立即重置（{@code siegeWeaponryReset}）</li>
 *   <li>保留 MC 20 TPS 攻速撞墙溢出转伤保护，避免极高攻速配置在 1 攻击/tick 硬上限下浪费倍率</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class AssaultManager {

    /** 1 MC tick (20 TPS) 对应的新星漂移帧数 (60 FPS) */
    public static final int FRAMES60_PER_MC_TICK = 3;
    /** 新星漂移 siegeWeaponryBoost: 攻速反正切系数 (1.9) */
    public static final double ND_SIEGE_ROF_SCALE = 1.9;
    /** 新星漂移 siegeWeaponryBoost: 时间缩放系数 (0.004166 ≈ 1/240，即秒数 / 4) */
    public static final double ND_SIEGE_TIME_COEFF = 0.004166;
    /** 新星漂移 siegeWeaponryBoost: 每 60 FPS 帧自伤指数增长率 (1.006) */
    public static final double ND_SIEGE_BURN_RAMP_PER_FRAME60 = 1.006;
    /** 新星漂移默认基础自伤按 MC 1/5 血量折算：(0.02 * 60) / 5 = 0.24 HP/秒 */
    public static final double DEFAULT_BASE_SELF_DAMAGE_PER_SECOND = 0.24;

    /** 攻击频率上限：每刻最多攻击一次，对应攻击速度 20.0 */
    private static final double ATTACK_SPEED_CAP = 20.0;
    /** 强袭溢出转化伤害的动态属性命名空间 */
    private static final String OVERFLOW_NAMESPACE = "assault_overflow";

    private static final Map<UUID, AssaultData> PLAYER_ASSAULT_DATA = new ConcurrentHashMap<>();

    private static final Set<UUID> PLAYER_HAS_ASSAULT = new java.util.concurrent.CopyOnWriteArraySet<>();

    private AssaultManager() {}

    public record SiegeParameters(double speedScale, double selfDamagePerSecond, double burnRampPerFrame) {}

    public record SiegeTick(int elapsedFrames, double burnRamp, double speedMultiplier, double selfDamage) {}

    public static SiegeParameters resolveParameters(Player owner) {
        if (owner == null) {
            return new SiegeParameters(ND_SIEGE_ROF_SCALE, DEFAULT_BASE_SELF_DAMAGE_PER_SECOND, ND_SIEGE_BURN_RAMP_PER_FRAME60);
        }
        return new SiegeParameters(
                resolveValue(owner, "speed_scale", ND_SIEGE_ROF_SCALE),
                resolveValue(owner, "base_self_damage_per_second", DEFAULT_BASE_SELF_DAMAGE_PER_SECOND),
                resolveValue(owner, "burn_ramp_per_frame60", ND_SIEGE_BURN_RAMP_PER_FRAME60));
    }

    private static double resolveValue(Player player, String key, double fallback) {
        return DefsQueries.resolveMechanicValue(player.getServer(), player.getUUID(), "assault_items", key,
                MechanicValueDefs.defaultValueOf("assault_items", key, fallback));
    }

    /**
     * 计算给定 60 FPS 持续帧数对应的强袭攻速倍率：1 + speedScale * atan(frames * 0.004166)
     * （纯数学，便于单元测试与拦截机复用）
     */
    public static double computeSpeedMultiplier(int durationFrames60, double speedScale) {
        if (durationFrames60 <= 0 || speedScale <= 0.0) {
            return 1.0;
        }
        return 1.0 + speedScale * Math.atan(durationFrames60 * ND_SIEGE_TIME_COEFF);
    }

    /**
     * 单步推进 1 MC tick（= 3 帧 60 FPS）的新星漂移强袭状态
     *
     * @param durationFrames60       当前累计 60fps 帧数
     * @param burnRamp               当前指数爬坡倍率（起始为 1.0）
     * @param speedScale             攻速反正切系数（默认 1.9）
     * @param baseSelfDamagePerSec   基础每秒自伤（默认 0.24 MC HP/s）
     * @param burnRampPerFrame60     每 60fps 帧爬坡倍率（默认 1.006）
     * @return 推进后的帧数、爬坡倍率、攻速和本刻自伤
     */
    public static SiegeTick stepSiegeTick(int durationFrames60, double burnRamp,
                                         double speedScale, double baseSelfDamagePerSec,
                                         double burnRampPerFrame60) {
        int frames = Math.max(0, Math.min(durationFrames60, Integer.MAX_VALUE - FRAMES60_PER_MC_TICK));
        double ramp = burnRamp > 0.0 ? Math.min(burnRamp, Double.MAX_VALUE) : 1.0;
        double basePerFrame = Math.max(0.0, baseSelfDamagePerSec) / 60.0;
        double rampMult = Math.max(1.0, burnRampPerFrame60);
        double tickDamage = 0.0;

        for (int i = 0; i < FRAMES60_PER_MC_TICK; i++) {
            frames++;
            if (frames == 1) {
                ramp = 1.0;
            } else {
                ramp = Math.min(Double.MAX_VALUE, ramp * rampMult);
            }
            tickDamage += basePerFrame * ramp;
        }

        double speedMult = computeSpeedMultiplier(frames, speedScale);
        return new SiegeTick(frames, ramp, speedMult, Math.min(Float.MAX_VALUE, tickDamage));
    }

    public static SiegeTick stepSiegeTick(int elapsedFrames, double burnRamp, SiegeParameters parameters) {
        return stepSiegeTick(elapsedFrames, burnRamp, parameters.speedScale(),
                parameters.selfDamagePerSecond(), parameters.burnRampPerFrame());
    }

    public static boolean hasAssault(Player player) {
        return PLAYER_HAS_ASSAULT.contains(player.getUUID());
    }

    /**
     * 玩家当前是否处于强袭激活状态
     */
    public static boolean isActive(Player player) {
        return PLAYER_ASSAULT_DATA.containsKey(player.getUUID());
    }

    public static double getSpeedMultiplier(Player player) {
        AssaultData state = PLAYER_ASSAULT_DATA.get(player.getUUID());
        return state != null ? state.speedMultiplier : 1.0;
    }

    /**
     * 兼容查询：返回当前强袭已持续的 MC tick 数（未激活为 0）
     */
    public static int getAssaultStacks(Player player) {
        AssaultData data = PLAYER_ASSAULT_DATA.get(player.getUUID());
        if (data == null) {
            return 0;
        }
        return Math.max(1, data.durationFrames60 / FRAMES60_PER_MC_TICK);
    }

    /**
     * 计算点射+强袭单轮周期（点射冷却 + 攻击冷却合计 {@code totalCycleTicks} 刻）
     * 提前打包结算的强袭自伤总量（对齐新星漂移开火瞬间整周期结算逻辑）。
     * <p>
     * 精确等价于从当前 {@code (durationFrames60, burnRamp)} 出发连续推进 {@code totalCycleTicks} 刻的指数自伤积分，
     * 冷却期间仅推进升温不重复扣血，保证连续点射时的总自伤与持续强袭完全无缝衔接。
     */
    public static double computePackagedCycleSelfDamage(int durationFrames60, double burnRamp,
                                                        int totalCycleTicks,
                                                        double baseSelfDamagePerSec,
                                                        double burnRampPerFrame60) {
        if (totalCycleTicks <= 0 || baseSelfDamagePerSec <= 0.0) {
            return 0.0;
        }
        double basePerFrame = baseSelfDamagePerSec / 60.0;
        double rampMult = Math.max(1.0, burnRampPerFrame60);
        long totalFrames60 = (long) totalCycleTicks * FRAMES60_PER_MC_TICK;
        double ramp = burnRamp > 0.0 ? burnRamp : 1.0;
        double firstRamp = durationFrames60 <= 0 ? 1.0 : ramp * rampMult;
        double rampSum = rampMult == 1.0 ? totalFrames60
                : Math.expm1(totalFrames60 * Math.log(rampMult)) / (rampMult - 1.0);
        return Math.min(Float.MAX_VALUE, basePerFrame * firstRamp * rampSum);
    }

    /**
     * 仅激活强袭状态（幂等，不立即扣血也不推进升温）。
     * 用于点射+强袭、仅强袭攻击帧激活，后续升温/自伤由 {@link #tickAssault(ServerPlayer, boolean)}
     * 或 {@link #packageBurstSelfDamage(ServerPlayer, int)} 统一结算。
     */
    public static void activateAssault(Player player) {
        if (player instanceof ServerPlayer serverPlayer && canActivate(serverPlayer)) {
            PLAYER_ASSAULT_DATA.computeIfAbsent(player.getUUID(), ignored -> new AssaultData());
        }
    }

    /**
     * TaCZ 确认首次击发后立即推进首刻。
     */
    public static void triggerAssault(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer) || !canActivate(serverPlayer)) {
            return;
        }

        UUID uuid = player.getUUID();
        AssaultData data = new AssaultData();
        if (PLAYER_ASSAULT_DATA.putIfAbsent(uuid, data) == null) {
            advanceTickInternal(serverPlayer, data, resolveParameters(player), true);
        }
    }

    private static boolean canActivate(ServerPlayer player) {
        return player.isAlive() && hasAssault(player) && !PlayerAttackLockManager.isLocked(player);
    }

    /**
     * 点射+强袭：在玩家攻击触发点射那一帧，按本轮“点射冷却 + 攻击冷却”合计时间
     * 提前打包结算强袭自伤，并仅推进本攻击帧的升温（冷却期间由 tickAssault(player, false) 仅升温不自伤）。
     */
    public static void packageBurstSelfDamage(ServerPlayer player, int totalCycleTicks) {
        if (totalCycleTicks <= 0 || !canActivate(player)) {
            return;
        }

        UUID uuid = player.getUUID();
        AssaultData data = PLAYER_ASSAULT_DATA.computeIfAbsent(uuid, ignored -> new AssaultData());
        SiegeParameters parameters = resolveParameters(player);

        float packagedDamage = (float) computePackagedCycleSelfDamage(
                data.durationFrames60, data.burnRamp, totalCycleTicks,
                parameters.selfDamagePerSecond(), parameters.burnRampPerFrame());

        // 先推进本攻击帧的升温（不重复扣血，并记录 lastAdvancedGameTime 避免本 tick 末尾重复推进）
        advanceTickInternal(player, data, parameters, false);
        applySelfDamage(player, packagedDamage);
    }

    /**
     * 每 MC tick 推进一次强袭时间曲线与指数自伤。
     */
    public static void tickAssault(ServerPlayer player) {
        tickAssault(player, true);
    }

    /**
     * 每 MC tick 推进一次强袭时间曲线。
     *
     * @param player         玩家
     * @param dealSelfDamage true=同时造成本刻自伤（仅强袭 / 充能组合）；
     *                       false=仅升温不自伤（点射+强袭的冷却期，自伤已在开火帧提前打包结算）
     */
    public static void tickAssault(ServerPlayer player, boolean dealSelfDamage) {
        if (!canActivate(player)) {
            return;
        }
        UUID uuid = player.getUUID();
        AssaultData data = PLAYER_ASSAULT_DATA.get(uuid);
        if (data == null || data.lastAdvancedGameTime == player.getLevel().getGameTime()) {
            return;
        }
        advanceTickInternal(player, data, resolveParameters(player), dealSelfDamage);
    }

    private static void advanceTickInternal(ServerPlayer player, AssaultData data, SiegeParameters parameters, boolean dealSelfDamage) {
        long gameTime = player.getLevel().getGameTime();
        if (data.lastAdvancedGameTime == gameTime) {
            return;
        }
        data.lastAdvancedGameTime = gameTime;

        UUID uuid = player.getUUID();
        SiegeTick next = stepSiegeTick(data.durationFrames60, data.burnRamp, parameters);
        data.durationFrames60 = next.elapsedFrames();
        data.burnRamp = next.burnRamp();
        data.speedMultiplier = next.speedMultiplier();

        double attackSpeedBonus = data.speedMultiplier - 1.0;
        AttributeManager.setDynamicAttribute(uuid, "assault", "attack_speed_independent", attackSpeedBonus);

        if (dealSelfDamage) {
            applySelfDamage(player, (float) next.selfDamage());
        }
    }

    private static void applySelfDamage(ServerPlayer player, float damage) {
        if (!(damage > 0.0F)) {
            return;
        }
        UUID uuid = player.getUUID();
        boolean markAlreadyPresent = KnockbackManager.hasNoKnockbackMark(uuid);
        KnockbackManager.markNoKnockback(uuid);
        try {
            player.hurt(ModDamageTypes.getPlayerSelfDamageSource(player.getLevel()), damage);
        } finally {
            if (!markAlreadyPresent) {
                KnockbackManager.removeNoKnockbackMark(uuid);
            }
        }
    }

    /**
     * 立即清除强袭状态和属性（对应新星漂移 siegeWeaponryReset）。
     * 由 AttackModeManager 在玩家松开攻击/释放充能时调用。
     */
    public static void clearAssault(UUID uuid) {
        AssaultData data = PLAYER_ASSAULT_DATA.remove(uuid);
        if (data != null) {
            AttributeManager.removeDynamicAttribute(uuid, "assault", "attack_speed_independent");
            AttributeManager.removeDynamicAttribute(uuid, OVERFLOW_NAMESPACE, "attack_damage_percent");
        }
    }

    /**
     * 重算强袭攻击速度撞墙后的溢出伤害转化（动态百分比属性）。
     * <p>
     * 仅计算强袭越过 20.0 攻速上限的那部分：最终攻速与「无强袭攻速与上限取较大者」的差值。
     */
    private static void recalculateOverflowDamage(Player player) {
        UUID uuid = player.getUUID();
        AssaultData data = PLAYER_ASSAULT_DATA.get(uuid);
        if (data == null) {
            AttributeManager.removeDynamicAttribute(uuid, OVERFLOW_NAMESPACE, "attack_damage_percent");
            return;
        }

        double finalSpeed = AttackSpeedManager.getPlayerAttackSpeed(uuid);
        double speedPercent = AttributeManager.getPlayerAttribute(uuid, "attack_speed_percent");
        double speedIndependent = AttributeManager.getPlayerAttribute(uuid, "attack_speed_independent");
        double speedIndependentNoAssault = AttributeManager.getPlayerAttributeExcludingNamespace(
                uuid, "attack_speed_independent", "assault:");

        double multiplierWithAssault = speedPercent * speedIndependent;
        double multiplierWithoutAssault = speedPercent * speedIndependentNoAssault;

        if (multiplierWithAssault <= 0) {
            AttributeManager.removeDynamicAttribute(uuid, OVERFLOW_NAMESPACE, "attack_damage_percent");
            return;
        }

        // 无强袭贡献时的攻速 = 最终攻速 × (无强袭乘数 / 含强袭乘数)
        double speedWithoutAssault = finalSpeed * (multiplierWithoutAssault / multiplierWithAssault);
        // 强袭溢出部分：最终攻速超过「无强袭攻速与上限取较大者」的部分
        double overflow = Math.max(0.0, finalSpeed - Math.max(speedWithoutAssault, ATTACK_SPEED_CAP));

        // 按比例等价换算：溢出攻速相对上限的频率提升 = 溢出攻速 / 上限
        double damagePercent = (overflow / ATTACK_SPEED_CAP)
                * resolveValue(player, "overflow_damage_efficiency", 1.0);
        if (damagePercent > 0) {
            AttributeManager.setDynamicAttribute(uuid, OVERFLOW_NAMESPACE, "attack_damage_percent", damagePercent);
        } else {
            AttributeManager.removeDynamicAttribute(uuid, OVERFLOW_NAMESPACE, "attack_damage_percent");
        }
    }

    /**
     * 攻击速度动态变化时重算强袭溢出伤害（外部攻速来源变化也能正确转化）。
     */
    public static void onAttackSpeedChanged(AttributeDynamicChangeEvent event) {
        String attrName = event.getAttributeName();
        if (!attrName.equals("attack_speed_percent") && !attrName.equals("attack_speed_independent")
                && !attrName.equals("attack_speed_flat")) {
            return;
        }
        UUID uuid = event.getPlayerUUID();
        if (!PLAYER_HAS_ASSAULT.contains(uuid) || !PLAYER_ASSAULT_DATA.containsKey(uuid)) {
            return;
        }
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        if (player == null || !player.isAlive()) {
            return;
        }
        recalculateOverflowDamage(player);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID uuid = player.getUUID();
        clearAssault(uuid);
        PLAYER_HAS_ASSAULT.remove(uuid);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID uuid = player.getUUID();
        clearAssault(uuid);
    }

    public static void setHasAssault(UUID playerUUID, boolean has) {
        if (has) {
            PLAYER_HAS_ASSAULT.add(playerUUID);
        } else {
            PLAYER_HAS_ASSAULT.remove(playerUUID);
            clearAssault(playerUUID);
        }
    }

    public static void clearAllData() {
        for (UUID uuid : PLAYER_ASSAULT_DATA.keySet()) {
            clearAssault(uuid);
        }
        PLAYER_HAS_ASSAULT.clear();
    }

    private static class AssaultData {
        int durationFrames60;
        double burnRamp = 1.0;
        double speedMultiplier = 1.0;
        long lastAdvancedGameTime = Long.MIN_VALUE;
    }
}
