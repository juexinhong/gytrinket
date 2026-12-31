package com.gy_mod.gy_trinket.core.defs;

import java.util.Map;

public final class MechanicValuesRegression {
    private MechanicValuesRegression() {}

    public static void run() {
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
