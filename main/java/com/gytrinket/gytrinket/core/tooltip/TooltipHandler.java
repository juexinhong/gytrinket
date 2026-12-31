package com.gytrinket.gytrinket.core.tooltip;

import com.gytrinket.gytrinket.client.ClientItemAttributes;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.AttributeDefinition;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.attribute.AttributeType;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.defs.ShieldValueDefs;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.concurrent.ConcurrentHashMap;
import java.util.List;

/**
 * 物品 tooltip 处理器（纯客户端：引用 Screen/Minecraft 客户端类，专用服务器不加载）
 */
@EventBusSubscriber(modid = "gytrinket", bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public class TooltipHandler {

    private static final String TOOLTIP_PREFIX = "tooltip.gytrinket.";

    // 配方搜索索引会在多个工作线程上读取 tooltip，发布完整的不可变规则列表。
    private record Matches(DefsManager.SpecialMechanicOverride override, List<TooltipConfig> rules) {}

    private static final class TooltipRules {
        final List<DefsManager.TooltipRuleDef> definitions;
        final List<TooltipConfig> rules;
        final ConcurrentHashMap<String, Matches> byItem = new ConcurrentHashMap<>();

        TooltipRules(List<DefsManager.TooltipRuleDef> definitions) {
            this.definitions = definitions;
            this.rules = definitions.stream().map(TooltipConfig::new).toList();
        }
    }

    private static volatile TooltipRules tooltipRules;

    private static List<TooltipConfig> matchedRules(String itemId) {
        var access = getClientRegistryAccess();
        var definitions = DefsManager.clientTooltipRules(access);
        if (definitions.isEmpty()) return List.of();
        TooltipRules snapshot = tooltipRules;
        if (snapshot == null || snapshot.definitions != definitions) {
            snapshot = new TooltipRules(definitions);
            tooltipRules = snapshot;
        }
        var override = DefsManager.getClientSpecialMechanicOverride(itemId);
        Matches cached = snapshot.byItem.get(itemId);
        if (cached != null && cached.override() == override) return cached.rules();
        var matches = snapshot.rules.stream()
                .filter(rule -> DefsManager.itemSetContains(access, rule.getItemSetName(), itemId))
                .toList();
        snapshot.byItem.put(itemId, new Matches(override, matches));
        return matches;
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        net.minecraft.resources.ResourceLocation itemKey = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemKey == null) {
            return;
        }

        String itemId = itemKey.toString();

        // 特殊工具提示（逻辑独特，保持原有方法）
        addItemAttributesTooltip(event, itemId);
        addShieldTypesTooltip(event, itemId);
        addAdaptiveArmorTooltip(event, itemId);

        // 机制折叠决策：统计 tooltip_rules 匹配项 + 模块硬编码机制命中数，超过 1 个机制时折叠只剩标题
        List<TooltipConfig> matchedRules = matchedRules(itemId);
        boolean collapse = (matchedRules.size() + countModuleMechanicHits(itemId)) > 1
                && !net.minecraft.client.gui.screens.Screen.hasShiftDown();

        addModuleTooltips(event, itemId, collapse);
        for (TooltipConfig config : matchedRules) {
            addConfiguredTooltip(event, itemId, config, collapse);
        }

        // 环绕阵列特殊机制效果句（无 datapack tooltip rule，配置面板可给任意物品添加；与其他阵列一样用一句描述）
        addOrbitArrayEffectTooltip(event, itemId, collapse);

        // 代币物品自定义描述（config 随机构建的 tokenItemDescription 附属配置项）
        addTokenItemDescriptionTooltip(event, itemId);
    }

    /**
     * 代币物品自定义描述：config 随机构建（构建池）的代币附属配置项 tokenItemDescription，
     * 可随意填写文本；非空且当前物品与配置的代币物品 ID 一致时，
     * 以特殊机制描述的样式（空行分隔 + 灰色文本）追加显示。
     */
    private static void addTokenItemDescriptionTooltip(ItemTooltipEvent event, String itemId) {
        String desc = Config.getRandomBuildTokenItemDescription();
        if (desc == null || desc.isBlank()) {
            return;
        }
        String tokenItemId = Config.getRandomBuildTokenItemId();
        if (tokenItemId == null || !itemId.equalsIgnoreCase(tokenItemId.trim())) {
            return;
        }
        event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));
        for (String line : desc.split("\n")) {
            if (!line.isBlank()) {
                event.getToolTip().add(Component.literal(line).withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /**
     * 环绕阵列特殊机制描述：像其他阵列特殊机制一样，用带动态倍率的一句话描述。
     * 覆盖值来自该物品自己的定义（clientResolveMechanicValueForItem），未覆盖时回退 MechanicValueDefs 默认（1.0）。
     */
    private static void addOrbitArrayEffectTooltip(ItemTooltipEvent event, String itemId, boolean collapse) {
        if (!hasSpecialMechanicSet(itemId, "orbit_array_required_items")) {
            return;
        }
        if (collapse) {
            addTooltip(event, "orbit_array_required", ChatFormatting.GOLD);
            return;
        }
        event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));
        addTooltip(event, "orbit_array_required", ChatFormatting.GOLD);
        var access = getClientRegistryAccess();
        addFormattedTooltip(event, itemId, "orbit_array_effect", ChatFormatting.GRAY,
            (id) -> new Object[]{
                formatDecimal(DefsManager.clientResolveMechanicValueForItem(access, id, "orbit_array_required_items",
                    "attack_speed_multiplier", 1.0D)),
                formatDecimal(DefsManager.clientResolveMechanicValueForItem(access, id, "orbit_array_required_items",
                    "orbit_speed_multiplier", 1.0D)),
                formatDecimal(DefsManager.clientResolveMechanicValueForItem(access, id, "orbit_array_required_items",
                    "damage_multiplier", 1.0D)),
                formatDecimal(DefsManager.clientResolveMechanicValueForItem(access, id, "orbit_array_required_items",
                    "attack_range_multiplier", 1.0D)),
                formatDecimal(DefsManager.clientResolveMechanicValueForItem(access, id, "orbit_array_required_items",
                    "target_range_multiplier", 1.0D))
            }
        );
    }

    /** 判断物品是否声明了指定特殊机制集合（数据包声明或配置面板物品级覆盖均计入） */
    private static boolean hasSpecialMechanicSet(String itemId, String mechanicSet) {
        List<String> sets = DefsManager.clientSpecialMechanicSets(getClientRegistryAccess(), itemId);
        if (sets.contains(mechanicSet)) {
            return true;
        }
        com.gytrinket.gytrinket.core.defs.DefsManager.SpecialMechanicOverride ov =
                DefsManager.getClientSpecialMechanicOverride(itemId);
        return ov != null && !ov.removed() && ov.values() != null && ov.values().containsKey(mechanicSet);
    }

    /**
     * 统计模块硬编码机制命中数（与 {@link #addModuleTooltips} 的判定一致，用于折叠决策）
     */
    private static int countModuleMechanicHits(String itemId) {
        int count = 0;
        var access = getClientRegistryAccess();
        if (DefsManager.itemSetContains(access, "drone_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "assault_drone_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "defense_drone_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "wingman_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "wingman_interceptor_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "wingman_nano_regen_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "swarm_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "turret_module_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "turret_point_defense_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "turret_war_machine_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "turret_counter_artillery_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "barrier_items", itemId)) count++;
        if (DefsManager.itemSetContains(access, "journey_module_items", itemId)) count++;
        if (itemId.equals("gytrinket:quick_reconstruction_module")) count++;
        return count;
    }

    /**
     * 通用的配置驱动工具提示处理方法
     * 替代所有重复的 add*Tooltip 方法
     * @param collapse 多个特殊机制时折叠：只显示标题行（详细描述在按住 Shift 时展开）
     */
    private static void addConfiguredTooltip(ItemTooltipEvent event, String itemId, TooltipConfig config, boolean collapse) {
        if (collapse) {
            if (config.hasTitle()) {
                addTooltip(event, config.getTitleKey(), config.getTitleColor());
            }
            return;
        }

        event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));

        if (config.hasTitle()) {
            addTooltip(event, config.getTitleKey(), config.getTitleColor());
        }

        String descKey = config.selectDescriptionKey(itemId);
        if (config.needsFormatting()) {
            addFormattedTooltip(event, itemId, descKey, ChatFormatting.GRAY, config.getFormatter());
        } else if (descKey != null) {
            addTooltip(event, descKey, ChatFormatting.GRAY);
        }
    }

    private static void addItemAttributesTooltip(ItemTooltipEvent event, String itemId) {
        // 数据源 = 客户端同步的物品属性（运行时覆盖层），未同步时回退数据包 item_definitions 属性段
        var attributes = ClientItemAttributes.tooltipAttributes(itemId);
        if (attributes.isEmpty()) {
            return;
        }

        event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.literal("属性:").withStyle(ChatFormatting.GOLD));

        for (var entry : attributes) {
            String attrName = entry.getKey();
            double attrValue = entry.getValue();

            // 玩家伤害减免为正数时实际是易伤（受到伤害提高），物品描述切换显示名
            String attrKey = TOOLTIP_PREFIX + "attr." + attrName;
            if (attrName.equals("player_damage_reduction") && attrValue > 0) {
                attrKey = TOOLTIP_PREFIX + "attr.player_damage_reduction_vulnerable";
            }

            Component attrTooltip = Component.translatable(attrKey)
                .withStyle(ChatFormatting.WHITE);

            if (isDefaultTranslation(attrTooltip, attrKey)) {
                attrTooltip = Component.literal(attrName).withStyle(ChatFormatting.WHITE);
            }

            event.getToolTip().add(Component.literal("  +").withStyle(ChatFormatting.GREEN)
                .append(attrTooltip)
                .append(Component.literal(" ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(formatAttributeValue(attrName, attrValue)).withStyle(ChatFormatting.YELLOW)));
        }
    }

    /**
     * 格式化属性值显示
     * - 百分比/独立乘区属性：值×100，显示为百分数（最多保留两位小数，四舍五入）
     * - 常规属性（BASE）：最多保留两位小数，四舍五入
     */
    private static String formatAttributeValue(String attrName, double rawValue) {
        double value = rawValue;
        AttributeType type = getAttributeType(attrName);

        if (type == AttributeType.PERCENT || type == AttributeType.INDEPENDENT_MULTIPLY) {
            // 百分比显示：值×100，最多保留两位小数
            return formatDecimal(value * 100) + "%";
        } else {
            // 常规小数：最多保留两位小数
            return formatDecimal(value);
        }
    }

    /**
     * 四舍五入到两位小数，并去掉末尾多余的0和小数点
     * 示例：8.00->"8", 8.50->"8.5", 16.6666->"16.67", 20.01->"20.01"
     */
    private static String formatDecimal(double value) {
        String formatted = String.format("%.2f", value);
        if (formatted.contains(".")) {
            formatted = formatted.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return formatted;
    }

    /**
     * 查询属性类型
     * 优先从AttributeManager查询，后备从属性名后缀推断
     */
    private static AttributeType getAttributeType(String attrName) {
        AttributeDefinition def = AttributeManager.getAttributeDefinition(attrName);
        if (def != null) {
            return def.getType();
        }
        AttributeType clientType = DefsManager.clientAttributeType(getClientRegistryAccess(), attrName);
        if (clientType != null) {
            return clientType;
        }
        if (attrName.endsWith("_percent")) return AttributeType.PERCENT;
        if (attrName.endsWith("_independent")) return AttributeType.INDEPENDENT_MULTIPLY;
        return AttributeType.BASE;
    }

    private static void addShieldTypesTooltip(ItemTooltipEvent event, String itemId) {
        List<String> shieldTypes = DefsManager.clientItemShieldTypes(getClientRegistryAccess(), itemId);
        if (shieldTypes.isEmpty()) {
            return;
        }

        event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.literal("护盾类型:").withStyle(ChatFormatting.GOLD));

        for (String type : shieldTypes) {
            Component typeTooltip = Component.translatable(TOOLTIP_PREFIX + "shield_type." + type)
                .withStyle(ChatFormatting.WHITE);

            if (isDefaultTranslation(typeTooltip, TOOLTIP_PREFIX + "shield_type." + type)) {
                typeTooltip = Component.literal(type).withStyle(ChatFormatting.WHITE);
            }

            event.getToolTip().add(Component.literal("  +").withStyle(ChatFormatting.GREEN)
                .append(typeTooltip));

            // 物品自带的四项基础属性参数（与运行时 resolveShieldParam 取值链同源）
            addShieldBaseParamsTooltip(event, type, itemId);

            addShieldTypeDescriptionTooltip(event, type, itemId);

            // 穿盾机制开启时在类型描述下追加提示行（物品级覆盖 pierce_through ≥ 0.5）
            addShieldPierceThroughLine(event, type, itemId);
        }
    }

    /** 护盾类型开启穿盾机制时，在描述下追加一行"护盾会被过穿" */
    private static void addShieldPierceThroughLine(ItemTooltipEvent event, String type, String itemId) {
        var access = getClientRegistryAccess();
        if (DefsManager.clientShieldTypeValueForItem(access, itemId, type, "pierce_through", 0.0D) < 0.5D) {
            return;
        }
        event.getToolTip().add(Component.literal("    ")
                .append(Component.translatable(TOOLTIP_PREFIX + "shield_pierce_line"))
                .withStyle(ChatFormatting.YELLOW));
    }

    /**
     * 护盾物品自带的四项基础属性参数显示（shield_base / shield_cooldown_time /
     * shield_hit_cooldown_extend / shield_hit_cooldown_extend_multiplier）。
     * 数值经 {@link DefsManager#clientResolveShieldParam} 按物品实例解析（与运行时同源），
     * 未命中任何覆写/定义层时回退 {@link ShieldValueDefs.ParamDef#defaultValue()} 静态默认。
     */
    private static void addShieldBaseParamsTooltip(ItemTooltipEvent event, String type, String itemId) {
        var access = getClientRegistryAccess();
        for (ShieldValueDefs.ParamDef def : ShieldValueDefs.getBaseParams()) {
            double value = DefsManager.clientResolveShieldParam(access, itemId, type, def.key(), def.defaultValue());

            MutableComponent nameTooltip = Component.translatable(def.nameKey());
            if (isDefaultTranslation(nameTooltip, def.nameKey())) {
                nameTooltip = Component.literal(def.key());
            }

            event.getToolTip().add(Component.literal("    ")
                .append(nameTooltip.withStyle(ChatFormatting.GRAY))
                .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(formatDecimal(value)).withStyle(ChatFormatting.AQUA)));
        }
    }

    /**
     * 获取客户端当前的注册表访问（用于读取同步到客户端的定义类数据）
     */
    private static net.minecraft.core.RegistryAccess getClientRegistryAccess() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        var level = mc.level;
        return level != null ? level.registryAccess() : null;
    }

    private static void addShieldTypeDescriptionTooltip(ItemTooltipEvent event, String type, String itemId) {
        String descKey = TOOLTIP_PREFIX + "shield_type." + type + "_desc";
        Component descTooltip = Component.translatable(descKey);

        if (!isDefaultTranslation(descTooltip, descKey)) {
            String formattedDesc = descTooltip.getString();
            var access = getClientRegistryAccess();
            try {
                // 数值来源与运行时 resolveShieldTypeValueForItem 一致：
                // 物品级定义（item_definitions 数据包 / UI 覆写）优先，未声明回退静态默认，
                // 保证描述与实际生效数值相同。光环的全局 Config 项已迁移到物品定义。
                if (type.equals("aura")) {
                    formattedDesc = String.format(descTooltip.getString(),
                        (int) DefsManager.clientShieldTypeValueForItem(access, itemId, type, "trigger_frequency",
                            ShieldValueDefs.defaultValueOf("aura", "trigger_frequency", 5.0)),
                        DefsManager.clientShieldTypeValueForItem(access, itemId, type, "radius",
                            ShieldValueDefs.defaultValueOf("aura", "radius", 3.5)),
                        DefsManager.clientShieldTypeValueForItem(access, itemId, type, "damage",
                            ShieldValueDefs.defaultValueOf("aura", "damage", 0.75)),
                        DefsManager.clientShieldTypeValueForItem(access, itemId, type, "shield_cost",
                            ShieldValueDefs.defaultValueOf("aura", "shield_cost", 0.042)),
                        Config.getIgniteDefaultDamage(),
                        Config.getIgniteDefaultDuration());
                } else if (type.equals("reflect")) {
                    formattedDesc = String.format(descTooltip.getString(),
                        (int)(DefsManager.clientShieldTypeValueForItem(access, itemId, type, "speed_base_modifier",
                            ShieldValueDefs.defaultValueOf("reflect", "speed_base_modifier", 1.5)) * 100),
                        DefsManager.clientShieldTypeValueForItem(access, itemId, type, "damage_effect_multiplier",
                            ShieldValueDefs.defaultValueOf("reflect", "damage_effect_multiplier", 1.0)));
                } else if (type.equals("amplification")) {
                    formattedDesc = String.format(descTooltip.getString(),
                        (int)(DefsManager.clientShieldTypeValueForItem(access, itemId, type, "base_amplification",
                            ShieldValueDefs.defaultValueOf("amplification", "base_amplification", 0.2)) * 100),
                        (int)(DefsManager.clientShieldTypeValueForItem(access, itemId, type, "max_amplification",
                            ShieldValueDefs.defaultValueOf("amplification", "max_amplification", 1.0)) * 100),
                        (int)(DefsManager.clientShieldTypeValueForItem(access, itemId, type, "movement_speed_bonus",
                            ShieldValueDefs.defaultValueOf("amplification", "movement_speed_bonus", 0.2)) * 100));
                } else if (type.equals("warp")) {
                    formattedDesc = String.format(descTooltip.getString(),
                        DefsManager.clientShieldTypeValueForItem(access, itemId, type, "explosion_damage",
                            ShieldValueDefs.defaultValueOf("warp", "explosion_damage", 7.5)));
                } else if (type.equals("siphon")) {
                    formattedDesc = String.format(descTooltip.getString(),
                        DefsManager.clientShieldTypeValueForItem(access, itemId, type, "tick_interval",
                            ShieldValueDefs.defaultValueOf("siphon", "tick_interval", 5.0)),
                        DefsManager.clientShieldTypeValueForItem(access, itemId, type, "damage",
                            ShieldValueDefs.defaultValueOf("siphon", "damage", 0.3)),
                        (int)(DefsManager.clientShieldTypeValueForItem(access, itemId, type, "heal_ratio",
                            ShieldValueDefs.defaultValueOf("siphon", "heal_ratio", 0.3)) * 100),
                        (int)(DefsManager.clientShieldTypeValueForItem(access, itemId, type, "max_effect",
                            ShieldValueDefs.defaultValueOf("siphon", "max_effect", 0.4)) * 100));
                }
                event.getToolTip().add(Component.literal("    ").append(Component.literal(formattedDesc).withStyle(ChatFormatting.GRAY)));
            } catch (Exception e) {
                event.getToolTip().add(Component.literal("    ").append(descTooltip.copy().withStyle(ChatFormatting.GRAY)));
            }
        }
    }

    /** 模块硬编码机制 tooltip：折叠时只显示机制标题（描述按 Shift 展开） */
    private static void addModuleTooltips(ItemTooltipEvent event, String itemId, boolean collapse) {
        if (DefsManager.itemSetContains(getClientRegistryAccess(), "drone_module_items", itemId)) {
            addTooltip(event, "drone_module", ChatFormatting.GRAY);
            if (!collapse) addDroneModuleDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "assault_drone_module_items", itemId)) {
            addTooltip(event, "assault_drone_module", ChatFormatting.GOLD);
            if (!collapse) addTooltip(event, "assault_drone_module_desc", ChatFormatting.RED);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "defense_drone_module_items", itemId)) {
            addTooltip(event, "defense_drone_module", ChatFormatting.BLUE);
            if (!collapse) addTooltip(event, "defense_drone_module_desc", ChatFormatting.RED);
        }

        if (itemId.equals("gytrinket:quick_reconstruction_module")) {
            addTooltip(event, "quick_reconstruction_module", ChatFormatting.GREEN);
            if (!collapse) addTooltip(event, "quick_reconstruction_module_desc", ChatFormatting.RED);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "wingman_module_items", itemId)) {
            addTooltip(event, "wingman_module", ChatFormatting.GRAY);
            if (!collapse) addWingmanModuleDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "wingman_interceptor_module_items", itemId)) {
            addTooltip(event, "wingman_interceptor_module", ChatFormatting.GRAY);
            if (!collapse) addInterceptorModuleDescTooltip(event);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "wingman_nano_regen_module_items", itemId)) {
            addTooltip(event, "wingman_nano_regen_module", ChatFormatting.GREEN);
            if (!collapse) addNanoRegenModuleDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "swarm_module_items", itemId)) {
            addTooltip(event, "swarm_module", ChatFormatting.GRAY);
            if (!collapse) addMothershipBodyDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "turret_module_items", itemId)) {
            addTooltip(event, "turret_module", ChatFormatting.GRAY);
            if (!collapse) addTurretModuleDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "turret_point_defense_items", itemId)) {
            addTooltip(event, "turret_point_defense_module", ChatFormatting.AQUA);
            if (!collapse) addTurretPointDefenseDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "turret_war_machine_items", itemId)) {
            addTooltip(event, "turret_war_machine_module", ChatFormatting.GOLD);
            if (!collapse) addTurretWarMachineDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "turret_counter_artillery_items", itemId)) {
            addTooltip(event, "turret_counter_artillery_module", ChatFormatting.LIGHT_PURPLE);
            if (!collapse) addTurretCounterArtilleryDescTooltip(event, itemId);
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "barrier_items", itemId)) {
            addTooltip(event, "barrier", ChatFormatting.DARK_PURPLE);
            if (!collapse) addFormattedTooltip(event, itemId, "barrier_effect", ChatFormatting.DARK_PURPLE,
                (id) -> {
                    double maxDamage = TooltipConfig.mechanicValue(id, "barrierMaxDamage", 5);
                    return new Object[]{(int) maxDamage, (int) maxDamage};
                });
        }

        if (DefsManager.itemSetContains(getClientRegistryAccess(), "journey_module_items", itemId)) {
            addTooltip(event, "journey_module", ChatFormatting.GOLD);
            if (!collapse) addJourneyModuleDescTooltip(event, itemId);
        }
    }

    /**
     * 征途模块描述工具提示（动态参数：最大层数、持续秒数、消退间隔/数量、攻速/移速每层加成）
     * 数值按物品的 item_definitions.values 解析，未声明回退静态默认。
     */
    private static void addJourneyModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        var access = getClientRegistryAccess();
        addFormattedTooltip(event, itemId, "journey_module_desc", ChatFormatting.GRAY,
            (id) -> new Object[]{
                (int) DefsManager.clientResolveMechanicValueForItem(access, id, "journey_module_items",
                        "max_stacks", 40.0),
                DefsManager.clientResolveMechanicValueForItem(access, id, "journey_module_items",
                        "duration_ticks", 100.0) / 20.0,
                (int) DefsManager.clientResolveMechanicValueForItem(access, id, "journey_module_items",
                        "decay_interval_ticks", 3.0),
                (int) DefsManager.clientResolveMechanicValueForItem(access, id, "journey_module_items",
                        "decay_per_interval", 2.0),
                DefsManager.clientResolveMechanicValueForItem(access, id, "journey_module_items",
                        "attack_speed_per_stack", 0.0075) * 100,
                DefsManager.clientResolveMechanicValueForItem(access, id, "journey_module_items",
                        "movement_speed_per_stack", 0.0075) * 100
            }
        );
    }

    /**
     * 无人机模块描述工具提示（需要特殊的动态参数计算）。
     * 数值来源与运行时 DroneInstanceParams 一致：物品级覆盖值优先，未覆盖回退类型/Config 默认，
     * 保证描述显示与实际生效数值相同（参考护盾类型描述实现方式）。
     */
    private static void addDroneModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        String translationKey = TOOLTIP_PREFIX + "drone_module_desc";
        MutableComponent tooltip = Component.translatable(translationKey);

        if (!isDefaultTranslation(tooltip, translationKey)) {
            String formattedText = tooltip.getString();
            try {
                // 未覆盖回退值需与运行时实例参数解析一致：MechanicValueDefs 静态默认
                double fallbackCount = 3.0;
                double fallbackHealth = 5.0;
                double fallbackDamage = 0.3;
                double fallbackInterval = 0.5;
                double fallbackBuildTime = MechanicValueDefs.defaultValueOf("drone_module_items", "build_time", 100);
                // 物品级覆盖值优先（item_definitions 数据包 + client 覆盖层），未覆盖回退上述默认（与运行时实例参数解析一致）
                var access = getClientRegistryAccess();
                double maxCount = DefsManager.clientResolveMechanicValueForItem(access,
                        itemId, "drone_module_items", "base_count", fallbackCount);
                double maxHealth = DefsManager.clientResolveMechanicValueForItem(access,
                        itemId, "drone_module_items", "base_health", fallbackHealth);
                double damage = DefsManager.clientResolveMechanicValueForItem(access,
                        itemId, "drone_module_items", "base_damage", fallbackDamage);
                double interval = DefsManager.clientResolveMechanicValueForItem(access,
                        itemId, "drone_module_items", "attack_interval", fallbackInterval);
                double buildTicks = DefsManager.clientResolveMechanicValueForItem(access,
                        itemId, "drone_module_items", "build_time", fallbackBuildTime);
                if (interval <= 0.0D) interval = fallbackInterval;
                double attackSpeed = 1.0 / interval;
                formattedText = String.format(formattedText,
                    (int) maxCount, (int) maxHealth, damage, formatDecimal(attackSpeed),
                    formatDecimal(Math.max(1.0D, buildTicks) / 20.0D));
                event.getToolTip().add(Component.literal(formattedText).withStyle(ChatFormatting.GRAY));
            } catch (Exception e) {
                event.getToolTip().add(tooltip.withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /**
     * 僚机模块描述工具提示（需要特殊的动态参数计算）
     */
    private static void addWingmanModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        String translationKey = TOOLTIP_PREFIX + "wingman_module_desc";
        MutableComponent tooltip = Component.translatable(translationKey);

        if (!isDefaultTranslation(tooltip, translationKey)) {
            String formattedText = tooltip.getString();
            try {
                var access = getClientRegistryAccess();
                int explosiveCount = Config.getWingmanExplosiveCount();
                double explosionDamage = Config.getWingmanExplosionDamage();
                double explosionRadius = Config.getWingmanExplosionRadius();
                int maxCount = (int) DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "wingman_module_items", "base_count", 1.0);
                double maxHealth = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "wingman_module_items", "base_health", 24.0);
                double explosiveDamage = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "wingman_module_items", "base_damage", 0.5);
                double attackSpeed = 1.0 / Math.max(0.01, DefsManager.clientResolveMechanicValueForItem(access,
                        itemId, "wingman_module_items", "attack_interval", 1.0));
                double fallbackBuildTime = MechanicValueDefs.defaultValueOf("wingman_module_items", "build_time", 500);
                double buildTicks = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "wingman_module_items", "build_time", fallbackBuildTime);
                formattedText = String.format(formattedText,
                    maxCount, (int) maxHealth, explosiveCount, explosiveDamage,
                    explosionDamage, explosionRadius, formatDecimal(attackSpeed),
                    formatDecimal(Math.max(1.0D, buildTicks) / 20.0D));
                event.getToolTip().add(Component.literal(formattedText).withStyle(ChatFormatting.GRAY));
            } catch (Exception e) {
                event.getToolTip().add(tooltip.withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /**
     * 拦截机模块描述工具提示
     */
    private static void addInterceptorModuleDescTooltip(ItemTooltipEvent event) {
        addTooltip(event, "interceptor_module_desc", ChatFormatting.GRAY);
    }

    /**
     * 纳米再生模块描述工具提示（再生比例支持物品级覆盖）
     */
    private static void addNanoRegenModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        addFormattedTooltip(event, itemId, "nano_regen_module_desc", ChatFormatting.GRAY,
            (id) -> new Object[]{TooltipConfig.mechanicValue(id, "wingmanNanoRegenPercent", 0.02) * 100}
        );
    }

    /**
     * 母舰机身描述工具提示（需要特殊的动态参数计算）
     */
    private static void addMothershipBodyDescTooltip(ItemTooltipEvent event, String itemId) {
        String translationKey = TOOLTIP_PREFIX + "mothership_body_desc";
        MutableComponent tooltip = Component.translatable(translationKey);

        if (!isDefaultTranslation(tooltip, translationKey)) {
            String formattedText = tooltip.getString();
            try {
                var access = getClientRegistryAccess();
                int maxCount = (int) DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "swarm_module_items", "base_count", 4.0);
                double maxHealth = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "swarm_module_items", "base_health", 1.6);
                double damage = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "swarm_module_items", "base_damage", 0.08);
                double attackSpeed = 1.0 / Math.max(0.01, DefsManager.clientResolveMechanicValueForItem(access,
                        itemId, "swarm_module_items", "attack_interval", 1.5));
                double attackRange = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "swarm_module_items", "attack_range", 4.0);
                double fallbackBuildTime = MechanicValueDefs.defaultValueOf("swarm_module_items", "build_time", 20);
                double buildTicks = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                        "swarm_module_items", "build_time", fallbackBuildTime);
                formattedText = String.format(formattedText,
                    maxCount, maxHealth, damage, formatDecimal(attackSpeed), attackRange,
                    formatDecimal(Math.max(1.0D, buildTicks) / 20.0D));
                event.getToolTip().add(Component.literal(formattedText).withStyle(ChatFormatting.GRAY));
            } catch (Exception e) {
                event.getToolTip().add(tooltip.withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /**
     * 炮台模块描述工具提示（动态参数：上限、生命、伤害、射速、流失、构建时间）
     */
    private static void addTurretModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        var access = getClientRegistryAccess();
        double fallbackInterval = MechanicValueDefs.defaultValueOf("turret_module_items", "attack_interval", 1.0 / 6.5);
        double fallbackBuildTime = MechanicValueDefs.defaultValueOf("turret_module_items", "build_time", 600.0);
        int maxCount = (int) DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "base_count", 1.0);
        double maxHealth = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "base_health", 30.0);
        double damage = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "base_damage", 0.35);
        double interval = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "attack_interval", fallbackInterval);
        if (interval <= 0.0D) interval = fallbackInterval;
        double attackSpeed = 1.0 / interval;
        double degen = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "degen_per_second", 1.0);
        double buildTicks = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "build_time", fallbackBuildTime);
        int shotsPerBurst = Math.max(1, (int) Math.round(DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "shots_per_burst", 64.0)));
        double reloadSec = Math.max(0.0D, DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_module_items", "reload_duration_seconds", 1.5));
        addTooltip(event, "turret_module_desc", ChatFormatting.GRAY,
            maxCount, formatDecimal(maxHealth), formatDecimal(damage),
            formatDecimal(attackSpeed), formatDecimal(degen),
            formatDecimal(Math.max(1.0D, buildTicks) / 20.0D),
            shotsPerBurst, formatDecimal(reloadSec));
    }

    /**
     * 据点防守模块描述工具提示（动态参数：每级生命%、半径、回血/回盾、护盾效果强度%/半径%）
     */
    private static void addTurretPointDefenseDescTooltip(ItemTooltipEvent event, String itemId) {
        var access = getClientRegistryAccess();
        double hpPerLvl = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_point_defense_items", "health_per_level", 0.02) * 100.0;
        double radius = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_point_defense_items", "heal_radius", 5.0);
        double hpRegen = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_point_defense_items", "health_regen_per_second", 0.6);
        double shieldRegen = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_point_defense_items", "shield_regen_per_second", 0.6);
        double shieldPower = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_point_defense_items", "shield_power_bonus", 0.30) * 100.0;
        double shieldRadius = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_point_defense_items", "shield_radius_bonus", 0.30) * 100.0;
        addTooltip(event, "turret_point_defense_desc", ChatFormatting.GRAY,
                formatDecimal(hpPerLvl), formatDecimal(radius),
                formatDecimal(hpRegen), formatDecimal(shieldRegen),
                formatDecimal(shieldPower), formatDecimal(shieldRadius));
    }

    /**
     * 战争机器模块描述工具提示（动态参数：每级射速%、转向%、基础对数、导弹基础伤害、导弹伤害倍率%、爆炸半径、每N级+1对、上限对数）
     */
    private static void addTurretWarMachineDescTooltip(ItemTooltipEvent event, String itemId) {
        var access = getClientRegistryAccess();
        double firePerLvl = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_war_machine_items", "fire_rate_per_level", 0.02) * 100.0;
        double rotPerLvl = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_war_machine_items", "rotation_speed_per_level", 0.02) * 100.0;
        int basePairs = (int) Math.round(DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_war_machine_items", "missile_base_pairs", 1.0));
        double damageRatio = Math.max(0.0, DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_war_machine_items", "missile_damage_ratio", 1.0));
        double turretBaseDamage = DefsManager.clientResolveMechanicValueForItem(access,
                "gytrinket:turret_module", "turret_module_items", "base_damage", 0.35);
        double missileBaseDamage = turretBaseDamage * damageRatio;
        double blastRadius = Math.max(0.5, DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_war_machine_items", "missile_blast_radius", 2.2));
        int levelsPerPair = Math.max(1, (int) Math.round(DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_war_machine_items", "missile_levels_per_pair", 4.0)));
        int maxPairs = Math.max(1, (int) Math.round(DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_war_machine_items", "missile_max_pairs", 15.0)));
        addTooltip(event, "turret_war_machine_desc", ChatFormatting.GRAY,
                formatDecimal(firePerLvl), formatDecimal(rotPerLvl),
                basePairs, formatDecimal(missileBaseDamage),
                formatDecimal(damageRatio * 100.0), formatDecimal(blastRadius),
                levelsPerPair, maxPairs);
    }

    /**
     * 炮火反制模块描述工具提示（动态参数：拦截削减倍率、防空索敌半径）
     */
    private static void addTurretCounterArtilleryDescTooltip(ItemTooltipEvent event, String itemId) {
        var access = getClientRegistryAccess();
        double efficiency = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_counter_artillery_items", "intercept_efficiency", 3.0);
        double priorityRange = DefsManager.clientResolveMechanicValueForItem(access, itemId,
                "turret_counter_artillery_items", "intercept_priority_range", 16.0);
        addTooltip(event, "turret_counter_artillery_desc", ChatFormatting.GRAY,
                formatDecimal(efficiency), formatDecimal(priorityRange));
    }

    private static void addAdaptiveArmorTooltip(ItemTooltipEvent event, String itemId) {
        boolean isAdaptiveArmorItem = DefsManager.itemSetContains(getClientRegistryAccess(), "adaptive_armor_items", itemId);
        boolean isBondItem = DefsManager.itemSetContains(getClientRegistryAccess(), "adaptive_armor_shield_effect_items", itemId);

        if (isAdaptiveArmorItem) {
            event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));
            addTooltip(event, "adaptive_armor_enabled", ChatFormatting.GREEN);
            addTooltip(event, "adaptive_armor_effect", ChatFormatting.GRAY);
        }

        if (isBondItem) {
            event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));
            addTooltip(event, "adaptive_armor_shield_effect", ChatFormatting.LIGHT_PURPLE);
            addTooltip(event, "adaptive_armor_bond_effect", ChatFormatting.GRAY);
        }
    }

    /**
     * 带格式化参数的工具提示
     */
    private static void addFormattedTooltip(ItemTooltipEvent event, String itemId, String key, ChatFormatting color,
                                            TooltipFormatter formatter) {
        String translationKey = TOOLTIP_PREFIX + key;
        MutableComponent tooltip = Component.translatable(translationKey);

        if (!isDefaultTranslation(tooltip, translationKey)) {
            String formattedText = tooltip.getString();
            try {
                formattedText = String.format(formattedText, formatter.formatParameters(itemId));
                event.getToolTip().add(Component.literal(formattedText).withStyle(color));
            } catch (Exception e) {
                event.getToolTip().add(tooltip.withStyle(color));
            }
        }
    }

    private static void addTooltip(ItemTooltipEvent event, String key, ChatFormatting color, Object... args) {
        String translationKey = TOOLTIP_PREFIX + key;
        MutableComponent tooltip = Component.translatable(translationKey, args);

        if (!isDefaultTranslation(tooltip, translationKey)) {
            event.getToolTip().add(tooltip.withStyle(color));
        }
    }

    private static boolean isDefaultTranslation(Component component, String key) {
        return component.getString().equals(key);
    }
}
