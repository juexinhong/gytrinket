package com.gy_mod.gy_trinket.core.defs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.gy_mod.gy_trinket.core.defs.DefsManager.ItemDefinition;
import static com.gy_mod.gy_trinket.core.defs.DefsManager.ModuleTreeDef;
import static com.gy_mod.gy_trinket.core.defs.DefsManager.ParamValue;

public final class DefsSnapshotRegression {
    private DefsSnapshotRegression() {}

    public static void run() {
        var data = new DefsSnapshot.Builder();
        var sourceMembers = new HashSet<>(Set.of("first"));
        data.itemSets.put("test", sourceMembers);
        var lastTier = new ArrayList<>(List.of("first"));
        data.moduleTrees.put("branch", new ModuleTreeDef("construct", List.of(List.of("starter"), lastTier)));

        var values = new HashMap<>(Map.of("power", ParamValue.of(2), "regen", ParamValue.of(3)));
        var base = new ItemDefinition(true, false, List.of("set"), null, values,
                Map.of("set", values), null);
        var overlay = new ItemDefinition(null, false, null, List.of(), Map.of("power", ParamValue.of(4)),
                Map.of("set", Map.of("power", ParamValue.of(4))), null);
        data.itemDefinitions.put("example", ItemDefinition.merge(base, overlay));
        data.legacyDataPackSets.put("legacy", List.of("old", "set"));
        data.legacyDataPackSets.put("example", List.of("replaced"));
        data.legacyDataPackSets.put("deleted", List.of("deleted"));
        data.legacyDataPackSets.put("disabled", List.of("disabled"));
        data.itemDataPackDefinitions.put("example", base);
        data.itemDataPackDefinitions.put("deleted", ItemDefinition.removedState());
        data.itemDataPackDefinitions.put("disabled", new ItemDefinition(false, false, null, null, null, null, null));
        data.itemDefinitions.put("legacy", ItemDefinition.removedState());
        DefsSnapshot loaded = data.build();
        data.legacyDataPackSets.clear();
        check(loaded.dataPackMechanicSets.equals(List.of("set", "old")),
                "only unclaimed legacy sets survive, even after their last runtime association is removed");
        sourceMembers.add("unexpected");
        lastTier.clear();
        values.clear();
        data.itemDefinitions.clear();

        var merged = loaded.itemDefinitions.get("example");
        check(loaded.itemSets.get("test").equals(Set.of("first")), "nested set is independent of builder");
        check(loaded.finalModules.get("construct").equals(Set.of("first")), "module index is derived from final tiers");
        check(merged.sets().equals(List.of("set")) && merged.shieldTypes().isEmpty(), "absent and empty overrides differ");
        check(merged.shieldValues().get("power").value() == 4 && merged.shieldValues().get("regen").value() == 3,
                "shield override merges by parameter");
        check(!merged.values().get("set").containsKey("regen"), "mechanic override replaces the whole group");
        try {
            merged.shieldValues().clear();
            throw new AssertionError("nested definitions must be immutable");
        } catch (UnsupportedOperationException expected) {
            // An already published snapshot stays read-only.
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
