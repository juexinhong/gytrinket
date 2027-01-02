package com.gytrinket.gytrinket.core.tooltip;
import com.gytrinket.gytrinket.core.attack_cooldown.EfficiencyEffects;
import com.gytrinket.gytrinket.core.defs.DefsClientView;

import com.gytrinket.gytrinket.core.defs.DefsTypes;

import com.gytrinket.gytrinket.client.ClientItemAttributes;
import com.gytrinket.gytrinket.client.datacenter.ClientDataCenter;
import com.gytrinket.gytrinket.core.defs.MechanicNames;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.AttributeDefinition;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.engine.math.AttributeType;
import com.gytrinket.gytrinket.core.defs.ShieldValueDefs;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.core.damage.AdaptiveArmorManager;
import com.gytrinket.gytrinket.core.engineering_fuselage.EngineeringFuselageManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretAimMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanInstanceParams;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.concurrent.ConcurrentHashMap;
import java.util.ArrayList;
import java.util.List;

import static com.gytrinket.gytrinket.core.tooltip.TooltipConfig.formatDecimal;

@Mod.EventBusSubscriber(modid = "gytrinket", bus = Mod.EventBusSubscriber.Bus.FORGE)
public class TooltipHandler {

    private static final String TOOLTIP_PREFIX = "tooltip.gytrinket.";

    // 配方搜索索引会在多个工作线程上读取 tooltip，发布完整的不可变规则列表。
    private record Matches(DefsTypes.SpecialMechanicOverride override, List<TooltipConfig> rules,
                           TooltipConfig.EfficiencyDescription efficiency) {
        private static final Matches EMPTY = new Matches(null, List.of(), null);
    }

    private static final class TooltipRules {
        final List<DefsTypes.TooltipRuleDef> definitions;
        final List<TooltipConfig> rules;
        final ConcurrentHashMap<String, Matches> byItem = new ConcurrentHashMap<>();

        TooltipRules(List<DefsTypes.TooltipRuleDef> definitions) {
            this.definitions = definitions;
            this.rules = definitions.stream().map(TooltipConfig::new).toList();
        }
    }

    private static volatile TooltipRules tooltipRules;

