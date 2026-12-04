package com.gytrinket.gytrinket;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRepairMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretAimMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretAnimationPose;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBeamManager;
import net.minecraft.world.phys.AABB;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.engine.math.AttributeType;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.world.terrain.BattlefieldTerrain;
import net.minecraft.world.phys.Vec3;
import com.gytrinket.gytrinket.network.packet.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Regression cases for data pack composition, live construct lookups, and forked effects. */
public final class MechanicsRegression {
    private static final UUID PLAYER = new UUID(0, 17);

    public static void main(String[] args) {
        droneBeamCollision();

        portableTurretPackMath();

        LightningRegression.run();
        com.gytrinket.shared.client.SharedFrameworkRegression.run();
        attributes();
        displayedAttributes();
        networkPackets();
        shieldCells();
        amplifierAnchorsAndShaders();
        constructDefinitions();
        BattlefieldTerrain terrain = new BattlefieldTerrain(42);
        if (!terrain.sample(-132, 110).equals(new BattlefieldTerrain.Sample(32, 0, 0, 0, 1))) {
            throw new AssertionError("central town platform changed");
        }
    }

    private static void attributes() {
        equal(0, AttributeManager.getGroupAttribute(PLAYER, "missing"));
        equal(1, AttributeManager.getGroupMultiplier(PLAYER, "missing"));
        define("b", AttributeType.BASE, 8);
        equal(8, AttributeManager.getGroupAttribute(PLAYER, "qa"));
        define("p1", AttributeType.PERCENT, 0.25);
        define("p2", AttributeType.PERCENT, 0.5);
        define("i1", AttributeType.INDEPENDENT_MULTIPLY, 0.5);
        define("i2", AttributeType.INDEPENDENT_MULTIPLY, 1.0);
        define("add", AttributeType.POST_ADD, 2);
        equal(44, AttributeManager.getGroupAttribute(PLAYER, "qa"));
        equal(5.25, AttributeManager.getGroupMultiplier(PLAYER, "qa"));
        equal(0, AttributeManager.getGroupAttributeExcludingNamespace(PLAYER, "qa", "regression:"));
        for (var entry : AttributeManager.getPlayerAttributes(PLAYER).entrySet()) {
            equal(entry.getValue(), AttributeManager.getPlayerAttribute(PLAYER, entry.getKey()));
        }
        AttributeManager.registerAttribute("p1", AttributeType.PERCENT, "other");
        AttributeManager.setDynamicAttribute(PLAYER, "regression", "p1", -1);
        equal(38, AttributeManager.getGroupAttribute(PLAYER, "qa"));
        equal(0, AttributeManager.getGroupAttribute(PLAYER, "other"));
        equal(0, AttributeManager.getGroupMultiplier(PLAYER, "other"));
    }

    private static void define(String name, AttributeType type, double value) {
        AttributeManager.registerAttribute(name, type, "qa");
        AttributeManager.setDynamicAttribute(PLAYER, "regression", name, value);
    }

    private static void displayedAttributes() {
        UUID player = new UUID(0, 18);
        String base = "display_base";
        String percent = "display_percent";
        String multiplier = "display_multiplier";
        String postAdd = "display_post_add";
        AttributeManager.registerAttribute(base, AttributeType.BASE);
        AttributeManager.registerAttribute(percent, AttributeType.PERCENT);
        AttributeManager.registerAttribute(multiplier, AttributeType.INDEPENDENT_MULTIPLY);
        AttributeManager.registerAttribute(postAdd, AttributeType.POST_ADD);

        var defaults = AttributeManager.getPlayerAttributes(player);
        equal(0, defaults.get(base));
        equal(1, defaults.get(percent));
        equal(1, defaults.get(multiplier));
        equal(0, defaults.get(postAdd));
        if (!AttributeManager.getActivePlayerAttributes(player).isEmpty()) {
            throw new AssertionError("baseline values must be omitted from display");
        }

        AttributeManager.setDynamicAttribute(player, "display", base, 1);
        AttributeManager.setDynamicAttribute(player, "display", percent, -1);
        AttributeManager.setDynamicAttribute(player, "display", multiplier, 0.5);
        AttributeManager.setDynamicAttribute(player, "display", postAdd, -2);
        if (!AttributeManager.getActivePlayerAttributes(player).equals(java.util.Map.of(
                base, 1.0, percent, 0.0, multiplier, 1.5, postAdd, -2.0))) {
            throw new AssertionError("nondefault values of every type must be sent to the client");
        }
        AttributeManager.removeDynamicAttribute(player, "display", percent);
        if (AttributeManager.getActivePlayerAttributes(player).containsKey(percent)) {
            throw new AssertionError("an attribute that returns to its baseline must disappear from display");
        }
    }

