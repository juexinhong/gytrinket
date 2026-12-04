package com.gytrinket.gytrinket.core.defs;

import static com.gytrinket.gytrinket.core.defs.DefsManager.*;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads the native data source and builds a candidate without modifying published definitions. */
final class DefsLoader {
    private DefsLoader() {}

    static DefsSnapshot load(RegistryAccess access, ResourceManager resourceManager,
                             Map<String, ItemDefinition> itemOverrides,
                             Map<String, SpecialMechanicOverride> mechanicOverrides,
                             Map<String, ShieldTypeOverride> shieldOverrides) {
        DefsSnapshot.Builder data = new DefsSnapshot.Builder();
        access.registry(ITEM_SETS_KEY).ifPresent(reg -> {
            for (Map.Entry<ResourceKey<ItemSetDef>, ItemSetDef> e : reg.entrySet()) {
                String setName = e.getKey().location().getPath();
                ItemSetDef def = e.getValue();
                if (!def.items().isEmpty()) {
                    data.itemSets.put(setName, new HashSet<>(def.items()));
                }
                if (!def.entities().isEmpty()) {
                    data.entitySets.put(setName, new HashSet<>(def.entities()));
                }
            }
        });

        // 特殊机制（路径定义 + 分类声明）：文件名 = 物品 id（快速装备判定）；内容 sets 并入 data.itemSets 分类
        // 运行时覆盖（mechanicOverrides）优先：removed 撤销声明，sets 覆盖分类
        // 统一 items 覆写显式接管机制声明时（removed / mechanic 非 null）跳过本 registry
        access.registry(SPECIAL_MECHANICS_KEY).ifPresent(reg -> {
            Set<String> seen = new HashSet<>();
            for (Map.Entry<ResourceKey<SpecialMechanicDef>, SpecialMechanicDef> e : reg.entrySet()) {
                String itemId = e.getKey().location().toString();
                seen.add(itemId);
                if (itemOverrideOwnsMechanic(itemOverrides.get(itemId))) {
                    continue;
                }
                SpecialMechanicOverride ov = mechanicOverrides.get(itemId);
                if (ov != null) {
                    if (ov.removed()) {
                        continue;
                    }
                    data.specialMechanicItems.add(itemId);
                    for (String setName : ov.sets()) {
                        if (setName == null || setName.isEmpty()) continue;
                        data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(itemId);
                    }
                    continue;
                }
                if (e.getValue().removed()) {
                    // 世界数据包覆盖：撤销 JAR 内声明（removed:true），不参与特殊机制与分类
                    continue;
                }
                data.specialMechanicItems.add(itemId);
                for (String setName : e.getValue().sets()) {
                    if (setName == null || setName.isEmpty()) continue;
                    data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(itemId);
                }
            }
            // 覆盖：新增 JAR 中不存在的条目（机制声明已被 items 覆写显式接管的除外）
            for (var e : mechanicOverrides.entrySet()) {
                if (seen.contains(e.getKey()) || e.getValue().removed() || itemOverrideOwnsMechanic(itemOverrides.get(e.getKey()))) {
                    continue;
                }
                data.specialMechanicItems.add(e.getKey());
                for (String setName : e.getValue().sets()) {
                    if (setName == null || setName.isEmpty()) continue;
                    data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(e.getKey());
                }
            }
        });

        access.registry(SHIELD_TYPES_KEY).ifPresent(reg -> {
            for (Map.Entry<ResourceKey<ShieldTypeDef>, ShieldTypeDef> e : reg.entrySet()) {
                data.shieldTypes.put(e.getKey().location().getPath(), e.getValue().compatible());
                if (!e.getValue().shieldValues().isEmpty()) {
                    data.shieldTypeParamDefaults.put(e.getKey().location().getPath(), e.getValue().shieldValues());
                }
            }
        });

        access.registry(ITEM_SHIELD_TYPES_KEY).ifPresent(reg -> {
            for (ItemShieldTypeDef def : reg) {
                if (itemOverrideOwnsShieldTypes(itemOverrides.get(def.item()))) {
                    continue;
                }
                data.itemShieldTypes.put(def.item(), new ArrayList<>(def.types()));
            }
        });

        // 运行时覆盖：护盾类型以覆盖为准（空列表 = 移除全部类型）。
        // 统一 items 覆写显式接管护盾类型时（removed / shieldTypes 非 null）跳过旧段覆盖
        for (var e : shieldOverrides.entrySet()) {
            if (itemOverrideOwnsShieldTypes(itemOverrides.get(e.getKey()))) {
                continue;
            }
            data.itemShieldTypes.put(e.getKey(), new ArrayList<>(e.getValue().types()));
        }

        access.registry(ATTRIBUTE_DEFS_KEY).ifPresent(reg -> {
            for (AttributeDefs defs : reg) {
                data.attributeDefs.addAll(defs.attributes());
            }
        });

        access.registry(ITEM_DEPENDENCIES_KEY).ifPresent(reg -> {
            for (ItemDependencyDef def : reg) {
                if (!def.disables().isEmpty()) {
                    data.disableTargets.put(def.item(), new HashSet<>(def.disables()));
                }
                if (!def.dependsOn().isEmpty()) {
                    data.dependencies.put(def.item(), new HashSet<>(def.dependsOn()));
                }
                if (!def.disablesCategories().isEmpty()) {
                    data.disableCategories.put(def.item(), new HashSet<>(def.disablesCategories()));
                }
                if (!def.dependsOnAll().isEmpty()) {
                    data.dependenciesAll.put(def.item(), def.dependsOnAll());
                }
            }
        });

        access.registry(MODULE_TREES_KEY).ifPresent(reg -> {
            for (Map.Entry<ResourceKey<ModuleTreeDef>, ModuleTreeDef> e : reg.entrySet()) {
                data.moduleTrees.put(e.getKey().location().getPath(), e.getValue());
            }
        });

        access.registry(UPGRADE_PATHS_KEY).ifPresent(reg -> {
            for (UpgradePathDef def : reg) {
                data.upgradePaths.put(def.base(), new ArrayList<>(def.upgrades()));
            }
        });

        access.registry(TOOLTIP_RULES_KEY).ifPresent(reg -> {
            data.tooltipRules.clear();
            reg.forEach(data.tooltipRules::add);
        });

        // 统一物品定义合并：资源管理器直读 item_definitions（/reload 后的最新文件）
        // + 顶层 itemOverrides。资源管理器不可用时回退 registry 快照。
        Map<String, ItemDefinition> dataDefinitions = resourceManager != null
                ? loadItemDefinitionsFromResources(resourceManager)
                : loadItemDefinitionsFromRegistry(access);
        data.itemDataPackIds.addAll(dataDefinitions.keySet());
        for (var e : dataDefinitions.entrySet()) {
            data.itemDefinitions.merge(e.getKey(), e.getValue(), ItemDefinition::merge);
        }
        for (var e : itemOverrides.entrySet()) {
            data.itemDefinitions.merge(e.getKey(), e.getValue(), ItemDefinition::merge);
        }

        // items 统一定义派生旧缓存：遍历合并后全量条目（JAR 数据 + 覆写），
        // 显式接管的字段以合并后定义为准（合并链保留下层 sets/shieldTypes）
        for (var e : data.itemDefinitions.entrySet()) {
            String itemId = e.getKey();
            ItemDefinition def = e.getValue();
            if (def != null && def.removed()) {
                // removed：整体撤销机制声明与护盾类型
                data.specialMechanicItems.remove(itemId);
                data.itemShieldTypes.remove(itemId);
                continue;
            }
            if (def != null && def.mechanic() != null) {
                if (def.mechanic()) {
                    data.specialMechanicItems.add(itemId);
                    if (def.sets() != null) {
                        for (String setName : def.sets()) {
                            if (setName == null || setName.isEmpty()) continue;
                            data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(itemId);
                        }
                    }
                } else {
                    data.specialMechanicItems.remove(itemId);
                }
            }
            if (def != null && def.shieldTypes() != null) {
                if (def.shieldTypes().isEmpty()) {
                    data.itemShieldTypes.remove(itemId);
                } else {
                    data.itemShieldTypes.put(itemId, new ArrayList<>(def.shieldTypes()));
                }
            }
        }

        return data.build();
    }

