package com.gytrinket.gytrinket.core.tooltip;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attack_cooldown.EfficiencyEffects;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.CounterPulseBehavior;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanInstanceParams;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 工具提示配置模型
 * 统一管理物品工具提示的显示规则
 *
 * 定义类数据（物品集合、工具提示规则）现由 datapack 提供：
 * - 物品集合匹配：持有系统名，从客户端同步后的 registryAccess 实时查询
 * - 规则定义：从 {@link DefsManager.TooltipRuleDef} 构建，格式化参数按类型解析（引用 Config 配置值）
 */
public class TooltipConfig {
    private static final MathContext DISPLAY_PRECISION = new MathContext(6, RoundingMode.HALF_UP);

    /** 仅在显示时舍入，避免截断百分比或把很小的系数显示为零。 */
    public static String formatDecimal(double value) {
        if (!Double.isFinite(value)) return "—";
        return BigDecimal.valueOf(value).round(DISPLAY_PRECISION).stripTrailingZeros().toPlainString();
    }

    /** 只看物品生效的构建机制，多个构造体共用一次提示。按键由客户端按当前绑定解析。 */
    public static void appendConstructStandbyHint(List<Component> lines, List<String> mechanicSets) {
        if (mechanicSets.contains(DroneInstanceParams.MECHANIC_SET)
                || mechanicSets.contains(WingmanInstanceParams.MECHANIC_SET)
                || mechanicSets.contains(SwarmInstanceParams.MECHANIC_SET)
                || mechanicSets.contains(TurretInstanceParams.MECHANIC_SET)) {
            Component key = Component.keybind("key.gytrinket.switch_array").withStyle(ChatFormatting.YELLOW);
            lines.add(Component.translatable("tooltip.gytrinket.construct_standby_hint", key).withStyle(ChatFormatting.GRAY));
        }
    }

    public static String formatAttribute(String name, double raw, boolean percent) {
        // 服务端以 1 + raw 计算承伤倍率。正玩家承伤有独立的“易伤”标签。
        double value = switch (name) {
            case "player_damage_reduction" -> Math.abs(raw);
            case "shield_damage_reduction", "shield_self_damage_reduction", "player_self_damage_reduction" -> -raw;
            default -> raw;
        };
        boolean asPercent = percent || "knockback_resistance".equals(name);
        return (value > 0 ? "+" : "") + formatDecimal(asPercent ? value * 100 : value) + (asPercent ? "%" : "");
    }

    /** 物品级效率不经过玩家装备合并。旧定义仍使用原规则和翻译分支。 */
    public record EfficiencyDescription(String conditionKey, Map<String, DefsManager.ParamValue> effects) {
        public static EfficiencyDescription from(Map<String, DefsManager.ParamValue> params,
                                                 Predicate<String> registered) {
            var effects = new LinkedHashMap<>(EfficiencyEffects.effects(params));
            if (EfficiencyEffects.legacy(params)) {
                return new EfficiencyDescription(null, Collections.unmodifiableMap(effects));
            }
            effects.keySet().removeIf(name -> !EfficiencyEffects.VULNERABILITY.equals(name) && !registered.test(name));
            String condition = EfficiencyEffects.attacking(params) ? "efficiency_when_attacking" : "efficiency_when_idle";
            return new EfficiencyDescription(condition, Collections.unmodifiableMap(effects));
        }
    }

    boolean isEfficiencyRule() {
        return EfficiencyEffects.SET.equals(itemSetName) && "efficiency_effect".equals(descriptionKey);
    }

    private static double seconds(String itemId, String source) {
        double ticks = rawValue(itemId, source);
        // 各机制处理小数刻的方式不同，按各自的实际计时方式换算。
        return switch (source) {
            case "ghostFuselageFullStealthTicks" -> Math.max(1, (int) ticks) / 20.0D;
            case "counterPulseCooldown" -> Math.max(0, (int) Math.round(ticks)) / 20.0D;
            case "nearDeathProtectionInvincibleDuration", "nearDeathProtectionCooldown" -> (int) ticks / 20.0D;
            default -> ticks / 20.0D;
        };
    }


    private final String itemSetName;
    private final String titleKey;
    private final String descriptionKey;
    private final ChatFormatting titleColor;
    private final TooltipFormatter formatter;

    /** 描述分支（按物品机制参数覆盖值切换描述键），普通构造为空 */
    private List<DescriptionBranch> branches = List.of();

    /** 描述分支：物品机制参数值等于 value 时改用 descriptionKey */
    public record DescriptionBranch(String paramName, double value, String descriptionKey) {}

