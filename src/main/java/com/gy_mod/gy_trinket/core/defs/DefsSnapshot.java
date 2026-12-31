package com.gy_mod.gy_trinket.core.defs;

import com.gytrinket.shared.defs.DefinitionIndex;
import com.gy_mod.gy_trinket.core.defs.DefsManager.AttributeEntry;
import com.gy_mod.gy_trinket.core.defs.DefsManager.ItemDefinition;
import com.gy_mod.gy_trinket.core.defs.DefsManager.ModuleTreeDef;
import com.gy_mod.gy_trinket.core.defs.DefsManager.ParamValue;
import com.gy_mod.gy_trinket.core.defs.DefsManager.TooltipRuleDef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Loaded definitions and their indexes, published together after a successful reload. */
final class DefsSnapshot {
    static final DefsSnapshot EMPTY = new Builder().build();

    final Map<String, Set<String>> itemSets;
    final Map<String, Set<String>> entitySets;
    final Set<String> specialMechanicItems;
    final Map<String, List<String>> specialMechanicSets;
    final Map<String, Boolean> shieldTypes;
    final Map<String, Map<String, ParamValue>> shieldTypeParamDefaults;
    final Map<String, List<String>> itemShieldTypes;
    final List<AttributeEntry> attributeDefs;
    final Map<String, Set<String>> disableTargets;
    final Map<String, Set<String>> dependencies;
    final Map<String, Set<String>> disableCategories;
    final Map<String, List<List<String>>> dependenciesAll;
    final Map<String, ModuleTreeDef> moduleTrees;
    final Map<String, List<String>> upgradePaths;
    final List<TooltipRuleDef> tooltipRules;
    final Map<String, ItemDefinition> itemDefinitions;
    final Set<String> itemDataPackIds;
    final Map<String, Set<String>> finalModules;

    private DefsSnapshot(Builder data) {
        itemSets = DefinitionIndex.freeze(data.itemSets, DefinitionIndex::freezeSet);
        entitySets = DefinitionIndex.freeze(data.entitySets, DefinitionIndex::freezeSet);
        specialMechanicItems = DefinitionIndex.freezeSet(data.specialMechanicItems);
        specialMechanicSets = DefinitionIndex.freeze(data.specialMechanicSets, List::copyOf);
        shieldTypes = DefinitionIndex.freezeMap(data.shieldTypes);
        shieldTypeParamDefaults = DefinitionIndex.freeze(data.shieldTypeParamDefaults, DefinitionIndex::freezeMap);
        itemShieldTypes = DefinitionIndex.freeze(data.itemShieldTypes, List::copyOf);
        attributeDefs = List.copyOf(data.attributeDefs);
        disableTargets = DefinitionIndex.freeze(data.disableTargets, DefinitionIndex::freezeSet);
        dependencies = DefinitionIndex.freeze(data.dependencies, DefinitionIndex::freezeSet);
        disableCategories = DefinitionIndex.freeze(data.disableCategories, DefinitionIndex::freezeSet);
        dependenciesAll = DefinitionIndex.freeze(data.dependenciesAll, DefinitionIndex::freezeLists);
        moduleTrees = DefinitionIndex.freezeMap(data.moduleTrees);
        upgradePaths = DefinitionIndex.freeze(data.upgradePaths, List::copyOf);
        tooltipRules = List.copyOf(data.tooltipRules);
        itemDefinitions = DefinitionIndex.freezeMap(data.itemDefinitions);
        itemDataPackIds = DefinitionIndex.freezeSet(data.itemDataPackIds);
        finalModules = DefinitionIndex.finalModules(moduleTrees.values(), ModuleTreeDef::category, ModuleTreeDef::tiers);
    }

    boolean hasDefinitions() {
        return !itemSets.isEmpty() || !shieldTypes.isEmpty() || !tooltipRules.isEmpty() || !attributeDefs.isEmpty();
    }

    static final class Builder {
        final Map<String, Set<String>> itemSets = new HashMap<>();
        final Map<String, Set<String>> entitySets = new HashMap<>();
        final Set<String> specialMechanicItems = new HashSet<>();
        final Map<String, List<String>> specialMechanicSets = new HashMap<>();
        final Map<String, Boolean> shieldTypes = new HashMap<>();
        final Map<String, Map<String, ParamValue>> shieldTypeParamDefaults = new HashMap<>();
        final Map<String, List<String>> itemShieldTypes = new HashMap<>();
        final List<AttributeEntry> attributeDefs = new ArrayList<>();
        final Map<String, Set<String>> disableTargets = new HashMap<>();
        final Map<String, Set<String>> dependencies = new HashMap<>();
        final Map<String, Set<String>> disableCategories = new HashMap<>();
        final Map<String, List<List<String>>> dependenciesAll = new HashMap<>();
        final Map<String, ModuleTreeDef> moduleTrees = new LinkedHashMap<>();
        final Map<String, List<String>> upgradePaths = new HashMap<>();
        final List<TooltipRuleDef> tooltipRules = new ArrayList<>();
        final Map<String, ItemDefinition> itemDefinitions = new LinkedHashMap<>();
        final Set<String> itemDataPackIds = new HashSet<>();

        DefsSnapshot build() {
            return new DefsSnapshot(this);
        }
    }
}