    private static Matches matchedRules(String itemId) {
        List<DefsTypes.TooltipRuleDef> definitions = DefsClientView.clientTooltipRules();
        if (definitions.isEmpty()) return Matches.EMPTY;
        TooltipRules snapshot = tooltipRules;
        if (snapshot == null || snapshot.definitions != definitions) {
            snapshot = new TooltipRules(definitions);
            tooltipRules = snapshot;
        }
        var override = DefsClientView.getClientSpecialMechanicOverride(itemId);
        Matches cached = snapshot.byItem.get(itemId);
        if (cached != null && cached.override() == override) return cached;
        List<TooltipConfig> matches = new ArrayList<>();
        TooltipConfig.EfficiencyDescription efficiency = null;
        for (var rule : snapshot.rules) {
            if (!rule.matchesItem(itemId)) continue;
            if (rule.isEfficiencyRule()) {
                if (efficiency != null) continue;
                var params = DefsClientView.clientMechanicParamsForItem(itemId, EfficiencyEffects.SET);
                efficiency = TooltipConfig.EfficiencyDescription.from(params, name ->
                        AttributeManager.isAttributeRegistered(name) || DefsClientView.clientAttributeType(name) != null);
                // 全部为零时既不显示标题，也不影响其它机制是否折叠。
                if (efficiency.effects().isEmpty()) continue;
            }
            matches.add(rule);
        }
        var result = new Matches(override, List.copyOf(matches), efficiency);
        snapshot.byItem.put(itemId, result);
        return result;
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        net.minecraft.resources.ResourceLocation itemKey = Registry.ITEM.getKey(stack.getItem());
        if (itemKey == null) {
            return;
        }

        String itemId = itemKey.toString();

        // 特殊工具提示（逻辑独特，保持原有方法）
        addItemAttributesTooltip(event, itemId);
        addShieldTypesTooltip(event, itemId);
        if (itemId.equals("gytrinket:engineering_fuselage")) {
            addTooltip(event, "engineering_fuselage_desc", ChatFormatting.GRAY,
                    EngineeringFuselageManager.BUILD_SPEED_PER_UNDEPLOYED * 100);
        }

        Matches matched = matchedRules(itemId);
        List<String> mechanicSets = DefsClientView.clientSpecialMechanicSets(itemId);
        MechanicTooltips mechanics = new MechanicTooltips(itemId, MechanicNames::clientAlias);
        mechanics.addBuiltins(set -> DefsClientView.itemSetContains(set, itemId),
                type -> addBuiltinDescription(event, itemId, type));
        for (TooltipConfig config : matched.rules()) {
            mechanics.addConfigured(config, () -> addConfiguredDescription(event, itemId, config, matched.efficiency()));
        }
        if (hasSpecialMechanicSet(itemId, mechanicSets, MechanicTooltips.ORBIT)) {
            mechanics.addOrbit(() -> addOrbitArrayEffectTooltip(event, itemId));
        }
        mechanics.addOptionalAliases(mechanicSets, matched.efficiency());
        mechanics.appendTo(event.getToolTip(), () -> net.minecraft.client.gui.screens.Screen.hasShiftDown());

        // 代币物品自定义描述（config 随机构建的 tokenItemDescription 附属配置项）
        addTokenItemDescriptionTooltip(event, itemId);
        TooltipConfig.appendConstructStandbyHint(event.getToolTip(), mechanicSets);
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
    private static void addOrbitArrayEffectTooltip(ItemTooltipEvent event, String itemId) {
        addFormattedTooltip(event, itemId, "orbit_array_effect", ChatFormatting.GRAY,
            (id) -> new Object[]{
                DefsClientView.clientResolveMechanicValueForItem(id, "orbit_array_required_items",
                    "attack_speed_multiplier", 1.0D),
                DefsClientView.clientResolveMechanicValueForItem(id, "orbit_array_required_items",
                    "orbit_speed_multiplier", 1.0D),
                DefsClientView.clientResolveMechanicValueForItem(id, "orbit_array_required_items",
                    "damage_multiplier", 1.0D),
                DefsClientView.clientResolveMechanicValueForItem(id, "orbit_array_required_items",
                    "attack_range_multiplier", 1.0D),
                DefsClientView.clientResolveMechanicValueForItem(id, "orbit_array_required_items",
                    "target_range_multiplier", 1.0D)
            }
        );
    }

    /** 判断物品是否声明了指定特殊机制集合（数据包声明或配置面板物品级覆盖均计入） */
    private static boolean hasSpecialMechanicSet(String itemId, List<String> sets, String mechanicSet) {
        if (sets.contains(mechanicSet)) {
            return true;
        }
        com.gytrinket.gytrinket.core.defs.DefsTypes.SpecialMechanicOverride ov =
                DefsClientView.getClientSpecialMechanicOverride(itemId);
        return ov != null && !ov.removed() && ov.values() != null && ov.values().containsKey(mechanicSet);
    }

    private static void addConfiguredDescription(ItemTooltipEvent event, String itemId, TooltipConfig config,
                                                  TooltipConfig.EfficiencyDescription efficiency) {
        if (config.isEfficiencyRule() && efficiency != null && efficiency.conditionKey() != null) {
            addTooltip(event, efficiency.conditionKey(), ChatFormatting.GRAY);
            efficiency.effects().forEach((name, value) ->
                    event.getToolTip().add(attributeLine(name, value.value())));
            return;
        }

        String descKey = config.selectDescriptionKey(itemId);
        if (config.needsFormatting()) {
            addFormattedTooltip(event, itemId, descKey, ChatFormatting.GRAY, config.getFormatter());
        } else if (descKey != null) {
            addTooltip(event, descKey, ChatFormatting.GRAY);
        }
    }

    private static void addItemAttributesTooltip(ItemTooltipEvent event, String itemId) {
        // 数据源 = 服务端下发的属性静态表，未同步时回退本地 item_definitions（避免必须先开一次配置界面）
        var attributes = ClientItemAttributes.tooltipAttributes(itemId);
        if (attributes.isEmpty()) {
            return;
        }

        event.getToolTip().add(Component.literal("").withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.literal("属性:").withStyle(ChatFormatting.GOLD));

        for (var entry : attributes) {
            event.getToolTip().add(attributeLine(entry.getKey(), entry.getValue()));
        }
    }

    private static Component attributeLine(String attrName, double attrValue) {
        // 效率的易伤与其它易伤加算，区别于玩家承伤倍率。
        boolean vulnerability = EfficiencyEffects.VULNERABILITY.equals(attrName);
        String attrKey = TOOLTIP_PREFIX + "attr." + attrName;
        if (vulnerability) {
            attrKey = TOOLTIP_PREFIX + "efficiency_vulnerability";
        } else if (attrName.equals("player_damage_reduction") && attrValue > 0) {
            attrKey = TOOLTIP_PREFIX + "attr.player_damage_reduction_vulnerable";
        }

        Component attrTooltip = Component.translatable(attrKey).withStyle(ChatFormatting.WHITE);
        if (isDefaultTranslation(attrTooltip, attrKey)) {
            attrTooltip = Component.literal(attrName).withStyle(ChatFormatting.WHITE);
        }
        AttributeType type = vulnerability ? AttributeType.PERCENT : getAttributeType(attrName);
        String value = TooltipConfig.formatAttribute(attrName, attrValue,
                type == AttributeType.PERCENT || type == AttributeType.INDEPENDENT_MULTIPLY);
        return Component.literal("  ").append(attrTooltip)
                .append(Component.literal(" ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(value).withStyle(ChatFormatting.YELLOW));
    }

    private static AttributeType getAttributeType(String attrName) {
        AttributeDefinition def = AttributeManager.getAttributeDefinition(attrName);
        if (def != null) {
            return def.getType();
        }
        AttributeType clientType = DefsClientView.clientAttributeType(attrName);
        if (clientType != null) {
            return clientType;
        }
        if (attrName.endsWith("_percent")) return AttributeType.PERCENT;
        if (attrName.endsWith("_independent")) return AttributeType.INDEPENDENT_MULTIPLY;
        return AttributeType.BASE;
    }

    private static void addShieldTypesTooltip(ItemTooltipEvent event, String itemId) {
        List<String> shieldTypes = DefsClientView.clientItemShieldTypes(itemId);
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
        if (DefsClientView.clientShieldTypeValueForItem(itemId, type, "pierce_through", 0.0D) < 0.5D) {
            return;
        }
        event.getToolTip().add(Component.literal("    ")
                .append(Component.translatable(TOOLTIP_PREFIX + "shield_pierce_line"))
                .withStyle(ChatFormatting.YELLOW));
    }

    /**
     * 护盾物品自带的四项基础属性参数显示（shield_base / shield_cooldown_time /
     * shield_hit_cooldown_extend / shield_hit_cooldown_extend_multiplier）。
     * 数值经 {@link DefsClientView#clientResolveShieldParam} 按物品实例解析（与运行时同源），
     * 未命中任何覆写/定义层时回退 {@link ShieldValueDefs.ParamDef#defaultValue()} 静态默认。
     */
    private static void addShieldBaseParamsTooltip(ItemTooltipEvent event, String type, String itemId) {
        for (ShieldValueDefs.ParamDef def : ShieldValueDefs.getBaseParams()) {
            double value = DefsClientView.clientResolveShieldParam(itemId, type, def.key(), def.defaultValue());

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

    private static void addShieldTypeDescriptionTooltip(ItemTooltipEvent event, String type, String itemId) {
        String key = TOOLTIP_PREFIX + "shield_type." + type + "_desc";
        java.util.function.ToDoubleFunction<String> value = param ->
                DefsClientView.clientShieldTypeValueForItem(itemId, type, param,
                        ShieldValueDefs.defaultValueOf(type, param, 0.0D));
        Object[] args = switch (type) {
            case "aura" -> new Object[]{
                    Math.max(1, (int) value.applyAsDouble("trigger_frequency")),
                    Math.max(0, value.applyAsDouble("radius")), Math.max(0, value.applyAsDouble("damage")),
                    Math.max(0, value.applyAsDouble("shield_cost")), Config.getIgniteDefaultDamage(),
                    Config.getIgniteDefaultDuration()};
            case "reflect" -> new Object[]{value.applyAsDouble("speed_base_modifier")};
            case "amplification" -> new Object[]{
                    value.applyAsDouble("base_amplification") * 100, value.applyAsDouble("max_amplification") * 100,
                    value.applyAsDouble("movement_speed_bonus") * 100};
            case "warp" -> new Object[]{value.applyAsDouble("explosion_damage")};
            case "siphon" -> new Object[]{
                    Math.max(1, (int) value.applyAsDouble("tick_interval")), Math.max(0, value.applyAsDouble("damage")),
                    value.applyAsDouble("heal_ratio") * 100, Math.max(0, value.applyAsDouble("max_effect")) * 100};
            default -> new Object[0];
        };
        MutableComponent desc = translated(key, args);
        if (!isDefaultTranslation(desc, key)) {
            event.getToolTip().add(Component.literal("    ").append(desc.withStyle(ChatFormatting.GRAY)));
        }
    }

    private static void addBuiltinDescription(ItemTooltipEvent event, String itemId, MechanicTooltips.Builtin type) {
        switch (type) {
            case ARMOR -> {
                int maxStacks = Config.getAdaptiveArmorMaxStacks();
                addTooltip(event, "adaptive_armor_effect", ChatFormatting.GRAY,
                        Config.getAdaptiveArmorLayersPerDamage(), maxStacks, Config.getAdaptiveArmorDuration() / 20.0D,
                        AdaptiveArmorManager.ND_RESISTANCE_PER_STACK * 100,
                        AdaptiveArmorManager.computeDamageReduction(maxStacks) * 100);
            }
            case BOND -> {
                double perStack = AdaptiveArmorManager.ND_BOND_BONUS_PER_STACK * 100;
                addTooltip(event, "adaptive_armor_bond_effect", ChatFormatting.GRAY, perStack, perStack,
                        AdaptiveArmorManager.computeBondBonus(Config.getAdaptiveArmorMaxStacks()) * 100);
            }
            case DRONE -> addDroneModuleDescTooltip(event, itemId);
            case ASSAULT -> addTooltip(event, "assault_drone_module_desc", ChatFormatting.RED);
            case DEFENSE -> addTooltip(event, "defense_drone_module_desc", ChatFormatting.RED);
            case QUICK -> addTooltip(event, "quick_reconstruction_module_desc", ChatFormatting.RED);
            case WINGMAN -> addWingmanModuleDescTooltip(event, itemId);
            case INTERCEPTOR -> addInterceptorModuleDescTooltip(event);
            case NANO_REGEN -> addNanoRegenModuleDescTooltip(event, itemId);
            case SWARM -> addMothershipBodyDescTooltip(event, itemId);
            case TURRET -> addTurretModuleDescTooltip(event, itemId);
            case POINT_DEFENSE -> addTurretPointDefenseDescTooltip(event, itemId);
            case WAR_MACHINE -> addTurretWarMachineDescTooltip(event, itemId);
            case COUNTER_ARTILLERY -> addTurretCounterArtilleryDescTooltip(event, itemId);
            case BARRIER -> addFormattedTooltip(event, itemId, "barrier_effect", ChatFormatting.DARK_PURPLE,
                    id -> {
                        double maxDamage = TooltipConfig.mechanicValue(id, "barrierMaxDamage", 5);
                        return new Object[]{maxDamage, maxDamage};
                    });
            case JOURNEY -> addJourneyModuleDescTooltip(event, itemId);
        }
    }

    /**
     * 征途模块描述工具提示（动态参数：最大层数、持续秒数、消退间隔/数量、攻速/移速每层加成）
     */
    private static void addJourneyModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        addFormattedTooltip(event, itemId, "journey_module_desc", ChatFormatting.GRAY,
            (id) -> new Object[]{
                Math.max(1, (int) DefsClientView.clientResolveMechanicValueForItem(id,
                        "journey_module_items", "max_stacks", Config.getJourneyMaxStacks())),
                Math.max(1, (int) DefsClientView.clientResolveMechanicValueForItem(id,
                        "journey_module_items", "duration_ticks", Config.getJourneyDurationTicks())) / 20.0,
                Math.max(1, (int) DefsClientView.clientResolveMechanicValueForItem(id,
                        "journey_module_items", "decay_interval_ticks", Config.getJourneyDecayIntervalTicks())),
                Math.max(1, (int) DefsClientView.clientResolveMechanicValueForItem(id,
                        "journey_module_items", "decay_per_interval", Config.getJourneyDecayPerInterval())),
                Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(id,
                        "journey_module_items", "attack_speed_per_stack", Config.getJourneyAttackSpeedPerStack())) * 100,
                Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(id,
                        "journey_module_items", "movement_speed_per_stack", Config.getJourneyMovementSpeedPerStack())) * 100
            }
        );
    }

    /**
     * 无人机模块描述工具提示（需要特殊的动态参数计算）。
     * 数值来源与运行时 DroneInstanceParams 一致：物品级覆盖值优先，未覆盖回退类型/Config 默认，
     * 保证描述显示与实际生效数值相同（参考护盾类型描述实现方式）。
     */
    private static void addDroneModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        int count = Math.max(0, (int) DroneInstanceParams.resolveClient(itemId, DroneInstanceParams.KEY_BASE_COUNT));
        double health = DroneInstanceParams.resolveClient(itemId, DroneInstanceParams.KEY_BASE_HEALTH);
        double damage = DroneInstanceParams.resolveClient(itemId, DroneInstanceParams.KEY_BASE_DAMAGE);
        double interval = DroneInstanceParams.resolveClient(itemId, DroneInstanceParams.KEY_ATTACK_INTERVAL);
        if (interval <= 0.0D) interval = MechanicValueDefs.defaultValueOf(DroneInstanceParams.MECHANIC_SET, "attack_interval", 0.5);
        int ticks = Math.max(1, (int) DroneInstanceParams.resolveClient(itemId, DroneInstanceParams.KEY_BUILD_TIME));
        addTooltip(event, "drone_module_desc", ChatFormatting.GRAY,
                count, health, damage, 1.0D / interval, ticks / 20.0D);
    }

    /**
     * 僚机模块描述工具提示（需要特殊的动态参数计算）
     */
    private static void addWingmanModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        int count = Math.max(0, (int) WingmanInstanceParams.resolveClient(itemId, WingmanInstanceParams.KEY_BASE_COUNT));
        double health = WingmanInstanceParams.resolveClient(itemId, WingmanInstanceParams.KEY_BASE_HEALTH);
        double damage = WingmanInstanceParams.resolveClient(itemId, WingmanInstanceParams.KEY_BASE_DAMAGE);
        double interval = WingmanInstanceParams.resolveClient(itemId, WingmanInstanceParams.KEY_ATTACK_INTERVAL);
        if (interval <= 0.0D) interval = MechanicValueDefs.defaultValueOf(WingmanInstanceParams.MECHANIC_SET, "attack_interval", 1.0);
        int ticks = Math.max(1, (int) WingmanInstanceParams.resolveClient(itemId, WingmanInstanceParams.KEY_BUILD_TIME));
        addTooltip(event, "wingman_module_desc", ChatFormatting.GRAY,
                count, health, Config.getWingmanExplosiveCount(), damage, Config.getWingmanExplosionDamage(),
                ClientDataCenter.getSnapshot().wingmanSplashLength(), 1.0D / interval, ticks / 20.0D);
    }

