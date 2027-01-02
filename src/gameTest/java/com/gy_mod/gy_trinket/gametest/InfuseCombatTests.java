package com.gy_mod.gy_trinket.gametest;

import com.gy_mod.gy_trinket.core.attack_mode.electric_discharge.ElectricDischargeManager;
import com.gy_mod.gy_trinket.core.attack_mode.electric_discharge.InfuseManager;
import com.gy_mod.gy_trinket.core.attack_mode.electric_discharge.LightningRenderData;
import com.gy_mod.gy_trinket.core.attribute.AttributeManager;
import com.gy_mod.gy_trinket.core.damage.InvincibilityMarkerManager;
import com.gy_mod.gy_trinket.core.damage.OutgoingDamage;
import com.gy_mod.gy_trinket.core.ignite.IgniteManager;
import com.gy_mod.gy_trinket.core.shield.ShieldManager;
import com.gy_mod.gy_trinket.core.shield_transfer.ShieldTransferManager;
import com.gy_mod.gy_trinket.event.PlayerUpdateManager;
import com.gy_mod.gy_trinket.items.ModItems;
import com.gy_mod.gy_trinket.network.NetworkHandler;
import com.gy_mod.gy_trinket.network.packet.LightningRenderMessage;
import com.gy_mod.gy_trinket.storage.PlayerStoreManager;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;