    private static void constructDefinitions() {
        var drone = ConstructType.builder("drone").build();
        equal(1, ConstructAttributeApplier.getEffectiveBuildSpeed(PLAYER, drone));
        String name = "construct_drone_build_speed_percent";
        define(name, AttributeType.PERCENT, 0.5);
        equal(1.5, ConstructAttributeApplier.getEffectiveBuildSpeed(PLAYER, drone));
        AttributeManager.setDynamicAttribute(PLAYER, "regression", name, 0.75);
        equal(1.75, ConstructAttributeApplier.getEffectiveBuildSpeed(PLAYER, drone));
        equal(1, ConstructAttributeApplier.getEffectiveBuildSpeed(PLAYER, ConstructType.builder("wingman").build()));
    }

    private static void networkPackets() {
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        var owner = new UUID(1L, 2L);
        var link = new AmplifierLinksMessage(4, List.of(new AmplifierLinksMessage.Link(12, 3)));
        var decals = new ShieldDecalsMessage(owner, 5,
                List.of(new ShieldDecalsMessage.Visual("gytrinket:test", true, 3, 0.55f, 4f, 5f, 6f)));
        var wake = new SiphonInfallMessage(4, 12, new Vec3(7, 3, 1), new Vec3(5, 1, 1), 1.2f);
        try {
            link.toBytes(buf);
            if (!link.equals(AmplifierLinksMessage.read(buf))) throw new AssertionError("Amplifier round trip");
            decals.toBytes(buf);
            if (!decals.equals(ShieldDecalsMessage.read(buf))) throw new AssertionError("Decals round trip");
            wake.toBytes(buf);
            if (!wake.equals(SiphonInfallMessage.read(buf))) throw new AssertionError("Siphon round trip");
            var ring = new ShieldRingMessage(5, 0.75, new Vec3(0, 1, 0), 4, false, true);
            ring.toBytes(buf);
            if (!ring.equals(ShieldRingMessage.read(buf))) throw new AssertionError("Shield ring round trip");
            if (buf.isReadable()) throw new AssertionError("Unread packet bytes");
        } finally {
            buf.release();
        }
    }

    private static void shieldCells() {
        var direction = new Vec3(0, 1, 0);
        var cells = new java.util.ArrayList<Vec3>();
        com.gytrinket.gytrinket.core.shield.ShieldRingLayout.visit(direction, false, true, (cell, delay) -> cells.add(cell));
        equal(19, cells.size());
        equal(19, new java.util.HashSet<>(cells).size());
        cells.forEach(cell -> equal(1, cell.length()));
    }

    private static void amplifierAnchorsAndShaders() {
        int[] selfAnchors = com.gytrinket.gytrinket.client.shield.type.AmplifierRenderer.resolveLocalAnchorIds(7, new int[0]);
        if (!java.util.Arrays.equals(selfAnchors, new int[]{7})) {
            throw new AssertionError("non-transferred amplifier should anchor on player");
        }
        int[] singleTransfer = com.gytrinket.gytrinket.client.shield.type.AmplifierRenderer.resolveLocalAnchorIds(7, new int[]{42});
        if (!java.util.Arrays.equals(singleTransfer, new int[]{42})) {
            throw new AssertionError("transferred amplifier must anchor on protected target, not player");
        }
        int[] multiTransfer = com.gytrinket.gytrinket.client.shield.type.AmplifierRenderer.resolveLocalAnchorIds(7, new int[]{42, 99});
        if (!java.util.Arrays.equals(multiTransfer, new int[]{42, 99})) {
            throw new AssertionError("multi-target transferred amplifier must anchor on all protected targets");
        }
        requireShaderBlend("assets/gytrinket/shaders/core/shield_field.json", "srcalpha", "oneminussrcalpha");
        requireShaderBlend("assets/gytrinket/shaders/core/shield_field_screen.json", "one", "oneminussrccolor");
        requireShaderBlend("assets/gytrinket/shaders/core/shield_heat.json", "srcalpha", "oneminussrcalpha");
    }

