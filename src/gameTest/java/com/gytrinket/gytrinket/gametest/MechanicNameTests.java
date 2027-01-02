package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.defs.DefsClientView;
import com.gytrinket.gytrinket.core.defs.DefsTypes;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicNames;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.defs.DefsItemOverrides;
import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.network.packet.ConfigDefsSyncMessage;
import com.gytrinket.gytrinket.network.packet.ConfigMechanicValuesMessage;
import net.minecraft.network.FriendlyByteBuf;
import java.util.List;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.Map;

/** Runs in the isolated game-test instance. Never overwrite an existing UI file. */
@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class MechanicNameTests {
    private static final String ITEM = "minecraft:red_wool";
    private static final String SET = "attack_cooldown_efficiency_items";
    private static final String NAME = "流光·蓄势";

    @GameTest(template = "verify_empty", batch = "mechanic_name_edit")
    public static void mechanicNamesSurviveReloadAndPreserveValues(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var file = FMLPaths.CONFIGDIR.get().resolve("gytrinket/gytrinket_ui_overrides.json");
        check(Files.notExists(file), "Use a clean, isolated GameTest config directory");
        try {
            check(DefsItemOverrides.editMechanic(server, ITEM, SET, null, null, " " + NAME + " "), "name-only edit failed");
            DefsItemOverrides.applyOverrides(server);
            check(NAME.equals(name()), "alias not read after reload");
            check(!DefsQueries.getServerSpecialMechanicOverrides().containsKey(ITEM), "alias materialized item values");
            check(DefsManager.getServerMechanicNames().get("minecraft:black_wool", SET).isEmpty(), "alias leaked to another item");
            check(DefsManager.getServerMechanicNames().get(ITEM, "infuse_items").isEmpty(), "alias leaked to another set");
            check(!DefsItemOverrides.editMechanic(server, ITEM, "missing_set", null, null, NAME), "undeclared set accepted");
            check(!DefsItemOverrides.editMechanic(server, ITEM, SET, Map.of("trigger", 0.5), Map.of(), "bad"), "invalid trigger accepted");
            check(NAME.equals(name()), "invalid value changed name");
            checkWire(test);
            check(DefsItemOverrides.editMechanic(server, ITEM, SET, Map.of("trigger", 1.0, "vulnerability", 0.4),
                    Map.of("vulnerability", false), "余晖"), "combined edit failed");
            check("余晖".equals(name()), "combined name did not persist");
            var before = DefsQueries.getServerSpecialMechanicOverrides().get(ITEM).values();
            check(DefsItemOverrides.editMechanic(server, ITEM, SET, null, null, ""), "reset failed");
            check(name().isEmpty() && before.equals(DefsQueries.getServerSpecialMechanicOverrides().get(ITEM).values()),
                    "clearing alias altered numeric overrides");
            check(DefsItemOverrides.editMechanic(server, ITEM, SET, null, null, NAME), "second edit failed");
            DefsItemOverrides.updateSpecialMechanicValues(server, ITEM, SET, Map.of(), Map.of());
            check(NAME.equals(name()), "value-only edit lost alias");
            DefsItemOverrides.updateSpecialMechanicSet(server, ITEM, SET, true);
            check(name().isEmpty(), "removing set left an orphaned alias");
        } finally {
            DefsClientView.clearClientSync();
            DefsItemOverrides.resetOverrides(server);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "mechanic_name_validation")
    public static void mechanicNameAndParameterValidation(GameTestHelper test) {
        check(MechanicNames.valid("光".repeat(32)) && !MechanicNames.valid("光".repeat(33)), "length boundary");
        check(!MechanicNames.valid("a\nb") && !MechanicNames.valid("§4test"), "unsafe name");
        check(MechanicNames.label("效率", NAME).contains("效率") && MechanicNames.label("效率", NAME).contains(NAME),
                "config label lost original or alias");
        check(!MechanicValueDefs.validEdit("infuse_items", "shield_cost_ratio", 1.01)
                && !MechanicValueDefs.validEdit("infuse_items", "discharges_per_second", 2.5)
                && MechanicValueDefs.validEdit("infuse_items", "discharges_per_second", 20)
                && !MechanicValueDefs.validEdit("any", "custom", Double.NaN), "parameter validation");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "mechanic_failed_write")
    public static void failedWriteDoesNotPublishDraft(GameTestHelper test) throws java.io.IOException {
        var server = test.getLevel().getServer();
        var file = FMLPaths.CONFIGDIR.get().resolve("gytrinket/gytrinket_ui_overrides.json");
        check(Files.notExists(file), "Use a clean, isolated GameTest config directory");
        Files.createDirectories(file.getParent());
        // Block the destination with a directory. The real atomic file replacement must fail.
        Files.createDirectory(file);
        try {
            check(!DefsItemOverrides.editMechanic(server, ITEM, SET, Map.of("trigger", 1.0), Map.of(), NAME),
                    "failed write reported success");
            check(name().isEmpty() && !DefsQueries.getServerSpecialMechanicOverrides().containsKey(ITEM),
                    "failed write published a draft");
        } finally {
            Files.delete(file);
        }
        test.succeed();
    }

    private static void checkWire(GameTestHelper test) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            new ConfigMechanicValuesMessage(ITEM, SET, NAME).toBytes(buf);
            var edit = new ConfigMechanicValuesMessage(buf);
            check(!buf.isReadable(), "unread edit data");
            edit.toBytes(buf);
            check(buf.readUtf().equals(ITEM) && buf.readUtf().equals(SET) && buf.readVarInt() == 0 && buf.readVarInt() == 0
                    && buf.readBoolean() && NAME.equals(buf.readUtf()) && buf.readBoolean(), "lost name-only flag");
            var overrides = Map.of("gytrinket:adaptive_armor_module", DefsTypes.SpecialMechanicOverride.removedState(),
                    "minecraft:stone", DefsTypes.SpecialMechanicOverride.declared(List.of("adaptive_armor_shield_effect_items", "extra_items")));
            new ConfigDefsSyncMessage(Map.of(), List.of(), Map.of(), List.of(), overrides, Map.of(), Map.of(),
                    Map.of(), List.of(), 1L, Map.of()).toBytes(buf);
            new ConfigDefsSyncMessage(buf).applyDefinitions();
            check(!buf.isReadable() && NAME.equals(MechanicNames.clientAlias(ITEM, SET)), "definition sync lost name");
            var candidates = DefsClientView.clientAllMechanicSets();
            check(!MechanicValueDefs.allSets().contains("adaptive_armor_items")
                    && candidates.containsAll(List.of("adaptive_armor_items", "adaptive_armor_shield_effect_items", "extra_items"))
                    && candidates.stream().distinct().count() == candidates.size(), "lost or repeated selector candidates");
            check(DefsClientView.clientSpecialMechanicSets("gytrinket:adaptive_armor_module").isEmpty(),
                    "a candidate became active on a removed item");
            DefsClientView.clearClientSync();
            check(MechanicNames.clientAlias(ITEM, SET).isEmpty()
                    && !DefsClientView.clientAllMechanicSets().contains("extra_items"), "client snapshot leaked after disconnect");
        } finally {
            buf.release();
        }
    }

    private static String name() {
        return DefsManager.getServerMechanicNames().get(ITEM, SET);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
