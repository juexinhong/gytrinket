package com.gytrinket.gytrinket.core.defs;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;

import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable, item-scoped presentation metadata. Keys are stable ids, never localized labels. */
public final class MechanicNames {
    public static final int MAX_LENGTH = 32;
    public static final MechanicNames EMPTY = new MechanicNames(Map.of());
    private final Map<String, Map<String, String>> entries;

    private MechanicNames(Map<String, Map<String, String>> entries) {
        this.entries = Map.copyOf(entries);
    }

    public static String clientAlias(String itemId, String set) {
        return DefsManager.getClientMechanicNames().get(itemId, set);
    }

    public String get(String itemId, String set) {
        if (itemId == null || set == null) return "";
        return entries.getOrDefault(itemId, Map.of()).getOrDefault(set, "");
    }

    public static String label(String original, String alias) {
        return alias == null || alias.isBlank() || alias.equals(original) ? original : original + "（" + alias + "）";
    }

    public static boolean valid(String alias) {
        return alias != null && alias.length() <= MAX_LENGTH && alias.codePoints().noneMatch(c ->
                Character.isISOControl(c) || c == 0xA7 || c == 0x2028 || c == 0x2029
                        || Character.getType(c) == Character.SURROGATE || Character.getType(c) == Character.FORMAT);
    }

    /** null preserves a name on a values-only edit. Blank resets to the localized label. */
    MechanicNames with(String itemId, String set, String alias) {
        if (alias == null || !valid(alias)) return this;
        String name = alias.strip();
        if (get(itemId, set).equals(name)) return this;
        var names = new LinkedHashMap<>(entries.getOrDefault(itemId, Map.of()));
        if (name.isEmpty()) names.remove(set);
        else names.put(set, name);
        if (names.isEmpty()) return without(itemId);
        var next = new LinkedHashMap<>(entries);
        next.put(itemId, Map.copyOf(names));
        return new MechanicNames(next);
    }

    MechanicNames without(String itemId) {
        if (!entries.containsKey(itemId)) return this;
        var next = new LinkedHashMap<>(entries);
        next.remove(itemId);
        return new MechanicNames(next);
    }

    void writeJson(JsonObject root) {
        if (entries.isEmpty()) return;
        JsonObject items = new JsonObject();
        entries.forEach((id, names) -> {
            JsonObject values = new JsonObject();
            names.forEach(values::addProperty);
            items.add(id, values);
        });
        root.add("mechanicNames", items);
    }

    static MechanicNames readJson(JsonObject root) {
        if (!root.has("mechanicNames") || !root.get("mechanicNames").isJsonObject()) return EMPTY;
        var items = new LinkedHashMap<String, Map<String, String>>();
        root.getAsJsonObject("mechanicNames").entrySet().forEach(item -> {
            if (!item.getValue().isJsonObject() || item.getKey().isBlank()) return;
            var names = new LinkedHashMap<String, String>();
            item.getValue().getAsJsonObject().entrySet().forEach(e -> {
                var value = e.getValue();
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    putValid(names, e.getKey(), value.getAsString());
                }
            });
            if (!names.isEmpty()) items.put(item.getKey(), Map.copyOf(names));
        });
        return new MechanicNames(items);
    }

    private static void putValid(Map<String, String> names, String set, String alias) {
        if (!set.isBlank() && valid(alias) && !alias.isBlank()) names.put(set, alias.strip());
    }

    public CompoundTag toTag() {
        var tag = new CompoundTag();
        entries.forEach((id, names) -> {
            var values = new CompoundTag();
            names.forEach(values::putString);
            tag.put(id, values);
        });
        return tag;
    }

    public static MechanicNames fromTag(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return EMPTY;
        var items = new LinkedHashMap<String, Map<String, String>>();
        for (String id : tag.getAllKeys()) {
            var values = tag.getCompound(id);
            var names = new LinkedHashMap<String, String>();
            for (String set : values.getAllKeys()) putValid(names, set, values.getString(set));
            if (!names.isEmpty()) items.put(id, Map.copyOf(names));
        }
        return new MechanicNames(items);
    }
}
