package com.gytrinket.gytrinket.core.tooltip;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import net.minecraft.ChatFormatting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 工具提示配置模型
 * 统一管理物品工具提示的显示规则
 *
 * 定义类数据（物品集合、工具提示规则）现由 datapack 提供：
 * - 物品集合匹配：持有系统名，从客户端同步后的 registryAccess 实时查询
 * - 规则定义：从 {@link DefsManager.TooltipRuleDef} 构建，格式化参数按类型解析（引用 Config 配置值）
 */
public class TooltipConfig {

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
            Map.entry("ghostFuselageMinDecay", new String[]{"ghost_fuselage_items", "min_decay"}),
            Map.entry("ghostFuselageStealthSpeedBonusPerLevel", new String[]{"ghost_fuselage_items", "stealth_speed_bonus_per_level"}),
            Map.entry("chargedShieldChargeRatio", new String[]{"charged_shield_items", "charge_ratio"}),
            Map.entry("chargedShieldMaxBonus", new String[]{"charged_shield_items", "max_bonus"}),
            Map.entry("chargedShieldMovementSpeedPenalty", new String[]{"charged_shield_items", "move_speed_penalty"}),
            Map.entry("grudgeConversionRatio", new String[]{"grudge_items", "conversion_ratio"}),
            Map.entry("grudgeFadePercent", new String[]{"grudge_items", "fade_percent"}),
            Map.entry("grudgeFadeBase", new String[]{"grudge_items", "fade_base"}),
            Map.entry("grudgeMovementSpeedPenalty", new String[]{"grudge_items", "move_speed_penalty"}),
            Map.entry("assaultAttackSpeedPerStack", new String[]{"assault_items", "attack_speed_per_stack"}),
            Map.entry("assaultSelfDamagePerStack", new String[]{"assault_items", "self_damage_per_stack"}),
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
     * 按物品机制参数选择描述键：分支参数的覆盖值与 value 相等时命中（无覆盖视为 0）。
     * 用于同一机制按方向等参数切换文案。
     */
    public String selectDescriptionKey(String itemId) {
        for (DescriptionBranch branch : branches) {
            if (Math.abs(mechanicValue(itemId, branch.paramName(), 0.0) - branch.value()) < 1.0E-4) {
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
                case "percentInt" -> (int) (rawValue(itemId, p.source()) * 100);
                case "percent" -> rawValue(itemId, p.source()) * 100;
                case "seconds" -> rawValue(itemId, p.source()) / 20.0;
                case "absPercentInt" -> (int) (Math.abs(rawValue(itemId, p.source())) * 100);
                case "minusOnePercentInt" -> (int) ((rawValue(itemId, p.source()) - 1) * 100);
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
        return mechanicValue(itemId, source, fallback);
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
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.core.RegistryAccess access = mc.level != null ? mc.level.registryAccess() : null;
        return DefsManager.clientResolveMechanicValueForItem(access, itemId, mapping[0], mapping[1], fallback);
    }
}
