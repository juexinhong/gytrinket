package com.gytrinket.shared.defs;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Collection copies and queries derived once when a definitions snapshot is built. */
public final class DefinitionIndex {
    private DefinitionIndex() {}

    public static <K, V, T> Map<K, T> freeze(Map<K, V> source, Function<V, T> copyValue) {
        Map<K, T> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, copyValue.apply(value)));
        return Collections.unmodifiableMap(result);
    }

    public static <T> List<List<T>> freezeLists(List<List<T>> source) {
        return source.stream().map(List::copyOf).toList();
    }

    public static <T> Map<String, Set<String>> finalModules(Iterable<T> trees, Function<T, String> category,
                                                            Function<T, List<List<String>>> tiers) {
        Map<String, Set<String>> modules = new LinkedHashMap<>();
        for (T tree : trees) {
            List<List<String>> levels = tiers.apply(tree);
            if (levels != null && !levels.isEmpty()) {
                modules.computeIfAbsent(category.apply(tree), ignored -> new LinkedHashSet<>())
                        .addAll(levels.get(levels.size() - 1));
            }
        }
        return freeze(modules, Set::copyOf);
    }
}