    private static void requireShaderBlend(String resource, String srcRgb, String dstRgb) {
        try (var stream = MechanicsRegression.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) throw new AssertionError("missing shader json: " + resource);
            String json = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (!json.contains("\"blend\"") || !json.contains("\"" + srcRgb + "\"") || !json.contains("\"" + dstRgb + "\"")) {
                throw new AssertionError("unexpected blend definition in " + resource);
            }
        } catch (java.io.IOException e) {
            throw new AssertionError("failed to read " + resource, e);
        }
    }

    private static void equal(double expected, double actual) {
        if (!(Math.abs(expected - actual) < 1e-6)) {
            throw new AssertionError("expected " + expected + ", got " + actual);
        }
    }
    private static void portableTurretPackMath() {
        // Portable turret +50% scale stacks multiplicatively with construct size modifiers
        equal(1.0, PortableTurretRepairMath.computeEffectiveScale(1.0, false));
        equal(1.5, PortableTurretRepairMath.computeEffectiveScale(1.0, true));
        equal(1.8, PortableTurretRepairMath.computeEffectiveScale(1.2, true));

        // Deploy health: brand-new or full-health pack deploys at live maxHealth; damaged pack preserves HP clamped to live max
        equal(60.0, PortableTurretRepairMath.computeDeployHealth(false, 0.0F, 0.0F, 60.0F));
        equal(75.0, PortableTurretRepairMath.computeDeployHealth(true, 60.0F, 60.0F, 75.0F));
        equal(25.0, PortableTurretRepairMath.computeDeployHealth(true, 25.0F, 60.0F, 60.0F));
        equal(30.0, PortableTurretRepairMath.computeDeployHealth(true, 45.0F, 60.0F, 30.0F));
        equal(0.5, PortableTurretRepairMath.computeDeployHealth(true, 0.1F, 60.0F, 60.0F));

        // One second of burning restores 2 HP regardless of the turret's maximum health.
        equal(17.0, PortableTurretRepairMath.computeFurnaceStepHealth(15.0F, 30.0F, 20));
        equal(17.0, PortableTurretRepairMath.computeFurnaceStepHealth(15.0F, 120.0F, 20));
        equal(25.0, PortableTurretRepairMath.computeFurnaceStepHealth(15.0F, 60.0F, 100));
        equal(60.0, PortableTurretRepairMath.computeFurnaceStepHealth(15.0F, 60.0F, 600));
        if (PortableTurretRepairMath.isDamaged(true, 60.0F, 60.0F)) {
            throw new AssertionError("full-health pack must not be flagged as damaged");
        }
        if (!PortableTurretRepairMath.isDamaged(true, 59.5F, 60.0F)) {
            throw new AssertionError("damaged pack must be repairable");
        }
        equal(100, PortableTurretRepairMath.computeFurnaceProgress(30.0F, 60.0F, 200));

        // Turret firing recoil & randomized backward shell ejection pool physics
        equal(0.0, TurretAnimationPose.computeBarrelRecoilZ(-1.0F));
        equal(TurretAnimationPose.BARREL_MAX_RECOIL_Z,
                TurretAnimationPose.computeBarrelRecoilZ(TurretAnimationPose.BARREL_RECOIL_PEAK_TICKS));
        equal(0.0, TurretAnimationPose.computeBarrelRecoilZ(TurretAnimationPose.BARREL_RECOIL_DURATION_TICKS));

        // Calibrated bullet muzzle & War Machine missile spawn scale linearly with entityScale and rotate with pitch
        Vec3 feet = new Vec3(0.0D, 0.0D, 0.0D);
        Vec3 farSouth = new Vec3(0.0D, 0.54D, 20.0D);
        Vec3 muzzle1x = TurretAimMath.computeCalibratedMuzzlePosition(feet, farSouth, 0.0F, 0.0F, -1.0D, 1.0F);
        Vec3 muzzle2x = TurretAimMath.computeCalibratedMuzzlePosition(feet, farSouth, 0.0F, 0.0F, -1.0D, 2.0F);
        equal(muzzle1x.x * 2.0D, muzzle2x.x);
        equal(muzzle1x.y * 2.0D, muzzle2x.y);
        equal(muzzle1x.z * 2.0D, muzzle2x.z);
        // Pitching skyward (-60 deg) must raise muzzle Y significantly above level pitch
        Vec3 farUp = new Vec3(0.0D, 35.0D, 20.0D);
        Vec3 muzzleUp = TurretAimMath.computeCalibratedMuzzlePosition(feet, farUp, 0.0F, -60.0F, -1.0D, 1.5F);
        if (muzzleUp.y <= muzzle1x.y * 1.5D + 1.0D) {
            throw new AssertionError("skyward pitched muzzle must elevate with pitch: " + muzzleUp);
        }
        // War Machine missile pod position must scale cleanly with entityScale and track pitch
        Vec3 mOuter1x = TurretAimMath.computeWarMachineMissileSpawnPosition(feet, 0.0F, 0.0F, 0, -1.0D, 1.0F);
        Vec3 mOuter2x = TurretAimMath.computeWarMachineMissileSpawnPosition(feet, 0.0F, 0.0F, 0, -1.0D, 2.0F);
        equal(mOuter1x.x * 2.0D, mOuter2x.x);
        equal(mOuter1x.y * 2.0D, mOuter2x.y);
        equal(mOuter1x.z * 2.0D, mOuter2x.z);

        // Randomized backward shell casings: overall backward velocity (-Z when facing +Z), upward pop, distinct spread
        TurretAnimationPose.EjectedShell shA = TurretAnimationPose.createRandomizedBackwardShell(
                10.0F, 0.0F, 0.0F, -1.0D, 1.5F, 0.2F, 0.3F, 0.4F, 0.2F);
        TurretAnimationPose.EjectedShell shB = TurretAnimationPose.createRandomizedBackwardShell(
                10.0F, 0.0F, 0.0F, -1.0D, 1.5F, 0.8F, 0.7F, 0.9F, 0.8F);
        if (shA.vz() >= 0.0F || shB.vz() >= 0.0F) {
            throw new AssertionError("shells must eject overall backward (-Z when facing +Z)");
        }
        if (shA.vy() <= 0.0F || Math.abs(shA.vz() - shB.vz()) < 0.01F) {
            throw new AssertionError("shells must pop upward with randomized spread");
        }
        TurretAnimationPose.SampledShell before = TurretAnimationPose.sampleShell(shA, 9.0F);
        TurretAnimationPose.SampledShell mid = TurretAnimationPose.sampleShell(shA, 14.0F);
        TurretAnimationPose.SampledShell after = TurretAnimationPose.sampleShell(shA, 10.0F + shA.lifeTicks() + 0.1F);
        if (before.visible() || !mid.visible() || after.visible()) {
            throw new AssertionError("independent shell visibility window mismatch");
        }
    }

    private static void droneBeamCollision() {
        Vec3 start = Vec3.ZERO;
        Vec3 end = new Vec3(15.0, 0.0, 0.0);
        if (!DroneBeamManager.isHitByRectangularBeam(start, end, new AABB(3.0, -0.02, -0.02, 3.2, 0.02, 0.02))) {
            throw new AssertionError("beam must hit a small hitbox inside the beam");
        }
        if (!DroneBeamManager.isHitByRectangularBeam(start, end, new AABB(3.0, 0.09, 0.09, 4.0, 0.5, 0.5))) {
            throw new AssertionError("beam must hit a hitbox crossing only an outer edge");
        }
        if (DroneBeamManager.isHitByRectangularBeam(start, end, new AABB(15.01, -0.2, -0.2, 16.0, 0.2, 0.2))) {
            throw new AssertionError("beam must stop at its far end");
        }
        Vec3 verticalEnd = new Vec3(0.0, 15.0, 0.0);
        if (!DroneBeamManager.isHitByRectangularBeam(start, verticalEnd, new AABB(-0.2, 8.0, -0.2, 0.2, 9.0, 0.2))) {
            throw new AssertionError("a vertical beam must still detect hits");
        }
    }

}