    /**
     * tooltip 格式化参数 source（Config 名）到机制数值参数（机制集合名 -> 参数键）的映射。
     * 命中映射的参数在渲染 tooltip 时优先取当前物品定义的覆盖值（未覆盖回退 Config 默认值）。
     */
    private static final Map<String, String[]> MECHANIC_VALUE_SOURCES = Map.ofEntries(
            Map.entry("wingmanEvolutionBonusPerLevel", new String[]{"wingman_evolution_module_items", "bonus_per_level"}),
            Map.entry("wingmanNanoRegenPercent", new String[]{"wingman_nano_regen_module_items", "regen_percent"}),
            Map.entry("conversionRatio", new String[]{"conversion_items", "conversion_ratio"}),
            Map.entry("conversionDirection", new String[]{"conversion_items", "conversion_direction"}),
            Map.entry("barrierMaxDamage", new String[]{"barrier_items", "barrier_max_damage"}),
            Map.entry("shieldTransferEffectPenaltyPerEntity", new String[]{"shield_transfer_items", "penalty_per_entity"}),
            Map.entry("electricDischargeBurnDuration", new String[]{"electric_discharge_items", "burn_duration"}),
            Map.entry("infuseMinimumShield", new String[]{"infuse_items", "minimum_shield"}),
            Map.entry("infuseShieldCostRatio", new String[]{"infuse_items", "shield_cost_ratio"}),
            Map.entry("infuseAddedDamageMultiplier", new String[]{"infuse_items", "added_damage_multiplier"}),
            Map.entry("infuseDischargesPerSecond", new String[]{"infuse_items", "discharges_per_second"}),
            Map.entry("explosiveShieldDamage", new String[]{"explosive_shield_items", "base_damage"}),
            Map.entry("weaponizedShieldVulnerability", new String[]{"weaponized_shield_items", "vulnerability"}),
            Map.entry("nearDeathProtectionInvincibleDuration", new String[]{"near_death_protection_items", "invincible_duration"}),
            Map.entry("nearDeathProtectionCooldown", new String[]{"near_death_protection_items", "cooldown"}),
            Map.entry("selfDestructBaseDamage", new String[]{"self_destruct_items", "base_damage"}),
            Map.entry("selfDestructBaseRadius", new String[]{"self_destruct_items", "base_radius"}),
            Map.entry("secondaryExplosionDamageFraction", new String[]{"projectile_explosion_items", "damage_fraction"}),
            Map.entry("secondaryExplosionRadiusBase", new String[]{"projectile_explosion_items", "radius_base"}),
            Map.entry("secondaryExplosionRadiusDamageFraction", new String[]{"projectile_explosion_items", "radius_per_damage"}),
            Map.entry("counterPulseCooldown", new String[]{"counter_pulse_items", "cooldown"}),
            Map.entry("counterPulseBaseExplosionRadius", new String[]{"counter_pulse_items", "explosion_radius"}),
            Map.entry("counterPulseBaseExplosionDamage", new String[]{"counter_pulse_items", "explosion_damage"}),
            Map.entry("precisionConstructBonusPerLevel", new String[]{"precision_construct_items", "bonus_per_level"}),
            Map.entry("advancedEngineeringBonusPerLevel", new String[]{"advanced_engineering_items", "bonus_per_level"}),
            Map.entry("ghostFuselageFullStealthTicks", new String[]{"ghost_fuselage_items", "full_stealth_ticks"}),
            Map.entry("ghostFuselageBaseMaxDamageBonus", new String[]{"ghost_fuselage_items", "base_max_damage_bonus"}),
            Map.entry("ghostFuselageDecayRate", new String[]{"ghost_fuselage_items", "decay_rate"}),
            Map.entry("pursuitAttackSpeedMultiplier", new String[]{"pursuit_array_required_items", "attack_speed_multiplier"}),
        Map.entry("formationAttackSpeedMultiplier", new String[]{"formation_array_required_items", "attack_speed_multiplier"}),
        Map.entry("formationDamageMultiplier", new String[]{"formation_array_required_items", "damage_multiplier"}),
        Map.entry("ghostFuselageMaxBonusPerLevel", new String[]{"ghost_fuselage_items", "max_bonus_per_level"}),
        Map.entry("ghostFuselageStealthSpeedBonusPerLevel", new String[]{"ghost_fuselage_items", "stealth_speed_bonus_per_level"}),
            Map.entry("chargedShieldChargeRatio", new String[]{"charged_shield_items", "charge_ratio"}),
            Map.entry("chargedShieldMaxBonus", new String[]{"charged_shield_items", "max_bonus"}),
            Map.entry("chargedShieldMovementSpeedPenalty", new String[]{"charged_shield_items", "move_speed_penalty"}),
            Map.entry("grudgeConversionRatio", new String[]{"grudge_items", "conversion_ratio"}),
            Map.entry("grudgeFadePercent", new String[]{"grudge_items", "fade_percent"}),
            Map.entry("grudgeFadeBase", new String[]{"grudge_items", "fade_base"}),
            Map.entry("grudgeMovementSpeedPenalty", new String[]{"grudge_items", "move_speed_penalty"}),
            Map.entry("efficiencyRecovery", new String[]{"attack_cooldown_efficiency_items", "recovery_efficiency"}),
            Map.entry("efficiencyShieldCooldown", new String[]{"attack_cooldown_efficiency_items", "shield_cooldown_reduction"}),
            Map.entry("assaultSpeedScale", new String[]{"assault_items", "speed_scale"}),
            Map.entry("assaultBaseSelfDamagePerSecond", new String[]{"assault_items", "base_self_damage_per_second"}),
            Map.entry("assaultMovementSpeedPenalty", new String[]{"assault_items", "move_speed_penalty"}),
            Map.entry("shieldNaturalRecoveryRegenPerSecond", new String[]{"shield_natural_recovery_items", "regen_per_second"}),
            Map.entry("shieldNaturalRecoveryPresentHealthModifier", new String[]{"shield_natural_recovery_items", "shield_present_health_modifier"}),
            Map.entry("shieldNaturalRecoveryPresentShieldModifier", new String[]{"shield_natural_recovery_items", "shield_present_shield_modifier"}),
            Map.entry("shieldNaturalRecoveryNoShieldHealthModifier", new String[]{"shield_natural_recovery_items", "no_shield_health_modifier"})
    );

