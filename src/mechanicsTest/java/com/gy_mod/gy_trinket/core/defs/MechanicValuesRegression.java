package com.gy_mod.gy_trinket.core.defs;

import com.gy_mod.gy_trinket.core.attack_cooldown.EfficiencyEffects;
import com.gy_mod.gy_trinket.core.defs.DefsManager.ParamValue;

import java.util.Map;

public final class MechanicValuesRegression {
    private MechanicValuesRegression() {}

    private static void checkEfficiency() {
        String set = "attack_cooldown_efficiency_items";
        String recovery = "recovery_efficiency", cooldown = "shield_cooldown_reduction";
        double defaultRecovery = MechanicValueDefs.defaultValueOf(set, recovery, -1);
        double defaultCooldown = MechanicValueDefs.defaultValueOf(set, cooldown, -1);
        if (defaultRecovery != 0.2 || defaultCooldown != 0.2) throw new AssertionError("Efficiency defaults");
        var values = new DefsManager.MechanicValues();
        values.add(Map.of(set, Map.of(recovery, new DefsManager.ParamValue(0.15, false),
                cooldown, new DefsManager.ParamValue(0, false))), set);
        if (values.get(recovery, defaultRecovery) != 0.15 || values.get(cooldown, defaultCooldown) != 0) {
            throw new AssertionError("Recovery-only item must not enable shield cooldown");
        }
        values.add(null, set);
        if (values.get(recovery, defaultRecovery) != 0.2 || values.get(cooldown, defaultCooldown) != 0.2) {
            throw new AssertionError("A legacy module must retain both non-stacking defaults");
        }
    }

    private static void checkInfuse() {
        String set = "infuse_items";
        double threshold = MechanicValueDefs.defaultValueOf(set, "minimum_shield", -1);
        String cost = "shield_cost_ratio", damage = "added_damage_multiplier", rate = "discharges_per_second";
        double defaultCost = MechanicValueDefs.defaultValueOf(set, cost, -1);
        double defaultDamage = MechanicValueDefs.defaultValueOf(set, damage, -1);
        double defaultRate = MechanicValueDefs.defaultValueOf(set, rate, -1);
        if (threshold != 0.1 || defaultCost != 0.08 || defaultDamage != 4 || defaultRate != 12) {
            throw new AssertionError("Infuse defaults");
        }
        var values = new DefsManager.MechanicValues();
        values.add(Map.of(set, Map.of(cost, new ParamValue(0.05, false), damage, new ParamValue(2, true))), set);
        if (values.get(cost, defaultCost) != 0.05 || values.get(damage, defaultDamage) != 2
                || values.get(rate, defaultRate) != 12 || values.get("minimum_shield", threshold) != 0.1) {
            throw new AssertionError("Infuse overrides and missing parameters");
        }
        values.add(Map.of(set, Map.of(cost, new ParamValue(0.1, false), damage, new ParamValue(3, true),
                rate, new ParamValue(16, false), "minimum_shield", new ParamValue(0.5, false))), set);
        if (values.get(cost, defaultCost) != 0.1 || values.get(damage, defaultDamage) != 5
                || values.get(rate, defaultRate) != 16 || values.get("minimum_shield", threshold) != 0.5) {
            throw new AssertionError("Infuse must respect per-item stacking flags");
        }
    }

    private static void checkItemTriggers() {
        String set = EfficiencyEffects.SET;
        var values = new DefsManager.MechanicValues();
        values.add(null, set);
        values.add(Map.of(set, Map.of("trigger", ParamValue.of(1),
                "vulnerability", new ParamValue(0.5, false),
                "attribute.melee_damage", new ParamValue(-2, false))), set);
        values.add(Map.of(set, Map.of("trigger", ParamValue.of(1),
                "vulnerability", new ParamValue(0.25, false),
                "attribute.melee_damage", new ParamValue(-1, true))), set);
        values.add(Map.of(set, Map.of("trigger", ParamValue.of(0),
                "attribute.melee_damage", ParamValue.of(3))), set);
        values.add(Map.of(set, Map.of("attribute.melee_damage", ParamValue.of(2))), set);
        var resolved = EfficiencyEffects.resolve(values);
        if (!resolved.attacking().equals(Map.of("melee_damage", -2.0, "vulnerability", 0.5))
                || !resolved.idle().equals(Map.of("melee_damage", 5.0,
                "recovery_efficiency_independent", 0.2, "shield_cooldown_reduction_independent", 0.2))) {
            throw new AssertionError("Conditional item effects must merge per phase: " + resolved);
        }
        if (!EfficiencyEffects.effects(Map.of("trigger", ParamValue.of(1))).isEmpty()
                || !EfficiencyEffects.effects(Map.of("trigger", ParamValue.of(2),
                "vulnerability", ParamValue.of(0.5))).isEmpty()
                || !EfficiencyEffects.effects(Map.of("attribute.melee_damage", ParamValue.of(Double.NaN))).isEmpty()
                || !EfficiencyEffects.effects(Map.of("vulnerability", ParamValue.of(-0.5))).isEmpty()
                || !EfficiencyEffects.effects(Map.of("recovery_efficiency", ParamValue.of(0.2),
                "attribute.recovery_efficiency_independent", ParamValue.of(0))).isEmpty()) {
            throw new AssertionError("Invalid, empty and explicitly disabled effects must stay inactive");
        }
    }

    public static void run() {
        checkEfficiency();
        checkInfuse();
        checkItemTriggers();
        var values = new DefsManager.MechanicValues();
        if (!values.isEmpty() || values.get("speed", -2) != -2) throw new AssertionError("Empty provider fallback");
        values.add(Map.of("ghost", Map.of("speed", new DefsManager.ParamValue(2, true),
                "damage", new DefsManager.ParamValue(7, false))), "ghost");
        values.add(Map.of("ghost", Map.of("speed", new DefsManager.ParamValue(3, true),
                "damage", new DefsManager.ParamValue(4, true))), "ghost");
        values.add(null, "ghost");
        if (values.isEmpty() || values.get("speed", 1) != 5 || values.get("damage", 1) != 7
                || values.get("speed", 6) != 6 || values.get("absent", 8) != 8) {
            throw new AssertionError("Per-key sums, maxima or unconfigured provider defaults changed");
        }
    }
}
