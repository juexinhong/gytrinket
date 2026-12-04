package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.TickScheduler;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.core.modifier.player.health.PlayerHealthManager;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 炮台变种管理器（据点防守 Point Defense + 战争机器 War Machine）
 * <p>
 * <ul>
 *   <li>监测玩家已装备的据点防守 / 战争机器模块并实时同步给玩家全部活跃炮台的 {@code DATA_VARIANT_FLAGS}（4 种外观形态）。</li>
 *   <li>按玩家光点等级注册动态属性：
 *     <ul>
 *       <li>据点防守：每级 {@code +2%} 炮台最大生命值；</li>
 *       <li>战争机器：每级 {@code +2%} 炮台射速与转向速度。</li>
 *     </ul>
 *   </li>
 *   <li>据点防守附近回复：玩家在任一己方据点防守炮台 5 格内时，每秒回复 0.6 生命与 0.6 护盾（多台不叠加）。</li>
 *   <li>据点防守护盾增幅：受护盾移植保护的据点防守炮台获得 {@code +30%} 护盾效果强度与护盾效果半径。</li>
 *   <li>战争机器导弹：提供物品级参数解析（发射周期、保底对数、每级对数步长、15 对上限、伤害倍率、爆炸半径）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class TurretVariantManager {

    // ===== 特殊机制集合名 =====
    public static final String SET_POINT_DEFENSE = "turret_point_defense_items";
    public static final String SET_WAR_MACHINE = "turret_war_machine_items";

    // ===== 据点防守参数键与默认值 =====
    public static final String KEY_PD_HEALTH_PER_LEVEL = "health_per_level";
    public static final String KEY_PD_HEAL_RADIUS = "heal_radius";
    public static final String KEY_PD_HEALTH_REGEN = "health_regen_per_second";
    public static final String KEY_PD_SHIELD_REGEN = "shield_regen_per_second";
    public static final String KEY_PD_SHIELD_POWER_BONUS = "shield_power_bonus";
    public static final String KEY_PD_SHIELD_RADIUS_BONUS = "shield_radius_bonus";

    public static final double DEFAULT_PD_HEALTH_PER_LEVEL = 0.02D;
    public static final double DEFAULT_PD_HEAL_RADIUS = 5.0D;
    public static final double DEFAULT_PD_HEALTH_REGEN = 0.6D;
    public static final double DEFAULT_PD_SHIELD_REGEN = 0.6D;
    public static final double DEFAULT_PD_SHIELD_POWER_BONUS = 0.30D;
    public static final double DEFAULT_PD_SHIELD_RADIUS_BONUS = 0.30D;

    // ===== 战争机器参数键与默认值 =====
    public static final String KEY_WM_FIRE_RATE_PER_LEVEL = "fire_rate_per_level";
    public static final String KEY_WM_ROTATION_PER_LEVEL = "rotation_speed_per_level";
    public static final String KEY_WM_MISSILE_INTERVAL_TICKS = "missile_interval_ticks";
    public static final String KEY_WM_MISSILE_BASE_PAIRS = "missile_base_pairs";
    public static final String KEY_WM_MISSILE_LEVELS_PER_PAIR = "missile_levels_per_pair";
    public static final String KEY_WM_MISSILE_MAX_PAIRS = "missile_max_pairs";
    public static final String KEY_WM_MISSILE_DAMAGE_RATIO = "missile_damage_ratio";
    public static final String KEY_WM_MISSILE_BLAST_RADIUS = "missile_blast_radius";

    public static final double DEFAULT_WM_FIRE_RATE_PER_LEVEL = 0.02D;
    public static final double DEFAULT_WM_ROTATION_PER_LEVEL = 0.02D;
    public static final double DEFAULT_WM_MISSILE_INTERVAL_TICKS = 80.0D;
    public static final double DEFAULT_WM_MISSILE_BASE_PAIRS = 1.0D;
    public static final double DEFAULT_WM_MISSILE_LEVELS_PER_PAIR = 4.0D;
    public static final double DEFAULT_WM_MISSILE_MAX_PAIRS = 15.0D;
    public static final double DEFAULT_WM_MISSILE_DAMAGE_RATIO = 1.0D;
    public static final double DEFAULT_WM_MISSILE_BLAST_RADIUS = 2.2D;

    // ===== 动态属性命名空间与键 =====
    private static final String NS_POINT_DEFENSE = "turret_point_defense";
    private static final String NS_WAR_MACHINE = "turret_war_machine";

    private static final String ATTR_PD_HEALTH_PERCENT = "construct_turret_point_defense_health_percent";
    private static final String ATTR_WM_ATTACK_SPEED_PERCENT = "construct_turret_war_machine_attack_speed_percent";
    private static final String ATTR_WM_ROTATION_SPEED_PERCENT = "construct_turret_war_machine_rotation_speed_percent";

    /** 据点防守附近回复结算周期（tick）：每 10 tick（0.5 秒）结算一次 */
    private static final int POINT_DEFENSE_REGEN_INTERVAL_TICKS = 10;

    /** 玩家当前炮台变种位掩码缓存 */
    private static final Map<UUID, Integer> PLAYER_VARIANT_FLAGS = new ConcurrentHashMap<>();

    private TurretVariantManager() {}

    static {
        TickScheduler.register("turret_point_defense_regen", POINT_DEFENSE_REGEN_INTERVAL_TICKS,
                TurretVariantManager::tickPointDefenseNearbyRegen);
    }

    @SubscribeEvent
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        UUID playerUUID = event.getPlayerUUID();
        ServerPlayer player = event.getPlayer();
        MinecraftServer server = player != null ? player.getServer() : ServerLifecycleHooks.getCurrentServer();

        int flags = detectVariantFlags(server, playerUUID);
        PLAYER_VARIANT_FLAGS.put(playerUUID, flags);

        // 先刷新活跃炮台实体形态与实例标签
        syncExistingTurrets(playerUUID, flags);

        // 应用按光点等级缩放的动态属性
        if (player != null) {
            applyTurretVariantBonuses(player, flags);
        } else {
            applyDynamicAttributesForUuid(server, playerUUID, flags);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PLAYER_VARIANT_FLAGS.remove(event.getEntity().getUUID());
    }

    /**
     * 光点等级变动后由 {@link com.gytrinket.gytrinket.event.PlayerLevelDebouncer} 调用，
     * 刷新据点防守与战争机器的等级动态属性。
     */
    public static void applyTurretVariantBonuses(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        int flags = detectVariantFlags(player.getServer(), playerUUID);
        PLAYER_VARIANT_FLAGS.put(playerUUID, flags);
        syncExistingTurrets(playerUUID, flags);
        applyTurretVariantBonuses(player, flags);
    }

    private static void applyTurretVariantBonuses(ServerPlayer player, int flags) {
        applyDynamicAttributesForUuid(player.getServer(), player.getUUID(), flags);
    }

    private static void applyDynamicAttributesForUuid(@Nullable MinecraftServer server, UUID playerUUID, int flags) {
        int modLevel = Math.max(0, ModLevelManager.getModLevel(playerUUID));

        if ((flags & TurretConstructEntity.VARIANT_POINT_DEFENSE) != 0) {
            double healthPerLevel = resolveValue(server, playerUUID, SET_POINT_DEFENSE,
                    KEY_PD_HEALTH_PER_LEVEL, DEFAULT_PD_HEALTH_PER_LEVEL);
            AttributeManager.setDynamicAttribute(playerUUID, NS_POINT_DEFENSE,
                    ATTR_PD_HEALTH_PERCENT, modLevel * Math.max(0.0D, healthPerLevel));
        } else {
            AttributeManager.removeDynamicAttribute(playerUUID, NS_POINT_DEFENSE, ATTR_PD_HEALTH_PERCENT);
        }

        if ((flags & TurretConstructEntity.VARIANT_WAR_MACHINE) != 0) {
            double fireRatePerLevel = resolveValue(server, playerUUID, SET_WAR_MACHINE,
                    KEY_WM_FIRE_RATE_PER_LEVEL, DEFAULT_WM_FIRE_RATE_PER_LEVEL);
            double rotationPerLevel = resolveValue(server, playerUUID, SET_WAR_MACHINE,
                    KEY_WM_ROTATION_PER_LEVEL, DEFAULT_WM_ROTATION_PER_LEVEL);
            AttributeManager.setDynamicAttribute(playerUUID, NS_WAR_MACHINE,
                    ATTR_WM_ATTACK_SPEED_PERCENT, modLevel * Math.max(0.0D, fireRatePerLevel));
            AttributeManager.setDynamicAttribute(playerUUID, NS_WAR_MACHINE,
                    ATTR_WM_ROTATION_SPEED_PERCENT, modLevel * Math.max(0.0D, rotationPerLevel));
        } else {
            AttributeManager.removeDynamicAttribute(playerUUID, NS_WAR_MACHINE, ATTR_WM_ATTACK_SPEED_PERCENT);
            AttributeManager.removeDynamicAttribute(playerUUID, NS_WAR_MACHINE, ATTR_WM_ROTATION_SPEED_PERCENT);
        }
    }

    private static int detectVariantFlags(@Nullable MinecraftServer server, UUID playerUUID) {
        int flags = 0;
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (stack.isEmpty() || DisableSystem.isItemDisabled(playerUUID, stack)) {
                continue;
            }
            var item = stack.getItem();
            String itemId = BuiltInRegistries.ITEM.getKey(item).toString();

            if (Config.isTurretWarMachineModuleItem(item)
                    || (server != null && DefsManager.getEffectiveSpecialMechanicSets(server, itemId)
                            .contains(SET_WAR_MACHINE))) {
                flags |= TurretConstructEntity.VARIANT_WAR_MACHINE;
            }
            if (Config.isTurretPointDefenseModuleItem(item)
                    || (server != null && DefsManager.getEffectiveSpecialMechanicSets(server, itemId)
                            .contains(SET_POINT_DEFENSE))) {
                flags |= TurretConstructEntity.VARIANT_POINT_DEFENSE;
            }
        }
        return flags;
    }

    private static void syncExistingTurrets(UUID playerUUID, int flags) {
        Map<UUID, Entity> active = ConstructManager.getInstance()
                .getActiveConstructEntities(playerUUID, TurretConstructTypes.TURRET);
        if (active != null && !active.isEmpty()) {
            for (Entity entity : active.values()) {
                if (entity instanceof TurretConstructEntity turret && turret.isAlive()) {
                    turret.setVariantFlags(flags);
                }
            }
        }
        PortableTurretManager.syncVariantFlags(playerUUID, flags);
    }

    public static int getVariantFlags(UUID playerUUID) {
        return PLAYER_VARIANT_FLAGS.getOrDefault(playerUUID, 0);
    }

    public static boolean hasCachedVariantFlags(UUID playerUUID) {
        return PLAYER_VARIANT_FLAGS.containsKey(playerUUID);
    }

    public static boolean hasPointDefense(UUID playerUUID) {
        return (getVariantFlags(playerUUID) & TurretConstructEntity.VARIANT_POINT_DEFENSE) != 0;
    }

    public static boolean hasWarMachine(UUID playerUUID) {
        return (getVariantFlags(playerUUID) & TurretConstructEntity.VARIANT_WAR_MACHINE) != 0;
    }

    // ===== 据点防守：玩家在炮台附近回复生命与护盾（多台不叠加） =====

    private static void tickPointDefenseNearbyRegen() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        double stepSeconds = POINT_DEFENSE_REGEN_INTERVAL_TICKS / 20.0D;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            UUID playerUUID = player.getUUID();
            if (!hasPointDefense(playerUUID)) {
                continue;
            }

            double radius = Math.max(0.0D, resolveValue(server, playerUUID, SET_POINT_DEFENSE,
                    KEY_PD_HEAL_RADIUS, DEFAULT_PD_HEAL_RADIUS));
            if (radius <= 0.0D) {
                continue;
            }

            if (!isNearOwnPointDefenseTurret(player, radius)) {
                continue;
            }

            double healthRegen = Math.max(0.0D, resolveValue(server, playerUUID, SET_POINT_DEFENSE,
                    KEY_PD_HEALTH_REGEN, DEFAULT_PD_HEALTH_REGEN)) * stepSeconds;
            if (healthRegen > 0.0D) {
                double cap = PlayerHealthManager.getPlayerHealthCap(player);
                if (player.getHealth() > 0.0F && player.getHealth() < cap) {
                    float heal = (float) Math.min(healthRegen, cap - player.getHealth());
                    if (heal > 0.0F) {
                        player.heal(heal);
                    }
                }
            }

            double shieldRegen = Math.max(0.0D, resolveValue(server, playerUUID, SET_POINT_DEFENSE,
                    KEY_PD_SHIELD_REGEN, DEFAULT_PD_SHIELD_REGEN)) * stepSeconds;
            if (shieldRegen > 0.0D && ShieldManager.getMaxShield(playerUUID) > 0.0D) {
                ShieldManager.addShield(playerUUID, shieldRegen);
            }
        }
    }

    private static boolean isNearOwnPointDefenseTurret(ServerPlayer player, double radius) {
        double radiusSqr = radius * radius;
        Map<UUID, Entity> active = ConstructManager.getInstance()
                .getActiveConstructEntities(player.getUUID(), TurretConstructTypes.TURRET);
        if (active != null && !active.isEmpty()) {
            for (Entity entity : active.values()) {
                if (entity instanceof TurretConstructEntity turret
                        && turret.isAlive()
                        && !turret.isDeadOrDying()
                        && turret.hasPointDefense()
                        && turret.level() == player.level()
                        && turret.distanceToSqr(player) <= radiusSqr) {
                    return true;
                }
            }
        }
        for (TurretConstructEntity turret : PortableTurretManager.getLivePortableTurrets(player.getUUID())) {
            if (turret.hasPointDefense()
                    && turret.level() == player.level()
                    && turret.distanceToSqr(player) <= radiusSqr) {
                return true;
            }
        }
        return false;
    }

    // ===== 据点防守：受护盾移植保护的炮台护盾效果强度 & 半径 +30% =====

    /**
     * 查询某护盾锚点实体的「护盾效果强度」乘算倍率：
     * 当锚点为携带据点防守且受护盾移植保护的炮台时，返回 {@code 1 + shield_power_bonus}（默认 1.30）；否则返回 1.0。
     */
    public static double getPointDefenseShieldPowerMultiplier(@Nullable LivingEntity anchor) {
        if (!(anchor instanceof TurretConstructEntity turret) || !turret.isAlive() || !turret.hasPointDefense()) {
            return 1.0D;
        }
        UUID ownerUUID = turret.getOwnerUUID();
        if (ownerUUID == null) {
            return 1.0D;
        }
        boolean protectedByShield = ShieldTransferManager.isEntityProtected(ownerUUID, turret.getUUID());
        if (!protectedByShield) {
            return 1.0D;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        double bonus = resolveValue(server, ownerUUID, SET_POINT_DEFENSE,
                KEY_PD_SHIELD_POWER_BONUS, DEFAULT_PD_SHIELD_POWER_BONUS);
        return TurretAimMath.computePointDefenseShieldMultiplier(true, true, bonus);
    }

    /**
     * 查询某护盾锚点实体的「护盾效果半径」乘算倍率：
     * 当锚点为携带据点防守且受护盾移植保护的炮台时，返回 {@code 1 + shield_radius_bonus}（默认 1.30）；否则返回 1.0。
     */
    public static double getPointDefenseShieldRadiusMultiplier(@Nullable LivingEntity anchor) {
        if (!(anchor instanceof TurretConstructEntity turret) || !turret.isAlive() || !turret.hasPointDefense()) {
            return 1.0D;
        }
        UUID ownerUUID = turret.getOwnerUUID();
        if (ownerUUID == null) {
            return 1.0D;
        }
        boolean protectedByShield = ShieldTransferManager.isEntityProtected(ownerUUID, turret.getUUID());
        if (!protectedByShield) {
            return 1.0D;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        double bonus = resolveValue(server, ownerUUID, SET_POINT_DEFENSE,
                KEY_PD_SHIELD_RADIUS_BONUS, DEFAULT_PD_SHIELD_RADIUS_BONUS);
        return TurretAimMath.computePointDefenseShieldMultiplier(true, true, bonus);
    }

    // ===== 战争机器导弹参数解析 =====

    public static int getMissileIntervalTicks(@Nullable MinecraftServer server, UUID playerUUID) {
        return Math.max(10, (int) Math.round(resolveValue(server, playerUUID, SET_WAR_MACHINE,
                KEY_WM_MISSILE_INTERVAL_TICKS, DEFAULT_WM_MISSILE_INTERVAL_TICKS)));
    }

    public static int getMissileBasePairs(@Nullable MinecraftServer server, UUID playerUUID) {
        return Math.max(0, (int) Math.round(resolveValue(server, playerUUID, SET_WAR_MACHINE,
                KEY_WM_MISSILE_BASE_PAIRS, DEFAULT_WM_MISSILE_BASE_PAIRS)));
    }

    public static int getMissileLevelsPerPair(@Nullable MinecraftServer server, UUID playerUUID) {
        return Math.max(1, (int) Math.round(resolveValue(server, playerUUID, SET_WAR_MACHINE,
                KEY_WM_MISSILE_LEVELS_PER_PAIR, DEFAULT_WM_MISSILE_LEVELS_PER_PAIR)));
    }

    public static int getMissileMaxPairs(@Nullable MinecraftServer server, UUID playerUUID) {
        return Math.max(1, (int) Math.round(resolveValue(server, playerUUID, SET_WAR_MACHINE,
                KEY_WM_MISSILE_MAX_PAIRS, DEFAULT_WM_MISSILE_MAX_PAIRS)));
    }

    public static double getMissileDamageRatio(@Nullable MinecraftServer server, UUID playerUUID) {
        return Math.max(0.0D, resolveValue(server, playerUUID, SET_WAR_MACHINE,
                KEY_WM_MISSILE_DAMAGE_RATIO, DEFAULT_WM_MISSILE_DAMAGE_RATIO));
    }

    public static double getMissileBlastRadius(@Nullable MinecraftServer server, UUID playerUUID) {
        return Math.max(0.5D, resolveValue(server, playerUUID, SET_WAR_MACHINE,
                KEY_WM_MISSILE_BLAST_RADIUS, DEFAULT_WM_MISSILE_BLAST_RADIUS));
    }

    private static double resolveValue(@Nullable MinecraftServer server, UUID playerUUID,
                                       String mechanicSet, String key, double fallback) {
        return DefsManager.resolveMechanicValue(server, playerUUID, mechanicSet, key,
                MechanicValueDefs.defaultValueOf(mechanicSet, key, fallback));
    }

    public static void clearAll() {
        PLAYER_VARIANT_FLAGS.clear();
    }
}
