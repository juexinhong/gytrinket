package com.gytrinket.shared.defs;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure regression cases for definitions ordering, layering, merging and derived indexes. */
public final class DefinitionsRegression {
    private DefinitionsRegression() {}

    public static void run() {
        mergeSemantics();
        orderedLayers();
        singleDamagedLayerAndUiPriority();
        damagedDefinitionDoesNotReplacePublished();
        legacyIndexes();
    }

    private static void mergeSemantics() {
        var baseValues = new HashMap<String, Map<String, Integer>>();
        var baseShieldValues = new HashMap<String, Integer>();
        baseShieldValues.put("power", 2);
        baseShieldValues.put("regen", 3);
        baseValues.put("set", new HashMap<>(Map.of("power", 2)));
        var base = definition(true, false, List.of("set"), null, baseShieldValues, baseValues, null);
        var overlay = definition(null, false, null, List.of(),
                new HashMap<>(Map.of("power", 4)), new HashMap<>(Map.of("set", Map.of("power", 4))), null);

        var merged = DefinitionIndex.mergeDefinition(base, overlay);
        check(Boolean.TRUE.equals(merged.mechanic()), "absent overlay mechanic keeps base");
        check(merged.sets().equals(List.of("set")), "absent sets keep base");
        check(merged.shieldTypes().isEmpty(), "present empty shieldTypes replaces base");
        check(merged.shieldValues().get("power") == 4 && merged.shieldValues().get("regen") == 3,
                "shield values merge per parameter");
        check(merged.values().get("set").equals(Map.of("power", 4)), "mechanic group is replaced as a whole");
        check(baseShieldValues.size() == 2, "base definition is never mutated");
        check(merged.attributes() == null, "absent nullable maps stay absent");

        var removed = DefinitionIndex.mergeDefinition(base,
                definition(false, true, null, null, null, null, null));
        check(removed.removed() && Boolean.FALSE.equals(removed.mechanic()), "overlay removed is sticky, mechanic replaces base");
    }

    private static void orderedLayers() {
        List<String> order = DefinitionIndex.overrideLoadOrder(List.of(
                "override_layer_10.json",
                "override_layer_2.json",
                "override_layer_broken.json",
                "override_layer_999999999999999999999.json",
                "notes.txt",
                "OVERRIDE_LAYER_1.JSON"), "gytrinket_ui_overrides.json");
        check(order.equals(List.of("OVERRIDE_LAYER_1.JSON", "override_layer_2.json",
                "override_layer_10.json", "gytrinket_ui_overrides.json")),
                "layer numbers sort numerically, unknown names are ignored and UI file is last");
    }

    private static void singleDamagedLayerAndUiPriority() {
        var base = new Layer();
        base.items.put("item", "layer-1");
        base.owned.add("owned-1");
        var later = new Layer();
        later.items.put("item", "layer-3");
        later.items.put("other", "layer-3");
        var ui = new Layer();
        ui.items.put("item", "ui");
        ui.owned.add("ui-owned");

        var merged = new Layer();
        DefinitionIndex.mergeLayers(java.util.Arrays.asList(base, null, later, ui), merged, Layer::merge);
        check(merged.items.get("item").equals("ui"), "UI layer overrides every earlier layer");
        check(merged.items.get("other").equals("layer-3"), "layers after a damaged file still load");
        check(merged.owned.equals(Set.of("owned-1", "ui-owned")), "owned markers from every valid layer are kept");
    }

    private static void damagedDefinitionDoesNotReplacePublished() {
        Map<String, TestDefinition> published = DefinitionIndex.mergeDefinitionLayers(
                List.of(Map.of("item", definition(true, false, List.of("set"), null, null, null, null))),
                TestDefinition::merge);
        Map<String, TestDefinition> publishedCopy = new LinkedHashMap<>(published);
        var baseLayer = new LinkedHashMap<String, TestDefinition>();
        baseLayer.put("item", definition(true, false, List.of("set"), null, null, null, null));
        baseLayer.put("broken", definition(null, false, null, null, null, null, null));
        var candidateLayer = new LinkedHashMap<String, TestDefinition>();
        candidateLayer.put("item", definition(null, false, null, List.of("shield"), null, null, null));
        candidateLayer.put("broken", definition(null, false, null, null, null, null, null));
        try {
            DefinitionIndex.mergeDefinitionLayers(List.of(baseLayer, candidateLayer), (left, right) -> {
                if (right.sets() == null && right.shieldTypes() == null) {
                    throw new IllegalArgumentException("broken definition");
                }
                return TestDefinition.merge(left, right);
            });
            throw new AssertionError("broken candidate must fail");
        } catch (IllegalArgumentException expected) {
            // The caller keeps publishing the previous snapshot after a failed candidate.
        }
        check(published.equals(publishedCopy), "failed candidate leaves published definitions untouched");
        check(!published.containsKey("broken"), "failed candidate does not leak partial entries");
        check(candidateLayer.get("item").shieldTypes().equals(List.of("shield")),
                "source layers remain unchanged");
    }

