package com.gytrinket.gytrinket.core.attribute;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructTypes;
import com.gytrinket.gytrinket.core.shield.ShieldInstance;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield.ShieldNaturalRecoveryHandler;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 玩家面板「属性」页的汇总属性（对齐 Nova Drift 属性展示方式）。
 * <p>
 * 原始属性账本包含大量底数/百分比/独立乘区/锁定等拆分项；这里在服务端汇总为玩家面板
 * 最终展示的固定行（护盾 / 构造体 / 玩家 / 其他），以 {@code __stat_} 前缀键随面板数据下发。
 */
public final class PanelStatSummary {
    private PanelStatSummary() {}

    // ===== 护盾 =====
    public static final String SHIELD_VALUE = "__stat_shield_value";
    public static final String SHIELD_REGEN = "__stat_shield_regen";
    public static final String SHIELD_DAMAGE_REDUCTION = "__stat_shield_damage_reduction";
    public static final String SHIELD_SELF_DAMAGE_REDUCTION = "__stat_shield_self_damage_reduction";
    public static final String SHIELD_EFFECT_POWER = "__stat_shield_effect_power";
    public static final String SHIELD_EFFECT_RADIUS = "__stat_shield_effect_radius";
    public static final String SHIELD_COOLDOWN = "__stat_shield_cooldown";

    // ===== 构造体 =====
    public static final String CONSTRUCT_TURRET_LIMIT = "__stat_construct_turret_limit";
    public static final String CONSTRUCT_DRONE_LIMIT = "__stat_construct_drone_limit";
    public static final String CONSTRUCT_WINGMAN_LIMIT = "__stat_construct_wingman_limit";
    public static final String CONSTRUCT_SWARM_LIMIT = "__stat_construct_swarm_limit";
    public static final String CONSTRUCT_HULL_MODIFIER = "__stat_construct_hull_modifier";
    public static final String CONSTRUCT_BUILD_SPEED_MODIFIER = "__stat_construct_build_speed_modifier";
    public static final String CONSTRUCT_ATTACK_SPEED_MODIFIER = "__stat_construct_attack_speed_modifier";

    // ===== 玩家 =====
    public static final String PLAYER_HEALTH = "__stat_player_health";
    public static final String PLAYER_REGEN = "__stat_player_regen";
    public static final String PLAYER_DAMAGE_REDUCTION = "__stat_player_damage_reduction";
    public static final String PLAYER_SELF_DAMAGE_REDUCTION = "__stat_player_self_damage_reduction";
    public static final String PLAYER_KNOCKBACK_RESISTANCE = "__stat_player_knockback_resistance";
    public static final String PLAYER_KNOCKBACK_POWER = "__stat_player_knockback_power";
    public static final String PLAYER_THRUST = "__stat_player_thrust";
    public static final String PLAYER_COATING = "__stat_player_coating";
    public static final String PLAYER_ADAPTIVE_ARMOR_DURATION = "__stat_player_adaptive_armor_duration";

    // ===== 其他（武器 / 爆炸 / 全局） =====
    public static final String ATTACK_DAMAGE = "__stat_attack_damage";
    public static final String MELEE_DAMAGE_BASE = "__stat_melee_damage_base";
    public static final String MELEE_DAMAGE_BONUS = "__stat_melee_damage_bonus";
    public static final String RANGED_DAMAGE_BASE = "__stat_ranged_damage_base";
    public static final String RANGED_DAMAGE_BONUS = "__stat_ranged_damage_bonus";
    public static final String GLOBAL_DAMAGE_BONUS = "__stat_global_damage_bonus";
    public static final String ATTACK_SPEED = "__stat_attack_speed";
    public static final String WEAPON_PROJECTILE_COUNT = "__stat_weapon_projectile_count";
    public static final String WEAPON_PROJECTILE_SPEED = "__stat_weapon_projectile_speed";
    public static final String WEAPON_PROJECTILE_SIZE = "__stat_weapon_projectile_size";
    public static final String WEAPON_SPREAD_ANGLE = "__stat_weapon_spread_angle";
    public static final String WEAPON_HOMING_ANGLE = "__stat_weapon_homing_angle";
    public static final String WEAPON_EXPLOSION_RADIUS = "__stat_weapon_explosion_radius";
    public static final String WEAPON_EXTRA_DAMAGE = "__stat_weapon_extra_damage";
    public static final String EXPLOSION_DAMAGE = "__stat_explosion_damage";
    public static final String EXPLOSION_RADIUS = "__stat_explosion_radius";
    public static final String COMBO = "__stat_combo";

