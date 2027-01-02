package com.gytrinket.shared.display;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

/** 仅用于展示。用完整物品 ID 与属性名排序，不依赖注册顺序、译名或数据包加载次序。 */
public final class DisplayOrder {
    private DisplayOrder() {}

    public static final Comparator<String> ITEMS = itemOrder(
            // 机身与基础框架
            """
                light_point_core guardian ghost_fuselage engineering_fuselage architect_fuselage mothership_body
                modular_framework attack_frame life_frame construct_frame movement_frame
                """,
            // 攻击模块与弹药
            """
                giant_star_module overcharge_module charged_attack_module
                fast_shooting_module burst_fire_module journey_module assault_module
                explosion_radius_module high_explosive_module implosion_module
                giant_star_round overcharge_round explosive_round high_explosive_round implosion_round
                """,
            // 护盾本体与模块
            """
                shield_gy shield_gy1 shield_gy2 shield_gy3
                shield_aura_ring shield_aura_ring1 shield_aura_ring2 shield_aura_ring3
                shield_siphon shield_siphon1 shield_siphon2 shield_siphon3
                shield_reflect shield_reflect1 shield_reflect2 shield_reflect3
                shield_amplifier shield_amplifier1 shield_amplifier2 shield_amplifier3
                shield_warp shield_warp1 shield_warp2 shield_warp3
                shield_amplifier_module barrier_shield_module reflect_shield_module ultimate_shield_module
                shield_cooldown_reduction_module shield_quick_charge_module explosive_shield_module electric_energy_release_module
                shield_effect_boost_module divergent_shield_module focused_shield_module weaponized_shield_module
                shield_receiver
                """,
            // 生命、防护、恢复与移动
            """
                health_boost_module coating_module colossus_module
                adaptive_armor_module bond_module core_armor_module
                regen_module quick_reconstruction_module regen_shield_module
                efficiency_module transformation_module binary_protocol_module
                thrust_boost_module aerodynamic_framework_module flash_module
                """,
            // 构造体通用、炮台、无人机和僚机
            """
                precision_construct_module self_destruct_module taskmaster_module shield_transfer_module
                turret_module turret_point_defense_module turret_war_machine_module turret_counter_artillery_module
                wrench empty_portable_turret_pack portable_turret_pack eternal_turret
                drone_module wide_protocol_module advanced_engineering_module
                assault_drone_module last_order_module line_formation_module wing_commander_module
                defense_drone_module counter_pulse_module arc_barrier_module reshaping_module
                wingman_module interceptor_module evolution_module shockwave_module nano_regen_module suppression_module
                """,
            // 超越模块
            """
                charged_shield_module grudge_module apex_apparatus_module furnace_core_module infuse_module
                """,
            // 材料与零件沿用上述模块的分类顺序
            """
                particle_stream overclock star_spear focus_core
                beam barrier ultimate_shield clock gale light_bulb effect_core divergent_shield convergent_shield weaponized_core
                life_essence coating statue adaptive_armor bond core_armor gear transmute_rune protocol
                thruster aerodynamic_design_draft coordinate
                precision_construct_part taskmaster_part shield_transfer_part
                turret_part turret_point_defense_part turret_war_machine_part turret_counter_artillery_part
                drone_part wide_protocol advanced_engineering_part
                assault_drone_part last_order_part line_formation_part wing_commander_part
                defense_drone_part counter_pulse_part arc_barrier_part reshaping_part
                wingman_part interceptor_part evolution_part shockwave_part nano_regen_part suppression_part
                """,
            // 代币与特殊物品
            """
                token war_soul light_condenser glaucus_summon_beacon glaucus_spawn_egg
                """);