    /**
     * 从数据驱动的工具提示规则构建
     */
    public TooltipConfig(DefsManager.TooltipRuleDef def) {
        this(def.itemSet(), def.titleKey(), def.descriptionKey(),
                ChatFormatting.getByName(def.color()),
                def.params().isEmpty() ? null : (id) -> resolveParams(id, def.params()));
        if (!def.branches().isEmpty()) {
            List<DescriptionBranch> bs = new ArrayList<>();
            for (DefsManager.TooltipBranch b : def.branches()) {
                bs.add(new DescriptionBranch(b.paramName(), b.value(), b.descriptionKey()));
            }
            this.branches = List.copyOf(bs);
        }
    }

    /**
     * 带标题和描述的工具提示配置（无格式化）
     */
    public TooltipConfig(String itemSetName,
                         String titleKey, String descriptionKey,
                         ChatFormatting titleColor) {
        this(itemSetName, titleKey, descriptionKey, titleColor, null);
    }

    /**
     * 带标题和格式化描述的工具提示配置
     */
    public TooltipConfig(String itemSetName,
                         String titleKey, String descriptionKey,
                         ChatFormatting titleColor,
                         TooltipFormatter formatter) {
        this.itemSetName = itemSetName;
        this.titleKey = titleKey;
        this.descriptionKey = descriptionKey;
        this.titleColor = titleColor;
        this.formatter = formatter;
    }

    public String getItemSetName() {
        return itemSetName;
    }

    public String getTitleKey() {
        return titleKey;
    }

    public String getDescriptionKey() {
        return descriptionKey;
    }

    /**
     * 按物品机制参数选择描述键：按与提示数值相同的默认值和物品覆盖规则匹配分支。
     * 用于同一机制按方向等参数切换文案。
     */
    public String selectDescriptionKey(String itemId) {
        for (DescriptionBranch branch : branches) {
            double actual = rawValue(itemId, branch.paramName());
            if ("conversionDirection".equals(branch.paramName())) actual = (int) Math.round(actual);
            // 零值分支会隐藏未启用的词条，不能把微小的非零值当作零。
            if (branch.value() == 0.0 ? actual == 0.0 : Math.abs(actual - branch.value()) < 1.0E-4) {
                return branch.descriptionKey();
            }
        }
        return descriptionKey;
    }

    public ChatFormatting getTitleColor() {
        return titleColor;
    }

    public boolean hasTitle() {
        return titleKey != null;
    }

    public boolean needsFormatting() {
        return formatter != null;
    }

    public TooltipFormatter getFormatter() {
        return formatter;
    }

