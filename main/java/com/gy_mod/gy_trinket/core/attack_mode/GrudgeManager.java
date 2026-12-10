package com.gy_mod.gy_trinket.core.attack_mode;

import com.gy_mod.gy_trinket.core.attack_mode.charged_attack.ChargedAttackManager;
import com.gy_mod.gy_trinket.core.defs.DefsManager;
import com.gy_mod.gy_trinket.gytrinket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 积怨管理器 - 服务端核心逻辑
 * <p>
 * 对齐《新星漂移》(Nova Drift) 怨恨（Rancor）机制：
 * 积怨模块是充能攻击的附属模块，需要依赖充能攻击模块。
 * 当玩家处于充能状态时，受到的生命/护盾损失会直接转化为独立的额外充能值（{@code rancorScale}），
 * 叠加到总充能值 {@code storedCharge = chargedScale + rancorScale}。
 * <p>
 * 机制：
 * 1. 充能期间损失生命或护盾值时：
 *    {@code rancorScale += (damageLost * conversionRatio) / max(1.2, chargedScale)}
 *    （按 MC 20 HP ↔ 新星漂移 100 船体 1:5 比例换算，默认 {@code conversionRatio = 5 * 0.0175 = 0.0875}）
 * 2. 积怨充能值始终缓慢衰减（60 FPS 原生每帧 {@code val * 0.999 - 0.00166666}，按 3 子步折算为每 tick 约 0.3% + 0.005）
 * 3. 释放充能攻击时，积怨充能值并入首发攻击后立即清零；退出/取消充能时清零
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class GrudgeManager {

    /** 新星漂移 recordPlayerDamageTaken: 分母下限 max(1.2, chargedScale) */
    public static final double ND_RANCOR_BASE_DIVISOR = 1.2;
    /** 默认每点 MC 伤盾/伤血转化系数（新星漂移 0.0175 × 5） */
    public static final double DEFAULT_CONVERSION_RATIO = 0.0875;
    /** 默认每 MC tick 固定衰减量（新星漂移 0.00166666/60fps 帧 × 3 ≈ 0.005/tick = 0.1/s） */
    public static final double DEFAULT_FADE_BASE_PER_TICK = 0.005;
    /** 默认每 MC tick 百分比衰减量（新星漂移 1 - 0.999^3 ≈ 0.003/tick） */
    public static final double DEFAULT_FADE_PERCENT_PER_TICK = 0.003;

    // 拥有积怨能力的玩家集合
    private static final Set<UUID> PLAYER_HAS_GRUDGE = new java.util.concurrent.CopyOnWriteArraySet<>();

    // 玩家积怨数据
    private static final Map<UUID, Double> PLAYER_GRUDGE_DATA = new ConcurrentHashMap<>();

    private GrudgeManager() {}

    /**
     * 计算单次受击转化的积怨充能增量（纯数学，对齐新星漂移 recordPlayerDamageTaken）
     *
     * @param damageLost        本次损失的生命与护盾总量（MC 单位）
     * @param conversionRatio   转化比例（默认 0.0875 = 5 × 0.0175）
     * @param currentBaseCharge 当前基础充能值 chargedScale（不含积怨）
     * @return 增加到 rancorScale 的充能值
     */
    public static double computeRancorGain(double damageLost, double conversionRatio, double currentBaseCharge) {
        if (damageLost <= 0.0 || conversionRatio <= 0.0) {
            return 0.0;
        }
        return (damageLost * conversionRatio) / Math.max(ND_RANCOR_BASE_DIVISOR, Math.max(0.0, currentBaseCharge));
    }

    /**
     * 新星漂移单帧（60 FPS）积怨衰减递推：max(0, val * (1 - fadePercent) - fadeBase)
     */
    public static double stepRancorDecayFrame60(double rancorScale, double fadePercentPerFrame60, double fadeBasePerFrame60) {
        if (rancorScale <= 0.0) {
            return 0.0;
        }
        double mult = Math.max(0.0, 1.0 - Math.max(0.0, fadePercentPerFrame60));
        double next = rancorScale * mult - Math.max(0.0, fadeBasePerFrame60);
        return Math.max(0.0, next);
    }

    /**
     * 推进 1 MC tick（= 3 帧 60 FPS）的积怨衰减
     */
    public static double stepRancorDecayTick(double rancorScale, double fadePercentPerTick, double fadeBasePerTick) {
        if (rancorScale <= 0.0) {
            return 0.0;
        }
        double clampedPercent = Math.min(1.0, Math.max(0.0, fadePercentPerTick));
        double framePercent = 1.0 - Math.pow(1.0 - clampedPercent, 1.0 / ChargedAttackManager.FRAMES60_PER_MC_TICK);
        double frameBase = Math.max(0.0, fadeBasePerTick) / ChargedAttackManager.FRAMES60_PER_MC_TICK;
        double value = rancorScale;
        for (int i = 0; i < ChargedAttackManager.FRAMES60_PER_MC_TICK && value > 0.0; i++) {
            value = stepRancorDecayFrame60(value, framePercent, frameBase);
        }
        return value;
    }

    /**
     * 判断玩家是否拥有积怨能力
     */
    public static boolean hasGrudge(Player player) {
        return PLAYER_HAS_GRUDGE.contains(player.getUUID());
    }

    /**
     * 设置玩家是否拥有积怨能力
     */
    public static void setHasGrudge(UUID playerUUID, boolean has) {
        if (has) {
            PLAYER_HAS_GRUDGE.add(playerUUID);
        } else {
            PLAYER_HAS_GRUDGE.remove(playerUUID);
            PLAYER_GRUDGE_DATA.remove(playerUUID);
        }
    }

    /**
     * 获取玩家当前的积怨额外充能值（对应新星漂移 rancorScale）
     */
    public static double getRancorScale(UUID playerUUID) {
        return PLAYER_GRUDGE_DATA.getOrDefault(playerUUID, 0.0);
    }

    /**
     * 消费并清零玩家当前的积怨充能值（充能释放时调用）
     */
    public static double consumeRancorScale(UUID playerUUID) {
        Double scale = PLAYER_GRUDGE_DATA.remove(playerUUID);
        return scale != null ? scale : 0.0;
    }

    /**
     * 清除玩家的所有积怨数据
     */
    public static void clearGrudge(UUID playerUUID) {
        PLAYER_GRUDGE_DATA.remove(playerUUID);
    }

    /** 实际生命与护盾损失入账，装备变更和同刻恢复不会污染积怨。 */
    public static void recordDamageTaken(Player player, double damageTaken) {
        if (!(player instanceof ServerPlayer) || !player.isAlive() || !hasGrudge(player)
                || !ChargedAttackManager.isCharging(player)
                || !Double.isFinite(damageTaken) || damageTaken <= 0.0) {
            return;
        }
        UUID uuid = player.getUUID();
        double conversionRatio = DefsManager.resolveMechanicValue(player.getServer(), uuid,
                "grudge_items", "conversion_ratio", DEFAULT_CONVERSION_RATIO);
        double gain = computeRancorGain(damageTaken, conversionRatio, ChargedAttackManager.getBaseChargeValue(player));
        if (Double.isFinite(gain) && gain > 0.0) {
            PLAYER_GRUDGE_DATA.merge(uuid, gain, Double::sum);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }

        UUID uuid = player.getUUID();

        double scale = getRancorScale(uuid);
        if (scale <= 0.0) {
            return;
        }
        if (!ChargedAttackManager.isCharging(player) || !player.isAlive()) {
            clearGrudge(uuid);
            return;
        }

        double fadeBase = DefsManager.resolveMechanicValue(player.getServer(), uuid,
                "grudge_items", "fade_base", DEFAULT_FADE_BASE_PER_TICK);
        double fadePercent = DefsManager.resolveMechanicValue(player.getServer(), uuid,
                "grudge_items", "fade_percent", DEFAULT_FADE_PERCENT_PER_TICK);
        double remaining = stepRancorDecayTick(scale, fadePercent, fadeBase);
        if (remaining > 0.0) {
            PLAYER_GRUDGE_DATA.put(uuid, remaining);
        } else {
            clearGrudge(uuid);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID uuid = player.getUUID();
        PLAYER_HAS_GRUDGE.remove(uuid);
        PLAYER_GRUDGE_DATA.remove(uuid);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID uuid = player.getUUID();
        PLAYER_GRUDGE_DATA.remove(uuid);
    }

    public static void clearAllData() {
        PLAYER_HAS_GRUDGE.clear();
        PLAYER_GRUDGE_DATA.clear();
    }

}
