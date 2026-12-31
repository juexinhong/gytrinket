package com.gytrinket.gytrinket.core.defs;

import com.gytrinket.gytrinket.core.attribute.AttributeType;
import com.gytrinket.gytrinket.core.defs.DefsManager.AttributeDefs;
import com.gytrinket.gytrinket.core.defs.DefsManager.ItemDefinition;
import com.gytrinket.gytrinket.core.defs.DefsManager.TooltipRuleDef;
import com.gytrinket.shared.defs.DefinitionIndex;
import net.minecraft.core.RegistryAccess;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Derived indexes for a single synchronized client registry. */
final class DefsClientView {
    private static final DefsClientView EMPTY = new DefsClientView();
    private static volatile DefsClientView current = EMPTY;

    private final WeakReference<RegistryAccess> registryAccess;
    final Map<String, Set<String>> itemSets;
    final Map<String, ItemDefinition> itemDefinitions;
    final Map<String, List<String>> itemShieldTypes;
    final Map<String, Boolean> shieldTypes;
    final Map<String, AttributeType> attributeTypes;
    final List<TooltipRuleDef> tooltipRules;

    private DefsClientView() {
        registryAccess = new WeakReference<>(null);
        itemSets = Map.of();
        itemDefinitions = Collections.emptyMap();
        itemShieldTypes = Collections.emptyMap();
        shieldTypes = Map.of();
        attributeTypes = Collections.emptyMap();
        tooltipRules = List.of();
    }

    private DefsClientView(RegistryAccess access) {
        registryAccess = new WeakReference<>(access);
        Map<String, Set<String>> sets = new HashMap<>();
        access.registry(DefsManager.ITEM_SETS_KEY).ifPresent(registry -> {
            for (var entry : registry.entrySet()) {
                sets.computeIfAbsent(entry.getKey().location().getPath(), ignored -> new HashSet<>())
                        .addAll(entry.getValue().items());
            }
        });
        itemSets = DefinitionIndex.freeze(sets, Set::copyOf);
        itemDefinitions = Collections.unmodifiableMap(DefsLoader.loadItemDefinitionsFromRegistry(access));

        Map<String, List<String>> explicitTypes = new HashMap<>();
        access.registry(DefsManager.ITEM_SHIELD_TYPES_KEY).ifPresent(registry -> {
            for (var definition : registry) {
                explicitTypes.putIfAbsent(definition.item(), List.copyOf(definition.types()));
            }
        });
        itemShieldTypes = Collections.unmodifiableMap(explicitTypes);

        Map<String, Boolean> types = new HashMap<>();
        access.registry(DefsManager.SHIELD_TYPES_KEY).ifPresent(registry -> {
            for (var entry : registry.entrySet()) {
                types.put(entry.getKey().location().getPath(), entry.getValue().compatible());
            }
        });
        shieldTypes = Map.copyOf(types);

        Map<String, AttributeType> combines = new HashMap<>();
        access.registry(DefsManager.ATTRIBUTE_DEFS_KEY).ifPresent(registry -> {
            for (AttributeDefs entries : registry) {
                for (var definition : entries.attributes()) {
                    if (combines.containsKey(definition.name())) continue;
                    AttributeType type;
                    try {
                        type = AttributeType.valueOf(definition.combine());
                    } catch (IllegalArgumentException invalid) {
                        type = null;
                    }
                    combines.put(definition.name(), type);
                }
            }
        });
        attributeTypes = Collections.unmodifiableMap(combines);

        List<TooltipRuleDef> rules = new ArrayList<>();
        access.registry(DefsManager.TOOLTIP_RULES_KEY).ifPresent(registry -> registry.forEach(rules::add));
        tooltipRules = List.copyOf(rules);
    }

    static DefsClientView forAccess(RegistryAccess access) {
        if (access == null) return EMPTY;
        DefsClientView view = current;
        return view.registryAccess.get() == access ? view : rebuild(access);
    }

    private static synchronized DefsClientView rebuild(RegistryAccess access) {
        DefsClientView view = current;
        if (view.registryAccess.get() != access) {
            view = new DefsClientView(access);
            current = view;
        }
        return view;
    }

    static synchronized void clear() {
        current = EMPTY;
    }
}
