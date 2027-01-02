package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.defs.DefsManager.ParamValue;
import com.gytrinket.gytrinket.core.tooltip.MechanicTooltips;
import com.gytrinket.gytrinket.core.tooltip.TooltipConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class TooltipValueTests {
    private static final Pattern SLOT = Pattern.compile("%(?:\\d+\\$)?s");

    @GameTest(template = "empty", batch = "tooltip_values")
    public static void tooltipValuesInAllLanguages(GameTestHelper test) {
        expect("20", TooltipConfig.formatDecimal((1.2 - 1) * 100));
        // 直接执行已加载的规则，验证换算从同步配置取值，而非模板中的固定数字。
        checkRule("charged_attack_effect", "gytrinket:charged_attack_module",
                Math.abs(Config.getChargedAttackMovementSpeedPenalty()) * 100);
        checkRule("shockwave_module_desc", "gytrinket:shockwave_module",
                (Config.getWingmanShockwaveDamageMultiplier() - 1) * 100,
                (Config.getWingmanShockwaveSplashLengthMultiplier() - 1) * 100);
        expect("+50%", TooltipConfig.formatAttribute("shield_damage_reduction", -0.5, true));
        expect("+20%", TooltipConfig.formatAttribute("player_damage_reduction", 0.2, true));
        expect("+20%", TooltipConfig.formatAttribute("knockback_resistance", 0.2, false));
        expect("-0.2", TooltipConfig.formatAttribute("player_health", -0.2, false));
        checkEfficiencyDescription();
        checkMechanicTitles();
        checkMechanicSelector(test);
        checkConstructStandbyHint();
        checkRule("infuse_effect", "gytrinket:infuse_module", 0.1, 8, 4, 12);
        for (String locale : new String[]{"zh_cn", "en_us", "de_de", "ja_jp", "ko_kr", "ru_ru"}) {
            Map<String, String> translations = new HashMap<>();
            String path = "/assets/gytrinket/lang/" + locale + ".json";
            try (var stream = TooltipConfig.class.getResourceAsStream(path)) {
                if (stream == null) throw new IllegalStateException("Missing " + path);
                Language.loadFromJson(stream, translations::put);
            } catch (IOException e) {
                throw new IllegalStateException(path, e);
            }
            checkTranslations(locale, translations);
        }
        test.succeed();
    }

    private static void checkMechanicSelector(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        String item = "gytrinket:adaptive_armor_module";
        String set = "adaptive_armor_items";
        if (MechanicValueDefs.allSets().contains(set) || !DefsManager.clientSpecialMechanicSets(access, item).contains(set)) {
            throw new IllegalStateException("Expected an item-defined mechanic without numeric parameters");
        }
        try {
            DefsManager.setClientOverrides(Map.of(item, DefsManager.SpecialMechanicOverride.removedState(),
                    "minecraft:stone", DefsManager.SpecialMechanicOverride.declared(
                            List.of("adaptive_armor_shield_effect_items", "extra_items"))), Map.of());
            var candidates = DefsManager.clientAllMechanicSets(access);
            if (!DefsManager.clientSpecialMechanicSets(access, item).isEmpty()
                    || !candidates.containsAll(List.of(set, "adaptive_armor_shield_effect_items", "extra_items"))
                    || candidates.stream().distinct().count() != candidates.size()) {
                throw new IllegalStateException("A disabled mechanic must stay selectable exactly once");
            }
        } finally {
            DefsManager.clearClientView();
        }
    }

    private static void checkMechanicTitles() {
        var rule = new TooltipConfig(DefsManager.getTooltipRules().stream()
                .filter(r -> "charged_attack_effect".equals(r.descriptionKey())).findFirst().orElseThrow());
        String item = "gytrinket:charged_attack_module";
        var lines = new ArrayList<Component>();
        var companions = Map.of("adaptive_armor_items", ChatFormatting.GREEN,
                "adaptive_armor_shield_effect_items", ChatFormatting.LIGHT_PURPLE,
                "journey_module_items", ChatFormatting.GOLD,
                "orbit_array_required_items", ChatFormatting.GOLD);
        for (var other : companions.entrySet()) {
            lines.clear();
            String set = other.getKey();
            var tooltip = new MechanicTooltips(item, (owner, mechanic) -> {
                expect(item, owner);
                return Map.of("charged_attack_items", "Alias %s", set, "Second").getOrDefault(mechanic, "");
            });
            tooltip.addBuiltins(set::equals, type -> lines.add(Component.literal("builtin")));
            tooltip.addConfigured(rule, () -> lines.add(Component.literal("effect")));
            boolean orbit = set.equals("orbit_array_required_items");
            if (orbit) tooltip.addOrbit(() -> lines.add(Component.literal("orbit")));
            tooltip.addOptionalAliases(List.of(set, rule.getItemSetName()), null);

            tooltip.appendTo(lines, () -> false);
            if (lines.size() != 2) throw new IllegalStateException("Expected two collapsed titles for " + set);
            checkAlias(lines.get(orbit ? 0 : 1), "Alias %s", rule.getTitleColor());
            checkAlias(lines.get(orbit ? 1 : 0), "Second", other.getValue());

            lines.clear();
            tooltip.appendTo(lines, () -> true);
            var expected = orbit ? List.of("Alias %s", "effect", "Second", "orbit")
                    : List.of("Second", "builtin", "Alias %s", "effect");
            if (!lines.stream().map(Component::getString).filter(s -> !s.isEmpty()).toList().equals(expected)) {
                throw new IllegalStateException("Shift must keep both aliases and their effects for " + set);
            }
        }

        // Repeated rules must not collapse one mechanic. A disabled modifier must not leak its alias.
        lines.clear();
        var single = new MechanicTooltips(item, (owner, set) -> "Only");
        single.addConfigured(rule, () -> lines.add(Component.literal("first")));
        single.addConfigured(rule, () -> lines.add(Component.literal("second")));
        single.addOptionalAliases(List.of(rule.getItemSetName(), "attack_cooldown_efficiency_items"),
                new TooltipConfig.EfficiencyDescription(null, Map.of()));
        single.appendTo(lines, () -> { throw new IllegalStateException("A single title cannot fold"); });
        if (!lines.stream().map(Component::getString).filter(s -> !s.isEmpty()).toList()
                .equals(List.of("Only", "first", "second"))) {
            throw new IllegalStateException("Duplicate title, hidden alias or missing description");
        }

        // A set without a tooltip rule contributes a title only when renamed.
        lines.clear();
        var optional = new MechanicTooltips(item, (owner, set) -> "silent".equals(set) ? "" : "Same");
        optional.addConfigured(rule, () -> lines.add(Component.literal("effect")));
        optional.addOptionalAliases(List.of("silent", "optional", "optional"), null);
        optional.appendTo(lines, () -> false);
        if (lines.size() != 2) throw new IllegalStateException("Count by set, not alias text or raw rule count");
        checkAlias(lines.get(0), "Same", rule.getTitleColor());
        checkAlias(lines.get(1), "Same", ChatFormatting.GOLD);
    }

    private static void checkAlias(Component line, String text, ChatFormatting color) {
        if (line.getContents() instanceof TranslatableContents
                || !line.getStyle().equals(Component.literal(text).withStyle(color).getStyle())) {
            throw new IllegalStateException("Expected a literal title with original color for " + text);
        }
        expect(text, line.getString());
    }

    private static void checkConstructStandbyHint() {
        var lines = new ArrayList<Component>();
        TooltipConfig.appendConstructStandbyHint(lines, List.of());
        TooltipConfig.appendConstructStandbyHint(lines, List.of("assault_drone_module_items", "turret_war_machine_items",
                "wingman_interceptor_module_items", "orbit_array_required_items"));
        if (!lines.isEmpty()) throw new IllegalStateException("Only construct builders should have a standby hint");

        var builders = List.of("drone_module_items", "wingman_module_items", "swarm_module_items", "turret_module_items");
        for (String builder : builders) {
            TooltipConfig.appendConstructStandbyHint(lines, List.of(builder));
            if (lines.size() != 1) throw new IllegalStateException("Expected one standby hint for " + builder);
            lines.clear();
        }
        TooltipConfig.appendConstructStandbyHint(lines, builders);
        if (lines.size() != 1 || !(lines.get(0).getContents() instanceof TranslatableContents hint)
                || !"tooltip.gytrinket.construct_standby_hint".equals(hint.getKey()) || hint.getArgs().length != 1
                || !(hint.getArgs()[0] instanceof Component key) || !(key.getContents() instanceof KeybindContents binding)
                || !"key.gytrinket.switch_array".equals(binding.getName())) {
            throw new IllegalStateException("Expected one standby hint with the current switch-array binding");
        }
    }

    private static void checkEfficiencyDescription() {
        var titan = TooltipConfig.EfficiencyDescription.from(Map.of(
                "trigger", ParamValue.of(1), "vulnerability", ParamValue.of(0.5)), key -> false);
        expect("efficiency_when_attacking", titan.conditionKey());
        if (titan.effects().size() != 1) throw new IllegalStateException("Unexpected default effects on attack");
        expect("+50%", TooltipConfig.formatAttribute("vulnerability", titan.effects().get("vulnerability").value(), true));

        var idle = TooltipConfig.EfficiencyDescription.from(Map.of(
                "trigger", ParamValue.of(0), "attribute.melee_damage", ParamValue.of(-2),
                "attribute.unknown", ParamValue.of(2), "vulnerability", ParamValue.of(0)), "melee_damage"::equals);
        expect("efficiency_when_idle", idle.conditionKey());
        if (!idle.effects().equals(Map.of("melee_damage", ParamValue.of(-2)))) {
            throw new IllegalStateException("Idle tooltip includes a zero or unregistered attribute");
        }

        var warmer = TooltipConfig.EfficiencyDescription.from(Map.of(
                "recovery_efficiency", ParamValue.of(0.15), "shield_cooldown_reduction", ParamValue.of(0)), key -> true);
        if (warmer.conditionKey() != null || warmer.effects().size() != 1) {
            throw new IllegalStateException("Legacy efficiency display should retain the recovery-only template");
        }
        var disabled = TooltipConfig.EfficiencyDescription.from(Map.of(
                "trigger", ParamValue.of(1), "vulnerability", ParamValue.of(0)), key -> true);
        if (!disabled.effects().isEmpty()) throw new IllegalStateException("An empty efficiency modifier must be hidden");
    }

    private static void checkTranslations(String locale, Map<String, String> translations) {
        check(locale, translations, "construct_standby_hint", 1);
        check(locale, translations, "efficiency_when_attacking");
        check(locale, translations, "efficiency_when_idle");
        check(locale, translations, "infuse");
        check(locale, translations, "infuse_effect", 0.1, 8, 4, 12);
        for (String key : new String[]{"minimum_shield", "shield_cost_ratio", "added_damage_multiplier", "discharges_per_second"}) {
            String label = translations.get("gui.gytrinket.mechanic_value.infuse." + key);
            if (label == null || label.isBlank()) throw new IllegalStateException(locale + " missing Infuse " + key);
        }
        check(locale, translations, "efficiency_vulnerability");
        for (String key : new String[]{"trigger", "vulnerability", "when_idle", "when_attacking"}) {
            String label = translations.get("gui.gytrinket.mechanic_value.attack_cooldown_efficiency." + key);
            if (label == null || label.isBlank()) throw new IllegalStateException(locale + " missing efficiency " + key);
        }
        check(locale, translations, "shield_type.reflect_desc", 1.5);
        check(locale, translations, "shield_type.siphon_desc", 5, 0.3, 30, 40);
        check(locale, translations, "barrier_effect", 2.5, 2.5);
        check(locale, translations, "formation_array_effect", 2, 0.8);
        check(locale, translations, "adaptive_armor_effect", 0.875, 50, 2.5, 1, 39.5);
        check(locale, translations, "ghost_fuselage_desc", 2, 300, 7.5, 0.5, 0.7);
        check(locale, translations, "wingman_module_desc", 1, 24.5, 3, 0.55, 0.5, 2.475, 1.25, 25);
        check(locale, translations, "mothership_body_desc", 4, 1.6, 0.08, 0.67, 4, 1);
        check(locale, translations, "shield_type.aura_desc", 5, 3.5, 0.75, 0.042, 1.2, 3);
        check(locale, translations, "turret_war_machine_desc", 2, 3, 1, 115, 2.2, 4, 15);
        check(locale, translations, "counter_pulse_effect", 3, 1.3, 1, 0.75);
        check(locale, translations, "shockwave_module_desc", 20, 12.5);
        check(locale, translations, "engineering_fuselage_desc", 2);
    }

    private static void check(String locale, Map<String, String> translations, String name, double... values) {
        String key = "tooltip.gytrinket." + name;
        String template = translations.get(key);
        if (template == null || SLOT.matcher(template.replace("%%", "")).results().count() != values.length) {
            throw new IllegalStateException(locale + " " + key + " expected " + values.length + " slots in " + template);
        }
        Object[] args = Arrays.stream(values).mapToObj(TooltipConfig::formatDecimal).toArray();
        // A test-only key forces use of this locale even when the server has loaded English.
        String actual = Component.translatableWithFallback("test." + locale + "." + key, template, args).getString();
        String expected = String.format(Locale.ROOT, template, Arrays.stream(values)
                .mapToObj(value -> BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()).toArray());
        if (!actual.equals(expected) || SLOT.matcher(actual).find() || actual.contains("%%")) {
            throw new IllegalStateException(locale + " " + key + " expected " + expected + ", got " + actual);
        }
    }

    private static void checkRule(String key, String item, double... expected) {
        var rule = DefsManager.getTooltipRules().stream().filter(r -> key.equals(r.descriptionKey()))
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing rule for " + key));
        Object[] actual = new TooltipConfig(rule).getFormatter().formatParameters(item);
        if (actual.length != expected.length) throw new IllegalStateException("Wrong argument count for " + key);
        for (int i = 0; i < actual.length; i++) {
            expect(TooltipConfig.formatDecimal(expected[i]), TooltipConfig.formatDecimal(((Number) actual[i]).doubleValue()));
        }
    }

    private static void expect(String expected, String actual) {
        if (!expected.equals(actual)) throw new IllegalStateException("Expected " + expected + ", got " + actual);
    }
}