import static com.gy_mod.gy_trinket.gametest.ProjectileSplashTests.newPlayer;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class InfuseCombatTests {
    private static ServerPlayer setup(GameTestHelper test, Item module) {
        var owner = newPlayer(test);
        owner.setGameMode(GameType.SURVIVAL);
        owner.getAbilities().invulnerable = false;
        // Let spawn protection expire before paying real shield self-damage.
        for (int i = 0; i < 65; i++) owner.tick();
        equip(owner, ModItems.SHIELD_GY3.get(), ModItems.SHIELD_COOLDOWN_REDUCTION_MODULE.get(),
                ModItems.SHIELD_QUICK_CHARGE_MODULE.get(), ModItems.ELECTRIC_ENERGY_RELEASE_MODULE.get(),
                ModItems.GIANT_STAR_MODULE.get(), module);
        var shield = ShieldManager.getInstances(owner.getUUID()).get(0);
        shield.completeCooldown();
        shield.setCurrentShield(10);
        near(10, ShieldManager.getCurrentShield(owner.getUUID()), "Setup shield");
        return owner;
    }

    private static void equip(ServerPlayer owner, Item... items) {
        var slots = PlayerStoreManager.getOrCreatePlayerStore(owner).getItemHandler();
        for (int i = 0; i < slots.getSlots(); i++) {
            slots.setStackInSlot(i, i < items.length ? new ItemStack(items[i]) : ItemStack.EMPTY);
        }
        PlayerUpdateManager.triggerPlayerUpdate(owner);
    }

    private static void near(double expected, double actual, String label) {
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 1e-5) {
            throw new GameTestAssertException(label + " expected " + expected + ", got " + actual);
        }
    }

    private static Arrow launch(GameTestHelper test, ServerPlayer owner) {
        var arrow = new Arrow(EntityType.ARROW, test.getLevel());
        arrow.setOwner(owner);
        arrow.setPos(owner.getEyePosition());
        arrow.setNoGravity(true);
        if (!test.getLevel().addFreshEntity(arrow)) test.fail("Could not spawn arrow");
        return arrow;
    }

    private static void checkInfusedArc(ServerPlayer owner, LivingEntity target) {
        if (!IgniteManager.hasIgniteName(target, ElectricDischargeManager.IGNITE_NAME)) {
            throw new GameTestAssertException("No electric discharge ignite at target");
        }
        var sample = new FriendlyByteBuf(Unpooled.buffer());
        int lightningId;
        try {
            NetworkHandler.INSTANCE.encodeMessage(new LightningRenderMessage(), sample);
            lightningId = sample.readUnsignedByte();
        } finally {
            sample.release();
        }

        var channel = (EmbeddedChannel) owner.connection.connection.channel();
        var center = target.getBoundingBox().getCenter();
        int bolts = 0;
        for (var message : channel.outboundMessages()) {
            if (!(message instanceof ClientboundCustomPayloadPacket packet)
                    || !"gytrinket:main".equals(packet.getIdentifier().toString())) continue;
            var data = packet.getData();
            try {
                if (data.readUnsignedByte() != lightningId) continue;
                bolts++;
                int count = data.readInt();
                int duration = data.readInt();
                float width = data.readFloat();
                if (count <= 0) throw new GameTestAssertException("Empty lightning packet");
                var segments = new ArrayList<ElectricDischargeManager.LightningSegment>(count);
                double length = 0;
                for (int i = 0; i < count; i++) {
                    var start = new Vec3(data.readDouble(), data.readDouble(), data.readDouble());
                    var end = new Vec3(data.readDouble(), data.readDouble(), data.readDouble());
                    segments.add(new ElectricDischargeManager.LightningSegment(start, end));
                    length += start.distanceTo(end);
                }
                near(0, center.distanceTo(segments.get(0).start()), "Lightning origin vs target center");
                var arc = new LightningRenderData(segments, 0, duration, length, width);
                if (arc.getStrokes().stream().noneMatch(s -> s.branchDepth() > 0)) {
                    throw new GameTestAssertException("Infused lightning lost its branches");
                }
            } finally {
                data.release();
            }
        }
        if (bolts != 1) throw new GameTestAssertException("Expected one lightning packet, got " + bolts);
    }

    public static final class WeaponBonusProbe {
        private final DamageSource melee, ranged;
        private float meleeAmount = -1, rangedAmount = -1;

        WeaponBonusProbe(DamageSource melee, DamageSource ranged) {
            this.melee = melee;
            this.ranged = ranged;
        }

        @SubscribeEvent(priority = EventPriority.HIGH)
        public void scale(LivingHurtEvent event) {
            if (event.getSource() == melee) {
                meleeAmount = event.getAmount();
                event.setAmount(meleeAmount * 2);
            } else if (event.getSource() == ranged) {
                rangedAmount = event.getAmount();
                event.setAmount(rangedAmount * 1.5F);
            }
        }
    }

    @GameTest(template = "verify_empty", batch = "infuse_combat")
    public static void infuseShieldAbsorptionSpendsOneShare(GameTestHelper test) {
        var owner = setup(test, ModItems.INFUSE_MODULE.get());
        var victim = setup(test, ModItems.INFUSE_MODULE.get());
        var arrow = launch(test, owner);
        var source = test.getLevel().damageSources().arrow(arrow, owner);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        DamageAttributeTests.linkShield(victim, target);
        try {
            // A fully absorbed hit bypasses the normal LOWEST damage listener.
            AttributeManager.setDynamicAttribute(owner.getUUID(), "infuse_test", "global_damage_percent", 0.25);
            target.hurt(source, 2);
            near(20, target.getHealth(), "Shield must absorb the hit");
            near(10 - (2 + 3.2) * 1.25, ShieldManager.getCurrentShield(victim.getUUID()), "Shield counts Infuse once");
            near(2 * 1.25, OutgoingDamage.resolve(target, source, 2), "Absorbed hit spends the projectile's bonus");
        } finally {
            InvincibilityMarkerManager.removeMarker(target);
            ShieldTransferManager.clearTransferForEntity(target.getUUID());
            AttributeManager.clearPlayerDynamicAttributes(owner.getUUID());
            arrow.discard();
            equip(victim);
            equip(owner);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "infuse_combat")
    public static void infusePrecedesExternalWeaponBonuses(GameTestHelper test) {
        var level = test.getLevel();
        var owner = setup(test, ModItems.INFUSE_MODULE.get());
        var melee = test.spawn(EntityType.CREEPER, 2, 1, 2);
        var ranged = test.spawn(EntityType.CREEPER, 3, 1, 2);
        var shot = EntityType.SNOWBALL.create(level);
        shot.setOwner(owner);
        shot.setPos(owner.getEyePosition());
        var probe = new WeaponBonusProbe(level.damageSources().playerAttack(owner), level.damageSources().mobProjectile(shot, owner));
        MinecraftForge.EVENT_BUS.register(probe);
        try {
            // Giant Star adds 15%, so weapon damage doubles. Infuse still adds 10 * 8% * 4.
            AttributeManager.setDynamicAttribute(owner.getUUID(), "infuse_test", "attack_damage_percent", 0.85);
            AttributeManager.setDynamicAttribute(owner.getUUID(), "infuse_test", "global_damage_percent", 0.25);
            // Vanilla melee damage already includes attack_damage when it reaches the hurt event.
            InfuseManager.beginMelee(owner, melee);
            if (!melee.hurt(probe.melee, 2)) test.fail("Melee missed");
            near(2 + 3.2, probe.meleeAmount, "External melee modifier sees Infuse");
            near((2 + 3.2) * 2 * 1.25, 20 - melee.getHealth(), "Melee and global scale Infuse");

            ShieldManager.getInstances(owner.getUUID()).get(0).setCurrentShield(10);
            if (!level.addFreshEntity(shot)) test.fail("Could not spawn projectile");
            if (!ranged.hurt(probe.ranged, 2)) test.fail("Projectile missed");
            near(2 * 2 + 3.2, probe.rangedAmount, "Only the weapon gets attack_damage");
            near((2 * 2 + 3.2) * 1.5 * 1.25, 20 - ranged.getHealth(), "Ranged and global scale Infuse");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(probe);
            shot.discard();
            AttributeManager.clearPlayerDynamicAttributes(owner.getUUID());
            equip(owner);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "infuse_combat")
    public static void infuseSharesOneCostPerTickAndDischargesOnHit(GameTestHelper test) {
        var level = test.getLevel();
        var owner = setup(test, ModItems.INFUSE_MODULE.get());
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        target.setNoAi(true);
        owner.setPos(target.position().add(0, 0, -2));
        var a = launch(test, owner);
        var b = launch(test, owner);
        near(9.2, ShieldManager.getCurrentShield(owner.getUUID()), "Same-tick arrows share cost");
        var first = level.damageSources().arrow(a, owner);
        var second = level.damageSources().arrow(b, owner);
        near(3.6, OutgoingDamage.resolve(target, first, 2), "First arrow gets half");
        near(3.6, OutgoingDamage.resolve(target, second, 2), "Second arrow gets half");
        if (IgniteManager.isIgniting(target)) test.fail("Firing or previewing damage emitted an arc");
        // Vanilla's one-argument EntityHitResult reports the target's feet.
        MinecraftForge.EVENT_BUS.post(new ProjectileImpactEvent(a, new EntityHitResult(target)));
        if (!target.hurt(first, 2)) test.fail("First arrow missed");
        checkInfusedArc(owner, target);
        near(16.4, target.getHealth(), "Bonus before global damage");
        near(2, OutgoingDamage.resolve(target, first, 2), "Second damage component cannot reuse the bonus");
        near(3.6, OutgoingDamage.resolve(target, second, 2), "Other arrows still have their bonus");
        var pierced = test.spawn(EntityType.CREEPER, 3, 1, 2);
        near(2, OutgoingDamage.resolve(pierced, first, 2), "Piercing cannot reapply the bonus");
        target.invulnerableTime = 0;
        if (!target.hurt(first, 2)) test.fail("Second damage component missed");
        near(14.4, target.getHealth(), "Split damage must spend only one bonus");
        if (!IgniteManager.hasIgniteName(target, ElectricDischargeManager.IGNITE_NAME)) test.fail("No arc at target");
        near(9.2, ShieldManager.getCurrentShield(owner.getUUID()), "Hit must not charge again");
        a.discard();
        b.discard();
        test.runAfterDelay(1, () -> {
            near(2, OutgoingDamage.resolve(pierced, first, 2), "Spent projectile must stay spent next tick");
            var c = launch(test, owner);
            var third = level.damageSources().arrow(c, owner);
            near(8.464, ShieldManager.getCurrentShield(owner.getUUID()), "Next tick starts a new volley");
            near(4.944, OutgoingDamage.resolve(target, third, 2), "Next tick has a new divisor and shield");
            near(3.6, OutgoingDamage.resolve(target, second, 2), "First volley keeps its snapshot");
            c.discard();
            equip(owner);
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "infuse_combat")
    public static void infuseHonorsCustomItemAndBrokenShield(GameTestHelper test) {
        var level = test.getLevel();
        var owner = setup(test, Items.PINK_WOOL);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        var arrow = launch(test, owner);
        // Test-only definition: 20% nominal cost, 50% self-damage reduction, 1.5x bonus.
        near(9, ShieldManager.getCurrentShield(owner.getUUID()), "Item-specific reduced cost");
        ShieldManager.getInstances(owner.getUUID()).get(0).setCurrentShield(0);
        if (!target.hurt(level.damageSources().arrow(arrow, owner), 2)) test.fail("Arrow missed");
        near(15, target.getHealth(), "Nominal cost is snapshotted before mitigation");
        if (IgniteManager.isIgniting(target)) test.fail("Broken shield emitted an arc");
        arrow.discard();
        equip(owner);
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "infuse_combat")
    public static void infuseMeleeAndPrerequisites(GameTestHelper test) {
        var owner = setup(test, ModItems.INFUSE_MODULE.get());
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        target.setNoAi(true);
        owner.setPos(target.position().add(0, 0, -2));
        owner.attack(target);
        checkInfusedArc(owner, target);
        near(9.2, ShieldManager.getCurrentShield(owner.getUUID()), "Melee pays only percentage self-damage");
        if (!IgniteManager.isIgniting(target) || target.getHealth() >= 16.8F) test.fail("Melee lacks bonus or arc");
        equip(owner, ModItems.SHIELD_GY3.get(), ModItems.SHIELD_COOLDOWN_REDUCTION_MODULE.get(),
                ModItems.SHIELD_QUICK_CHARGE_MODULE.get(), ModItems.ELECTRIC_ENERGY_RELEASE_MODULE.get(),
                ModItems.INFUSE_MODULE.get());
        var shield = ShieldManager.getInstances(owner.getUUID()).get(0);
        shield.completeCooldown();
        shield.setCurrentShield(10);
        var arrow = launch(test, owner);
        near(10, ShieldManager.getCurrentShield(owner.getUUID()), "Missing Giant Star must disable Infuse");
        arrow.discard();
        equip(owner);
        test.succeed();
    }
}
