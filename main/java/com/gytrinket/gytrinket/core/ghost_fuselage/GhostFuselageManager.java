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
 *   <li>玩家持续进入隐身状态（不算为原版隐身），需要2秒达到完全隐身（100%进度）</li>
 *   <li>隐身进度达到95%时进入完全隐身，阻挡敌人获取玩家为目标；低于90%时退出（滞回容差）</li>
 *   <li>随着隐身进度增加，持续获得动态独立乘区玩家伤害属性加成，加伤与进度同步变化</li>
 *   <li>达到完全隐身时，属性值到达+300%（受光点等级提升上限）</li>
 *   <li>攻击、部署构造体、使用物品（含充能）会立即破隐，隐身进度不会立刻消失，
 *       而是每刻按当前值的30%极速消退（最低消退2%），直至归零后重新累加</li>
 *   <li>高速移动会小幅降低隐身进度，不会触发破隐，但扣除进度的这一刻暂停隐身进度增长</li>
 *   <li>玩家光点等级每级增加0.5%隐身速度和最大属性上限</li>
 * </ul>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class GhostFuselageManager {

    private static final String NAMESPACE = "ghost_fuselage";
    private static final String ATTR_DAMAGE_INDEPENDENT = "attack_damage_independent";

    /** 隐身进度上限（100% = 完全隐身，用于伤害属性归一化） */
    private static final double STEALTH_CAP = 1.0;

    /** 完全隐身进入阈值：隐身进度达到该值时触发完全隐身（invisible/阻挡目标） */
    private static final double STEALTH_ENTER_THRESHOLD = 0.95;

    /** 完全隐身退出阈值：隐身进度低于该值时退出完全隐身（滞回容差，避免边界抖动） */
    private static final double STEALTH_EXIT_THRESHOLD = 0.9;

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
     * 触发破隐（供外部调用，如构造体部署、攻击、使用物品时）
     * <p>
     * 不立即修改隐身进度：保证本次行为仍按当前进度计算（攻击伤害取破隐前的满额加成），
     * 由 onPlayerTick 每刻按当前值的30%极速消退，直至归零。
     */
    private static void breakStealth(UUID playerUUID) {
        GhostData data = PLAYER_GHOST_DATA.get(playerUUID);
        if (data != null) {
            data.breaking = true;
        }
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

        // 使用物品（含充能等持续行为）期间保持破隐状态
        if (player.isUsingItem()) {
            data.breaking = true;
        }

        // 物品级数值覆盖：取首个生效物品的覆盖值，未覆盖回退 Config 默认
        MinecraftServer server = player.getServer();
        double decayRate = DefsManager.resolveMechanicValue(server, uuid,
                "ghost_fuselage_items", "decay_rate",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "decay_rate", 0.3));
        double minDecay = DefsManager.resolveMechanicValue(server, uuid,
                "ghost_fuselage_items", "min_decay",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "min_decay", 0.02));

        // 使用客户端同步的移动隐身消耗量（直接小幅扣除，不触发破隐）。
        // 高速移动扣除进度的这一刻，停止增加隐身进度。
        double moveReduction = SYNCED_MOVE_REDUCTION.getOrDefault(uuid, 0f);
        boolean movingFast = moveReduction > 0;
        if (movingFast) {
            data.progress = Math.max(0, data.progress - moveReduction);
        }

        if (data.breaking) {
            // 破隐中：隐身进度每刻按当前值的比例极速消退（最低消退量 minDecay），不累加
            double decay = Math.max(data.progress * decayRate, minDecay);
            data.progress = Math.max(0, data.progress - decay);
            if (data.progress <= 0) {
                data.progress = 0;
                data.breaking = false;
            }
        } else if (!movingFast) {
            // 正常累加：仅当既非破隐也非高速移动时增加进度
            // 计算隐身速度加成：基础速度 × (1 + level × 每级加成)（物品级数值覆盖）
            double stealthBonusPerLevel = DefsManager.resolveMechanicValue(server, uuid,
                    "ghost_fuselage_items", "stealth_speed_bonus_per_level",
                    com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                            "ghost_fuselage_items", "stealth_speed_bonus_per_level", 0.005));
            double stealthSpeedMultiplier = 1.0 + modLevel * stealthBonusPerLevel;
            // 每tick增加进度 = STEALTH_CAP / fullStealthTicks
            int fullStealthTicks = Math.max(1, (int) DefsManager.resolveMechanicValue(server, uuid,
                    "ghost_fuselage_items", "full_stealth_ticks",
                    com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                            "ghost_fuselage_items", "full_stealth_ticks", 40.0)));
            double progressIncreasePerTick = (STEALTH_CAP / fullStealthTicks) * stealthSpeedMultiplier;
            data.progress = Math.min(STEALTH_CAP, data.progress + progressIncreasePerTick);
        }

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

    private static void handleLeftClickAttack(Player player) {
        UUID uuid = player.getUUID();
        if (!PLAYER_HAS_GHOST.contains(uuid)) {
            return;
        }
        // 触发破隐但不立即修改隐身进度：
        // AttackEntityEvent 在 Player.attack() 伤害计算之前触发，
        // 若立即消退进度会导致本次攻击伤害按降低后的进度计算。
        // 进度在下一tick的 onPlayerTick 中开始极速消退，确保本次攻击使用破隐前的满额伤害。
        breakStealth(uuid);
    }

    /**
     * 充能攻击事件：充能与释放均触发破隐
     */
    @SubscribeEvent
    public static void onChargedAttackEvent(ChargedAttackEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUUID();
        if (!PLAYER_HAS_GHOST.contains(uuid)) {
            return;
        }
        // 充能与释放都触发破隐（充能期间 onPlayerTick 中 isUsingItem 也会保持破隐状态）
        // 释放时不立即更新修饰符，原因同 handleLeftClickAttack：
        // 释放事件在伤害计算之前触发，进度在下一tick开始消退，本次释放使用破隐前的满额伤害。
        breakStealth(uuid);
    }

    /**
     * 实体加入世界时触发玩家破隐：
     * 归属玩家的弹射物发射扣除（覆盖枪械等以弹射物结算的攻击）；构造体部署扣除
     * <p>
     * 反射护盾反弹生成的弹射物 owner 也是护盾玩家，但那是护盾的被动防御行为，
     * 不是玩家主动射击，不触发破隐。
     */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide()) {
            return;
        }

        // 归属玩家的弹射物加入世界触发破隐
        // 区块加载恢复的弹射物不代表玩家当次动作，不触发破隐
        if (entity instanceof Projectile projectile && !event.loadedFromDisk()) {
            // 反射护盾生成的反弹弹射物：被动防御，不触发破隐
            // （内存表 + 永久标记双重判定，反射登记与标记均早于 addFreshEntity）
            if (ShieldTypeManager.isReflectedProjectile(projectile)) {
                return;
            }
            if (projectile.getOwner() instanceof ServerPlayer player
                && PLAYER_HAS_GHOST.contains(player.getUUID())) {
                breakStealth(player.getUUID());
            }
            return;
        }

        if (!(entity instanceof AbstractConstructEntity)) {
            return;
        }
        if (event.getLevel().getServer() == null) {
            return;
        }

        // 获取构造体的拥有者
        UUID ownerUUID = ((AbstractConstructEntity) entity).getOwnerUUID();
        if (ownerUUID == null || !PLAYER_HAS_GHOST.contains(ownerUUID)) {
            return;
        }

        breakStealth(ownerUUID);
        GhostData data = PLAYER_GHOST_DATA.get(ownerUUID);
        if (data != null) {
            updateDamageAttribute(event.getLevel().getServer(), ownerUUID, data.progress);
        }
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
        double maxDamageBonus = baseMaxDamage * (1.0 + modLevel * maxBonusPerLevel);
        // progress归一化到0~1范围（STEALTH_CAP=1.0对应满伤害）
        double normalizedProgress = Math.min(progress, STEALTH_CAP) / STEALTH_CAP;
        double currentBonus = normalizedProgress * maxDamageBonus;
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
        /** 破隐状态：为true时隐身进度每刻按当前值比例极速消退，直至归零后重新累加 */
        boolean breaking;
        /** 完全隐身持久状态（滞回后）：进入=进度>=95%，退出=进度<90%；同时用于首次进入时清理仇恨 */
        boolean wasFullyStealthed;
        boolean ownsInvisibility;

        GhostData() {
            this.progress = 0;
            this.breaking = false;
            this.wasFullyStealthed = false;
        }
    }
}
