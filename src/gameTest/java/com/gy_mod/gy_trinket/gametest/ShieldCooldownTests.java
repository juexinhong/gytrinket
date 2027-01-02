package com.gy_mod.gy_trinket.gametest;

import com.gy_mod.gy_trinket.core.attribute.AttributeManager;
import com.gy_mod.gy_trinket.core.attribute.PanelStatSummary;
import com.gy_mod.gy_trinket.core.defs.DefsManager;
import com.gy_mod.gy_trinket.core.shield.ShieldInstance;
import com.gy_mod.gy_trinket.core.shield.ShieldManager;
import com.gy_mod.gy_trinket.event.PlayerUpdateManager;
import com.gy_mod.gy_trinket.storage.PlayerStoreManager;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

import static com.gy_mod.gy_trinket.gametest.ProjectileSplashTests.newPlayer;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class ShieldCooldownTests {
    @GameTest(template = "verify_empty", batch = "shield_cooldown")
    public static void cooldownAddsPlayerSecondsToEachItemBeforeSpeed(GameTestHelper test) {
        var player = newPlayer(test);
        equip(player, Items.CYAN_WOOL, Items.LIME_WOOL);
        expectPair(test, player, 80, 180); // Different item bases, 4 s and 9 s.
        equip(player, Items.CYAN_WOOL, Items.LIME_WOOL, Items.GREEN_WOOL, Items.ORANGE_WOOL);
        expectPair(test, player, 100, 200); // Both receive +1.5 s and -0.5 s exactly once.
        equip(player, Items.CYAN_WOOL, Items.LIME_WOOL, Items.GREEN_WOOL, Items.ORANGE_WOOL, Items.BROWN_WOOL);
        expectPair(test, player, 53, 106); // Divide by 1.25 * 1.5, then truncate.
        equip(player, Items.CYAN_WOOL, Items.LIME_WOOL, Items.ORANGE_WOOL);
        expectPair(test, player, 70, 170);
        test.assertTrue(PanelStatSummary.build(player).get(PanelStatSummary.SHIELD_COOLDOWN) == 6.0,
                "Panel should average the adjusted cooldowns of both shields");
        equip(player, Items.ORANGE_WOOL);
        test.assertTrue(PanelStatSummary.build(player).get(PanelStatSummary.SHIELD_COOLDOWN) == 0.0,
                "A flat modifier without any shield must not appear as a negative cooldown");
        equip(player, Items.LIME_WOOL, Items.CYAN_WOOL);
        expectPair(test, player, 80, 180);
        equip(player);
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "shield_cooldown")
    public static void cooldownUsesTypeAndZeroFallbackWithoutDoubleCounting(GameTestHelper test) {
        var player = newPlayer(test);
        equip(player, Items.YELLOW_WOOL, Items.GREEN_WOOL);
        // The item specifies no time. The "none" type contributes 6.5 s before the +1.5 s.
        expect(test, player, "minecraft:yellow_wool", 160);
        int missing = ShieldManager.computeMaxCooldown(player.getUUID(), "minecraft:stick", null);
        test.assertTrue(missing == 30, "No item or type base, +1.5 s should give 30 ticks, got " + missing);
        equip(player, Items.YELLOW_WOOL);
        expect(test, player, "minecraft:yellow_wool", 130);
        missing = ShieldManager.computeMaxCooldown(player.getUUID(), "minecraft:stick", null);
        test.assertTrue(missing == 1, "No base or adjustment should give one tick, got " + missing);
        equip(player);
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "shield_cooldown")
    public static void cooldownTracksBaseEditWithoutReequipping(GameTestHelper test) {
        var player = newPlayer(test);
        equip(player, Items.CYAN_WOOL, Items.LIME_WOOL, Items.GREEN_WOOL);
        String item = "minecraft:cyan_wool";
        var shield = expect(test, player, item, 110); // (4 + 1.5) s
        shield.setCurrentShield(0);
        shield.startCooldown(110);
        shield.setCooldownProgress(55);

        // Stage only the edited shield value in memory. Do not write the server's UI override file.
        var overrides = DefsManager.getItemDefinitions();
        var previous = overrides.put(item, new DefsManager.ItemDefinition(null, false, null, null,
                Map.of("shield_cooldown_time", new DefsManager.ParamValue(8, false)), null, null));
        try {
            AttributeManager.recalculateAndCachePlayerAttributes(player);
            test.assertTrue(expect(test, player, item, 190) == shield, "Base edit should reuse the shield");
            expect(test, player, "minecraft:lime_wool", 210); // Unchanged (9 + 1.5) s
            test.assertTrue(shield.isBroken() && shield.getCooldownProgress() == 95,
                    "Base edit must preserve the broken shield's half charge");
        } finally {
            if (previous == null) overrides.remove(item);
            else overrides.put(item, previous);
        }
        AttributeManager.recalculateAndCachePlayerAttributes(player);
        expectPair(test, player, 110, 210);
        test.assertTrue(shield.getCooldownProgress() == 55, "Removing the override must preserve half charge");
        equip(player);
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "shield_cooldown")
    public static void cooldownRecalculatesDynamicModifiersAndPreservesProgress(GameTestHelper test) {
        var player = newPlayer(test);
        var id = player.getUUID();
        equip(player, Items.CYAN_WOOL, Items.LIME_WOOL, Items.ORANGE_WOOL);
        var shield = expect(test, player, "minecraft:cyan_wool", 70);
        shield.setCooldownProgress(35);
        AttributeManager.setDynamicAttribute(id, "cooldown_test", "shield_cooldown_time", 1.5);
        expectPair(test, player, 100, 200);
        test.assertTrue(shield.getCooldownProgress() == 50, "Dynamic seconds must preserve half charge");
        AttributeManager.setDynamicAttribute(id, "cooldown_test", "shield_cooldown_reduction_percent", 0.25);
        expectPair(test, player, 80, 160);
        AttributeManager.setDynamicAttribute(id, "cooldown_test", "shield_cooldown_reduction_independent", 1);
        expectPair(test, player, 40, 80);
        test.assertTrue(shield.getCooldownProgress() == 20, "Dynamic speed must preserve half charge");
        AttributeManager.removeDynamicAttribute(id, "cooldown_test", "shield_cooldown_reduction_independent");
        AttributeManager.setDynamicAttribute(id, "cooldown_test", "shield_cooldown_reduction_percent", -1);
        expectPair(test, player, 10_000, 20_000); // A zero speed multiplier is clamped at 0.01.
        AttributeManager.removeDynamicAttribute(id, "cooldown_test", "shield_cooldown_reduction_percent");
        AttributeManager.setDynamicAttribute(id, "cooldown_test", "shield_cooldown_time", -4);
        expectPair(test, player, 1, 90); // Only the 4 s shield falls below one tick.
        AttributeManager.removeDynamicAttribute(id, "cooldown_test", "shield_cooldown_time");
        expectPair(test, player, 70, 170);
        equip(player);
        test.succeed();
    }

    private static void equip(ServerPlayer player, Item... items) {
        var slots = PlayerStoreManager.getOrCreatePlayerStore(player).getItemHandler();
        for (int i = 0; i < slots.getSlots(); i++) {
            slots.setStackInSlot(i, i < items.length ? new ItemStack(items[i]) : ItemStack.EMPTY);
        }
        PlayerUpdateManager.triggerPlayerUpdate(player);
    }

    private static void expectPair(GameTestHelper test, ServerPlayer player, int cyan, int lime) {
        test.assertTrue(ShieldManager.getInstances(player.getUUID()).size() == 2, "Expected two shield instances");
        expect(test, player, "minecraft:cyan_wool", cyan);
        expect(test, player, "minecraft:lime_wool", lime);
    }

    private static ShieldInstance expect(GameTestHelper test, ServerPlayer player, String itemId, int ticks) {
        var instance = ShieldManager.getInstances(player.getUUID()).stream()
                .filter(shield -> itemId.equals(shield.getItemId())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing shield " + itemId));
        test.assertTrue(instance.getMaxCooldown() == ticks,
                itemId + " expected " + ticks + " ticks, got " + instance.getMaxCooldown());
        return instance;
    }
}
