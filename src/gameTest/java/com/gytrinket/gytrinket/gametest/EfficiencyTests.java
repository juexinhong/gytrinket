package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.DefsManager.ParamValue;
import com.gytrinket.gytrinket.core.shield.NaturalRecoveryManager;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityManager;
import com.gytrinket.gytrinket.event.PlayerUpdateManager;
import com.gytrinket.gytrinket.items.ModItems;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

import static com.gytrinket.gytrinket.gametest.GyTrinketGameTests.equip;
import static com.gytrinket.gytrinket.gametest.GyTrinketGameTests.newPlayer;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class EfficiencyTests {
    @GameTest(template = "empty", batch = "attack_cooldown_efficiency")
    public static void efficiencyUsesItemValuesAndAttackWindow(GameTestHelper test) {
        var player = readyPlayer(test);
        var tick = new PlayerTickEvent.Post(player);

        equip(player, ModItems.EFFICIENCY_MODULE.get());
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.2, 1.2);
        // Test-only data grants a recovery-only variant to wool without requiring Terra Curio.
        equip(player, Items.RED_WOOL);
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.15, 1.0);

        // A fast attack can have finished its cooldown by the end of the very same tick.
        NaturalRecoveryManager.onAttack(new AttackEntityEvent(player, player));
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.0, 1.0);
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.15, 1.0);

        equip(player, Items.RED_WOOL, ModItems.EFFICIENCY_MODULE.get());
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.2, 1.2);
        // Twenty ticks between hits. Tick 19 (95%) must still count as attacking.
        player.getAttribute(Attributes.ATTACK_SPEED).setBaseValue(1.0);
        player.resetAttackStrengthTicker();
        for (int i = 0; i < 19; i++) player.doTick();
        double progress = player.getAttackStrengthScale(0);
        test.assertTrue(progress > 0.9 && progress < 1, "Expected partial cooldown, got " + progress);
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.0, 1.0);
        player.doTick();
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.2, 1.2);
        equip(player);
        expect(test, player, 1.0, 1.0);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "attack_cooldown_efficiency")
    public static void efficiencySwitchesWarmersAndTitanGloveIndependently(GameTestHelper test) {
        var player = readyPlayer(test);
        var tick = new PlayerTickEvent.Post(player);
        // The idle warmer and attacking glove must never inherit each other's parameters.
        equip(player, Items.RED_WOOL, Items.BLACK_WOOL);
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.15, 1);
        expectVulnerability(test, player, 0);

        // Two hits on the same tick, with no outstanding cooldown by tick end.
        NaturalRecoveryManager.onAttack(new AttackEntityEvent(player, player));
        NaturalRecoveryManager.onAttack(new AttackEntityEvent(player, player));
        expect(test, player, 1, 1);
        expectVulnerability(test, player, 0.5);
        NaturalRecoveryManager.onPlayerTick(tick);
        expectVulnerability(test, player, 0.5);
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.15, 1);
        expectVulnerability(test, player, 0);

        // An existing cooldown must also activate the glove, even without a new attack event.
        player.getAttribute(Attributes.ATTACK_SPEED).setBaseValue(1);
        player.resetAttackStrengthTicker();
        for (int i = 0; i < 19; i++) player.doTick();
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1, 1);
        expectVulnerability(test, player, 0.5);
        player.doTick();
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1.15, 1);
        expectVulnerability(test, player, 0);
        equip(player);
        expect(test, player, 1, 1);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "attack_cooldown_efficiency")
    public static void efficiencyVulnerabilityDoesNotFadeOrRemoveOtherSources(GameTestHelper test) {
        var player = readyPlayer(test);
        var tick = new PlayerTickEvent.Post(player);
        equip(player, Items.BLACK_WOOL);
        NaturalRecoveryManager.onPlayerTick(tick);
        expect(test, player, 1, 1);
        player.resetAttackStrengthTicker();
        NaturalRecoveryManager.onAttack(new AttackEntityEvent(player, player));
        NaturalRecoveryManager.onPlayerTick(tick);
        expectVulnerability(test, player, 0.5);
        VulnerabilityManager.addTimedStackingVulnerability(player, "efficiency_test_external", 0.25F, 100);
        // Pass the normal fade threshold without advancing the player's attack timer.
        var external = VulnerabilityManager.getVulnerabilityData(player);
        external.update(player.level().getGameTime() + 60);
        expectVulnerability(test, player, 0.75);
        PlayerUpdateManager.triggerPlayerUpdate(player);
        expectVulnerability(test, player, 0.75);
        equip(player, Items.RED_WOOL);
        expectVulnerability(test, player, 0.25);
        expect(test, player, 1, 1);
        equip(player);
        external.update(player.level().getGameTime() + 100);
        expectVulnerability(test, player, 0);
        VulnerabilityManager.clearAllVulnerabilities(player);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "attack_cooldown_efficiency")
    public static void efficiencyChangesSelectedAttributesAndClearsOldValues(GameTestHelper test) {
        var player = readyPlayer(test);
        var tick = new PlayerTickEvent.Post(player);
        equip(player, Items.GRAY_WOOL, Items.PURPLE_WOOL);
        NaturalRecoveryManager.onPlayerTick(tick);
        expectDamage(test, player, 2, 1);
        NaturalRecoveryManager.onAttack(new AttackEntityEvent(player, player));
        NaturalRecoveryManager.onPlayerTick(tick);
        expectDamage(test, player, -1, 1.1);
        NaturalRecoveryManager.onPlayerTick(tick);
        expectDamage(test, player, 2, 1);
        player.resetAttackStrengthTicker();
        NaturalRecoveryManager.onPlayerTick(tick);
        expectDamage(test, player, -1, 1.1);
        PlayerUpdateManager.triggerPlayerUpdate(player);
        expectDamage(test, player, -1, 1.1);
        equip(player);
        expectDamage(test, player, 0, 1);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "attack_cooldown_efficiency")
    public static void efficiencyKeepsDataPackDefaultsWhenEditingSyncedOverrides(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        String item = "minecraft:red_wool";
        String set = "attack_cooldown_efficiency_items";
        var custom = Map.of("trigger", new ParamValue(1, false), "vulnerability", new ParamValue(0.5, false));
        var override = DefsManager.SpecialMechanicOverride.declared(List.of(set), Map.of(set, custom));
        try {
            // NeoForge synchronizes item definitions through the registry and sends overrides separately.
            DefsManager.setClientOverrides(Map.of(item, override), Map.of());
            var base = DefsManager.clientMechanicParamDefaults(access, item, set);
            test.assertTrue(new ParamValue(0.15, false).equals(base.get("recovery_efficiency")),
                    "Editing must preserve the original recovery value and stacking flag");
            test.assertTrue(DefsManager.clientMechanicParamsForItem(access, item, set).equals(custom),
                    "The synchronized override replaces the entire effect group");
            test.assertTrue(DefsManager.clientResolveMechanicValueForItem(access, item, set, "recovery_efficiency", 0) == 0,
                    "The old recovery value must not leak into the new vulnerability-only definition");
        } finally {
            DefsManager.clearClientView();
        }
        test.succeed();
    }

    private static ServerPlayer readyPlayer(GameTestHelper test) {
        var player = newPlayer(test);
        for (int i = 0; i < 10 && player.getAttackStrengthScale(0) < 1; i++) player.doTick();
        test.assertTrue(player.getAttackStrengthScale(0) == 1, "Player ready to attack");
        return player;
    }

    private static void expectVulnerability(GameTestHelper test, ServerPlayer player, double expected) {
        test.assertTrue(VulnerabilityManager.hasVulnerability(player) == (expected > 0),
                "Vulnerability presence for " + expected);
        float actual = VulnerabilityManager.getTotalVulnerabilityValue(player);
        test.assertTrue(Math.abs(actual - expected) < 1e-6, "Expected vulnerability " + expected + ", got " + actual);
        var hit = new LivingDamageEvent.Pre(player, new DamageContainer(player.damageSources().generic(), 4));
        VulnerabilityManager.onLivingDamage(hit);
        test.assertTrue(Math.abs(hit.getNewDamage() - 4 * (1 + expected)) < 1e-6,
                "Incorrect vulnerability damage " + hit.getNewDamage());
    }

    private static void expectDamage(GameTestHelper test, ServerPlayer player, double melee, double ranged) {
        expect(test, player, 1, 1);
        var modifiers = AttributeManager.getDamageModifiers(player.getUUID());
        test.assertTrue(Math.abs(modifiers.meleeBase() - melee) < 1e-6
                        && Math.abs(modifiers.rangedMultiplier() - ranged) < 1e-6,
                "Expected melee base " + melee + " and ranged multiplier " + ranged + ", got " + modifiers);
    }

    private static void expect(GameTestHelper test, ServerPlayer player, double recovery, double cooldown) {
        var id = player.getUUID();
        double actualRecovery = AttributeManager.getGroupAttribute(id, "recovery_efficiency");
        double actualCooldown = AttributeManager.getGroupAttribute(id, "shield_cooldown_reduction");
        test.assertTrue(Math.abs(actualRecovery - recovery) < 1e-6 && Math.abs(actualCooldown - cooldown) < 1e-6,
                "Expected efficiency " + recovery + "/" + cooldown + ", got " + actualRecovery + "/" + actualCooldown);
    }
}
