package com.gytrinket.gytrinket.core.entity.construct;

import java.util.Map;

public final class OwnedMobAttributesRegression {
    public static void run() {
        var mixed = OwnedMobAttributes.from(Map.of(
                "construct_health_base", 4.0,
                "construct_health_percent", 1.25,
                "construct_health_independent", 1.5,
                "construct_damage_base", 2.0,
                "construct_damage_percent", 1.5,
                "construct_move_speed_percent", 1.25,
                "construct_size_independent", 0.75,
                "construct_drone_health_percent", 3.0,
                "construct_commander_damage_base", 99.0,
                "construct_attack_speed_percent", 2.0));
        if (!mixed.equals(new OwnedMobAttributes(4, 1.875, 2, 1.5, 1.25, 0.75))) {
            throw new AssertionError("Owned mob inherited incorrect construct attributes: " + mixed);
        }
        if (!OwnedMobAttributes.NONE.equals(new OwnedMobAttributes(0, 1, 0, 1, 1, 1))) {
            throw new AssertionError("Missing owner should restore neutral modifiers");
        }
    }
}