    /**
     * 服务端汇总当前玩家的展示属性。
     */
    public static Map<String, Double> build(ServerPlayer player) {
        Map<String, Double> stats = new HashMap<>();
        if (player == null) {
            return stats;
        }
        UUID uuid = player.getUUID();

        // ===== 护盾 =====
        double recoveryEfficiency = Math.max(0.0,
                AttributeManager.getGroupAttribute(uuid, "recovery_efficiency"));
        boolean hasShieldRecovery = ShieldNaturalRecoveryHandler.hasShieldNaturalRecovery(uuid);
        double shieldRegenPerSecond = Config.getNaturalRecoveryShield();
        if (hasShieldRecovery) {
            shieldRegenPerSecond += ShieldNaturalRecoveryHandler.getShieldRegenPerSecond(uuid);
        }
        shieldRegenPerSecond *= recoveryEfficiency;
        if (hasShieldRecovery && ShieldManager.hasAnyShieldValue(uuid)) {
            shieldRegenPerSecond *= ShieldNaturalRecoveryHandler.getShieldPresentShieldModifier(uuid);
        }

        stats.put(SHIELD_VALUE, ShieldManager.getMaxShield(uuid));
        stats.put(SHIELD_REGEN, shieldRegenPerSecond * 100.0);
        stats.put(SHIELD_DAMAGE_REDUCTION, reductionPercent(uuid, "shield_damage_reduction"));
        stats.put(SHIELD_SELF_DAMAGE_REDUCTION, reductionPercent(uuid, "shield_self_damage_reduction"));
        stats.put(SHIELD_EFFECT_POWER, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "shield_effect")));
        stats.put(SHIELD_EFFECT_RADIUS, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "shield_effect_radius")));

        List<ShieldInstance> shieldInstances = ShieldManager.getInstances(uuid);
        double shieldCooldown = 0.0;
        if (!shieldInstances.isEmpty()) {
            double total = 0.0;
            for (ShieldInstance instance : shieldInstances) {
                total += instance.getMaxCooldown() / 20.0;
            }
            shieldCooldown = total / shieldInstances.size();
        } else {
            shieldCooldown = AttributeManager.getPlayerAttribute(uuid, "shield_cooldown_time");
        }
        stats.put(SHIELD_COOLDOWN, shieldCooldown);

        // ===== 构造体 =====
        stats.put(CONSTRUCT_TURRET_LIMIT, constructLimit(uuid, TurretConstructTypes.TURRET));
        stats.put(CONSTRUCT_DRONE_LIMIT, constructLimit(uuid, DroneConstructTypes.DRONE));
        stats.put(CONSTRUCT_WINGMAN_LIMIT, constructLimit(uuid, WingmanConstructTypes.WINGMAN));
        stats.put(CONSTRUCT_SWARM_LIMIT, constructLimit(uuid, SwarmConstructTypes.SWARM));
        stats.put(CONSTRUCT_HULL_MODIFIER, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "construct_health")));
        stats.put(CONSTRUCT_BUILD_SPEED_MODIFIER, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "construct_build_speed")));
        stats.put(CONSTRUCT_ATTACK_SPEED_MODIFIER, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "construct_attack_speed")));

        // ===== 玩家 =====
        double playerRegenPercentPerSecond = 0.0;
        if (Config.NATURAL_RECOVERY_PLAYER_HEALTH_ENABLED.get() || recoveryEfficiency > 1.0) {
            playerRegenPercentPerSecond = Config.getNaturalRecoveryPlayerHealth() * recoveryEfficiency * 100.0;
            if (hasShieldRecovery) {
                double healthModifier = ShieldManager.hasAnyShieldValue(uuid)
                        ? ShieldNaturalRecoveryHandler.getShieldPresentHealthModifier(uuid)
                        : ShieldNaturalRecoveryHandler.getNoShieldHealthModifier(uuid);
                playerRegenPercentPerSecond *= healthModifier;
            }
        }
        stats.put(PLAYER_HEALTH, (double) player.getMaxHealth());
        stats.put(PLAYER_REGEN, playerRegenPercentPerSecond);
        stats.put(PLAYER_DAMAGE_REDUCTION, reductionPercent(uuid, "player_damage_reduction"));
        stats.put(PLAYER_SELF_DAMAGE_REDUCTION, reductionPercent(uuid, "player_self_damage_reduction"));
        stats.put(PLAYER_KNOCKBACK_RESISTANCE,
                AttributeManager.getPlayerAttribute(uuid, "knockback_resistance") * 100.0);
        stats.put(PLAYER_KNOCKBACK_POWER, percentModifier(
                AttributeManager.getPlayerAttribute(uuid, "player_knockback_percent")));
        stats.put(PLAYER_THRUST, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "movement_speed")));
        stats.put(PLAYER_COATING, AttributeManager.getPlayerAttribute(uuid, "coating"));
        stats.put(PLAYER_ADAPTIVE_ARMOR_DURATION, percentModifier(
                AttributeManager.getPlayerAttribute(uuid, "adaptive_armor_duration")));

        // ===== 其他（武器 / 爆炸 / 全局） =====
        stats.put(ATTACK_DAMAGE, player.getAttributeValue(Attributes.ATTACK_DAMAGE));
        var modifiers = AttributeManager.getDamageModifiers(uuid);
        stats.put(MELEE_DAMAGE_BASE, modifiers.meleeBase());
        stats.put(MELEE_DAMAGE_BONUS, percentModifier(modifiers.meleeMultiplier()));
        stats.put(RANGED_DAMAGE_BASE, modifiers.rangedBase());
        stats.put(RANGED_DAMAGE_BONUS, percentModifier(modifiers.rangedMultiplier()));
        stats.put(GLOBAL_DAMAGE_BONUS, percentModifier(modifiers.globalMultiplier()));
        stats.put(ATTACK_SPEED, player.getAttributeValue(Attributes.ATTACK_SPEED));
        stats.put(WEAPON_PROJECTILE_COUNT,
                AttributeManager.getPlayerAttribute(uuid, "weapon_projectile_count_base"));
        stats.put(WEAPON_PROJECTILE_SPEED, percentModifier(
                AttributeManager.getPlayerAttribute(uuid, "weapon_projectile_speed_percent")));
        stats.put(WEAPON_PROJECTILE_SIZE, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "weapon_projectile_size")));
        stats.put(WEAPON_SPREAD_ANGLE, percentModifier(
                AttributeManager.getPlayerAttribute(uuid, "weapon_spread_angle_percent")));
        stats.put(WEAPON_HOMING_ANGLE, percentModifier(
                AttributeManager.getPlayerAttribute(uuid, "weapon_homing_angle_percent")));
        stats.put(WEAPON_EXPLOSION_RADIUS, percentModifier(
                AttributeManager.getPlayerAttribute(uuid, "weapon_explosion_radius_percent")));
        stats.put(WEAPON_EXTRA_DAMAGE,
                AttributeManager.getPlayerAttribute(uuid, "weapon_extra_damage_base"));
        stats.put(EXPLOSION_DAMAGE, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "explosion_damage")));
        stats.put(EXPLOSION_RADIUS, percentModifier(
                AttributeManager.getGroupMultiplier(uuid, "explosion_radius")));
        stats.put(COMBO, AttributeManager.getPlayerAttribute(uuid, "combo"));

        return stats;
    }

    /** 伤害减免属性：INDEPENDENT_MULTIPLY 值 1.0 为无减免，0.9 = 减免 10%，1.1 = 易伤 10%。 */
    private static double reductionPercent(UUID uuid, String attributeName) {
        double multiplier = Math.max(0.0, AttributeManager.getPlayerAttribute(uuid, attributeName));
        return (1.0 - multiplier) * 100.0;
    }

    /** 乘区倍率转百分比修正值：1.25 -> +25%。 */
    private static double percentModifier(double multiplier) {
        return (multiplier - 1.0) * 100.0;
    }

    private static double constructLimit(UUID uuid, String typeId) {
        ConstructType type = ConstructManager.getInstance().getConstructType(typeId);
        if (type == null) {
            return 0.0;
        }
        return ConstructAttributeApplier.getEffectiveMaxCount(uuid, type);
    }
}
