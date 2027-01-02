package com.gytrinket.gytrinket.core.defs;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Platform regression cases for definition snapshots and the client sync lifecycle. */
public final class DefsSnapshotRegression {
    private DefsSnapshotRegression() {}

    public static void run() {
        DefsTypes.ItemDefinition base = new DefsTypes.ItemDefinition(true, false, List.of("set"), null,
                Map.of("power", DefsTypes.ParamValue.of(2)), null, null);
        DefsTypes.ItemDefinition merged = DefsTypes.ItemDefinition.merge(base,
                new DefsTypes.ItemDefinition(null, false, null, List.of(),
                        Map.of("power", DefsTypes.ParamValue.of(4)), null, null));
        check(merged.sets().equals(List.of("set")) && merged.shieldTypes().isEmpty(),
                "absent and empty overrides differ");
        check(merged.shieldValues().get("power").value() == 4, "shared definition merge keeps per-key values");

        try {
            Path dir = Files.createTempDirectory("gytrinket-defs-");
            Path layer = dir.resolve("override_layer_1.json");
            Path ui = dir.resolve(DefsManager.OVERRIDES_FILE_NAME);
            try {
                Files.writeString(layer, shieldJson(42));
                Files.writeString(ui, shieldJson(123));
                DefsOverrideIO.State local = DefsOverrideIO.readOverrides(dir);
                check(DefsLoader.loadCandidate(resources(false), local), "initial data pack loads");
                Files.delete(ui);
                DefsOverrideIO.State changed = DefsOverrideIO.readOverrides(dir);
                check(cooldown() == 123 && DefsManager.ITEM_UI_OWNED.contains(ID),
                        "reading the next layer cannot mutate active UI overrides");
                reloadAndReconnect(changed);
            } finally {
                Files.deleteIfExists(layer);
                Files.deleteIfExists(ui);
                Files.deleteIfExists(dir);
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static final String ID = "gytrinket:shield_gy";

    private static void reloadAndReconnect(DefsOverrideIO.State changed) {
        var previous = DefsManager.currentSnapshot();
        long sequence = DefsManager.loadSequence;
        check(!DefsLoader.loadCandidate(resources(true), changed), "reject invalid definition");
        check(DefsManager.currentSnapshot() == previous && DefsManager.loadSequence == sequence,
                "rejected reload preserves the published snapshot and revision");
        check(DefsManager.ITEM_UI_OWNED.contains(ID) && cooldown() == 123,
                "rejected reload preserves effective values and UI ownership");

        DefsClientView.clearClientSync();
        check(DefsManager.getItemSet("local").contains(ID), "disconnect keeps integrated server data");
        DefsClientView.applyClientSync(Map.of("old", true), List.of("mechanic_item"),
                Map.of("mechanic_item", List.of("set")), List.of(), Map.of(),
                DefsQueries.getServerShieldTypeOverrides(), Map.of(), 77L,
                List.of(new DefsTypes.AttributeEntry("local_attribute", "PERCENT", "")),
                Map.of(ID, Map.of("set", Map.of("power", DefsTypes.ParamValue.of(17)))));
        check(DefsClientView.clientResolveMechanicValueForItem(ID, "set", "power", 0) == 17,
                "server A mechanic values are part of the synced view");
        check(DefsManager.clientRevision() == 77L, "client sync publishes its revision");
        check(DefsClientView.clientIsSpecialMechanic("mechanic_item"), "client sync publishes mechanic items");
        check(DefsClientView.itemSetContains("set", "mechanic_item"), "client derives item sets");
        check(DefsClientView.clientAttributeType("local_attribute") != null, "synced attributes");
        check(DefsClientView.clientItemShieldTypes(ID).equals(List.of("old"))
                && DefsClientView.clientResolveShieldParam(ID, "old", "cooldown", 0) == 123,
                "server sends effective item parameters");

        DefsClientView.clearClientSync();
        check(DefsManager.clientRevision() == -1L, "disconnect resets the synced revision");
        check(!DefsClientView.clientIsSpecialMechanic("mechanic_item")
                && !DefsClientView.itemSetContains("set", "mechanic_item")
                && DefsClientView.clientShieldTypes().isEmpty(), "disconnect clears the client view");
        DefsClientView.applyClientSync(Map.of("new", true), List.of(), Map.of(), List.of(), Map.of(),
                Map.of(), Map.of("new", Map.of("cooldown", 10.0)), 2L);
        check(DefsClientView.clientItemShieldTypes(ID).isEmpty()
                && DefsClientView.clientResolveShieldParam(ID, "new", "cooldown", 0) == 10
                && DefsClientView.clientAttributeType("local_attribute") == null
                && DefsClientView.clientResolveMechanicValueForItem(ID, "set", "power", 0) == 0,
                "server B never inherits local or server A item values");
        check(DefsManager.getItemSet("local").contains(ID) && DefsManager.currentSnapshot() == previous
                && cooldown() == 123, "remote sync leaves server data intact");
        DefsClientView.clearClientSync();
        check(DefsLoader.loadCandidate(resources(false), changed), "repaired pack loads");
        check(DefsManager.loadSequence == sequence + 1 && !DefsManager.ITEM_UI_OWNED.contains(ID)
                && cooldown() == 42, "successful reload publishes the entire candidate");
        var removed = new DefsOverrideIO.State();
        removed.mechanics.put("gytrinket:local", DefsTypes.SpecialMechanicOverride.removedState());
        check(DefsLoader.loadCandidate(resources(false), removed), "remove the only legacy association");
        check(!DefsQueries.getServerAllEffectiveSets().containsKey("gytrinket:local")
                        && DefsQueries.getServerDataPackMechanicSets().equals(List.of("attack_cooldown_efficiency_items", "legacy")),
                "legacy candidate survives UI removal, but replaced and removed data-pack definitions do not");
        checkSyncedMechanicDefaults();
        check(DefsLoader.loadCandidate(resources(false), new DefsOverrideIO.State()), "remove test overrides");
    }

    private static void checkSyncedMechanicDefaults() {
        String item = "minecraft:red_wool";
        String set = "attack_cooldown_efficiency_items";
        var recovery = new DefsTypes.ParamValue(0.15, false);
        var attack = Map.of("trigger", new DefsTypes.ParamValue(1, false),
                "vulnerability", new DefsTypes.ParamValue(0.5, false));
        var state = new DefsOverrideIO.State();
        state.items.put(item, new DefsTypes.ItemDefinition(true, false, List.of(set), null,
                null, Map.of(set, attack), null));
        check(DefsLoader.loadCandidate(resources(false), state), "load explicit UI override over a data pack");
        check(DefsManager.currentSnapshot().itemDefinitions.get(item).values().get(set).equals(attack),
                "server uses the merged attack-only definition");
        var defaults = DefsQueries.getServerItemMechanicValues();
        check(defaults.get(item).get(set).equals(Map.of("recovery_efficiency", recovery)),
                "the sync baseline preserves data pack values and stacking flags before UI overrides");
        try {
            DefsClientView.applyClientSync(Map.of(), List.of(item), Map.of(item, List.of(set)), List.of(),
                    DefsQueries.getServerSpecialMechanicOverrides(), Map.of(), Map.of(), 78L, List.of(), defaults);
            check(DefsClientView.clientMechanicParamsForItem(item, set).equals(attack)
                    && DefsClientView.clientResolveMechanicValueForItem(item, set, "recovery_efficiency", 0) == 0,
                    "synced attack-only effects cannot leak the original recovery value");
            DefsClientView.applyClientSync(Map.of(), List.of(item), Map.of(item, List.of(set)), List.of(),
                    Map.of(), Map.of(), Map.of(), 79L, List.of(), defaults);
            check(DefsClientView.clientMechanicParamsForItem(item, set).equals(Map.of("recovery_efficiency", recovery)),
                    "resetting the UI override restores the original recovery-only definition");
        } finally {
            DefsClientView.clearClientSync();
        }
        state.items.put(item, new DefsTypes.ItemDefinition(true, false, List.of(set, "other"), null,
                null, Map.of("other", attack), null));
        check(DefsLoader.loadCandidate(resources(false), state), "retain another group's UI override after reset");
        check(DefsQueries.effectiveMechanicValuesOf(item).get(set).equals(Map.of("recovery_efficiency", recovery))
                && DefsQueries.effectiveMechanicValuesOf(item).get("other").equals(attack),
                "server restores the data pack group independently of unrelated UI edits");
        state.items.put(item, new DefsTypes.ItemDefinition(null, false, null, null,
                null, Map.of(set, attack), null));
        check(DefsLoader.loadCandidate(resources(false), state), "load a value-only layer");
        check(!DefsQueries.getServerSpecialMechanicOverrides().containsKey(item)
                && DefsQueries.getServerItemMechanicValues().get(item).get(set).equals(attack),
                "a value-only layer stays in the sync baseline when no explicit mechanism is sent");
    }

    private static String shieldJson(int cooldown) {
        return """
                {"items":{"%s":{"shieldTypes":["old"],"shieldValues":{"cooldown":%d}}}}
                """.formatted(ID, cooldown);
    }

    private static double cooldown() {
        return DefsManager.SERVER_ITEM_OVERRIDES.get(ID).shieldValues().get("cooldown").value();
    }

    private static Resource legacy(String set) {
        String json = "{\"sets\":[\"" + set + "\"]}";
        return new Resource("test", () -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static ResourceManager resources(boolean broken) {
        return (ResourceManager) Proxy.newProxyInstance(ResourceManager.class.getClassLoader(),
                new Class<?>[]{ResourceManager.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("listResources")) throw new AssertionError(method);
                    String folder = (String) args[0];
                    if (folder.equals("gytrinket/special_mechanics")) {
                        return Map.of(new ResourceLocation("gytrinket", folder + "/local.json"), legacy("legacy"),
                                new ResourceLocation("minecraft", folder + "/red_wool.json"), legacy("replaced"),
                                new ResourceLocation("minecraft", folder + "/blue_wool.json"), legacy("deleted"));
                    }
                    String json = switch (folder) {
                        case "gytrinket/item_sets" -> "{\"items\":[\"" + ID + "\"]}";
                        case "gytrinket/item_definitions" -> broken ? "{\"items\":false}" : """
                                {"items":{"minecraft:red_wool":{
                                  "mechanic":true,"sets":["attack_cooldown_efficiency_items"],
                                  "values":{"attack_cooldown_efficiency_items":{
                                    "recovery_efficiency":{"value":0.15,"stackable":false}
                                  }}
                                },"minecraft:blue_wool":{"removed":true}}}
                                """;
                        default -> null;
                    };
                    if (json == null) return Map.of();
                    return Map.of(new ResourceLocation("gytrinket", folder + "/local.json"),
                            new Resource("test", () -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))));
                });
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
