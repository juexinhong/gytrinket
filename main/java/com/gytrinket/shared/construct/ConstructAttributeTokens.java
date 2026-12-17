package com.gytrinket.shared.construct;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Construct attribute vocabulary. Version code converts the tokens to its local enums. */
public final class ConstructAttributeTokens {
    public enum Kind { TYPE, CATEGORY, EXCLUSION, SOURCE, EFFECT, VALUE, TAG }

    /** Effects understood by the stacking rules. Unknown vocabulary stays an ordinary tag. */
    public enum Effect {
        HEALTH, DAMAGE, ATTACK_SPEED, WEAPON_ATTACK_SPEED, BUILD_SPEED,
        MAX_COUNT, EXPLOSIVE_COUNT, MOVE_SPEED, ORBIT_SPEED, ROTATION_SPEED, SIZE
    }

    public enum ValueType { BASE, PERCENT, INDEPENDENT_MULTIPLY }

    private static final String PREFIX = "construct_";
    private static final Map<String, List<Token>> BY_FIRST_WORD = index();

    private ConstructAttributeTokens() {}

    private record Token(Kind kind, String text, String value) {}

    private static Map<String, List<Token>> index() {
        Map<String, List<Token>> index = new HashMap<>();
        add(index, Kind.TYPE, "wingman", "drone", "swarm", "turret");
        add(index, Kind.CATEGORY, "basic", "standard", "advanced", "weapon", "shield", "other");
        add(index, Kind.EXCLUSION, "non_weapon", "non_shield", "non_other");
        add(index, Kind.SOURCE, "evolution", "mothership", "overflow", "point_defense", "war_machine");
        add(index, Kind.EFFECT, "health", "damage", "count", "build_speed", "attack_speed",
                "weapon_attack_speed", "explosive_count", "move_speed", "orbit_speed", "rotation_speed", "size");
        add(index, Kind.VALUE, "base", "percent", "independent");
        // Match weapon_attack_speed before the shorter category weapon.
        index.values().forEach(list -> list.sort(Comparator.comparingInt((Token t) -> t.text.length()).reversed()));
        return index;
    }

    private static void add(Map<String, List<Token>> index, Kind kind, String... names) {
        for (String name : names) {
            int separator = name.indexOf('_');
            String first = separator < 0 ? name : name.substring(0, separator);
            String value = kind == Kind.EXCLUSION ? name.substring("non_".length()) : name;
            index.computeIfAbsent(first, ignored -> new ArrayList<>()).add(new Token(kind, name, value));
        }
    }

    public static boolean isConstructAttribute(String name) {
        return name.startsWith(PREFIX);
    }

    /** Map a matched EFFECT token to its stacking family; unknown tokens return null. */
    public static Effect effectFromToken(String token) {
        if (token == null) return null;
        return switch (token) {
            case "health" -> Effect.HEALTH;
            case "damage" -> Effect.DAMAGE;
            case "attack_speed" -> Effect.ATTACK_SPEED;
            case "weapon_attack_speed" -> Effect.WEAPON_ATTACK_SPEED;
            case "count" -> Effect.MAX_COUNT;
            case "build_speed" -> Effect.BUILD_SPEED;
            case "explosive_count" -> Effect.EXPLOSIVE_COUNT;
            case "move_speed" -> Effect.MOVE_SPEED;
            case "orbit_speed" -> Effect.ORBIT_SPEED;
            case "rotation_speed" -> Effect.ROTATION_SPEED;
            case "size" -> Effect.SIZE;
            default -> null;
        };
    }

    /** Map a matched VALUE token to its stacking rule; unknown tokens return null. */
    public static ValueType valueTypeFromToken(String token) {
        if (token == null) return null;
        return switch (token) {
            case "base" -> ValueType.BASE;
            case "percent" -> ValueType.PERCENT;
            case "independent" -> ValueType.INDEPENDENT_MULTIPLY;
            default -> null;
        };
    }

    /** Visit in source order so repeated effects, sources and value types keep last-write semantics. */
    public static void forEach(String name, BiConsumer<Kind, String> accept) {
        if (!isConstructAttribute(name)) return;
        int start = PREFIX.length();
        while (start < name.length()) {
            int end = name.indexOf('_', start);
            if (end < 0) end = name.length();
            if (start != end) {
                String word = name.substring(start, end);
                Kind kind = Kind.TAG;
                for (Token token : BY_FIRST_WORD.getOrDefault(word, List.of())) {
                    int limit = start + token.text.length();
                    if (name.startsWith(token.text, start)
                            && (limit == name.length() || name.charAt(limit) == '_')) {
                        word = token.value;
                        kind = token.kind;
                        end = limit;
                        break;
                    }
                }
                accept.accept(kind, word);
            }
            start = end + 1;
        }
    }
}
