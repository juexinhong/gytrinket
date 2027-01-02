package com.gy_mod.gy_trinket.core.defs;

import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.attack_cooldown.EfficiencyEffects;
import com.gy_mod.gy_trinket.compat.CuriosCompat;
import com.gytrinket.shared.defs.DefinitionIndex;
import com.gy_mod.gy_trinket.core.attribute.AttributeType;
import com.gy_mod.gy_trinket.core.shield.DisableSystem;
import com.gy_mod.gy_trinket.gytrinket;
import com.gy_mod.gy_trinket.storage.PlayerStoreUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 定义类数据管理器（datapack 数据驱动）
 *
 * 将原先写在 TOML 中的"定义类"配置迁移到 datapack：
 * <pre>
 *   data/&lt;命名空间&gt;/gytrinket/item_sets/&lt;系统名&gt;.json            -- 物品/实体集合
 *   data/&lt;命名空间&gt;/gytrinket/shield_types/&lt;类型名&gt;.json          -- 护盾类型兼容性
 *   data/&lt;命名空间&gt;/gytrinket/item_shield_types/&lt;物品名&gt;.json      -- 物品-&gt;护盾类型
 *   data/&lt;命名空间&gt;/gytrinket/attribute_definitions/&lt;文件&gt;.json     -- 属性定义（多文件合并）
 *   data/&lt;命名空间&gt;/gytrinket/item_dependencies/&lt;物品名&gt;.json       -- 禁用/依赖关系
 *   data/&lt;命名空间&gt;/gytrinket/module_trees/&lt;树名&gt;.json             -- 模块树
 *   data/&lt;命名空间&gt;/gytrinket/upgrade_paths/&lt;基础物品名&gt;.json       -- 升级路径
 *   data/&lt;命名空间&gt;/gytrinket/tooltip_rules/&lt;规则名&gt;.json           -- 工具提示规则
 * </pre>
 *
 * Forge 1.20.1 没有 NeoForge 的 DataPackRegistry / registry 网络同步机制，因此：
 * - 服务端：在 {@link AddReloadListenerEvent} 注册数据包重载监听器，apply 阶段调用
 *   {@link DefsLoader} 直接读取 mod 内置的 datapack JSON 并填充静态缓存，
 *   最后调用 {@link Config#applyDefs()} 把结果灌入 Config 并触发依赖子系统重载（/reload 生效）。
 * - 客户端：Tooltip 等显示逻辑通过 {@link #itemSetContains(String, String)} 等方法读取静态缓存，
 *   首次访问时用 {@link net.minecraft.client.Minecraft#getResourceManager()} 惰性加载。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class DefsManager {
    public static MechanicNames getServerMechanicNames() {
        return serverView.overrides().names;
    }


    private static final String REGISTRY_NAMESPACE = gytrinket.MODID;

    // ===== registry 键（保留，兼容引用；Forge 1.20.1 中不参与实际注册） =====
    public static final ResourceKey<net.minecraft.core.Registry<ItemSetDef>> ITEM_SETS_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "item_sets"));
    public static final ResourceKey<net.minecraft.core.Registry<ShieldTypeDef>> SHIELD_TYPES_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "shield_types"));
    public static final ResourceKey<net.minecraft.core.Registry<ItemShieldTypeDef>> ITEM_SHIELD_TYPES_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "item_shield_types"));
    public static final ResourceKey<net.minecraft.core.Registry<AttributeDefs>> ATTRIBUTE_DEFS_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "attribute_definitions"));
    public static final ResourceKey<net.minecraft.core.Registry<ItemDependencyDef>> ITEM_DEPENDENCIES_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "item_dependencies"));
    public static final ResourceKey<net.minecraft.core.Registry<ModuleTreeDef>> MODULE_TREES_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "module_trees"));
    public static final ResourceKey<net.minecraft.core.Registry<UpgradePathDef>> UPGRADE_PATHS_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "upgrade_paths"));
    public static final ResourceKey<net.minecraft.core.Registry<TooltipRuleDef>> TOOLTIP_RULES_KEY =
            ResourceKey.createRegistryKey(new ResourceLocation(REGISTRY_NAMESPACE, "tooltip_rules"));

    // ===== 数据模型 =====

    /** 物品集合条目：{ "items": [...], "entities": [...] }，条目 id = 系统名 */
    public record ItemSetDef(List<String> items, List<String> entities) {
        static final Codec<ItemSetDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.listOf().optionalFieldOf("items", List.of()).forGetter(ItemSetDef::items),
                Codec.STRING.listOf().optionalFieldOf("entities", List.of()).forGetter(ItemSetDef::entities)
        ).apply(inst, ItemSetDef::new));
    }

    /**
     * 护盾类型条目：{ "compatible": true|false, "shieldValues": { 基础参数默认值 } }，条目 id = 类型名。
     * <p>
     * shieldValues 携带四项基础属性的类型级默认值（shield_base / shield_cooldown_time /
     * shield_hit_cooldown_extend / shield_hit_cooldown_extend_multiplier）：物品 shieldValues
     * 未定义的键回退到类型默认值，再回退调用方全局聚合（无护盾类型物品基础属性全局生效）。
     */
    public record ShieldTypeDef(boolean compatible, Map<String, ParamValue> shieldValues) {
        static final Codec<ShieldTypeDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.BOOL.optionalFieldOf("compatible", true).forGetter(ShieldTypeDef::compatible),
                Codec.unboundedMap(Codec.STRING, ParamValue.CODEC).optionalFieldOf("shieldValues", Map.of())
                        .forGetter(ShieldTypeDef::shieldValues)
        ).apply(inst, ShieldTypeDef::new));
    }

    /** 物品->护盾类型条目：{ "item": "...", "types": [...] } */
    public record ItemShieldTypeDef(String item, List<String> types) {
        static final Codec<ItemShieldTypeDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("item").forGetter(ItemShieldTypeDef::item),
                Codec.STRING.listOf().fieldOf("types").forGetter(ItemShieldTypeDef::types)
        ).apply(inst, ItemShieldTypeDef::new));
    }

    /** 属性定义条目：{ "name": "...", "combine": "...", "group": "..." } */
    public record AttributeEntry(String name, String combine, String group) {
        static final Codec<AttributeEntry> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("name").forGetter(AttributeEntry::name),
                Codec.STRING.fieldOf("combine").forGetter(AttributeEntry::combine),
                Codec.STRING.optionalFieldOf("group", "").forGetter(AttributeEntry::group)
        ).apply(inst, AttributeEntry::new));
    }

    /** 属性定义集合条目：{ "attributes": [...] }，多个文件条目合并加载 */
    public record AttributeDefs(List<AttributeEntry> attributes) {
        static final Codec<AttributeDefs> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                AttributeEntry.CODEC.listOf().fieldOf("attributes").forGetter(AttributeDefs::attributes)
        ).apply(inst, AttributeDefs::new));
    }

    /**
     * 禁用/依赖条目：{ "item": "...", "disables": [...], "dependsOn": [...], "disablesCategories": [...], "dependsOnAll": [[...],[...]] }
     * disables          -- 互斥：装备 item 时，列表中已装备的目标被禁用（双方同时装备时）
     * dependsOn         -- OR 依赖：装备 item 需要列表中"任意一个"依赖已装备且未被禁用
     * disablesCategories-- 类别禁用：装备 item 时，整个类别（如 shields）的物品全部被禁用
     * dependsOnAll      -- AND 依赖（OR 组）：外层列表 = 必须全部满足的组，每组内"任意一个"满足即可；
     *                      组内元素支持物品 id 或类别引用 "category:xxx"（如 category:construct_final）
     */
    public record ItemDependencyDef(String item, List<String> disables, List<String> dependsOn,
                                    List<String> disablesCategories, List<List<String>> dependsOnAll) {
        static final Codec<ItemDependencyDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("item").forGetter(ItemDependencyDef::item),
                Codec.STRING.listOf().optionalFieldOf("disables", List.of()).forGetter(ItemDependencyDef::disables),
                Codec.STRING.listOf().optionalFieldOf("dependsOn", List.of()).forGetter(ItemDependencyDef::dependsOn),
                Codec.STRING.listOf().optionalFieldOf("disablesCategories", List.of()).forGetter(ItemDependencyDef::disablesCategories),
                Codec.STRING.listOf().listOf().optionalFieldOf("dependsOnAll", List.of()).forGetter(ItemDependencyDef::dependsOnAll)
        ).apply(inst, ItemDependencyDef::new));
    }

    /**
     * 模块树条目：{ "category": "...", "tiers": [[一阶...],[二阶...],[终阶...]] }
     * category -- 树所属类别（如 construct 构造体类）
     * tiers    -- 按阶数排列的模块分组（每层内为并列/抉择模块），最后一层为该树的终阶模块
     */
    public record ModuleTreeDef(String category, List<List<String>> tiers) {
        public ModuleTreeDef {
            tiers = tiers == null ? null : DefinitionIndex.freezeLists(tiers);
        }

        static final Codec<ModuleTreeDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.optionalFieldOf("category", "").forGetter(ModuleTreeDef::category),
                Codec.STRING.listOf().listOf().optionalFieldOf("tiers", List.of()).forGetter(ModuleTreeDef::tiers)
        ).apply(inst, ModuleTreeDef::new));
    }

    /** 升级路径条目：{ "base": "...", "upgrades": [...] }，条目 id = 基础物品路径 */
    public record UpgradePathDef(String base, List<String> upgrades) {
        static final Codec<UpgradePathDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("base").forGetter(UpgradePathDef::base),
                Codec.STRING.listOf().fieldOf("upgrades").forGetter(UpgradePathDef::upgrades)
        ).apply(inst, UpgradePathDef::new));
    }

    /**
     * 工具提示参数条目：
     * type 取值：
     *   value        -- 直接使用配置值（保留 int/double 类型）
     *   percentInt   -- 配置值×100 取整（%d 或 %s 显示）
     *   percent      -- 配置值×100（double）
     *   seconds      -- 配置值÷20（double）
     *   absPercentInt-- |配置值|×100 取整
     *   minusOnePercentInt -- (配置值-1)×100 取整
     *   literal      -- 固定数值（取整为 int）
     *   text         -- 固定字符串
     */
    public record TooltipParam(String type, String source, String text, Double literal) {
        static final Codec<TooltipParam> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("type").forGetter(TooltipParam::type),
                Codec.STRING.optionalFieldOf("source", "").forGetter(TooltipParam::source),
                Codec.STRING.optionalFieldOf("text", "").forGetter(TooltipParam::text),
                Codec.DOUBLE.optionalFieldOf("literal", 0.0).forGetter(TooltipParam::literal)
        ).apply(inst, TooltipParam::new));
    }

    /** 工具提示规则条目：{ "itemSet": "...", "titleKey": "...", "descKey": "...", "color": "...", "params": [...], "branches": [...] } */
    public record TooltipRuleDef(String itemSet, String titleKey, String descriptionKey, String color, List<TooltipParam> params, List<TooltipBranch> branches) {
        public TooltipRuleDef {
            params = List.copyOf(params);
            branches = List.copyOf(branches);
        }

        static final Codec<TooltipRuleDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("itemSet").forGetter(TooltipRuleDef::itemSet),
                Codec.STRING.fieldOf("titleKey").forGetter(TooltipRuleDef::titleKey),
                Codec.STRING.fieldOf("descKey").forGetter(TooltipRuleDef::descriptionKey),
                Codec.STRING.fieldOf("color").forGetter(TooltipRuleDef::color),
                TooltipParam.CODEC.listOf().optionalFieldOf("params", List.of()).forGetter(TooltipRuleDef::params),
                TooltipBranch.CODEC.listOf().optionalFieldOf("branches", List.of()).forGetter(TooltipRuleDef::branches)
        ).apply(inst, TooltipRuleDef::new));
    }

    /** 描述分支：物品机制参数（Config source 名）的覆盖值等于 value 时，描述改用该键（用于按转化方向等参数切换文案） */
    public record TooltipBranch(String paramName, double value, String descriptionKey) {
        static final Codec<TooltipBranch> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("param").forGetter(TooltipBranch::paramName),
                Codec.DOUBLE.fieldOf("value").forGetter(TooltipBranch::value),
                Codec.STRING.fieldOf("descKey").forGetter(TooltipBranch::descriptionKey)
        ).apply(inst, TooltipBranch::new));
    }

    /**
     * 特殊机制条目（路径定义 + 分类声明二合一）：
     * 条目 id（文件名）= 物品 id，文件内容 {"sets":[...]} 声明该物品所属的机制分类；
     * 内容可省略为 {}（仅声明特殊机制，不参与任何分类）。
     */
    public record SpecialMechanicDef(List<String> sets, boolean removed) {
        static final Codec<SpecialMechanicDef> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.listOf().optionalFieldOf("sets", List.of()).forGetter(SpecialMechanicDef::sets),
                Codec.BOOL.optionalFieldOf("removed", false).forGetter(SpecialMechanicDef::removed)
        ).apply(inst, SpecialMechanicDef::new));
    }

    // ===== 运行时覆盖层（绕过数据包验证：编辑写入独立 JSON，玩家手动「应用」生效） =====




    /** 机制参数覆盖值：数值 + 是否可叠加（false = 各物品独立比对取最大，true = 多物品求和） */
    public record ParamValue(double value, boolean stackable) {
        /** 全写形式 {"value":...,"stackable":...} */
        private static final Codec<ParamValue> RECORD_CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.DOUBLE.fieldOf("value").forGetter(ParamValue::value),
                Codec.BOOL.optionalFieldOf("stackable", true).forGetter(ParamValue::stackable)
        ).apply(inst, ParamValue::new));
        /** 双形式兼容：数据文件可写简写数值 {@code "shield_base": 6.0}，或全写 {@code {"value":6.0,"stackable":false}}；编码时按 stackable 选择形式 */
        public static final Codec<ParamValue> CODEC = Codec.either(
                Codec.DOUBLE.xmap(ParamValue::of, ParamValue::value),
                RECORD_CODEC)
                .xmap(e -> e.map(v -> v, v -> v),
                        v -> v.stackable()
                                ? com.mojang.datafixers.util.Either.<ParamValue, ParamValue>left(v)
                                : com.mojang.datafixers.util.Either.<ParamValue, ParamValue>right(v));
        public static ParamValue of(double value) { return new ParamValue(value, true); }
    }

    /** 特殊机制覆盖条目：removed=true 表示撤销声明。
     *  values：机制集合名 -> (参数键 -> ParamValue)，仅 UI 编辑产生；无覆盖的参数回退 Config 默认值（视为不可叠加）。
     *  同机制多物品合并：可叠加求和、不可叠加各自比对，最终值 = max(可叠加和, 最大的不可叠加项) */
    public record SpecialMechanicOverride(List<String> sets, boolean removed,
                                          Map<String, Map<String, ParamValue>> values) {
        public SpecialMechanicOverride {
            sets = List.copyOf(sets);
            values = values == null ? null : DefinitionIndex.freeze(values, Map::copyOf);
        }

        public SpecialMechanicOverride(List<String> sets, boolean removed) {
            this(sets, removed, Map.of());
        }
        public static SpecialMechanicOverride removedState() { return new SpecialMechanicOverride(List.of(), true, Map.of()); }
        public static SpecialMechanicOverride declared(List<String> sets) { return new SpecialMechanicOverride(sets, false, Map.of()); }
        public static SpecialMechanicOverride declared(List<String> sets, Map<String, Map<String, ParamValue>> values) {
            return new SpecialMechanicOverride(sets, false,
                    values == null ? Map.of() : Collections.unmodifiableMap(values));
        }
    }

    /** 护盾类型覆盖条目（UI 编辑产生）；护盾全部按实例生效，独占/兼容设置已取消。
     *  values：护盾类型 -> (参数键 -> 覆盖值)，仅 UI 编辑产生；护盾类型数值为"每物品实例独立"，
     *  不参与叠/单合并，无覆盖的参数回退 Config 默认值 */
    public record ShieldTypeOverride(List<String> types,
                                     Map<String, Map<String, Double>> values) {
        public ShieldTypeOverride {
            types = List.copyOf(types);
            values = values == null ? null : DefinitionIndex.freeze(values, Map::copyOf);
        }

    }

    /**
     * 统一物品定义（item_definitions 数据文件 + 覆写层 items 段共用模型），一个物品一条。
     * <ul>
     *   <li>mechanic / removed 为布尔（恒有确定值，不做 null 合并）；</li>
     *   <li>sets / shieldTypes 为列表（null = 未覆盖，保留下层值；非 null = 整体覆盖）；</li>
     *   <li>shieldValues / attributes 按参数键合并（null = 未覆盖）；</li>
     *   <li>values 按机制集合键整体替换（null = 未覆盖；编辑某机制集合时提交该集合完整参数组）。</li>
     * </ul>
     * mechanic 为显式声明（40 机制物品与 24 护盾物品是不相交集合，"条目存在"≠"机制声明"）。
     */
    public record ItemDefinition(Boolean mechanic, boolean removed,
                                 List<String> sets, List<String> shieldTypes,
                                 Map<String, ParamValue> shieldValues,
                                 Map<String, Map<String, ParamValue>> values,
                                 Map<String, ParamValue> attributes)
            implements DefinitionIndex.Definition<ParamValue, ItemDefinition> {
        public ItemDefinition {
            sets = sets == null ? null : List.copyOf(sets);
            shieldTypes = shieldTypes == null ? null : List.copyOf(shieldTypes);
            shieldValues = shieldValues == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(shieldValues));
            values = values == null ? null : DefinitionIndex.freeze(values,
                    map -> Collections.unmodifiableMap(new LinkedHashMap<>(map)));
            attributes = attributes == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        }

        static final Codec<ItemDefinition> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                nullable(Codec.BOOL, "mechanic").forGetter(i -> java.util.Optional.ofNullable(i.mechanic)),
                Codec.BOOL.optionalFieldOf("removed", false).forGetter(ItemDefinition::removed),
                nullable(Codec.STRING.listOf(), "sets").forGetter(i -> java.util.Optional.ofNullable(i.sets)),
                nullable(Codec.STRING.listOf(), "shieldTypes").forGetter(i -> java.util.Optional.ofNullable(i.shieldTypes)),
                nullable(Codec.unboundedMap(Codec.STRING, ParamValue.CODEC), "shieldValues").forGetter(i -> java.util.Optional.ofNullable(i.shieldValues)),
                nullable(Codec.unboundedMap(
                        Codec.STRING,
                        Codec.unboundedMap(Codec.STRING, ParamValue.CODEC)), "values").forGetter(i -> java.util.Optional.ofNullable(i.values)),
                nullable(Codec.unboundedMap(Codec.STRING, ParamValue.CODEC), "attributes").forGetter(i -> java.util.Optional.ofNullable(i.attributes))
        ).apply(inst, ItemDefinition::fromOptional));

        /**
         * nullable optional 字段：字段缺失 -> null（未覆盖语义），字段存在 -> 值。
         * DFU 不允许 DataResult 携带 null 中间态（RecordCodecBuilder ap 组合时 Optional.of(null) 直接 NPE），
         * 解码链用 Optional 承载"未覆盖"，经 fromOptional 构造时才落为 null。
         */
        private static <A> MapCodec<java.util.Optional<A>> nullable(Codec<A> codec, String name) {
            return codec.optionalFieldOf(name);
        }

        private static ItemDefinition fromOptional(java.util.Optional<Boolean> mechanic, boolean removed,
                                                   java.util.Optional<List<String>> sets, java.util.Optional<List<String>> shieldTypes,
                                                   java.util.Optional<Map<String, ParamValue>> shieldValues,
                                                   java.util.Optional<Map<String, Map<String, ParamValue>>> values,
                                                   java.util.Optional<Map<String, ParamValue>> attributes) {
            return new ItemDefinition(mechanic.orElse(null), removed, sets.orElse(null), shieldTypes.orElse(null),
                    shieldValues.orElse(null), values.orElse(null), attributes.orElse(null));
        }

        /** 全空定义（未覆盖任何字段） */
        public static ItemDefinition empty() {
            return new ItemDefinition(null, false, null, null, null, null, null);
        }

        /** UI 禁用态定义（removed=true，本模组对该物品无任何效果） */
        public static ItemDefinition removedState() {
            return new ItemDefinition(null, true, null, null, null, null, null);
        }

        /** 上层（base）与覆盖（ov）合并：标量/列表直接覆盖；shieldValues/attributes 按键合并；values 按机制集合键整体替换 */
        public static ItemDefinition merge(ItemDefinition base, ItemDefinition ov) {
            return DefinitionIndex.mergeDefinition(base, ov);
        }

        @Override
        public ItemDefinition create(Boolean mechanic, boolean removed, List<String> sets, List<String> shieldTypes,
                                     Map<String, ParamValue> shieldValues,
                                     Map<String, Map<String, ParamValue>> values,
                                     Map<String, ParamValue> attributes) {
            return new ItemDefinition(mechanic, removed, sets, shieldTypes, shieldValues, values, attributes);
        }
    }

    /** 统一物品定义文件：{ "items": { 物品id: ItemDefinition } }，一文件可含多物品 */
    public record ItemDefinitionsFile(Map<String, ItemDefinition> items) {
        static final Codec<ItemDefinitionsFile> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.unboundedMap(Codec.STRING, ItemDefinition.CODEC).optionalFieldOf("items", Map.of())
                        .forGetter(ItemDefinitionsFile::items)
        ).apply(inst, ItemDefinitionsFile::new));
    }

    private record ServerView(DefsSnapshot definitions, DefsOverrideIO.State overrides) {}

    private static volatile ServerView serverView = new ServerView(DefsSnapshot.EMPTY, new DefsOverrideIO.State());

    private static DefsSnapshot clientLocal = DefsSnapshot.EMPTY;
    private static ResourceManager clientLocalResources;

    private DefsManager() {}

    // ===== 服务端加载（forge 事件总线） =====
    @Mod.EventBusSubscriber(modid = gytrinket.MODID)
    public static class ReloadHandler {
        @SubscribeEvent
        public static void onAddReloadListeners(AddReloadListenerEvent event) {
            event.addListener(new SimplePreparableReloadListener<Void>() {
                @Override
                protected Void prepare(ResourceManager resourceManager, ProfilerFiller profilerFiller) {
                    return null;
                }

                @Override
                protected void apply(Void prepared, ResourceManager resourceManager, ProfilerFiller profilerFiller) {
                    loadFrom(resourceManager);
                }
            });
        }
    }

    /**
     * 从资源管理器读取全部定义类 JSON 并填充静态缓存，最后调用 {@link Config#applyDefs()}。
     * 服务端在数据包重载（/reload）时调用；客户端在首次查询时惰性调用。
     */
    private static synchronized boolean loadFrom(ResourceManager resourceManager) {
        if (resourceManager == null) return false;
        if (serverView.definitions().hasDefinitions() && resourceManager.listResources("gytrinket/item_sets",
                path -> path.getPath().endsWith(".json")).isEmpty()) {
            return false;
        }
        DefsSnapshot candidate;
        DefsOverrideIO.State overrides;
        try {
            overrides = DefsOverrideIO.load();
            candidate = DefsLoader.load(resourceManager, overrides.items, overrides.mechanics, overrides.shields);
        } catch (RuntimeException error) {
            gytrinket.LOGGER.error("定义加载失败，保留上一份定义快照", error);
            return false;
        }
        serverView = new ServerView(candidate, overrides);
        gytrinket.LOGGER.debug("Published definitions with {} item sets and {} item definitions",
                candidate.itemSets.size(), candidate.itemDefinitions.size());
        Config.applyDefs();
        return true;
    }

    static boolean itemOverrideOwnsMechanic(ItemDefinition def) {
        return def != null && (def.removed() || def.mechanic() != null);
    }

    static boolean itemOverrideOwnsShieldTypes(ItemDefinition def) {
        return def != null && (def.removed() || def.shieldTypes() != null);
    }

    /** 物品 id 规范化：无命名空间时补 gytrinket: */
    static String normalizeItemId(String id) {
        return id != null && !id.isEmpty() && !id.contains(":") ? gytrinket.MODID + ":" + id : id;
    }

    /** Local definitions supply fields that are absent from the Forge sync packet. */
    private static DefsSnapshot localClientDefs() {
        if (net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer() != null) {
            return serverView.definitions();
        }
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        ResourceManager resources = minecraft == null ? null : minecraft.getResourceManager();
        if (resources != null && resources != clientLocalResources) {
            clientLocalResources = resources;
            try {
                clientLocal = DefsLoader.load(resources, Map.of(), Map.of(), Map.of());
            } catch (RuntimeException error) {
                gytrinket.LOGGER.error("读取客户端本地定义失败", error);
            }
        }
        return clientLocal;
    }

    // ===== 查询（服务端与客户端共用，读静态缓存） =====

    public static Set<String> getItemSet(String setName) {
        return serverView.definitions().itemSets.getOrDefault(setName, Set.of());
    }

    public static Set<String> getEntitySet(String setName) {
        return serverView.definitions().entitySets.getOrDefault(setName, Set.of());
    }

    public static Map<String, Boolean> getShieldTypes() {
        return serverView.definitions().shieldTypes;
    }

    public static Map<String, List<String>> getItemShieldTypes() {
        return serverView.definitions().itemShieldTypes;
    }

    public static List<AttributeEntry> getAttributeDefs() {
        return serverView.definitions().attributeDefs;
    }

    public static Map<String, Set<String>> getDisableTargets() {
        return serverView.definitions().disableTargets;
    }

    public static Map<String, Set<String>> getDependencies() {
        return serverView.definitions().dependencies;
    }

    public static Map<String, Set<String>> getDisableCategories() {
        return serverView.definitions().disableCategories;
    }

    /** AND 依赖（OR 组）：物品 id -> 组列表，每组内 OR、组间 AND，组内元素可为 "category:xxx" 类别引用 */
    public static Map<String, List<List<String>>> getDependenciesAll() {
        return serverView.definitions().dependenciesAll;
    }

    /** 模块树：树 id -> 定义（含类别与分阶模块） */
    public static Map<String, ModuleTreeDef> getModuleTrees() {
        return serverView.definitions().moduleTrees;
    }

    /** 获取指定类别下所有模块树的终阶模块（最后一层的模块并集） */
    public static Set<String> getCategoryFinalModules(String category) {
        return serverView.definitions().finalModules.getOrDefault(category, Set.of());
    }

    public static Map<String, List<String>> getUpgradePaths() {
        return serverView.definitions().upgradePaths;
    }

    /** 获取已加载的工具提示规则 */
    public static List<TooltipRuleDef> getTooltipRules() {
        return serverView.definitions().tooltipRules;
    }

    // ===== 客户端查询（只读不可变快照，对齐 1.21.1 的不可变注册表 + 覆盖层合并语义） =====

    private static volatile DefsClientView clientView;

    static MechanicNames clientMechanicNames() {
        DefsClientView view = clientView;
        return view == null ? MechanicNames.EMPTY : view.names();
    }

    public static void clearClientView() {
        clientView = null;
    }

    /** 判断指定物品是否属于某个物品集合（客户端 tooltip 使用，快照优先） */
    public static boolean itemSetContains(String setName, String itemId) {
        DefsClientView view = clientView;
        if (view == null) return localClientDefs().itemSets.getOrDefault(setName, Set.of()).contains(itemId);
        if (view.base().explicitItemSets.getOrDefault(setName, Set.of()).contains(itemId)) return true;
        var override = view.smOverrides().get(itemId);
        if (override != null) return !override.removed() && override.sets().contains(setName);
        return view.effectiveSets().getOrDefault(itemId, List.of()).contains(setName);
    }

    /** 获取物品的护盾类型列表（客户端 tooltip 使用，覆盖层优先） */
    public static List<String> clientItemShieldTypes(String itemId) {
        DefsClientView view = clientView;
        ShieldTypeOverride override = view == null ? null : view.stOverrides().get(itemId);
        if (override != null) {
            return override.types();
        }
        DefsSnapshot base = view == null ? localClientDefs() : view.base();
        return base.itemShieldTypes.getOrDefault(itemId, List.of());
    }

    /** 客户端查询：物品级护盾类型覆盖条目（含独占集合），无覆盖返回 null */
    public static ShieldTypeOverride getClientShieldTypeOverride(String itemId) {
        DefsClientView view = clientView;
        return view == null ? null : view.stOverrides().get(itemId);
    }

    /**
     * 客户端：按物品解析护盾类型参数生效值（tooltip 描述用）。
     * 有物品级覆盖取覆盖值，否则回退 fallback（Config 默认值）——
     * 与服务端 {@link #resolveShieldTypeValueForItem} 语义一致，
     * 保证物品描述显示的数值与实际生效数值相同
     */
    public static double clientShieldTypeValueForItem(String itemId, String shieldType,
                                                      String paramKey, double fallback) {
        ShieldTypeOverride ov = getClientShieldTypeOverride(itemId);
        if (ov == null) return fallback;
        Map<String, Double> params = ov.values().get(shieldType);
        Double v = params == null ? null : params.get(paramKey);
        return v != null ? v : fallback;
    }

    /**
     * 客户端：按物品解析护盾实例基础参数生效值（tooltip 显示用）。
     * 查询顺序与服务端 {@link #resolveShieldParam} 的客户端可见层对齐：
     * UI 覆写（快照/同步层：getServerShieldTypeOverrides 的 items 统一结构转译段
     * + 旧护盾类型覆写段）→
     * 权威物品定义（ITEM_DEFINITIONS 静态缓存：单人下集成服务器已加载；
     * 联机客户端无数据包数据，该层自然为空跳过）→
     * 护盾类型定义默认值（{@link #clientShieldTypeParamDefault}，快照同步）→
     * fallback（调用方传入：ShieldValueDefs 静态默认），
     * 保证物品描述显示的数值与实际生效数值同源
     */
    public static double clientResolveShieldParam(String itemId, String shieldTypeName,
                                                  String paramKey, double fallback) {
        if (itemId == null) return fallback;
        // UI 覆写层：优先取声明类型组内的覆盖值，未命中再扫全部组（兼容旧段"任意类型组内同键参数"语义）
        ShieldTypeOverride ov = getClientShieldTypeOverride(itemId);
        if (ov != null && ov.values() != null) {
            Double v = null;
            if (shieldTypeName != null) {
                Map<String, Double> params = ov.values().get(shieldTypeName);
                v = params == null ? null : params.get(paramKey);
            }
            if (v == null) {
                for (Map<String, Double> params : ov.values().values()) {
                    Double cand = params.get(paramKey);
                    if (cand != null) {
                        v = cand;
                        break;
                    }
                }
            }
            if (v != null) return v;
        }
        // 权威物品定义层（item_definitions 数据文件的 shieldValues 段）
        ItemDefinition def = localClientDefs().itemDefinitions.get(itemId);
        if (def != null && !def.removed() && def.shieldValues() != null) {
            ParamValue pv = def.shieldValues().get(paramKey);
            if (pv != null) return pv.value();
        }
        // 护盾类型定义默认值层（shield_types/*.json 的 shieldValues 段）
        Double typeDefault = clientShieldTypeParamDefault(shieldTypeName, paramKey);
        if (typeDefault != null) return typeDefault;
        return fallback;
    }

    /** 客户端查询：物品的特殊机制覆盖条目（含机制集合与数值覆盖；无覆盖时返回 null） */
    public static SpecialMechanicOverride getClientSpecialMechanicOverride(String itemId) {
        DefsClientView view = clientView;
        return view == null ? null : view.smOverrides().get(itemId);
    }

    /**
     * 客户端：按物品解析特殊机制参数生效值（tooltip/客户端模拟用）。
     * 查询顺序与服务端的客户端可见层对齐：
     * UI 覆写（快照/同步层）→ 权威物品定义层（ITEM_DEFINITIONS 的 values 段，
     * 单人下集成服务器已加载；联机客户端无数据包数据，该层自然为空跳过）→ fallback，
     * 保证物品描述显示的数值与实际生效数值同源。
     */
    public static double clientResolveMechanicValueForItem(String itemId, String mechanicSet,
                                                           String paramKey, double fallback) {
        if (itemId == null) return fallback;
        SpecialMechanicOverride override = getClientSpecialMechanicOverride(itemId);
        Map<String, ParamValue> params = override != null && !override.removed() && override.values() != null
                ? override.values().get(mechanicSet) : null;
        // 一旦 UI 覆写了这组参数，组内省略的字段使用机制默认值，不能回退到物品数据包。
        if (params == null) params = clientMechanicParamDefaults(itemId, mechanicSet);
        ParamValue value = params.get(paramKey);
        return value != null ? value.value() : fallback;
    }

    /** 查询属性的组合方式（客户端 tooltip 格式化使用），未找到返回 null */
    public static AttributeType clientAttributeType(String attrName) {
        DefsClientView snap = clientView;
        List<AttributeEntry> defs = (snap == null ? localClientDefs() : snap.base()).attributeDefs;
        for (AttributeEntry e : defs) {
            if (e.name().equals(attrName)) {
                try {
                    return AttributeType.valueOf(e.combine());
                } catch (IllegalArgumentException ex) {
                    return null;
                }
            }
        }
        return null;
    }

    /** 读取工具提示规则（客户端 tooltip 使用） */
    public static List<TooltipRuleDef> clientTooltipRules() {
        DefsClientView view = clientView;
        return view == null ? localClientDefs().tooltipRules : view.tooltipRules();
    }

    // ===== 运行时覆盖层：编辑与生效 =====


    /** 编辑操作：更新特殊机制声明（写入统一 items 覆写 + 覆盖文件，立即重新加载生效，不重载数据包） */
    public static void updateSpecialMechanicOverride(MinecraftServer server, String itemId, boolean removed) {
        ItemDefinition base = getEffectiveDefinition(server, itemId);
        // 机制编辑仅改机制声明（removed=true 精确撤销机制 = mechanic:false，不误伤护盾定义）；其余字段保留既有
        ItemDefinition def = new ItemDefinition(removed ? Boolean.FALSE : Boolean.TRUE, false,
                removed ? null : List.of(),
                base != null ? base.shieldTypes() : null,
                base != null ? base.shieldValues() : null,
                base != null ? base.values() : null,
                base != null ? base.attributes() : null);
        var names = getServerMechanicNames();
        saveEdit(server, itemId, def, removed ? names.without(itemId) : names);
    }

    /** 物品当前生效的特殊机制集合（统一 items 覆写优先，其次旧段覆盖，最后数据驱动声明）。
     *  按物品 id 直接查它的机制声明（special_mechanics 路径定义），
     *  而非遍历 ITEM_SETS——避免把 item_sets 普通集合（如 primary_shield_amplification_items）误当机制 */
    public static List<String> getEffectiveSpecialMechanicSets(String itemId) {
        return new ArrayList<>(effectiveMechanicSets(itemId));
    }

    // 内部只读查询不复制列表，保留公开方法原有的可修改副本语义。
    private static List<String> effectiveMechanicSets(String itemId) {
        ItemDefinition item = serverView.overrides().items.get(itemId);
        if (item != null) {
            if (item.removed()) {
                return List.of();
            }
            if (item.mechanic() != null) {
                // mechanic 显式声明：true 时 sets 整体覆盖（null = 无分类），false 时无机制
                return item.mechanic() && item.sets() != null ? item.sets() : List.of();
            }
            // mechanic=null：部分定义不接管机制，落到旧逻辑
        }
        SpecialMechanicOverride ov = serverView.overrides().mechanics.get(itemId);
        if (ov != null) {
            return ov.removed() ? List.of() : ov.sets();
        }
        List<String> sets = serverView.definitions().specialMechanicSets.get(itemId);
        return sets == null ? List.of() : sets;
    }

    /**
     * 服务端：玩家是否装备了声明指定特殊机制集合的物品（覆盖层优先）。
     */
    public static boolean playerHasEquippedMechanic(MinecraftServer server, UUID playerUUID, String mechanicSet) {
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (stack.isEmpty()) continue;
            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (DisableSystem.isItemDisabled(playerUUID, itemId)) continue;
            if (effectiveMechanicSets(itemId).contains(mechanicSet)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 服务端：解析玩家某机制参数的生效数值（物品级覆盖 + 多物品合并）。
     * <p>
     * 遍历所有声明该机制集合且未被禁用的装备物品，每件贡献一份参数值（有 UI 覆盖取覆盖值，
     * 否则取 fallback = Config 默认值，未覆盖物品视为不可叠加）。合并规则：
     * 可叠加项求和，不可叠加项各自独立参与比对，最终值 = max(可叠加和, 最大的不可叠加项)。
     * 未装备声明物品时返回 fallback（机制判定由调用方的 playerHasEquippedMechanic 负责）。
     * server==null 时直接回退（客户端上下文防御）。
     */
    public static double resolveMechanicValue(MinecraftServer server, UUID playerUUID, String mechanicSet, String paramKey, double fallback) {
        return mechanicValues(server, playerUUID, mechanicSet).get(paramKey, fallback);
    }

    /** 一次结算只读取一次装备。每个命中物品保留一项，未配置的参数也按各自默认值参与合并。 */
    public static MechanicValues mechanicValues(MinecraftServer server, UUID playerUUID, String mechanicSet) {
        MechanicValues result = new MechanicValues();
        if (server == null) return result;
        PlayerStoreUtils.forEachEquipped(playerUUID, CuriosCompat.getServerPlayer(playerUUID), stack -> {
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (DisableSystem.isItemDisabled(playerUUID, id)) return;
            if (effectiveMechanicSets(id).contains(mechanicSet)) {
                result.add(effectiveMechanicValuesOf(id), mechanicSet);
            }
        });
        return result;
    }

    /** 物品级机制数值覆盖查询（统一 items 定义优先，旧段覆盖回退；供多物品合并管线取值） */
    private static Map<String, Map<String, ParamValue>> effectiveMechanicValuesOf(String itemId) {
        // 权威物品定义层（item_definitions 数据包 values 段 + UI 覆写，加载时已按机制集合整体合并）
        ItemDefinition def = serverView.definitions().itemDefinitions.get(itemId);
        if (def != null && !def.removed() && def.values() != null) {
            return def.values();
        }
        ItemDefinition item = serverView.overrides().items.get(itemId);
        if (item != null && !item.removed() && item.values() != null) {
            return item.values();
        }
        SpecialMechanicOverride ov = serverView.overrides().mechanics.get(itemId);
        return ov != null && !ov.removed() ? ov.values() : null;
    }

    /**
     * 服务端：枚举玩家装备的、声明指定特殊机制集合的物品（覆盖层优先）。
     * <p>
     * 跳过空栈与被禁用的物品；按物品种类去重——同一物品装备多件只算一个实例，
     * 实例粒度为物品种类而非装备件数。
     */
    public static List<ItemStack> getEquippedMechanicStacks(MinecraftServer server, UUID playerUUID, String mechanicSet) {
        List<ItemStack> result = new ArrayList<>();
        if (server == null || playerUUID == null) return result;
        Set<String> seen = new HashSet<>();
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (stack.isEmpty()) continue;
            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (DisableSystem.isItemDisabled(playerUUID, itemId)) continue;
            if (!seen.add(itemId)) continue;
            if (effectiveMechanicSets(itemId).contains(mechanicSet)) {
                result.add(stack);
            }
        }
        return result;
    }

    /**
     * 服务端：按物品实例解析特殊机制参数值（单物品直接查询，不跨物品合并）。
     * <p>
     * 实例化特殊机制（仿护盾类型）：每件提供该机制的物品独立触发、各用各的数值；
     * 查询顺序：统一物品定义（数据包 values 段 + UI 覆写）→ 旧段覆写 → fallback。
     * 数据文件可直接在物品的 {@code values.<机制集合>} 段声明参数。
     */
    public static double resolveMechanicValueForItem(MinecraftServer server, String itemId, String mechanicSet, String paramKey, double fallback) {
        if (server == null || itemId == null) return fallback;
        // 权威物品定义层（item_definitions 数据包 values 段 + UI 覆写）
        ItemDefinition item = serverView.definitions().itemDefinitions.get(itemId);
        if (item != null) {
            if (item.removed()) return fallback;
            Map<String, ParamValue> params = item.values() != null ? item.values().get(mechanicSet) : null;
            if (params != null) {
                ParamValue pv = params.get(paramKey);
                if (pv != null) return pv.value();
                return fallback;
            }
        }
        // 过渡期：统一 items 覆写条目（数据定义尚未加载时兜底）
        ItemDefinition own = serverView.overrides().items.get(itemId);
        if (own != null && !own.removed() && own.values() != null) {
            Map<String, ParamValue> params = own.values().get(mechanicSet);
            ParamValue pv = params == null ? null : params.get(paramKey);
            if (pv != null) return pv.value();
        }
        SpecialMechanicOverride ov = serverView.overrides().mechanics.get(itemId);
        if (ov == null || ov.removed()) return fallback;
        Map<String, ParamValue> params = ov.values().get(mechanicSet);
        ParamValue pv = params == null ? null : params.get(paramKey);
        return pv != null ? pv.value() : fallback;
    }

    /** 多物品机制参数合并结果：可叠加项求和、不可叠加项取最大值，最终取两者较大值。 */
    public static final class MechanicValues {
        private Map<String, ParamValue> first;
        private List<Map<String, ParamValue>> extra;

        /** 未装备任何有效提供者。只声明机制、没有覆写参数的物品仍然生效。 */
        public boolean isEmpty() {
            return first == null;
        }

        void add(Map<String, Map<String, ParamValue>> values, String mechanicSet) {
            Map<String, ParamValue> params = values == null ? null : values.get(mechanicSet);
            if (params == null) params = Map.of();
            if (first == null) {
                first = params;
            } else {
                if (extra == null) extra = new ArrayList<>(2);
                extra.add(params);
            }
        }

        /** 原始参数按来源逐件读取，供需先按物品触发条件分组再合并的机制使用。 */
        public void forEachProvider(Consumer<Map<String, ParamValue>> action) {
            if (first != null) action.accept(first);
            if (extra != null) extra.forEach(action);
        }

        public double get(String key, double fallback) {
            if (first == null) return fallback;
            double sum = 0;
            double best = Double.NEGATIVE_INFINITY;
            int count = extra == null ? 1 : 1 + extra.size();
            for (int i = 0; i < count; i++) {
                ParamValue param = (i == 0 ? first : extra.get(i - 1)).get(key);
                if (param != null && param.stackable()) {
                    sum += param.value();
                } else {
                    double value = param == null ? fallback : param.value();
                    if (value > best) best = value;
                }
            }
            return Math.max(sum, best);
        }
    }

    /** 拷贝物品既有的机制数值覆盖（旧段覆盖 → 统一 items 覆写 → 数据包定义合并结果，内层 map 深拷贝） */
    private static Map<String, Map<String, ParamValue>> copyExistingValues(String itemId) {
        Map<String, Map<String, ParamValue>> values = new LinkedHashMap<>();
        SpecialMechanicOverride existing = serverView.overrides().mechanics.get(itemId);
        if (existing != null && !existing.removed()) {
            for (var e : existing.values().entrySet()) {
                values.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
            }
        }
        ItemDefinition item = serverView.overrides().items.get(itemId);
        if (item != null && !item.removed() && item.values() != null) {
            for (var e : item.values().entrySet()) {
                values.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
            }
        }
        // 数据包 item_definitions 的 values 段：编辑某个机制集合时保留其他集合/参数的既有定义值
        ItemDefinition merged = serverView.definitions().itemDefinitions.get(itemId);
        if (merged != null && !merged.removed() && merged.values() != null) {
            for (var e : merged.values().entrySet()) {
                values.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
            }
        }
        return values;
    }

    /**
     * 物品当前生效的合并 ItemDefinition（编辑 API 的保留字段基线，过渡期转译查询）：
     * 优先 SERVER_ITEM_OVERRIDES 条目；否则从 SPECIAL_MECHANIC_SETS 数据驱动 + 旧段覆写 + 生效护盾类型合成。
     */
    private static ItemDefinition getEffectiveDefinition(MinecraftServer server, String itemId) {
        ItemDefinition own = serverView.overrides().items.get(itemId);
        if (own != null) {
            return own;
        }
        Boolean mechanic = null;
        List<String> sets = null;
        Map<String, Map<String, ParamValue>> values = null;
        List<String> declaredSets = serverView.definitions().specialMechanicSets.get(itemId);
        if (declaredSets != null) {
            mechanic = Boolean.TRUE;
            sets = declaredSets;
        }
        SpecialMechanicOverride smOv = serverView.overrides().mechanics.get(itemId);
        if (smOv != null) {
            if (smOv.removed()) {
                mechanic = Boolean.FALSE;
                sets = null;
            } else {
                mechanic = Boolean.TRUE;
                sets = smOv.sets();
                values = smOv.values().isEmpty() ? null : smOv.values();
            }
        }
        List<String> shieldTypes = null;
        Map<String, ParamValue> shieldValues = null;
        ShieldTypeOverride stOv = serverView.overrides().shields.get(itemId);
        if (stOv != null) {
            shieldTypes = stOv.types();
            if (!stOv.values().isEmpty()) {
                // 旧段 Double 结构拍平为统一 ParamValue 结构（护盾物品均单类型，无键冲突）
                shieldValues = new LinkedHashMap<>();
                for (var typeEntry : stOv.values().entrySet()) {
                    for (var pvEntry : typeEntry.getValue().entrySet()) {
                        shieldValues.put(pvEntry.getKey(), ParamValue.of(pvEntry.getValue()));
                    }
                }
            }
        } else {
            List<String> declared = serverView.definitions().itemShieldTypes.get(itemId);
            if (declared != null) {
                shieldTypes = declared;
            }
        }
        if (mechanic == null && sets == null && values == null && shieldTypes == null && shieldValues == null) {
            return null;
        }
        return new ItemDefinition(mechanic, false, sets, shieldTypes, shieldValues, values, null);
    }

    /**
     * 编辑操作：为物品添加/移除指定特殊机制（set）。
     * 添加 = 当前集合 ∪ {set}；移除 = 当前集合 − {set}，移除后为空则精确撤销机制声明（mechanic=false）。
     * 写入统一 items 覆写 + 覆盖文件后立即重新加载生效（不重载数据包）。
     */
    public static void updateSpecialMechanicSet(MinecraftServer server, String itemId, String mechanicSet, boolean remove) {
        ItemDefinition base = getEffectiveDefinition(server, itemId);
        List<String> current = new ArrayList<>(getEffectiveSpecialMechanicSets(itemId));
        // 保留该物品既有的机制数值覆盖（移除机制时同步删除对应数值）
        Map<String, Map<String, ParamValue>> values = copyExistingValues(itemId);
        List<String> updated = new ArrayList<>();
        if (remove) {
            for (String s : current) {
                if (!s.equals(mechanicSet)) {
                    updated.add(s);
                }
            }
            values.remove(mechanicSet);
        } else {
            updated.addAll(current);
            if (!updated.contains(mechanicSet)) {
                updated.add(mechanicSet);
            }
        }
        boolean declared = !remove || !updated.isEmpty();
        // 声明时 mechanic=true + sets 整体覆盖；全部移除时精确撤销 = mechanic:false（不误伤护盾定义）
        var names = getServerMechanicNames();
        saveEdit(server, itemId, new ItemDefinition(declared ? Boolean.TRUE : Boolean.FALSE, false,
                declared ? updated : null,
                base != null ? base.shieldTypes() : null,
                base != null ? base.shieldValues() : null,
                values,
                base != null ? base.attributes() : null), remove ? names.with(itemId, mechanicSet, "") : names);
    }

    /**
     * 编辑操作：更新物品某机制集合的数值覆盖（物品级数值，仅影响该物品）。
     * <p>
     * 目标物品必须已声明该机制集合（否则忽略）；空参数 map 表示清除该机制的数值覆盖（回退 Config 默认）。
     * stackables 与 params 平行（paramKey -> 是否可叠加），缺省视为可叠加。
     * 写入统一 items 覆写 + 覆盖文件后立即重新加载生效（不重载数据包）。
     */
    public static void updateSpecialMechanicValues(MinecraftServer server, String itemId, String mechanicSet, Map<String, Double> params, Map<String, Boolean> stackables) {
        editMechanic(server, itemId, mechanicSet, params == null ? Map.of() : params, stackables, null);
    }

    /** A name-only edit must not materialize an item definition or reset its parameters. */
    public static boolean editMechanic(MinecraftServer server, String itemId, String mechanicSet,
                                       Map<String, Double> params, Map<String, Boolean> stackables, String alias) {
        List<String> current = getEffectiveSpecialMechanicSets(itemId);
        if (!current.contains(mechanicSet)) {
            return false;
        }
        if (alias != null && !MechanicNames.valid(alias)) return false;
        var names = getServerMechanicNames().with(itemId, mechanicSet, alias);
        if (params == null) {
            if (alias == null || !DefsOverrideIO.save(currentEdits(), names)) return false;
            serverView.overrides().names = names;
            return true;
        }
        Map<String, Map<String, ParamValue>> values = copyExistingValues(itemId);
        if (params.isEmpty()) {
            values.remove(mechanicSet);
        } else {
            Map<String, ParamValue> paramValues = new LinkedHashMap<>();
            for (var e : params.entrySet()) {
                boolean stackable = stackables == null || stackables.getOrDefault(e.getKey(), Boolean.TRUE);
                if (e.getValue() == null || !MechanicValueDefs.validEdit(mechanicSet, e.getKey(), e.getValue())) {
                    return false;
                }
                if (EfficiencyEffects.SET.equals(mechanicSet) && EfficiencyEffects.TRIGGER.equals(e.getKey())) {
                    stackable = false;
                }
                paramValues.put(e.getKey(), new ParamValue(e.getValue(), stackable));
            }
            values.put(mechanicSet, paramValues);
        }
        ItemDefinition base = getEffectiveDefinition(server, itemId);
        return saveEdit(server, itemId, new ItemDefinition(Boolean.TRUE, false, current,
                base != null ? base.shieldTypes() : null,
                base != null ? base.shieldValues() : null,
                values,
                base != null ? base.attributes() : null), names);
    }

    /**
     * 编辑操作：更新物品护盾类型（写入统一 items 覆写 + 覆盖文件，立即重新加载生效，不重载数据包）。
     * 护盾全部按实例生效，独占/兼容设置已取消。
     * 既有的护盾数值覆盖被保留（拍平结构，无法按类型过滤时全保留）。
     */
    public static void updateShieldTypeOverride(MinecraftServer server, String itemId, List<String> types) {
        ItemDefinition base = getEffectiveDefinition(server, itemId);
        saveEdit(server, itemId, new ItemDefinition(
                base != null ? base.mechanic() : null,
                false,
                base != null ? base.sets() : null,
                new ArrayList<>(types),
                base != null ? base.shieldValues() : null,
                base != null ? base.values() : null,
                base != null ? base.attributes() : null), getServerMechanicNames());
    }

    /**
     * 编辑操作：更新物品某护盾类型的数值覆盖（物品级数值，仅影响该物品实例）。
     * <p>
     * 目标物品必须已声明该护盾类型（否则忽略）；空参数 map 表示清除该类型的数值覆盖（回退 Config 默认）。
     * 护盾类型数值不参与叠/单合并（每物品实例独立），因此无 stackables 参数。
     * shieldValues 按参数键拍平存储（护盾物品均单类型）；写入统一 items 覆写后立即重新加载生效。
     */
    public static void updateShieldTypeValues(MinecraftServer server, String itemId, String shieldType, Map<String, Double> params) {
        List<String> currentTypes = serverView.definitions().itemShieldTypes.getOrDefault(itemId, List.of());
        if (!currentTypes.contains(shieldType)) {
            return;
        }
        ItemDefinition existing = serverView.overrides().items.get(itemId);
        if ((params == null || params.isEmpty()) && (existing == null || existing.shieldValues() == null)) {
            return; // 清除数值且无护盾数值覆盖：无需处理
        }
        ItemDefinition base = getEffectiveDefinition(server, itemId);
        // shieldValues 按参数键拍平合并；params 为空表示清除该类型的全部数值覆盖（单类型现实）
        Map<String, ParamValue> shieldValues = base != null && base.shieldValues() != null
                ? new LinkedHashMap<>(base.shieldValues()) : new LinkedHashMap<>();
        if (params == null || params.isEmpty()) {
            shieldValues.clear();
        } else {
            for (var e : params.entrySet()) {
                shieldValues.put(e.getKey(), new ParamValue(e.getValue(), false));
            }
        }
        saveEdit(server, itemId, new ItemDefinition(
                base != null ? base.mechanic() : null,
                false,
                base != null ? base.sets() : null,
                base != null ? base.shieldTypes() : null,
                shieldValues.isEmpty() ? null : shieldValues,
                base != null ? base.values() : null,
                base != null ? base.attributes() : null), getServerMechanicNames());
    }

    // ======================== 物品属性编辑（统一 items 覆写，attributes 整体接管语义） ========================

    /**
     * 编辑操作：新增/更新物品属性（写入统一 items 覆写 + 覆盖文件，立即重新加载生效）。
     * <p>
     * 基线 = 当前生效属性（权威 + 覆写合并视图），整体写回覆写层（显式接管）；
     * 已有属性保留叠加设置，新增属性默认可叠加。权威属性物品由此获得覆写副本，
     * 后续删除操作能正确覆盖权威定义。
     */
    public static void updateItemAttribute(MinecraftServer server, String itemId, String attrName, double value) {
        Map<String, ParamValue> attrs = currentAttributeBaseline(itemId);
        ParamValue existing = attrs.get(attrName);
        attrs.put(attrName, new ParamValue(value, existing == null || existing.stackable()));
        writeItemAttributeOverride(server, itemId, attrs);
    }

    /**
     * 编辑操作：移除物品单条属性。剩余集（可为空）整体写回覆写层——
     * 显式空 map = 覆盖为无属性（权威属性也被删除）；属性本不存在时忽略。
     */
    public static void removeItemAttribute(MinecraftServer server, String itemId, String attrName) {
        Map<String, ParamValue> attrs = currentAttributeBaseline(itemId);
        if (attrs.remove(attrName) == null) {
            return;
        }
        writeItemAttributeOverride(server, itemId, attrs);
    }

    /**
     * 编辑操作：移除物品全部属性（UI 删除物品/清空属性）。
     * 写显式空接管（物品保留在配置列表、无属性行）；幂等。
     */
    public static void clearItemAttributes(MinecraftServer server, String itemId) {
        writeItemAttributeOverride(server, itemId, new LinkedHashMap<>());
    }

    /**
     * UI 删除物品（三态循环）：
     * <ul>
     * <li>当前为 UI 禁用态（覆写 removed=true）→ 移除覆写条目：有数据文件版本时回退数据文件效果，
     *     否则物品回到未注册状态</li>
     * <li>有数据文件版本（item_definitions 数据文件）→ 写 UI 禁用态（removed=true，本模组对该物品无任何效果）；
     *     禁用态经统一 items 合并派生链生效（机制声明/护盾类型从派生缓存移除，属性/参数查询全部短路）</li>
     * <li>无数据文件（仅 UI 覆写层）→ 真删除：整个移除覆写条目与旧段遗留覆盖，物品回到未注册状态</li>
     * </ul>
     */
    public static void deleteItemOverride(MinecraftServer server, String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return;
        }
        var override = serverView.overrides().items.get(itemId);
        boolean disable = (override == null || !override.removed())
                && serverView.definitions().itemDataPackDefinitions.containsKey(itemId);
        saveEdit(server, itemId, disable ? ItemDefinition.removedState() : null, getServerMechanicNames().without(itemId));
    }

    // Build a draft from the UI layer only. Never mutate published definitions before a successful write.
    private static Map<String, ItemDefinition> currentEdits() {
        var state = serverView.overrides();
        Map<String, ItemDefinition> edits = new LinkedHashMap<>();
        state.items.forEach((id, def) -> {
            if (state.itemsOwned.contains(id)) edits.put(id, def);
        });
        return edits;
    }

    private static boolean saveEdit(MinecraftServer server, String itemId, ItemDefinition replacement, MechanicNames names) {
        var edits = currentEdits();
        if (replacement == null) edits.remove(itemId);
        else edits.put(itemId, replacement);
        if (!DefsOverrideIO.save(edits, names)) return false;
        var previous = serverView;
        applyOverrides(server);
        return serverView != previous;
    }

    /** 移除物品的全部 UI 覆写痕迹：统一 items 条目 + 旧段遗留覆盖（机制/护盾类型），彻底回退到数据文件或未注册状态 */
    private static void removeItemOverrideEntry(String itemId) {
        serverView.overrides().items.remove(itemId);
        serverView.overrides().itemsOwned.remove(itemId);
        serverView.overrides().mechanics.remove(itemId);
        serverView.overrides().mechanicsOwned.remove(itemId);
        serverView.overrides().shields.remove(itemId);
        serverView.overrides().shieldsOwned.remove(itemId);
    }

    /** 物品当前是否为 UI 禁用态（覆写 removed=true；禁用态物品保留在配置列表中供再次删除回退） */
    public static boolean isUiDisabledItem(String itemId) {
        ItemDefinition override = serverView.overrides().items.get(itemId);
        return override != null && override.removed();
    }

    /** 全部 UI 禁用态物品 id（配置同步列表补充禁用态物品用） */
    public static Set<String> getUiDisabledItemIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (var e : serverView.overrides().items.entrySet()) {
            if (e.getValue().removed()) {
                ids.add(e.getKey());
            }
        }
        return ids;
    }

    /** 编辑操作：确保物品存在于配置列表（UI 添加物品；已声明属性时幂等忽略） */
    public static void ensureItemOverrideEntry(MinecraftServer server, String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return;
        }
        if (getEffectiveItemAttributes(itemId) != null) {
            return;
        }
        writeItemAttributeOverride(server, itemId, new LinkedHashMap<>());
    }

    /** 当前生效属性基线副本（权威 + 覆写合并视图，编辑操作起点） */
    private static Map<String, ParamValue> currentAttributeBaseline(String itemId) {
        Map<String, ParamValue> attrs = getEffectiveItemAttributes(itemId);
        return attrs != null ? new LinkedHashMap<>(attrs) : new LinkedHashMap<>();
    }

    /** 属性整体接管写回（其余字段保留既有定义，不误伤机制/护盾声明） */
    private static void writeItemAttributeOverride(MinecraftServer server, String itemId,
                                                   Map<String, ParamValue> attributes) {
        ItemDefinition base = getEffectiveDefinition(server, itemId);
        saveEdit(server, itemId, new ItemDefinition(
                base != null ? base.mechanic() : null,
                false,
                base != null ? base.sets() : null,
                base != null ? base.shieldTypes() : null,
                base != null ? base.shieldValues() : null,
                base != null ? base.values() : null,
                attributes), getServerMechanicNames());
    }

    /**
     * 服务端：解析某物品实例在指定护盾类型上的参数生效值（物品级覆盖，不跨物品合并）。
     * 统一 items 覆写优先：shieldValues 拍平结构按参数键查询（忽略类型分组）；
     * 未覆盖该参数时回退旧护盾类型覆写段，再回退 fallback（调用方传入 Config 默认值）。
     * server==null 时直接回退（客户端上下文防御）。
     */
    public static double resolveShieldTypeValueForItem(MinecraftServer server, String itemId, String shieldType, String paramKey, double fallback) {
        if (server == null || itemId == null) return fallback;
        ItemDefinition item = serverView.overrides().items.get(itemId);
        if (item != null && item.shieldValues() != null) {
            ParamValue pv = item.shieldValues().get(paramKey);
            if (pv != null) return pv.value();
        }
        ShieldTypeOverride ov = serverView.overrides().shields.get(itemId);
        if (ov == null) return fallback;
        Map<String, Double> params = ov.values().get(shieldType);
        if (params == null) return fallback;
        Double v = params.get(paramKey);
        return v == null ? fallback : v;
    }

    /**
     * 服务端：解析护盾实例参数（shield_base、shield_cooldown_time、shield_hit_cooldown_extend 等）。
     * <p>
     * 查询顺序：统一 items 覆写（SERVER_ITEM_OVERRIDES.shieldValues）→
     * 权威物品定义（ITEM_DEFINITIONS.shieldValues，JAR 数据与覆写合并结果）→
     * 护盾类型定义默认值（SHIELD_TYPE_PARAM_DEFAULTS，shield_types/*.json 的 shieldValues 段，
     * 物品未声明该键时采用类型级默认）→
     * 旧护盾类型覆写段（SERVER_SHIELD_TYPE_OVERRIDES，任意类型组内同键参数）→
     * fallback（调用方传入的玩家全局聚合值：无护盾类型物品基础属性全局生效的通道）。
     * <p>
     * server 为 null 时跳过覆写/权威层（静态缓存不可用），仅走类型默认值层（loadFrom 静态缓存）。
     */
    public static double resolveShieldParam(MinecraftServer server, String itemId, String shieldTypeName,
                                            String paramKey, double fallback) {
        if (itemId == null) return fallback;
        if (server != null) {
            ItemDefinition item = serverView.overrides().items.get(itemId);
            if (item != null && !item.removed() && item.shieldValues() != null) {
                ParamValue pv = item.shieldValues().get(paramKey);
                if (pv != null) return pv.value();
            }
            ItemDefinition def = serverView.definitions().itemDefinitions.get(itemId);
            if (def != null && !def.removed() && def.shieldValues() != null) {
                ParamValue pv = def.shieldValues().get(paramKey);
                if (pv != null) return pv.value();
            }
        }
        if (shieldTypeName != null) {
            Map<String, ParamValue> typeDefaults = serverView.definitions().shieldTypeParamDefaults.get(shieldTypeName);
            if (typeDefaults != null) {
                ParamValue pv = typeDefaults.get(paramKey);
                if (pv != null) return pv.value();
            }
        }
        if (server != null) {
            ShieldTypeOverride ov = serverView.overrides().shields.get(itemId);
            if (ov != null) {
                for (Map<String, Double> params : ov.values().values()) {
                    Double v = params.get(paramKey);
                    if (v != null) return v;
                }
            }
        }
        return fallback;
    }

    /**
     * 服务端：物品当前生效的属性贡献（属性聚合管线数据源）。
     * <p>
     * 查询顺序与 {@link #resolveShieldParam} 一致：统一 items 覆写
     * （SERVER_ITEM_OVERRIDES.attributes）→ 权威物品定义
     * （ITEM_DEFINITIONS.attributes，JAR 数据）。覆写 attributes 非 null
     * 即整体接管（<b>显式空 map = 覆盖为无属性</b>，支持 UI 删除权威属性）；
     * 条目被撤销（removed）或未声明 attributes 时回退权威；均无则返回 null
     * （该物品无属性贡献）。
     */
    public static Map<String, ParamValue> getEffectiveItemAttributes(String itemId) {
        if (itemId == null) return null;
        ItemDefinition item = serverView.overrides().items.get(itemId);
        if (item != null && !item.removed() && item.attributes() != null) {
            return item.attributes();
        }
        ItemDefinition def = serverView.definitions().itemDefinitions.get(itemId);
        if (def != null && !def.removed() && def.attributes() != null) {
            return def.attributes();
        }
        return null;
    }

    /**
     * 服务端：枚举声明了物品属性的物品 id（配置同步物品列表的属性来源）。
     * <p>
     * 覆写层 attributes 非 null（含显式空接管）∪ 权威定义 attributes 非 null，
     * 均排除 removed 撤销条目。
     */
    public static Set<String> getEffectiveItemAttributeItemIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (var e : serverView.overrides().items.entrySet()) {
            if (!e.getValue().removed() && e.getValue().attributes() != null) {
                ids.add(e.getKey());
            }
        }
        for (var e : serverView.definitions().itemDefinitions.entrySet()) {
            if (!e.getValue().removed() && e.getValue().attributes() != null) {
                ids.add(e.getKey());
            }
        }
        return ids;
    }

    /**
     * 服务端：收集全部有属性物品的当前生效属性（登录/编辑后经 ConfigDefsSyncMessage 下发客户端）。
     * 复用 {@link #getEffectiveItemAttributeItemIds()} + {@link #getEffectiveItemAttributes(String)}
     * （覆写层 → 权威定义），ParamValue 提取为纯数值。
     */
    public static Map<String, Map<String, Double>> collectEffectiveItemAttributes() {
        Map<String, Map<String, Double>> result = new LinkedHashMap<>();
        for (String itemId : getEffectiveItemAttributeItemIds()) {
            Map<String, ParamValue> attrs = getEffectiveItemAttributes(itemId);
            if (attrs == null || attrs.isEmpty()) {
                continue;
            }
            Map<String, Double> values = new LinkedHashMap<>();
            attrs.forEach((name, pv) -> values.put(name, pv.value()));
            if (!values.isEmpty()) {
                result.put(itemId, values);
            }
        }
        return result;
    }

    /**
     * 客户端：物品当前生效的属性（权威 item_definitions attributes 段，仅本地数据兜底）。
     * <p>
     * 1.20.1 无数据包 registry 网络同步，客户端经 {@link #localClientDefs()} 惰性加载
     * 本地 JAR/资源包数据，服务端运行时覆写层对客户端不可见；权威属性以
     * ConfigDefsSyncMessage 下发为准，此方法仅在静态表未同步时兜底。
     * 过滤 removed 撤销与未声明/空 attributes 的条目。
     */
    public static Map<String, Double> clientEffectiveItemAttributes(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return Map.of();
        }
        ItemDefinition def = localClientDefs().itemDefinitions.get(itemId);
        if (def == null || def.removed() || def.attributes() == null || def.attributes().isEmpty()) {
            return Map.of();
        }
        Map<String, Double> result = new LinkedHashMap<>();
        def.attributes().forEach((name, pv) -> result.put(name, pv.value()));
        return result;
    }

    /** 应用运行时覆盖：读取覆盖文件 -> 重新加载定义（含覆盖合并）-> 触发 Config.applyDefs 及各子系统刷新（编辑后立即调用） */
    public static void applyOverrides(MinecraftServer server) {
        if (!loadFrom(server.getResourceManager())) return;
        // 清理孤儿禁用态：物品曾被 UI 禁用，但数据文件已不再定义该物品（禁用失去基线意义），
        // 移除条目使 UI 直接不显示（等价于对该物品执行一次「已禁用态再删除」的回退动作）
        pruneOrphanDisabledOverrides();
    }

    /** 清理孤儿禁用态条目（removed=true 且数据文件无定义）：仅禁用态会孤立（UI 自建物品无数据文件但有实际定义，不会进入禁用态） */
    private static void pruneOrphanDisabledOverrides() {
        for (String itemId : new ArrayList<>(serverView.overrides().items.keySet())) {
            ItemDefinition override = serverView.overrides().items.get(itemId);
            if (override != null && override.removed() && !serverView.definitions().itemDataPackDefinitions.containsKey(itemId)) {
                removeItemOverrideEntry(itemId);
            }
        }
    }

    /** 重置运行时覆盖：清空内存覆盖 + 删除覆盖文件，恢复数据包默认定义（「恢复默认」按钮使用） */
    public static void resetOverrides(MinecraftServer server) {
        try {
            Files.deleteIfExists(DefsOverrideIO.uiFile());
        } catch (Exception e) {
            gytrinket.LOGGER.error("删除定义覆盖文件失败", e);
            return;
        }
        applyOverrides(server);
    }

    /** 获取所有声明为特殊机制的物品 id（special_mechanics 文件夹声明并集） */
    public static Set<String> getSpecialMechanicItems() {
        return serverView.definitions().specialMechanicItems;
    }

    // ===== 客户端查询（只读不可变快照） =====

    /** 客户端查询：物品是否声明为特殊机制（覆盖层优先） */
    public static boolean clientIsSpecialMechanic(String itemId) {
        DefsClientView view = clientView;
        if (view == null) return localClientDefs().specialMechanicItems.contains(itemId);
        SpecialMechanicOverride override = view.smOverrides().get(itemId);
        return override == null ? view.specialMechanicItems().contains(itemId) : !override.removed();
    }

    /** 客户端查询：物品当前生效的特殊机制集合（覆盖层优先，其次服务端同步的生效集合） */
    public static List<String> clientSpecialMechanicSets(String itemId) {
        return List.copyOf(clientMechanicSetsView(itemId));
    }

    private static List<String> clientMechanicSetsView(String itemId) {
        DefsClientView view = clientView;
        if (view == null) return localClientDefs().specialMechanicSets.getOrDefault(itemId, List.of());
        SpecialMechanicOverride override = view.smOverrides().get(itemId);
        if (override != null) return override.removed() ? List.of() : override.sets();
        return view.effectiveSets().getOrDefault(itemId, List.of());
    }

    /** 客户端查询：所有可选的特殊机制集合名（覆盖层优先合并） */
    public static List<String> clientAllMechanicSets() {
        DefsClientView view = clientView;
        Set<String> sets = new LinkedHashSet<>();
        if (view == null) {
            DefsSnapshot local = localClientDefs();
            sets.addAll(local.dataPackMechanicSets);
            local.specialMechanicSets.values().forEach(sets::addAll);
        } else {
            sets.addAll(view.dataPackSets());
            view.effectiveSets().forEach((id, active) -> {
                if (!view.smOverrides().containsKey(id)) sets.addAll(active);
            });
            for (SpecialMechanicOverride override : view.smOverrides().values()) {
                if (!override.removed()) sets.addAll(override.sets());
            }
        }
        return new ArrayList<>(sets);
    }

    /** 客户端查询：机制集合显示名（tooltip_rules titleKey 翻译；无条目则回退：去掉 _items 后缀按集合名翻译，再回退原集合名） */
    public static String clientMechanicDisplayName(String mechanicSet) {
        if (mechanicSet == null || mechanicSet.isEmpty()) {
            return mechanicSet;
        }
        List<TooltipRuleDef> rules = clientTooltipRules();
        TooltipRuleDef matched = null;
        for (TooltipRuleDef rule : rules) {
            if (mechanicSet.equals(rule.itemSet()) && rule.titleKey() != null && !rule.titleKey().isEmpty()) {
                matched = rule;
                break;
            }
        }
        if (matched != null) {
            return translateMechanicTitle(matched.titleKey());
        }
        // 回退1：去掉 _items 后缀按集合名翻译（如 journey_module_items → tooltip.gytrinket.journey_module）
        String base = mechanicSet.endsWith("_items")
                ? mechanicSet.substring(0, mechanicSet.length() - "_items".length()) : mechanicSet;
        String key = "tooltip.gytrinket." + base;
        String translated = net.minecraft.network.chat.Component.translatable(key).getString();
        if (!translated.equals(key)) {
            return translated;
        }
        // 回退2：集合名含 _required 时再尝试去掉（如 pursuit_array_required_items → tooltip.gytrinket.pursuit_array）
        if (base.endsWith("_required")) {
            String base2 = base.substring(0, base.length() - "_required".length());
            String key2 = "tooltip.gytrinket." + base2;
            String t2 = net.minecraft.network.chat.Component.translatable(key2).getString();
            if (!t2.equals(key2)) {
                return t2;
            }
        }
        return mechanicSet;
    }

    /** 翻译机制标题键（tooltip.gytrinket.<titleKey>，缺翻译时回退原键名） */
    private static String translateMechanicTitle(String titleKey) {
        String key = "tooltip.gytrinket." + titleKey;
        String translated = net.minecraft.network.chat.Component.translatable(key).getString();
        return translated.equals(key) ? titleKey : translated;
    }

    /** 客户端查询：物品声明为特殊机制时的机制名称列表 */
    public static List<String> clientSpecialMechanicNames(String itemId) {
        List<String> sets = clientSpecialMechanicSets(itemId);
        if (sets.isEmpty()) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (String set : sets) {
            names.add(clientMechanicDisplayName(set));
        }
        return names;
    }

    /**
     * 客户端：解析机制数值参数的物品级覆盖值（与服务端 resolveMechanicValue 语义一致）。
     * 遍历本地装备物品逐件合并——可叠加求和、不可叠加比对取最大；未覆盖物品按
     * fallback（Config 默认）不可叠加参与。player 为 null 或未装备时返回 fallback。
     * 客户端机制声明读快照（clientSpecialMechanicSets），数值读客户端覆盖层。
     */
    public static double clientResolveMechanicValue(Player player, String mechanicSet, String paramKey, double fallback) {
        return player == null ? fallback : clientMechanicValues(player, mechanicSet).get(paramKey, fallback);
    }

    /** 同一阵列的多个参数可用一次装备遍历获取，调用方按各自的默认值读取。 */
    public static DefsManager.MechanicValues clientMechanicValues(Player player, String mechanicSet) {
        UUID uuid = player.getUUID();
        MechanicValues result = new MechanicValues();
        PlayerStoreUtils.forEachEquipped(uuid, player, stack -> {
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (DisableSystem.isItemDisabled(uuid, id)) return;
            if (clientMechanicSetsView(id).contains(mechanicSet)) {
                result.add(clientEffectiveMechanicValues(id), mechanicSet);
            }
        });
        return result;
    }

    /** 物品原始的数据包参数，保留叠加标记。专用服务器的客户端从同步快照读取。 */
    public static Map<String, ParamValue> clientMechanicParamDefaults(String itemId, String mechanicSet) {
        if (itemId == null) return Map.of();
        var base = clientBaseMechanicValues(itemId);
        return base == null ? Map.of() : base.getOrDefault(mechanicSet, Map.of());
    }

    /** 包含 UI 对该机制整组覆写的生效参数。 */
    public static Map<String, ParamValue> clientMechanicParamsForItem(String itemId, String mechanicSet) {
        if (itemId == null) return Map.of();
        var values = clientEffectiveMechanicValues(itemId);
        return values == null ? Map.of() : values.getOrDefault(mechanicSet, Map.of());
    }

    private static Map<String, Map<String, ParamValue>> clientBaseMechanicValues(String itemId) {
        DefsClientView view = clientView;
        if (view != null) return view.itemMechanicValues().get(itemId);
        ItemDefinition definition = localClientDefs().itemDefinitions.get(itemId);
        return definition != null && !definition.removed() ? definition.values() : null;
    }

    /** 客户端机制数值来源：同步快照/本地定义 + UI 覆写按机制整体覆盖。 */
    private static Map<String, Map<String, ParamValue>> clientEffectiveMechanicValues(String itemId) {
        SpecialMechanicOverride override = getClientSpecialMechanicOverride(itemId);
        var base = clientBaseMechanicValues(itemId);
        if (override == null || override.removed() || override.values() == null || override.values().isEmpty()) return base;
        if (base == null || base.isEmpty()) return override.values();
        Map<String, Map<String, ParamValue>> merged = new LinkedHashMap<>(base);
        merged.putAll(override.values());
        return merged;
    }

    /** 客户端查询：护盾类型名 -> 是否兼容（shield_types 定义） */
    public static Map<String, Boolean> clientShieldTypes() {
        DefsClientView view = clientView;
        return new HashMap<>(view == null ? localClientDefs().shieldTypes : view.shieldTypes());
    }

    /**
     * 客户端查询：护盾类型基础参数默认值（shield_types/*.json 的 shieldValues 段）。
     * 快照优先（服务端同步），未同步时回退本地静态缓存（集成服务器/单人直读数据包）。
     * 返回 null 表示该类型未定义此参数（调用方回退 ParamDef 默认值）。
     */
    public static Double clientShieldTypeParamDefault(String typeName, String paramKey) {
        if (typeName == null || paramKey == null) return null;
        DefsClientView snap = clientView;
        if (snap != null) {
            Map<String, Double> values = snap.shieldTypeParamDefaults().get(typeName);
            return values != null ? values.get(paramKey) : null;
        }
        Map<String, ParamValue> values = localClientDefs().shieldTypeParamDefaults.get(typeName);
        return values != null && values.containsKey(paramKey) ? values.get(paramKey).value() : null;
    }

    /** Publish all fields from one server packet and keep server definitions independent. */
    public static void applyClientSync(Map<String, Boolean> shieldTypes,
                                       List<String> specialMechanicItems,
                                       Map<String, List<String>> itemToSets,
                                       List<TooltipRuleDef> tooltipRules,
                                       Map<String, SpecialMechanicOverride> smOverrides,
                                       Map<String, ShieldTypeOverride> stOverrides,
                                       Map<String, Map<String, Double>> typeParamDefaults,
                                       Map<String, Map<String, Map<String, ParamValue>>> itemMechanicValues) {
        applyClientSync(shieldTypes, specialMechanicItems, itemToSets, tooltipRules, smOverrides,
                stOverrides, typeParamDefaults, itemMechanicValues, List.of(), MechanicNames.EMPTY);
    }

    public static void applyClientSync(Map<String, Boolean> shieldTypes,
                                       List<String> specialMechanicItems,
                                       Map<String, List<String>> itemToSets,
                                       List<TooltipRuleDef> tooltipRules,
                                       Map<String, SpecialMechanicOverride> smOverrides,
                                       Map<String, ShieldTypeOverride> stOverrides,
                                       Map<String, Map<String, Double>> typeParamDefaults,
                                       Map<String, Map<String, Map<String, ParamValue>>> itemMechanicValues,
                                       List<String> dataPackSets, MechanicNames names) {
        clientView = new DefsClientView(Map.copyOf(shieldTypes), Set.copyOf(specialMechanicItems),
                DefinitionIndex.freeze(itemToSets, List::copyOf), List.copyOf(tooltipRules),
                Map.copyOf(smOverrides), Map.copyOf(stOverrides), DefinitionIndex.freeze(typeParamDefaults, Map::copyOf),
                DefinitionIndex.freeze(itemMechanicValues, values -> DefinitionIndex.freeze(values, Map::copyOf)),
                List.copyOf(dataPackSets), names, localClientDefs());
    }

    // ===== 服务端查询（供同步到客户端） =====

    public static Map<String, Boolean> getServerShieldTypes() {
        return serverView.definitions().shieldTypes;
    }

    /** 服务端查询：护盾类型基础参数默认值（转 Double 形式，供网络同步到客户端显示） */
    public static Map<String, Map<String, Double>> getServerShieldTypeParamDefaultDoubles() {
        Map<String, Map<String, Double>> result = new HashMap<>();
        for (var e : serverView.definitions().shieldTypeParamDefaults.entrySet()) {
            Map<String, Double> values = new HashMap<>();
            for (var p : e.getValue().entrySet()) {
                values.put(p.getKey(), p.getValue().value());
            }
            result.put(e.getKey(), values);
        }
        return result;
    }

    public static List<String> getServerSpecialMechanicItems() {
        return new ArrayList<>(serverView.definitions().specialMechanicItems);
    }

    public static List<String> getServerDataPackMechanicSets() {
        return serverView.definitions().dataPackMechanicSets;
    }

    public static Map<String, List<String>> getServerAllEffectiveSets() {
        Map<String, List<String>> map = new HashMap<>();
        for (String itemId : serverView.definitions().specialMechanicItems) {
            map.put(itemId, getEffectiveSpecialMechanicSets(itemId));
        }
        return map;
    }

    public static List<TooltipRuleDef> getServerTooltipRules() {
        return serverView.definitions().tooltipRules;
    }

    /**
     * 服务端：导出客户端的机制参数基线。UI 物品级覆写通过独立字段同步，不能混进重置用的默认值。
     * 供 {@code ConfigDefsSyncMessage} 同步到专用服务器客户端显示。
     */
    public static Map<String, Map<String, Map<String, ParamValue>>> getServerItemMechanicValues() {
        Map<String, Map<String, Map<String, ParamValue>>> result = new LinkedHashMap<>();
        var view = serverView;
        for (var e : view.definitions().itemDefinitions.entrySet()) {
            ItemDefinition override = view.overrides().items.get(e.getKey());
            // 未显式接管机制的条目不会通过 smOverrides 下发，仍需使用合并后的值。
            ItemDefinition def = override != null && Boolean.TRUE.equals(override.mechanic())
                    ? view.definitions().itemDataPackDefinitions.get(e.getKey()) : e.getValue();
            if (def != null && !def.removed() && def.values() != null && !def.values().isEmpty()) {
                result.put(e.getKey(), def.values());
            }
        }
        return result;
    }

    /**
     * 服务端：获取当前覆盖数据（供同步到客户端，过渡期将 items 统一结构转译回旧分段结构）。
     * items 条目优先（mechanic 非 null 才产生条目）；旧分段条目仅在未被 items 字段级接管时补充。
     */
    public static Map<String, SpecialMechanicOverride> getServerSpecialMechanicOverrides() {
        Map<String, SpecialMechanicOverride> result = new LinkedHashMap<>();
        for (var e : serverView.overrides().items.entrySet()) {
            ItemDefinition def = e.getValue();
            if (def.mechanic() == null) continue;
            if (def.mechanic()) {
                result.put(e.getKey(), SpecialMechanicOverride.declared(
                        def.sets() != null ? def.sets() : List.of(), def.values()));
            } else {
                result.put(e.getKey(), SpecialMechanicOverride.removedState());
            }
        }
        for (var e : serverView.overrides().mechanics.entrySet()) {
            if (!result.containsKey(e.getKey()) && !itemOverrideOwnsMechanic(serverView.overrides().items.get(e.getKey()))) {
                result.put(e.getKey(), e.getValue());
            }
        }
        return result;
    }

    /**
     * 服务端：获取当前覆盖数据（供同步到客户端，过渡期将 items 统一结构转译回旧分段结构）。
     * items 条目仅 shieldTypes 非 null 才产生条目（多实例语义已取代兼容设置）；
     * shieldValues（ParamValue 拍平）按声明类型回填为 Double 分组结构。
     */
    public static Map<String, ShieldTypeOverride> getServerShieldTypeOverrides() {
        Map<String, ShieldTypeOverride> result = new LinkedHashMap<>();
        for (var e : serverView.overrides().items.entrySet()) {
            ItemDefinition def = e.getValue();
            if (def.shieldTypes() == null) continue;
            Map<String, Map<String, Double>> values = new LinkedHashMap<>();
            if (def.shieldValues() != null) {
                Map<String, Double> flat = new LinkedHashMap<>();
                for (var pv : def.shieldValues().entrySet()) {
                    flat.put(pv.getKey(), pv.getValue().value());
                }
                for (String type : def.shieldTypes()) {
                    values.put(type, flat);
                }
            }
            result.put(e.getKey(), new ShieldTypeOverride(new ArrayList<>(def.shieldTypes()), values));
        }
        for (var e : serverView.overrides().shields.entrySet()) {
            if (!result.containsKey(e.getKey()) && !itemOverrideOwnsShieldTypes(serverView.overrides().items.get(e.getKey()))) {
                result.put(e.getKey(), e.getValue());
            }
        }
        return result;
    }

    /** 统一物品级覆盖的只读视图（p5 阶段 AttributeManager / 护盾多实例接线使用） */
    public static Map<String, ItemDefinition> getItemDefinitions() {
        return serverView.overrides().items;
    }
}
