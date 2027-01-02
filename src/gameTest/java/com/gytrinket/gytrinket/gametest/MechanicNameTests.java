package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicNames;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.network.packet.ConfigDefsSyncPayload;
import com.gytrinket.gytrinket.network.packet.ConfigMechanicValuesPayload;
import net.minecraft.network.RegistryFriendlyByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.Map;

/** Runs in the isolated game-test instance. Never overwrite an existing UI file. */
@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class MechanicNameTests {
    private static final String ITEM = "minecraft:red_wool";
    private static final String SET = "attack_cooldown_efficiency_items";
    private static final String NAME = "流光·蓄势";

    @GameTest(template = "empty", batch = "mechanic_name_edit")
    public static void mechanicNamesSurviveReloadAndPreserveValues(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var file = FMLPaths.CONFIGDIR.get().resolve("gytrinket/gytrinket_ui_overrides.json");
        check(Files.notExists(file), "Use a clean, isolated GameTest config directory");
        try {
            check(DefsManager.editMechanic(server, ITEM, SET, null, null, " " + NAME + " "), "name-only edit failed");
            DefsManager.applyOverrides(server);
            check(NAME.equals(name()), "alias not read after reload");
            check(!DefsManager.getServerSpecialMechanicOverrides().containsKey(ITEM), "alias materialized item values");
            check(DefsManager.getServerMechanicNames().get("minecraft:black_wool", SET).isEmpty(), "alias leaked to another item");
            check(DefsManager.getServerMechanicNames().get(ITEM, "infuse_items").isEmpty(), "alias leaked to another set");
            check(!DefsManager.editMechanic(server, ITEM, "missing_set", null, null, NAME), "undeclared set accepted");
            check(!DefsManager.editMechanic(server, ITEM, SET, Map.of("trigger", 0.5), Map.of(), "bad"), "invalid trigger accepted");
            check(NAME.equals(name()), "invalid value changed name");
            checkWire(test);
            DefsManager.clearClientView();
            check(MechanicNames.clientAlias(ITEM, SET).isEmpty(), "name leaked across sessions");
            check(DefsManager.editMechanic(server, ITEM, SET, Map.of("trigger", 1.0, "vulnerability", 0.4),
                    Map.of("vulnerability", false), "余晖"), "combined edit failed");
            check("余晖".equals(name()), "combined name did not persist");
            var before = DefsManager.getServerSpecialMechanicOverrides().get(ITEM).values();
            check(DefsManager.editMechanic(server, ITEM, SET, null, null, ""), "reset failed");
            check(name().isEmpty() && before.equals(DefsManager.getServerSpecialMechanicOverrides().get(ITEM).values()),
                    "clearing alias altered numeric overrides");
            check(DefsManager.editMechanic(server, ITEM, SET, null, null, NAME), "second edit failed");
            DefsManager.updateSpecialMechanicValues(server, ITEM, SET, Map.of(), Map.of());
            check(NAME.equals(name()), "value-only edit lost alias");
            DefsManager.updateSpecialMechanicSet(server, ITEM, SET, true);
            check(name().isEmpty(), "removing set left an orphaned alias");
        } finally {
            DefsManager.clearClientView();
            DefsManager.resetOverrides(server);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "mechanic_name_validation")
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

    @GameTest(template = "empty", batch = "mechanic_failed_write")
    public static void failedWriteDoesNotPublishDraft(GameTestHelper test) throws java.io.IOException {
        var server = test.getLevel().getServer();
        var file = FMLPaths.CONFIGDIR.get().resolve("gytrinket/gytrinket_ui_overrides.json");
        check(Files.notExists(file), "Use a clean, isolated GameTest config directory");
        Files.createDirectories(file.getParent());
        // Block the destination with a directory. The real atomic file replacement must fail.
        Files.createDirectory(file);
        try {
            check(!DefsManager.editMechanic(server, ITEM, SET, Map.of("trigger", 1.0), Map.of(), NAME),
                    "failed write reported success");
            check(name().isEmpty() && !DefsManager.getServerSpecialMechanicOverrides().containsKey(ITEM),
                    "failed write published a draft");
        } finally {
            Files.delete(file);
        }
        test.succeed();
    }

    private static void checkWire(GameTestHelper test) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess());
        try {
            ConfigMechanicValuesPayload.STREAM_CODEC.encode(buf, new ConfigMechanicValuesPayload(ITEM, SET, NAME));
            var edit = ConfigMechanicValuesPayload.STREAM_CODEC.decode(buf);
            check(NAME.equals(edit.alias()) && edit.values() == null, "name-only packet cleared values");
            ConfigDefsSyncPayload.STREAM_CODEC.encode(buf, new ConfigDefsSyncPayload(Map.of(), Map.of()));
            ConfigDefsSyncPayload.STREAM_CODEC.decode(buf).applyDefinitions();
            check(!buf.isReadable() && NAME.equals(MechanicNames.clientAlias(ITEM, SET)), "definition sync lost name");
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