    /**
     * 检查指定物品ID是否匹配此配置（从客户端同步的 item_sets registry 查询）
     */
    public boolean matchesItem(String itemId) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.core.RegistryAccess access = mc.level != null ? mc.level.registryAccess() : null;
        return DefsManager.itemSetContains(access, itemSetName, itemId);
    }

    /**
     * 解析数据驱动的格式化参数
     * 类型见 {@link DefsManager.TooltipParam} 注释
     * 数值类参数优先取当前物品定义的机制数值覆盖（未覆盖回退 Config 默认值）
     */
    private static Object[] resolveParams(String itemId, List<DefsManager.TooltipParam> params) {
        Object[] result = new Object[params.size()];
        for (int i = 0; i < params.size(); i++) {
            DefsManager.TooltipParam p = params.get(i);
            result[i] = switch (p.type()) {
                case "value" -> rawValue(itemId, p.source());
                case "int" -> (int) Math.round(rawValue(itemId, p.source()));
                case "percentInt" -> Math.round(rawValue(itemId, p.source()) * 100);
                case "percent" -> rawValue(itemId, p.source()) * 100;
                case "seconds" -> seconds(itemId, p.source());
                case "signedPercent" -> {
                    double percent = rawValue(itemId, p.source()) * 100;
                    yield (percent > 0 ? "+" : "") + formatDecimal(percent);
                }
                case "absPercent" -> Math.abs(rawValue(itemId, p.source())) * 100;
                case "minusOnePercent" -> (rawValue(itemId, p.source()) - 1) * 100;
                case "absPercentInt" -> Math.round(Math.abs(rawValue(itemId, p.source())) * 100);
                case "minusOnePercentInt" -> Math.round((rawValue(itemId, p.source()) - 1) * 100);
                case "literal" -> (int) Math.round(p.literal());
                case "text" -> p.text();
                default -> p.text();
            };
        }
        return result;
    }

    /**
     * 参数原始数值：物品定义值优先；未定义时优先取机制注册表的静态默认，
     * 再回退 Config 值（尚未迁移的机制）。避免已迁移机制在 Config 项删除后显示 0。
     */
    private static double rawValue(String itemId, String source) {
        if ("chargedMovementPenalty".equals(source)) return Config.getChargedAttackMovementSpeedPenalty();
        if ("counterPulseInitialMultiplier".equals(source)) return CounterPulseBehavior.CHARGE_MIN_VALUE;
        if ("assaultMaxSpeedBonus".equals(source)) {
            // 强袭攻速曲线的渐近增幅为 speed_scale × atan(+∞)。
            return Math.max(0.0D, rawValue(itemId, "assaultSpeedScale")) * (Math.PI / 2.0D);
        }
        String[] mapping = MECHANIC_VALUE_SOURCES.get(source);
        Object configValue = Config.getValue(source);
        double fallback = configValue instanceof Number number ? number.doubleValue() : 0.0D;
        if (mapping != null) {
            Double registered = com.gytrinket.gytrinket.core.defs.MechanicValueDefs
                    .getDefaultValue(mapping[0], mapping[1]);
            if (registered != null) {
                fallback = registered;
            }
        }
        double value = mechanicValue(itemId, source, fallback);
        return switch (source) {
            case "grudgeFadePercent", "infuseShieldCostRatio" -> Math.max(0.0D, Math.min(1.0D, value));
            case "infuseDischargesPerSecond" -> Math.max(1.0D, Math.min(20.0D, value));
            case "grudgeFadeBase", "assaultBaseSelfDamagePerSecond", "infuseMinimumShield",
                    "infuseAddedDamageMultiplier" -> Math.max(0.0D, value);
            default -> value;
        };
    }

    /**
     * 机制参数取值（tooltip 显示"当前定义的值"）：映射表命中时按物品解析
     * item_definitions 数据包 {@code values} 段 + 客户端 UI 覆写，未声明回退传入默认值。
     * 供数据驱动参数解析与硬编码模块 tooltip 共用。
     */
    public static double mechanicValue(String itemId, String source, double fallback) {
        String[] mapping = MECHANIC_VALUE_SOURCES.get(source);
        if (mapping == null) {
            return fallback;
        }
        if (FMLEnvironment.dist == Dist.DEDICATED_SERVER) {
            return DefsManager.resolveMechanicValueForItem(ServerLifecycleHooks.getCurrentServer(),
                    itemId, mapping[0], mapping[1], fallback);
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.core.RegistryAccess access = mc.level != null ? mc.level.registryAccess() : null;
        return DefsManager.clientResolveMechanicValueForItem(access, itemId, mapping[0], mapping[1], fallback);
    }
}