    /**
     * 从资源管理器直接读取 {@code data/<ns>/gytrinket/item_definitions/*.json}。
     * <p>
     * 不经过 datapack registry：1.21.1 的 {@code /reload} 只重建战利品表等 RELOADABLE 层，
     * 自定义 datapack registry 不会重建，{@code server.registryAccess()} 仍是启动时的快照。
     * 这里使用本次重载传入的 ResourceManager，因此文件改完后 {@code /reload} 即可生效；
     * 文件按资源位置排序后合并，保持"后声明覆盖前声明"的语义。
     */
    private static Map<String, ItemDefinition> loadItemDefinitionsFromResources(ResourceManager resourceManager) {
        Map<String, ItemDefinition> result = new LinkedHashMap<>();
        var files = resourceManager.listResources("gytrinket/item_definitions",
                location -> location.getPath().endsWith(".json"));
        List<ResourceLocation> locations = new ArrayList<>(files.keySet());
        locations.sort((a, b) -> a.toString().compareTo(b.toString()));
        for (ResourceLocation location : locations) {
            try (var reader = files.get(location).openAsReader()) {
                com.google.gson.JsonObject root = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                if (!root.has("items")) continue;
                if (!root.get("items").isJsonObject()) {
                    throw new IllegalArgumentException("Expected an object for items");
                }
                for (var entry : root.getAsJsonObject("items").entrySet()) {
                    ItemDefinition def = DefsOverrideIO.parseItemDefinition(entry.getValue());
                    if (def == null) {
                        continue;
                    }
                    String itemId = normalizeItemId(entry.getKey());

                    result.merge(itemId, def, ItemDefinition::merge);
                }
            } catch (Exception e) {
                throw new IllegalArgumentException("Invalid item definitions at " + location, e);
            }
        }
        return result;
    }

    /** 回退：从 datapack registry 快照读取 item_definitions（资源管理器不可用时，如早期启动阶段） */
    static Map<String, ItemDefinition> loadItemDefinitionsFromRegistry(RegistryAccess access) {
        Map<String, ItemDefinition> result = new LinkedHashMap<>();
        access.registry(ITEM_DEFINITIONS_KEY).ifPresent(reg -> {
            List<Map.Entry<ResourceKey<ItemDefinitionsFile>, ItemDefinitionsFile>> entries = new ArrayList<>(reg.entrySet());
            entries.sort(Map.Entry.comparingByKey());
            for (var e : entries) {
                for (var item : e.getValue().items().entrySet()) {
                    String id = normalizeItemId(item.getKey());

                    result.merge(id, item.getValue(), ItemDefinition::merge);
                }
            }
        });
        return result;
    }



}