    /**
     * 拦截机模块描述工具提示
     */
    private static void addInterceptorModuleDescTooltip(ItemTooltipEvent event) {
        addTooltip(event, "interceptor_module_desc", ChatFormatting.GRAY);
    }

    /**
     * 纳米再生模块描述工具提示
     */
    private static void addNanoRegenModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        addFormattedTooltip(event, itemId, "nano_regen_module_desc", ChatFormatting.GRAY,
            (id) -> new Object[]{TooltipConfig.mechanicValue(id, "wingmanNanoRegenPercent", MechanicValueDefs.defaultValueOf("wingman_nano_regen_module_items", "regen_percent", 0.02)) * 100}
        );
    }

    /**
     * 母舰机身描述工具提示（需要特殊的动态参数计算）
     */
    private static void addMothershipBodyDescTooltip(ItemTooltipEvent event, String itemId) {
        int count = Math.max(0, (int) SwarmInstanceParams.resolveClient(itemId, SwarmInstanceParams.KEY_BASE_COUNT));
        double health = SwarmInstanceParams.resolveClient(itemId, SwarmInstanceParams.KEY_BASE_HEALTH);
        double damage = SwarmInstanceParams.resolveClient(itemId, SwarmInstanceParams.KEY_BASE_DAMAGE);
        double interval = SwarmInstanceParams.resolveClient(itemId, SwarmInstanceParams.KEY_ATTACK_INTERVAL);
        if (interval <= 0.0D) interval = MechanicValueDefs.defaultValueOf(SwarmInstanceParams.MECHANIC_SET, "attack_interval", 1.5);
        int ticks = Math.max(1, (int) SwarmInstanceParams.resolveClient(itemId, SwarmInstanceParams.KEY_BUILD_TIME));
        double range = SwarmInstanceParams.resolveClient(itemId, SwarmInstanceParams.KEY_ATTACK_RANGE);
        if (range <= 0.0D) range = MechanicValueDefs.defaultValueOf(SwarmInstanceParams.MECHANIC_SET, "attack_range", 4);
        addTooltip(event, "mothership_body_desc", ChatFormatting.GRAY,
                count, health, damage, 1.0D / interval, range, ticks / 20.0D);
    }

    /**
     * 炮台模块描述工具提示（动态参数：上限、生命、伤害、射速、流失、构建时间）
     */
    private static void addTurretModuleDescTooltip(ItemTooltipEvent event, String itemId) {
        // Forge 的炮台参数接口保留了 RegistryAccess 形参，实际直接读取客户端同步的定义。
        int count = Math.max(0, (int) TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_BASE_COUNT));
        double health = TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_BASE_HEALTH);
        double damage = TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_BASE_DAMAGE);
        double interval = TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_ATTACK_INTERVAL);
        if (interval <= 0.0D) interval = TurretInstanceParams.DEFAULT_ATTACK_INTERVAL;
        int ticks = Math.max(1, (int) Math.round(TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_BUILD_TIME)));
        double degen = Math.max(0.0D, TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_DEGEN_PER_SECOND));
        int burst = Math.max(1, (int) Math.round(TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_SHOTS_PER_BURST)));
        double reload = TurretInstanceParams.resolveClient(null, itemId, TurretInstanceParams.KEY_RELOAD_DURATION_SECONDS);
        addTooltip(event, "turret_module_desc", ChatFormatting.GRAY,
                count, health, damage, 1.0D / interval, degen, ticks / 20.0D, burst,
                TurretAimMath.computeReloadDurationTicks(reload, 1.0D) / 20.0D);
    }

    /**
     * 据点防守模块描述工具提示（动态参数：每级生命%、半径、回血/回盾、护盾效果强度%/半径%）
     */
    private static void addTurretPointDefenseDescTooltip(ItemTooltipEvent event, String itemId) {
        double hpPerLvl = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_point_defense_items", "health_per_level", 0.02)) * 100.0;
        double radius = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_point_defense_items", "heal_radius", 5.0));
        double hpRegen = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_point_defense_items", "health_regen_per_second", 0.6));
        double shieldRegen = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_point_defense_items", "shield_regen_per_second", 0.6));
        double shieldPower = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_point_defense_items", "shield_power_bonus", 0.30)) * 100.0;
        double shieldRadius = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_point_defense_items", "shield_radius_bonus", 0.30)) * 100.0;
        addTooltip(event, "turret_point_defense_desc", ChatFormatting.GRAY,
                hpPerLvl, radius,
                hpRegen, shieldRegen,
                shieldPower, shieldRadius);
    }

    /**
     * 战争机器模块描述工具提示（动态参数：每级射速%、转向%、基础对数、导弹伤害倍率%、爆炸半径、每N级+1对、上限对数）
     */
    private static void addTurretWarMachineDescTooltip(ItemTooltipEvent event, String itemId) {
        double firePerLvl = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_war_machine_items", "fire_rate_per_level", 0.02)) * 100.0;
        double rotPerLvl = Math.max(0.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_war_machine_items", "rotation_speed_per_level", 0.02)) * 100.0;
        int basePairs = Math.max(0, (int) Math.round(DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_war_machine_items", "missile_base_pairs", 1.0)));
        double damageRatio = Math.max(0.0, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_war_machine_items", "missile_damage_ratio", 1.0));
        double blastRadius = Math.max(0.5, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_war_machine_items", "missile_blast_radius", 2.2));
        int levelsPerPair = Math.max(1, (int) Math.round(DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_war_machine_items", "missile_levels_per_pair", 4.0)));
        int maxPairs = Math.max(1, (int) Math.round(DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_war_machine_items", "missile_max_pairs", 15.0)));
        addTooltip(event, "turret_war_machine_desc", ChatFormatting.GRAY,
                firePerLvl, rotPerLvl,
                basePairs,
                damageRatio * 100.0, blastRadius,
                levelsPerPair, maxPairs);
    }

    /**
     * 炮火反制模块描述工具提示（动态参数：拦截削减倍率、防空索敌半径）
     */
    private static void addTurretCounterArtilleryDescTooltip(ItemTooltipEvent event, String itemId) {
        double efficiency = Math.max(0.05D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_counter_artillery_items", "intercept_efficiency", 3.0));
        double priorityRange = Math.max(4.0D, DefsClientView.clientResolveMechanicValueForItem(itemId,
                "turret_counter_artillery_items", "intercept_priority_range", 16.0));
        addTooltip(event, "turret_counter_artillery_desc", ChatFormatting.GRAY,
                efficiency, priorityRange);
    }

    /**
     * 带格式化参数的工具提示
     * 直接使用 Component.translatable(key, args) 让Minecraft翻译系统完成格式化
     * 避免 getString() + String.format() 两步处理导致的 %% 和 %s 冲突问题
     */
    private static void addFormattedTooltip(ItemTooltipEvent event, String itemId, String key, ChatFormatting color,
                                            TooltipFormatter formatter) {
        addTooltip(event, key, color, formatter.formatParameters(itemId));
    }

    // Minecraft 加载语言时将数值占位符转换为 %s，先在这里统一控制精度。
    private static MutableComponent translated(String key, Object... args) {
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof Double value) args[i] = formatDecimal(value);
        }
        return Component.translatable(key, args);
    }

    private static void addTooltip(ItemTooltipEvent event, String key, ChatFormatting color, Object... args) {
        String translationKey = TOOLTIP_PREFIX + key;
        MutableComponent tooltip = translated(translationKey, args);

        if (!isDefaultTranslation(tooltip, translationKey)) {
            event.getToolTip().add(tooltip.withStyle(color));
        }
    }

    private static boolean isDefaultTranslation(Component component, String key) {
        return component.getString().equals(key);
    }
}
