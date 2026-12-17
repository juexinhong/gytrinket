package com.gytrinket.gytrinket.core.defs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.gytrinket.gytrinket.core.defs.DefsManager.ItemDefinition;
import static com.gytrinket.gytrinket.core.defs.DefsManager.ModuleTreeDef;
import static com.gytrinket.gytrinket.core.defs.DefsManager.ParamValue;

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
        DefsSnapshot loaded = data.build();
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

        var clientOverride = new DefsManager.SpecialMechanicOverride(List.of("set"), false);
        DefsManager.setClientOverrides(Map.of("client_item", clientOverride), Map.of());
        check(DefsManager.getClientSpecialMechanicOverride("client_item") == clientOverride,
                "client sync publishes overrides");
        DefsManager.clearClientView();
        check(DefsManager.getClientSpecialMechanicOverride("client_item") == null,
                "quitting the connection clears synced overrides before the next login");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
