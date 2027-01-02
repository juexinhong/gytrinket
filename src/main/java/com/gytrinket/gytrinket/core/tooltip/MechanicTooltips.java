package com.gytrinket.gytrinket.core.tooltip;

import com.gytrinket.gytrinket.core.attack_cooldown.EfficiencyEffects;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** One hover. Count only the distinct titles that will actually be drawn, then expand descriptions lazily. */
public final class MechanicTooltips {
    public enum Builtin {
        ARMOR("adaptive_armor_items", "adaptive_armor_enabled", ChatFormatting.GREEN),
        BOND("adaptive_armor_shield_effect_items", "adaptive_armor_shield_effect", ChatFormatting.LIGHT_PURPLE),
        DRONE("drone_module_items", "drone_module", ChatFormatting.GRAY),
        ASSAULT("assault_drone_module_items", "assault_drone_module", ChatFormatting.GOLD),
        DEFENSE("defense_drone_module_items", "defense_drone_module", ChatFormatting.BLUE),
        QUICK("gytrinket:quick_reconstruction_module", "quick_reconstruction_module", ChatFormatting.GREEN),
        WINGMAN("wingman_module_items", "wingman_module", ChatFormatting.GRAY),
        INTERCEPTOR("wingman_interceptor_module_items", "wingman_interceptor_module", ChatFormatting.GRAY),
        NANO_REGEN("wingman_nano_regen_module_items", "wingman_nano_regen_module", ChatFormatting.GREEN),
        SWARM("swarm_module_items", "swarm_module", ChatFormatting.GRAY),
        TURRET("turret_module_items", "turret_module", ChatFormatting.GRAY),
        POINT_DEFENSE("turret_point_defense_items", "turret_point_defense_module", ChatFormatting.AQUA),
        WAR_MACHINE("turret_war_machine_items", "turret_war_machine_module", ChatFormatting.GOLD),
        COUNTER_ARTILLERY("turret_counter_artillery_items", "turret_counter_artillery_module", ChatFormatting.LIGHT_PURPLE),
        BARRIER("barrier_items", "barrier", ChatFormatting.DARK_PURPLE),
        JOURNEY("journey_module_items", "journey_module", ChatFormatting.GOLD);

        private final String id;
        private final String key;
        private final ChatFormatting color;

        Builtin(String id, String key, ChatFormatting color) {
            this.id = id;
            this.key = key;
            this.color = color;
        }
    }

    public static final String ORBIT = "orbit_array_required_items";
    private static final Builtin[] BUILTINS = Builtin.values();
    private record Section(Component title, boolean separated, Runnable description) {}

    private final String itemId;
    private final BiFunction<String, String, String> aliases;
    private final List<Section> sections = new ArrayList<>();
    private final Set<String> titledSets = new HashSet<>();

    public MechanicTooltips(String itemId, BiFunction<String, String, String> aliases) {
        this.itemId = itemId;
        this.aliases = aliases;
    }

    public void addBuiltins(Predicate<String> matchesSet, Consumer<Builtin> describe) {
        for (Builtin type : BUILTINS) {
            // Quick reconstruction is bound to one item, not an editable mechanic set.
            boolean fixed = type == Builtin.QUICK;
            if (!(fixed ? type.id.equals(itemId) : matchesSet.test(type.id))) continue;
            add(type.id, fixed ? "" : aliases.apply(itemId, type.id), type.key, type.color,
                    type == Builtin.ARMOR || type == Builtin.BOND, () -> describe.accept(type));
        }
    }

    public void addConfigured(TooltipConfig config, Runnable description) {
        String set = config.getItemSetName();
        add(set, aliases.apply(itemId, set), config.getTitleKey(), config.getTitleColor(), true, description);
    }

    public void addOrbit(Runnable description) {
        add(ORBIT, aliases.apply(itemId, ORBIT), "orbit_array_required", ChatFormatting.GOLD, true, description);
    }

    public void addOptionalAliases(List<String> sets, TooltipConfig.EfficiencyDescription efficiency) {
        for (String set : sets) {
            if (titledSets.contains(set)) continue;
            if (EfficiencyEffects.SET.equals(set) && efficiency != null && efficiency.effects().isEmpty()) continue;
            String alias = aliases.apply(itemId, set);
            if (!alias.isEmpty()) add(set, alias, null, ChatFormatting.GOLD, false, null);
        }
    }

    private void add(String set, String alias, String key, ChatFormatting color, boolean separated, Runnable description) {
        MutableComponent title = null;
        if (!titledSets.contains(set)) {
            if (!alias.isEmpty()) {
                title = Component.literal(alias);
            } else if (key != null) {
                String translation = "tooltip.gytrinket." + key;
                MutableComponent original = Component.translatable(translation);
                if (!original.getString().equals(translation)) title = original;
            }
            if (title != null) {
                titledSets.add(set);
                title.withStyle(color != null ? color : ChatFormatting.GOLD);
            }
        }
        sections.add(new Section(title, separated, description));
    }

    public void appendTo(List<Component> lines, BooleanSupplier shiftDown) {
        boolean collapse = titledSets.size() > 1 && !shiftDown.getAsBoolean();
        for (Section section : sections) {
            if (!collapse && section.separated()) lines.add(Component.empty().withStyle(ChatFormatting.GRAY));
            if (section.title() != null) lines.add(section.title());
            if (!collapse && section.description() != null) section.description().run();
        }
    }
}
