package com.gytrinket.shared.defs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Fixed default-definition samples: every expedition item override has a matching main default
 * at the same resource path, differs from it, and keeps the documented override fields.
 */
public final class ExpeditionOverridesRegression {
    private static final Path MAIN = Path.of("src", "main", "resources", "data", "gytrinket", "gytrinket",
            "item_definitions");
    private static final Path EXPEDITION = Path.of("src", "expedition", "resources", "data", "gytrinket", "gytrinket",
            "item_definitions");

    private ExpeditionOverridesRegression() {}

    public static void run() {
        try (var stream = Files.list(EXPEDITION)) {
            List<Path> overrides = stream.filter(path -> path.getFileName().toString().endsWith(".json")).sorted().toList();
            check(!overrides.isEmpty(), "expedition override directory is present");
            for (Path overrideFile : overrides) {
                String name = overrideFile.getFileName().toString();
                Path mainFile = MAIN.resolve(name);
                check(Files.isRegularFile(mainFile), "expedition override has a main default partner: " + name);
                JsonObject override = items(readJson(overrideFile));
                JsonObject defaults = items(readJson(mainFile));
                for (var entry : override.entrySet()) {
                    check(defaults.has(entry.getKey()), "override item exists in defaults: " + entry.getKey());
                    check(!defaults.get(entry.getKey()).equals(entry.getValue()),
                            "expedition definition differs from the main default: " + entry.getKey());
                }
            }
        } catch (IOException error) {
            throw new AssertionError("Failed to read expedition override definitions", error);
        }

        // Fixed samples of the documented override priority: expedition fields win over the main default.
        JsonObject adaptive = item(EXPEDITION, "adaptive_armor_module.json", "gytrinket:adaptive_armor_module");
        check(!adaptive.get("mechanic").getAsBoolean(), "expedition disables adaptive armor mechanics");
        JsonObject regenAttributes = item(EXPEDITION, "regen_module.json", "gytrinket:regen_module")
                .getAsJsonObject("attributes");
        check(regenAttributes.get("recovery_efficiency_percent").getAsDouble() == 0.3,
                "expedition recovery efficiency wins over main default");
        check(regenAttributes.get("player_health_independent").getAsDouble() == -0.1,
                "expedition adds its health vulnerability attribute");
        JsonObject shieldValues = item(EXPEDITION, "shield_gy.json", "gytrinket:shield_gy")
                .getAsJsonObject("shieldValues");
        check(shieldValues.get("shield_cooldown_time").getAsDouble() == 10.0,
                "expedition shield cooldown wins over main default");
        JsonObject conversion = item(EXPEDITION, "transformation_module.json", "gytrinket:transformation_module")
                .getAsJsonObject("values").getAsJsonObject("conversion_items");
        check(conversion.getAsJsonObject("conversion_ratio").get("value").getAsDouble() == 0.5,
                "expedition conversion ratio wins over main default");
    }

    private static JsonObject readJson(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static JsonObject items(JsonObject root) {
        JsonElement items = root.get("items");
        return items != null && items.isJsonObject() ? items.getAsJsonObject() : new JsonObject();
    }

    private static JsonObject item(Path directory, String fileName, String itemId) {
        try {
            JsonObject item = items(readJson(directory.resolve(fileName))).getAsJsonObject(itemId);
            check(item != null, "fixed override sample exists: " + itemId);
            return item;
        } catch (IOException error) {
            throw new AssertionError("Failed to read fixed override sample " + fileName, error);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