    public enum Category {
        ATTACK("attack", """
                attack_damage attack_damage_percent attack_damage_independent
                melee_damage melee_damage_percent melee_damage_independent
                ranged_damage ranged_damage_percent ranged_damage_independent
                global_damage_percent global_damage_independent
                attack_speed_percent attack_speed_independent attack_speed_flat
                combo
                player_knockback_percent
                weapon_extra_damage_base
                weapon_projectile_count_base
                weapon_projectile_speed_percent
                weapon_projectile_size_percent
                weapon_spread_angle_percent
                weapon_homing_angle_percent
                explosion_damage_percent explosion_damage_independent
                explosion_radius_percent explosion_radius_independent
                weapon_explosion_radius_percent
                """),
        SHIELD("shield", """
                shield_base shield_percent shield_independent shield_flat
                shield_lock_base shield_lock_percent shield_lock_independent
                shield_convert_loss
                shield_damage_reduction
                shield_self_damage_reduction
                shield_effect_percent shield_effect_independent
                shield_effect_radius
                shield_cooldown_time
                shield_cooldown_reduction_percent shield_cooldown_reduction_independent
                shield_hit_cooldown_extend
                shield_hit_cooldown_extend_multiplier
                shield_hit_cooldown_extend_final_multiplier
                """),
        LIFE("life", """
                player_health player_health_percent player_health_independent player_health_flat
                player_health_lock player_health_lock_percent player_health_lock_independent
                recovery_efficiency_percent recovery_efficiency_independent
                player_damage_reduction
                player_self_damage_reduction
                coating
                adaptive_armor_duration
                knockback_resistance
                movement_speed_percent movement_speed_independent
                """),
        CONSTRUCT("construct", """
                construct_count_base
                construct_standard_count_base construct_standard_count_percent construct_standard_count_independent
                construct_advanced_count_base construct_advanced_count_percent construct_advanced_count_independent
                construct_basic_non_weapon_count_percent
                construct_standard_non_weapon_count_percent
                construct_health_base construct_health_percent construct_health_independent
                construct_damage_base construct_damage_percent construct_damage_independent
                construct_attack_speed_percent construct_attack_speed_independent
                construct_build_speed_percent construct_build_speed_independent
                construct_non_shield_build_speed_percent
                construct_move_speed_percent
                construct_orbit_speed_percent
                construct_rotation_speed_percent
                construct_size_percent construct_size_independent
                construct_turret_count_base construct_turret_count_percent construct_turret_count_independent
                construct_turret_health_base construct_turret_health_percent construct_turret_health_independent
                construct_turret_damage_base construct_turret_damage_percent construct_turret_damage_independent
                construct_turret_attack_speed_percent construct_turret_attack_speed_independent
                construct_turret_build_speed_percent construct_turret_build_speed_independent
                construct_turret_rotation_speed_percent
                construct_turret_point_defense_health_percent
                construct_turret_war_machine_attack_speed_percent
                construct_turret_war_machine_rotation_speed_percent
                construct_drone_count_base construct_drone_count_percent construct_drone_count_independent
                construct_drone_health_base construct_drone_health_percent construct_drone_health_independent
                construct_drone_damage_base construct_drone_damage_percent construct_drone_damage_independent
                construct_drone_assault_attack_speed_percent construct_drone_assault_attack_speed_independent
                construct_drone_defense_health_base construct_drone_defense_health_percent construct_drone_defense_health_independent
                construct_commander_health_base construct_commander_health_percent construct_commander_health_independent
                construct_commander_damage_base construct_commander_damage_percent construct_commander_damage_independent
                construct_wingman_count_base construct_wingman_count_percent construct_wingman_count_independent
                construct_wingman_health_base construct_wingman_health_percent construct_wingman_health_independent
                construct_wingman_damage_base construct_wingman_damage_percent construct_wingman_damage_independent
                construct_wingman_attack_speed_percent construct_wingman_attack_speed_independent
                construct_wingman_evolution_health_percent
                construct_wingman_evolution_attack_speed_percent
                construct_wingman_explosive_count_base
                construct_wingman_weapon_attack_speed_percent
                construct_swarm_count_base construct_swarm_count_percent construct_swarm_count_independent
                construct_swarm_count_mothership_base
                swarm_count_mothership
                construct_swarm_health_base construct_swarm_health_percent construct_swarm_health_independent
                construct_swarm_damage_base construct_swarm_damage_percent construct_swarm_damage_independent
                construct_swarm_attack_speed_percent construct_swarm_attack_speed_independent
                """),
        OTHER("other", "");

        public final String labelKey;
        private final String attributes;

        Category(String key, String attributes) {
            this.labelKey = "screen.gytrinket.attr_filter." + key;
            this.attributes = attributes;
        }
    }

    private static final Map<String, Category> CATEGORIES = new HashMap<>();
    public static final Comparator<String> ATTRIBUTES;

    static {
        Map<String, Integer> ranks = new HashMap<>();
        for (Category category : Category.values()) {
            if (category.attributes.isEmpty()) continue;
            for (String name : category.attributes.strip().split("\\s+")) {
                ranks.put(name, ranks.size());
                CATEGORIES.put(name, category);
            }
        }
        ATTRIBUTES = ranked(ranks);
    }

    public static Category category(String name) {
        return CATEGORIES.getOrDefault(name, Category.OTHER);
    }

    private static Comparator<String> itemOrder(String... sections) {
        Map<String, Integer> ranks = new HashMap<>();
        for (String section : sections) {
            for (String path : section.strip().split("\\s+")) {
                ranks.put("gytrinket:" + path, ranks.size());
            }
        }
        return ranked(ranks);
    }

    /** 新增物品及数据包扩展保留在末尾，同一排序在不同语言下保持稳定。 */
    private static Comparator<String> ranked(Map<String, Integer> ranks) {
        Integer fallback = ranks.size();
        return Comparator.<String>comparingInt(key -> ranks.getOrDefault(key, fallback))
                .thenComparing(Comparator.naturalOrder());
    }
}
