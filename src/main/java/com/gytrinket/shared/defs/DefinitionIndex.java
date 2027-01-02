package com.gytrinket.shared.defs;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Collection copies and queries derived once when a definitions snapshot is built. */
public final class DefinitionIndex {
    private static final Pattern OVERRIDE_LAYER =
            Pattern.compile("override_layer_(\\d+)\\.json", Pattern.CASE_INSENSITIVE);

    private DefinitionIndex() {}

    /** Read-only view of a version's unified item definition record, used by the shared merge rules. */
    public interface Definition<P, T extends Definition<P, T>> {
        Boolean mechanic();

        boolean removed();

        List<String> sets();

        List<String> shieldTypes();

        Map<String, P> shieldValues();

        Map<String, Map<String, P>> values();

        Map<String, P> attributes();

        T create(Boolean mechanic, boolean removed, List<String> sets, List<String> shieldTypes,
                 Map<String, P> shieldValues, Map<String, Map<String, P>> values, Map<String, P> attributes);
    }

    /** Collect candidates before item overrides so removing the final user does not hide a mechanic. */
    public static List<String> declaredMechanicSets(Iterable<? extends Definition<?, ?>> definitions) {
        Set<String> sets = new LinkedHashSet<>();
        for (var def : definitions) {
            if (def.removed() || !Boolean.TRUE.equals(def.mechanic()) || def.sets() == null) continue;
            for (String set : def.sets()) {
                if (set != null && !set.isBlank()) sets.add(set);
            }
        }
        return List.copyOf(sets);
    }

    public static <K, V, T> Map<K, T> freeze(Map<K, V> source, Function<V, T> copyValue) {
        Map<K, T> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, copyValue.apply(value)));
        return Collections.unmodifiableMap(result);
    }

    public static <K, V> Map<K, V> freezeMap(Map<K, V> source) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    public static <T> Set<T> freezeSet(Collection<T> source) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(source));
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

    /** Resource-map entries sorted by their key so multi-file merges do not depend on map iteration order. */
    public static <K, V> List<Map.Entry<K, V>> sortedEntries(Map<K, V> source, Comparator<? super K> comparator) {
        return sortedEntries(source.entrySet(), comparator);
    }

    public static <K, V> List<Map.Entry<K, V>> sortedEntries(Collection<? extends Map.Entry<K, V>> entries,
                                                              Comparator<? super K> comparator) {
        List<Map.Entry<K, V>> sorted = new ArrayList<>(entries);
        sorted.sort(Map.Entry.comparingByKey(comparator));
        return sorted;
    }

    /**
     * Unified item definition merge: absent (null) overlay fields keep the base value, present fields replace it;
     * removed is sticky; shieldValues/attributes merge by parameter key; values replaces whole mechanic groups.
     */
    public static <P, T extends Definition<P, T>> T mergeDefinition(T base, T overlay) {
        Boolean mechanic = overlay.mechanic() != null ? overlay.mechanic() : base.mechanic();
        boolean removed = base.removed() || overlay.removed();
        List<String> sets = overlay.sets() != null ? overlay.sets() : base.sets();
        List<String> shieldTypes = overlay.shieldTypes() != null ? overlay.shieldTypes() : base.shieldTypes();
        Map<String, P> shieldValues = mergeKeyMap(base.shieldValues(), overlay.shieldValues());
        Map<String, Map<String, P>> values = mergeKeyMap(base.values(), overlay.values());
        Map<String, P> attributes = mergeKeyMap(base.attributes(), overlay.attributes());
        return base.create(mechanic, removed, sets, shieldTypes, shieldValues, values, attributes);
    }

    /** Later definition layers override earlier ones; entries are copied so a failed candidate never edits published maps. */
    public static <K, V> LinkedHashMap<K, V> mergeDefinitionLayers(Iterable<? extends Map<K, V>> layers,
                                                                   BinaryOperator<V> merger) {
        LinkedHashMap<K, V> merged = new LinkedHashMap<>();
        for (Map<K, V> layer : layers) {
            Objects.requireNonNull(layer, "definition layer");
            layer.forEach((key, value) -> merged.merge(key, value, merger));
        }
        return merged;
    }

    /**
     * Derive legacy per-kind caches from the merged item definitions.
     * {@code specialMechanicSets} may be null for versions that do not keep that cache.
     */
    public static <P, T extends Definition<P, T>> void deriveLegacyIndexes(
            Map<String, T> itemDefinitions,
            Map<String, Set<String>> itemSets,
            Map<String, List<String>> itemShieldTypes,
            Set<String> specialMechanicItems,
            Map<String, List<String>> specialMechanicSets) {
        for (Map.Entry<String, T> entry : itemDefinitions.entrySet()) {
            String itemId = entry.getKey();
            T def = entry.getValue();
            if (def != null && def.removed()) {
                specialMechanicItems.remove(itemId);
                if (specialMechanicSets != null) specialMechanicSets.remove(itemId);
                itemShieldTypes.remove(itemId);
                continue;
            }
            if (def != null && def.mechanic() != null) {
                if (def.mechanic()) {
                    specialMechanicItems.add(itemId);
                    if (specialMechanicSets != null) {
                        specialMechanicSets.put(itemId,
                                new ArrayList<>(def.sets() != null ? def.sets() : List.of()));
                    }
                    if (def.sets() != null) {
                        for (String setName : def.sets()) {
                            if (setName == null || setName.isEmpty()) continue;
                            itemSets.computeIfAbsent(setName, ignored -> new LinkedHashSet<>()).add(itemId);
                        }
                    }
                } else {
                    specialMechanicItems.remove(itemId);
                    if (specialMechanicSets != null) specialMechanicSets.remove(itemId);
                }
            }
            if (def != null && def.shieldTypes() != null) {
                if (def.shieldTypes().isEmpty()) {
                    itemShieldTypes.remove(itemId);
                } else {
                    itemShieldTypes.put(itemId, new ArrayList<>(def.shieldTypes()));
                }
            }
        }
    }

    /**
     * Override file load order: numbered {@code override_layer_<n>.json} files by ascending number,
     * then the UI override file (highest priority). The input contains file names, not full paths.
     */
    public static List<String> overrideLoadOrder(Collection<String> fileNames, String uiFileName) {
        Map<Integer, String> layers = new TreeMap<>();
        for (String name : fileNames) {
            if (name == null) continue;
            Matcher matcher = OVERRIDE_LAYER.matcher(name);
            if (!matcher.matches()) continue;
            try {
                layers.put(Integer.parseInt(matcher.group(1)), name);
            } catch (NumberFormatException ignored) {
                // An out-of-range layer number cannot be ordered; it is skipped like a damaged layer.
            }
        }
        List<String> order = new ArrayList<>(layers.values());
        if (uiFileName != null) order.add(uiFileName);
        return order;
    }

    /**
     * Apply parsed override layers in order. A null entry represents a file that failed to parse;
     * it is skipped so the remaining layers still load and the UI file keeps its priority.
     */
    public static <S> void mergeLayers(Iterable<S> layers, S target, BiConsumer<S, S> merge) {
        for (S layer : layers) {
            if (layer != null) merge.accept(target, layer);
        }
    }

    /** Merge keyed parameter maps: null means "not overridden"; overlay entries win per key. */
    private static <K, V> Map<K, V> mergeKeyMap(Map<K, V> base, Map<K, V> overlay) {
        if (base == null && overlay == null) return null;
        Map<K, V> merged = new LinkedHashMap<>();
        if (base != null) merged.putAll(base);
        if (overlay != null) merged.putAll(overlay);
        return merged;
    }
}