    private static void legacyIndexes() {
        Map<String, TestDefinition> definitions = new LinkedHashMap<>();
        definitions.put("a", definition(true, false, List.of("s1", ""), List.of("shield"), null, null, null));
        definitions.put("b", definition(false, false, null, null, null, null, null));
        definitions.put("c", definition(null, true, null, null, null, null, null));

        var itemSets = new LinkedHashMap<String, Set<String>>();
        var itemShieldTypes = new LinkedHashMap<String, List<String>>();
        var specialItems = new LinkedHashSet<>(Set.of("b", "c"));
        var specialSets = new LinkedHashMap<String, List<String>>();
        specialSets.put("b", List.of("old"));
        specialSets.put("c", List.of("old"));
        itemShieldTypes.put("c", List.of("shield"));

        DefinitionIndex.deriveLegacyIndexes(definitions, itemSets, itemShieldTypes, specialItems, specialSets);
        check(itemSets.get("s1").equals(Set.of("a")) && !itemSets.containsKey(""), "mechanic sets derive item sets");
        check(specialItems.contains("a") && !specialItems.contains("b") && !specialItems.contains("c"),
                "explicit mechanic true/false and removed update special mechanic items");
        check(specialSets.get("a").equals(List.of("s1", "")) && !specialSets.containsKey("b")
                && !specialSets.containsKey("c"), "mechanic sets cache follows explicit declarations");
        check(itemShieldTypes.containsKey("a") && !itemShieldTypes.containsKey("c"),
                "shield types replace existing values and removed clears them");

        var itemsOnly = new LinkedHashSet<String>();
        var sets = new LinkedHashMap<String, Set<String>>();
        var shieldTypes = new LinkedHashMap<String, List<String>>();
        DefinitionIndex.deriveLegacyIndexes(definitions, sets, shieldTypes, itemsOnly, null);
        check(itemsOnly.contains("a") && sets.get("s1").equals(Set.of("a")),
                "versions without mechanic-set cache pass null and still derive the rest");
    }

    private static TestDefinition definition(Boolean mechanic, boolean removed, List<String> sets,
                                             List<String> shieldTypes, Map<String, Integer> shieldValues,
                                             Map<String, Map<String, Integer>> values,
                                             Map<String, Integer> attributes) {
        return new TestDefinition(mechanic, removed, sets, shieldTypes, shieldValues, values, attributes);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private record TestDefinition(Boolean mechanic, boolean removed, List<String> sets, List<String> shieldTypes,
                                  Map<String, Integer> shieldValues, Map<String, Map<String, Integer>> values,
                                  Map<String, Integer> attributes)
            implements DefinitionIndex.Definition<Integer, TestDefinition> {
        @Override
        public TestDefinition create(Boolean mechanic, boolean removed, List<String> sets, List<String> shieldTypes,
                                     Map<String, Integer> shieldValues, Map<String, Map<String, Integer>> values,
                                     Map<String, Integer> attributes) {
            return new TestDefinition(mechanic, removed, sets, shieldTypes, shieldValues, values, attributes);
        }

        static TestDefinition merge(TestDefinition base, TestDefinition overlay) {
            return DefinitionIndex.mergeDefinition(base, overlay);
        }
    }

    private static final class Layer {
        final Map<String, String> items = new HashMap<>();
        final Set<String> owned = new LinkedHashSet<>();

        void merge(Layer other) {
            items.putAll(other.items);
            owned.addAll(other.owned);
        }
    }
}
