package com.gy_mod.gy_trinket.core.defs;

import static com.gy_mod.gy_trinket.core.defs.DefsManager.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Reads the native data source and builds a candidate without modifying published definitions. */
final class DefsLoader {
    private DefsLoader() {}

    static DefsSnapshot load(ResourceManager resourceManager,
                             Map<String, ItemDefinition> itemOverrides,
                             Map<String, SpecialMechanicOverride> mechanicOverrides,
                             Map<String, ShieldTypeOverride> shieldOverrides) {
        DefsSnapshot.Builder data = new DefsSnapshot.Builder();
        // 物品集合
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/item_sets", p -> p.getPath().endsWith(".json")).entrySet()) {
            String id = fileId(e.getKey());
            ItemSetDef def = parseResource(e.getKey(), e.getValue(), ItemSetDef.CODEC);

            if (!def.items().isEmpty()) {
                data.itemSets.put(id, new HashSet<>(def.items()));
            }
            if (!def.entities().isEmpty()) {
                data.entitySets.put(id, new HashSet<>(def.entities()));
            }
        }

        // 护盾类型
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/shield_types", p -> p.getPath().endsWith(".json")).entrySet()) {
            ShieldTypeDef def = parseResource(e.getKey(), e.getValue(), ShieldTypeDef.CODEC);
            data.shieldTypes.put(fileId(e.getKey()), def.compatible());
            if (!def.shieldValues().isEmpty()) {
                data.shieldTypeParamDefaults.put(fileId(e.getKey()), def.shieldValues());
            }
        }

        // 物品->护盾类型（统一 items 覆写显式接管护盾类型时跳过数据文件）
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/item_shield_types", p -> p.getPath().endsWith(".json")).entrySet()) {
            ItemShieldTypeDef def = parseResource(e.getKey(), e.getValue(), ItemShieldTypeDef.CODEC);
            if (!itemOverrideOwnsShieldTypes(itemOverrides.get(def.item()))) {
                data.itemShieldTypes.put(def.item(), new ArrayList<>(def.types()));
            }
        }

        // 运行时覆盖：护盾类型以覆盖为准。
        // 统一 items 覆写显式接管护盾类型时（removed / shieldTypes 非 null）跳过旧段覆盖
        for (var e : shieldOverrides.entrySet()) {
            if (itemOverrideOwnsShieldTypes(itemOverrides.get(e.getKey()))) {
                continue;
            }
            data.itemShieldTypes.put(e.getKey(), new ArrayList<>(e.getValue().types()));
        }

        // 特殊机制（路径定义 + 分类声明）：文件名 = 物品 id（完整注册名，带命名空间；快速装备/判定用）
        // 运行时覆盖（mechanicOverrides）优先：removed 撤销声明，sets 覆盖分类
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/special_mechanics", p -> p.getPath().endsWith(".json")).entrySet()) {
            SpecialMechanicDef def = parseResource(e.getKey(), e.getValue(), SpecialMechanicDef.CODEC);

            // 必须带命名空间前缀（如 gytrinket:journey_module），否则与物品注册名/覆盖 key 不匹配
            String itemId = e.getKey().getNamespace() + ":" + fileId(e.getKey());
            // 统一 items 覆写显式接管机制声明时（removed / mechanic 非 null）跳过数据文件声明
            if (itemOverrideOwnsMechanic(itemOverrides.get(itemId))) {
                continue;
            }
            SpecialMechanicOverride ov = mechanicOverrides.get(itemId);
            if (ov != null) {
                if (ov.removed()) {
                    continue;
                }
                data.specialMechanicItems.add(itemId);
                data.specialMechanicSets.put(itemId, new ArrayList<>(ov.sets()));
                for (String setName : ov.sets()) {
                    if (setName == null || setName.isEmpty()) continue;
                    data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(itemId);
                }
                continue;
            }
            if (def.removed()) {
                continue;
            }
            data.specialMechanicItems.add(itemId);
            data.specialMechanicSets.put(itemId, new ArrayList<>(def.sets()));
            for (String setName : def.sets()) {
                if (setName == null || setName.isEmpty()) continue;
                data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(itemId);
            }
        }

        // 运行时覆盖：新增 JAR/资源中不存在的条目（机制声明已被 items 覆写显式接管的除外）
        for (var e : mechanicOverrides.entrySet()) {
            if (data.specialMechanicItems.contains(e.getKey()) || e.getValue().removed() || itemOverrideOwnsMechanic(itemOverrides.get(e.getKey()))) {
                continue;
            }
            data.specialMechanicItems.add(e.getKey());
            data.specialMechanicSets.put(e.getKey(), new ArrayList<>(e.getValue().sets()));
            for (String setName : e.getValue().sets()) {
                if (setName == null || setName.isEmpty()) continue;
                data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(e.getKey());
            }
        }

        // 属性定义（多文件合并）
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/attribute_definitions", p -> p.getPath().endsWith(".json")).entrySet()) {
            AttributeDefs defs = parseResource(e.getKey(), e.getValue(), AttributeDefs.CODEC);
            data.attributeDefs.addAll(defs.attributes());
        }

        // 禁用/依赖
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/item_dependencies", p -> p.getPath().endsWith(".json")).entrySet()) {
            ItemDependencyDef def = parseResource(e.getKey(), e.getValue(), ItemDependencyDef.CODEC);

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

        // 模块树
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/module_trees", p -> p.getPath().endsWith(".json")).entrySet()) {
            ModuleTreeDef def = parseResource(e.getKey(), e.getValue(), ModuleTreeDef.CODEC);
            data.moduleTrees.put(fileId(e.getKey()), def);
        }

        // 升级路径
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/upgrade_paths", p -> p.getPath().endsWith(".json")).entrySet()) {
            UpgradePathDef def = parseResource(e.getKey(), e.getValue(), UpgradePathDef.CODEC);
            data.upgradePaths.put(def.base(), new ArrayList<>(def.upgrades()));
        }

        // 工具提示规则
        for (Map.Entry<ResourceLocation, Resource> e : resourceManager.listResources("gytrinket/tooltip_rules", p -> p.getPath().endsWith(".json")).entrySet()) {
            TooltipRuleDef def = parseResource(e.getKey(), e.getValue(), TooltipRuleDef.CODEC);
            data.tooltipRules.add(def);
        }

        // 统一物品定义合并：item_definitions 数据文件（按 key 排序防多文件同物品顺序不定）+ itemOverrides
        List<Map.Entry<ResourceLocation, Resource>> itemDefEntries = new ArrayList<>(
                resourceManager.listResources("gytrinket/item_definitions", p -> p.getPath().endsWith(".json")).entrySet());
        itemDefEntries.sort(Map.Entry.comparingByKey());
        for (var e : itemDefEntries) {
            ItemDefinitionsFile file = parseResource(e.getKey(), e.getValue(), ItemDefinitionsFile.CODEC);

            for (var item : file.items().entrySet()) {
                String id = normalizeItemId(item.getKey());
                data.itemDataPackIds.add(id);
                data.itemDefinitions.merge(id, item.getValue(), ItemDefinition::merge);
            }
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
                data.specialMechanicSets.remove(itemId);
                data.itemShieldTypes.remove(itemId);
                continue;
            }
            if (def != null && def.mechanic() != null) {
                if (def.mechanic()) {
                    data.specialMechanicItems.add(itemId);
                    data.specialMechanicSets.put(itemId, def.sets() != null ? new ArrayList<>(def.sets()) : new ArrayList<>());
                    if (def.sets() != null) {
                        for (String setName : def.sets()) {
                            if (setName == null || setName.isEmpty()) continue;
                            data.itemSets.computeIfAbsent(setName, k -> new HashSet<>()).add(itemId);
                        }
                    }
                } else {
                    data.specialMechanicItems.remove(itemId);
                    data.specialMechanicSets.remove(itemId);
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

    /** 从资源 key 提取文件名（去掉目录与 .json 后缀） */
    private static String fileId(ResourceLocation key) {
        String path = key.getPath();
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        return name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
    }

    /** A malformed definition aborts the candidate snapshot. */
    private static <T> T parseResource(ResourceLocation id, Resource resource, Codec<T> codec) {
        try (Reader reader = resource.openAsReader()) {
            JsonElement json = JsonParser.parseReader(reader);
            return codec.parse(JsonOps.INSTANCE, json)
                    .resultOrPartial(message -> { throw new IllegalArgumentException(message); })
                    .orElseThrow();
        } catch (Exception error) {
            throw new IllegalArgumentException("Invalid definition " + id + " in pack " + resource.sourcePackId(), error);
        }
    }


}
