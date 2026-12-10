package com.gytrinket.gytrinket.core.ghost_fuselage;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackEvent;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 幽灵机身管理器
 * <p>
 * 幽灵机身是机身物品，仅在光点核心内时生效。
 * <p>
 * 机制：
 * <ul>
 *   <li>玩家持续进入隐身状态（不算为原版隐身），默认需要2秒（40 tick）达到完全隐身（100%进度）</li>
 *   <li>隐身进度达到95%时进入完全隐身，阻挡敌人获取玩家为目标；低于90%时退出（滞回容差）</li>
 *   <li>随着隐身进度增加，持续获得动态独立乘区玩家伤害属性加成，加伤与进度同步变化</li>
 *   <li>达到完全隐身时，基础伤害加成为+300%；玩家光点等级每级加算+0.5%隐身速度和+0.5%伤害上限</li>
 *   <li>对齐《新星漂移》幽灵消退机制：攻击/武器冷却期间、使用物品/蓄力期间、发射弹射物（默认视为1秒攻击冷却）、
 *       或高速移动期间，隐身进度每刻线性消退7.5%（对齐原版 0.025/帧 @ 60FPS = 1.50/秒），
 *       不强制归零，条件结束后立即从当前进度继续累加</li>
 *   <li>部署构造体（及主动位移能力调用 {@link #decloakImmediately}）会立即解除隐身并将进度清零</li>
 * </ul>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class GhostFuselageManager {

    private static final String NAMESPACE = "ghost_fuselage";
    private static final String ATTR_DAMAGE_INDEPENDENT = "attack_damage_independent";

    /** 隐身进度上限（100% = 完全隐身，用于伤害属性归一化） */
    public static final double STEALTH_CAP = 1.0;

    /** 完全隐身进入阈值：隐身进度达到该值时触发完全隐身（invisible/阻挡目标） */
    public static final double STEALTH_ENTER_THRESHOLD = 0.95;

    /** 完全隐身退出阈值：隐身进度低于该值时退出完全隐身（滞回容差，避免边界抖动） */
    public static final double STEALTH_EXIT_THRESHOLD = 0.9;

    /** 对齐《新星漂移》消退速率：0.025/帧 @ 60FPS = 1.50/秒 = 0.075/tick @ 20TPS */
    public static final double DEFAULT_DECAY_PER_TICK = 0.075;

    /** 玩家弹射物加入世界时默认视为 1 秒（20 tick）攻击冷却 */
    public static final int PROJECTILE_FIRING_TICKS = 20;

    /** 拥有幽灵机身能力的玩家集合 */
    private static final Set<UUID> PLAYER_HAS_GHOST = new java.util.concurrent.CopyOnWriteArraySet<>();

    /** 玩家隐身进度数据 (0.0 ~ 1.0) */
    private static final Map<UUID, GhostData> PLAYER_GHOST_DATA = new ConcurrentHashMap<>();

    /** 客户端同步的移动隐身消耗量（客户端计算好的值） */
    private static final Map<UUID, Float> SYNCED_MOVE_REDUCTION = new ConcurrentHashMap<>();

    private GhostFuselageManager() {}

    /**
     * 接收客户端同步的移动隐身消耗量
     */
    public static void setSyncedMoveReduction(UUID playerUUID, float reduction) {
        if (reduction < 0.0001f) {
            SYNCED_MOVE_REDUCTION.remove(playerUUID);
        } else {
            SYNCED_MOVE_REDUCTION.put(playerUUID, reduction);
        }
    }

    /**
     * 判断玩家是否拥有幽灵机身能力
     */
    public static boolean hasGhostFuselage(Player player) {
        return PLAYER_HAS_GHOST.contains(player.getUUID());
    }

    /**
     * 设置玩家是否拥有幽灵机身能力
     * <p>
     * 当卸下幽灵机身（has=false）时：
     * <ul>
     *   <li>同步隐身进度=0 到客户端，清除客户端透明度缓存</li>
     *   <li>恢复服务端 invisible 状态（排除药水隐身）</li>
     * </ul>
     * 否则客户端会保留旧进度导致透明度残留，且 invisible 标签不会因 onPlayerTick 提前返回而被恢复。
     */
    public static void setHasGhostFuselage(ServerPlayer player, boolean has) {
        UUID playerUUID = player.getUUID();
        if (has) {
            PLAYER_HAS_GHOST.add(playerUUID);
        } else {
            if (!PLAYER_HAS_GHOST.remove(playerUUID)) return;
            GhostData previous = PLAYER_GHOST_DATA.remove(playerUUID);
            AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, ATTR_DAMAGE_INDEPENDENT);
            // 同步进度=0 到客户端，清除客户端透明度缓存
            GhostFuselageSyncHelper.sendStealthProgress(player, 0);
            // 恢复服务端 invisible 状态（排除药水隐身）
            if (previous != null && previous.ownsInvisibility && !player.hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY)) {
                player.setInvisible(false);
            }
        }
    }

    /**
     * 获取玩家当前隐身进度
     */
    public static double getStealthProgress(UUID playerUUID) {
        GhostData data = PLAYER_GHOST_DATA.get(playerUUID);
        return data != null ? data.progress : 0;
    }

    /**
     * 判断玩家是否处于完全隐身状态（供Mixin调用）
     * <p>
     * 使用滞回后的持久状态（wasFullyStealthed）而非直接比较进度，
     * 使滞回带（90%~95%）内的进度波动不会导致状态反复切换。
     */
    public static boolean isFullyStealthed(Player player) {
        if (!PLAYER_HAS_GHOST.contains(player.getUUID())) {
            return false;
        }
        GhostData data = PLAYER_GHOST_DATA.get(player.getUUID());
        return data != null && data.wasFullyStealthed;
    }

    /**
     * 触发射击/攻击冷却窗口（对齐《新星漂移》firing 期间线性消退，不锁死归零）
     * <p>
     * 不立即修改隐身进度：保证本次攻击/释放/发射仍按当前进度计算伤害，
     * 进度在后续 tick 的 onPlayerTick 中线性消退，窗口结束后立即从剩余进度恢复累加。
     */
    private static void triggerFiringCooldown(UUID playerUUID, int ticks) {
        if (ticks <= 0) {
            return;
        }
        GhostData data = PLAYER_GHOST_DATA.computeIfAbsent(playerUUID, k -> new GhostData());
        data.firingTicks = Math.max(data.firingTicks, ticks);
    }

    /**
     * 立即解除隐身并将隐身进度清零（对齐《新星漂移》decloak()：部署构造体 / 主动位移技能）
     */
    public static void decloakImmediately(MinecraftServer server, UUID playerUUID) {
        if (playerUUID == null || !PLAYER_HAS_GHOST.contains(playerUUID)) {
            return;
        }
        GhostData data = PLAYER_GHOST_DATA.computeIfAbsent(playerUUID, k -> new GhostData());
        data.progress = 0.0;
        data.firingTicks = 0;
        data.wasFullyStealthed = false;
        updateDamageAttribute(server, playerUUID, 0.0);

        if (server != null) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerUUID);
            if (player != null) {
                if (data.ownsInvisibility && !player.hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY)) {
                    player.setInvisible(false);
                }
                data.ownsInvisibility = false;
                if (data.lastSentProgress != 0.0f || data.lastSentEntityId != player.getId()
                        || data.lastSentLevel != player.level()) {
                    setPlayerVisibility(player, 0.0);
                    data.lastSentProgress = 0.0f;
                    data.lastSentEntityId = player.getId();
                    data.lastSentLevel = player.level();
                }
            }
        }
    }

    /**
     * 计算单 tick 隐身进度步进（纯计算，供回归测试复用）
     *
     * @param currentProgress      当前隐身进度 (0.0 ~ 1.0)
     * @param shouldDecay          本 tick 是否处于消退条件（射击冷却 / 使用物品 / 蓄力 / 高速移动）
     * @param decayPerTick         每 tick 线性消退量（默认 0.075，对齐原版 0.025/帧 @ 60FPS）
     * @param fullStealthTicks     基础完全隐身所需 tick（默认 40 = 2 秒）
     * @param modLevel             玩家光点等级
     * @param stealthBonusPerLevel 每级隐身速度加成（默认 0.005 = +0.5%/级）
     */
    public static double stepStealthProgress(
            double currentProgress,
            boolean shouldDecay,
            double decayPerTick,
            int fullStealthTicks,
            int modLevel,
            double stealthBonusPerLevel) {
        double clamped = Math.max(0.0, Math.min(STEALTH_CAP, currentProgress));
        if (shouldDecay) {
            return Math.max(0.0, clamped - Math.max(0.0, decayPerTick));
        }
        double stealthSpeedMultiplier = 1.0 + Math.max(0, modLevel) * stealthBonusPerLevel;
        double progressIncreasePerTick = (STEALTH_CAP / Math.max(1, fullStealthTicks)) * stealthSpeedMultiplier;
        return Math.min(STEALTH_CAP, clamped + progressIncreasePerTick);
    }

    /**
     * 计算当前隐身进度对应的独立乘区伤害加成（纯计算，供回归测试复用）
     * <p>
     * 对齐《新星漂移》幽灵等级成长（加算）：
     * {@code maxDamageBonus = baseMaxDamageBonus + modLevel * maxBonusPerLevel}（默认 3.0 + 0.005 * level）
     */
    public static double computeDamageBonus(
            double progress,
            int modLevel,
            double baseMaxDamageBonus,
            double maxBonusPerLevel) {
        double maxDamageBonus = baseMaxDamageBonus + Math.max(0, modLevel) * maxBonusPerLevel;
        double normalizedProgress = Math.max(0.0, Math.min(progress, STEALTH_CAP)) / STEALTH_CAP;
        return normalizedProgress * maxDamageBonus;
    }

    /**
     * 玩家tick逻辑：处理隐身进度增减和属性更新
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        UUID uuid = player.getUUID();

        if (!hasGhostFuselage(player)) {
            return;
        }

        int modLevel = Math.max(0, ModLevelManager.getModLevel(uuid));

        GhostData data = PLAYER_GHOST_DATA.computeIfAbsent(uuid, k -> new GhostData());

        // 物品级数值覆盖：取首个生效物品的覆盖值，未覆盖回退 Config 默认
        MinecraftServer server = player.getServer();
        double decayPerTick = DefsManager.resolveMechanicValue(server, uuid,
                "ghost_fuselage_items", "decay_rate",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "decay_rate", DEFAULT_DECAY_PER_TICK));
        double stealthBonusPerLevel = DefsManager.resolveMechanicValue(server, uuid,
                "ghost_fuselage_items", "stealth_speed_bonus_per_level",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "stealth_speed_bonus_per_level", 0.005));
        int fullStealthTicks = Math.max(1, (int) DefsManager.resolveMechanicValue(server, uuid,
                "ghost_fuselage_items", "full_stealth_ticks",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "full_stealth_ticks", 40.0)));

        // 对齐原版 oPowers_Step_0：
        // (firing || usingItem) || (speed >= cloakSpeedThreshold) -> 每 tick 线性消退 decayPerTick（默认 0.075）
        // 否则 -> 立即从当前进度恢复累加（不强制归零）
        boolean isFiring = data.firingTicks > 0 || player.isUsingItem();
        boolean movingFast = SYNCED_MOVE_REDUCTION.getOrDefault(uuid, 0f) > 0f;
        boolean shouldDecay = isFiring || movingFast;

        if (data.firingTicks > 0) {
            data.firingTicks--;
        }

        data.progress = stepStealthProgress(
                data.progress, shouldDecay, decayPerTick, fullStealthTicks, modLevel, stealthBonusPerLevel);

        // 更新伤害属性（隐身加伤随隐身进度同步变化）
        updateDamageAttribute(server, uuid, data.progress);

        // 完全隐身时设置原版invisible标签（供渲染/其他系统识别）
        // 目标选取排除由 TargetingConditionsMixin 处理
        // 进入阈值95%，退出阈值90%（滞回容差，避免边界抖动）
        if (data.progress >= STEALTH_ENTER_THRESHOLD) {
            if (!player.isInvisible()) {
                player.setInvisible(true);
                data.ownsInvisibility = true;
            }
            // 首次进入完全隐身时清理一次仇恨
            if (!data.wasFullyStealthed) {
                clearMobAggro(player);
                data.wasFullyStealthed = true;
            }
        } else if (data.progress < STEALTH_EXIT_THRESHOLD) {
            // 恢复时避免覆盖药水隐身
            if (data.ownsInvisibility && !player.hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY)) {
                player.setInvisible(false);
            }
            data.ownsInvisibility = false;
            data.wasFullyStealthed = false;
        }
        // 滞回带（90%~95%）内保持当前完全隐身状态不变

        // 同步隐身进度到客户端
        float progress = (float) data.progress;
        if (progress != data.lastSentProgress || data.lastSentEntityId != player.getId()
                || data.lastSentLevel != player.level()) {
            setPlayerVisibility(player, progress);
            data.lastSentProgress = progress;
            data.lastSentEntityId = player.getId();
            data.lastSentLevel = player.level();
        }
    }

    /**
     * 左键攻击实体降低隐身进度（仅服务端处理）
     * <p>
     * AttackEntityEvent 在 NeoForge 1.21.1 中客户端和服务端都会触发，
     * 必须加侧检查避免双降低。
     */
    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        handleLeftClickAttack(event.getEntity());
    }

    /**
     * 右键使用物品降低隐身进度（仅服务端处理）
     * <p>
     * 任何物品右键都触发一次大量扣除（与左键攻击一致），
     * 若该物品还能持续使用（食物、弓等），tick中 isUsingItem() 还会每刻缓慢扣除。
     */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (event.getItemStack().isEmpty()) {
            return;
        }
        handleLeftClickAttack(event.getEntity());
    }

    /**
     * 客户端通知空挥扣除隐身进度（由网络包调用）
     */
    public static void onClientSwingAttack(ServerPlayer player) {
        handleLeftClickAttack(player);
    }

    /**
     * 获取玩家当前武器一次挥击对应的攻击冷却时长（tick）
     */
    private static int computeAttackCooldownTicks(Player player) {
        return Math.max(1, (int) Math.ceil(player.getCurrentItemAttackStrengthDelay()));
    }

    private static void handleLeftClickAttack(Player player) {
        UUID uuid = player.getUUID();
        if (!PLAYER_HAS_GHOST.contains(uuid)) {
            return;
        }
        // AttackEntityEvent 在 Player.attack() 伤害计算之前触发，
        // 仅登记射击冷却窗口，在下一 tick 开始线性消退，确保本次攻击使用破隐前的满额伤害。
        triggerFiringCooldown(uuid, computeAttackCooldownTicks(player));
    }

    /**
     * 充能攻击事件：充能期间每 tick 维持消退，释放时按武器攻击冷却进入消退窗口
     */
    @SubscribeEvent
    public static void onChargedAttackEvent(ChargedAttackEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUUID();
        if (!PLAYER_HAS_GHOST.contains(uuid)) {
            return;
        }
        if (event.getType() == ChargedAttackEvent.Type.CHARGING) {
            triggerFiringCooldown(uuid, 1);
        } else {
            // 释放事件在伤害计算之前触发，进度在下一 tick 开始消退，本次释放保留破隐前的满额伤害
            triggerFiringCooldown(uuid, computeAttackCooldownTicks(player));
        }
    }

    /**
     * 实体加入世界时处理玩家隐身：
     * <ul>
     *   <li>归属玩家的弹射物加入世界（覆盖弓箭、枪械等）：默认视为 1 秒（20 tick）攻击冷却并线性消退</li>
     *   <li>反射护盾反弹生成的弹射物属于被动防御，不触发消退</li>
     *   <li>部署构造体：对齐原版 decloak()，立即解除隐身并清零进度</li>
     * </ul>
     */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide() || event.loadedFromDisk()) {
            return;
        }

        // 归属玩家的弹射物加入世界：默认视为 1 秒攻击冷却
        if (entity instanceof Projectile projectile) {
            // 反射护盾生成的反弹弹射物：被动防御，不触发消退
            // （内存表 + 永久标记双重判定，反射登记与标记均早于 addFreshEntity）
            if (ShieldTypeManager.isReflectedProjectile(projectile)) {
                return;
            }
            if (projectile.getOwner() instanceof ServerPlayer player
                && PLAYER_HAS_GHOST.contains(player.getUUID())) {
                triggerFiringCooldown(player.getUUID(), PROJECTILE_FIRING_TICKS);
            }
            return;
        }

        if (!(entity instanceof AbstractConstructEntity construct)) {
            return;
        }
        if (event.getLevel().getServer() == null) {
            return;
        }

        // 部署构造体：对齐《新星漂移》decloak()，立即解除隐身并清零
        UUID ownerUUID = construct.getOwnerUUID();
        if (ownerUUID == null || !PLAYER_HAS_GHOST.contains(ownerUUID)) {
            return;
        }
        decloakImmediately(event.getLevel().getServer(), ownerUUID);
    }

    /**
     * 更新动态伤害属性
     */
    private static void updateDamageAttribute(MinecraftServer server, UUID playerUUID, double progress) {
        int modLevel = Math.max(0, ModLevelManager.getModLevel(playerUUID));
        // 物品级数值覆盖：取首个生效物品的覆盖值，未覆盖回退 Config 默认
        double baseMaxDamage = DefsManager.resolveMechanicValue(server, playerUUID,
                "ghost_fuselage_items", "base_max_damage_bonus",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "base_max_damage_bonus", 3.0));
        double maxBonusPerLevel = DefsManager.resolveMechanicValue(server, playerUUID,
                "ghost_fuselage_items", "max_bonus_per_level",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "max_bonus_per_level", 0.005));
        double currentBonus = computeDamageBonus(progress, modLevel, baseMaxDamage, maxBonusPerLevel);
        AttributeManager.setDynamicAttribute(playerUUID, NAMESPACE, ATTR_DAMAGE_INDEPENDENT, currentBonus);
    }

    /**
     * 设置玩家可见度（自定义隐身，不算为原版隐身）
     * <p>
     * 通过网络包同步隐身进度到客户端，由客户端渲染器处理视觉隐身效果。
     */
    private static void setPlayerVisibility(ServerPlayer player, double progress) {
        GhostFuselageSyncHelper.sendStealthProgress(player, progress);
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            float progress = (float) getStealthProgress(target.getUUID());
            if (progress > 0) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(viewer,
                        new com.gytrinket.gytrinket.network.packet.SyncGhostStealthPayload(target.getId(), progress));
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID uuid = player.getUUID();
        PLAYER_HAS_GHOST.remove(uuid);
        PLAYER_GHOST_DATA.remove(uuid);
        SYNCED_MOVE_REDUCTION.remove(uuid);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID uuid = player.getUUID();
        PLAYER_GHOST_DATA.remove(uuid);
        SYNCED_MOVE_REDUCTION.remove(uuid);
        AttributeManager.removeDynamicAttribute(uuid, NAMESPACE, ATTR_DAMAGE_INDEPENDENT);
    }

    public static void clearAllData() {
        PLAYER_HAS_GHOST.clear();
        PLAYER_GHOST_DATA.clear();
        SYNCED_MOVE_REDUCTION.clear();
    }

    /**
     * 检查玩家已装备物品（光点核心存储 + Curios 饰品栏）是否拥有幽灵机身物品
     */
    public static boolean hasGhostFuselageInStore(UUID playerUUID) {
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (!stack.isEmpty() && !DisableSystem.isItemDisabled(playerUUID, stack)) {
                if (Config.isGhostFuselageItem(stack.getItem())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 清除周围以该玩家为目标的怪物仇恨（仅清除一次）
     */
    private static void clearMobAggro(ServerPlayer player) {
        var targetingCondition = TargetingConditions.forCombat().ignoreLineOfSight()
            .selector(e -> ((Mob) e).getTarget() == player);
        player.level().getNearbyEntities(Mob.class, targetingCondition, player, player.getBoundingBox().inflate(40D))
            .forEach(mob -> {
                mob.setTarget(null);
                mob.targetSelector.getAvailableGoals().forEach(WrappedGoal::stop);
                mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            });
    }

    /**
     * 幽灵机身数据 - 每个玩家的隐身进度状态
     */
    private static class GhostData {
        /** 隐身进度 0.0 ~ 1.0（1.0 = 完全隐身） */
        double progress;
        float lastSentProgress;
        int lastSentEntityId;
        net.minecraft.world.level.Level lastSentLevel;
        /** 射击/攻击冷却剩余 tick：大于 0 时每 tick 线性消退，归零后立即从当前进度恢复累加 */
        int firingTicks;
        /** 完全隐身持久状态（滞回后）：进入=进度>=95%，退出=进度<90%；同时用于首次进入时清理仇恨 */
        boolean wasFullyStealthed;
        boolean ownsInvisibility;

        GhostData() {
            this.progress = 0;
            this.firingTicks = 0;
            this.wasFullyStealthed = false;
        }
    }
}
