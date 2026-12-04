package com.gytrinket.gytrinket;

import com.gytrinket.gytrinket.core.shield.ShieldRingLayout;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.attribute.AttributeType;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.LightningSegment;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.LightningRenderData;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeNameParser;
import com.gytrinket.gytrinket.core.entity.construct.ConstructCategory;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBeamManager;
import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRepairMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretAimMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretAnimationPose;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretInstanceParams;
import com.gytrinket.gytrinket.core.world.terrain.BattlefieldTerrain;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Regression cases for data pack composition, live construct lookups, and forked effects. */
public final class MechanicsRegression {
    private static final UUID PLAYER = new UUID(0, 17);

    public static void main(String[] args) {
        com.gytrinket.shared.client.SharedFrameworkRegression.run();
        com.gytrinket.gytrinket.core.defs.DefsSnapshotRegression.run();
        attributes();
        displayedAttributes();
        constructDefinitions();
        lightning();
        shieldCells();
        amplifierAnchors();
        shieldBypassAndSiphonNoise();
        portableTurretPackMath();
        droneBeamCollision();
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

        // Turret construct defaults (Nova Drift: Hull 150/5=30, Damage 35/100=0.35, 6.5/s, 30s build, 1/s degen, limit 1)
        if (!MechanicValueDefs.isInstanceSet(TurretInstanceParams.MECHANIC_SET)) {
            throw new AssertionError("turret_module_items must be an instance mechanic set");
        }
        equal(30.0, MechanicValueDefs.defaultValueOf("turret_module_items", "base_health", 0));
        equal(0.35, MechanicValueDefs.defaultValueOf("turret_module_items", "base_damage", 0));
        equal(1.0, MechanicValueDefs.defaultValueOf("turret_module_items", "base_count", 0));
        equal(600.0, MechanicValueDefs.defaultValueOf("turret_module_items", "build_time", 0));
        equal(1.0 / 6.5, MechanicValueDefs.defaultValueOf("turret_module_items", "attack_interval", 0));
        equal(1.0, MechanicValueDefs.defaultValueOf("turret_module_items", "degen_per_second", 0));

        var turret = ConstructType.builder("turret")
                .categories(ConstructCategory.createOtherCategories(ConstructCategory.Tier.ADVANCED))
                .maxCount(1)
                .build();
        equal(1, ConstructAttributeApplier.getEffectiveBuildSpeed(PLAYER, turret));
        String turretBuildSpeed = "construct_turret_build_speed_percent";
        define(turretBuildSpeed, AttributeType.PERCENT, 0.25);
        equal(1.25, ConstructAttributeApplier.getEffectiveBuildSpeed(PLAYER, turret));
        equal(1.75, ConstructAttributeApplier.getEffectiveBuildSpeed(PLAYER, drone));

        // Cross-attribute PERCENT pooling must be additive (1 + Σ(v - 1)), matching AttributeManager group semantics
        UUID pctPlayer = new UUID(0, 29);
        AttributeManager.registerAttribute("construct_build_speed_percent", AttributeType.PERCENT);
        AttributeManager.registerAttribute("construct_turret_build_speed_percent", AttributeType.PERCENT);
        AttributeManager.registerAttribute("construct_build_speed_independent", AttributeType.INDEPENDENT_MULTIPLY);
        AttributeManager.setDynamicAttribute(pctPlayer, "regression", "construct_build_speed_percent", 0.10);
        AttributeManager.setDynamicAttribute(pctPlayer, "regression", "construct_turret_build_speed_percent", 0.25);
        AttributeManager.setDynamicAttribute(pctPlayer, "regression", "construct_build_speed_independent", 0.20);
        // Additive percent: (1 + 0.10 + 0.25) * 1.20 = 1.62 (NOT 1.10 * 1.25 * 1.20 = 1.65)
        equal(1.62, ConstructAttributeApplier.getEffectiveBuildSpeed(pctPlayer, turret));

        AttributeManager.registerAttribute("construct_count_percent", AttributeType.PERCENT);
        AttributeManager.registerAttribute("construct_turret_count_percent", AttributeType.PERCENT);
        AttributeManager.setDynamicAttribute(pctPlayer, "regression", "construct_count_percent", 0.50);
        AttributeManager.setDynamicAttribute(pctPlayer, "regression", "construct_turret_count_percent", 0.50);
        // Additive percent: floor(4 * (1 + 0.50 + 0.50)) = 8 (NOT floor(4 * 1.5 * 1.5) = 9)
        equal(8.0, ConstructAttributeApplier.getEffectiveMaxCountForInstance(pctPlayer, turret, 4));

        // Construct stats math: UI-overridden base_health=60, additive PERCENT pool, multiplicative INDEPENDENT
        var turretNoBuff = ConstructAttributeApplier.computeConstructStats(
                "turret", turret, java.util.Set.of(), 60.0, 0.35, java.util.Map.of());
        equal(60.0, turretNoBuff.finalMaxHealth());
        equal(0.35, turretNoBuff.finalAttackDamage());

        var turretPrecisionOnly = ConstructAttributeApplier.computeConstructStats(
                "turret", turret, java.util.Set.of(), 60.0, 0.35,
                java.util.Map.of("construct_health_percent", 1.25));
        equal(75.0, turretPrecisionOnly.finalMaxHealth());

        var turretCombined = ConstructAttributeApplier.computeConstructStats(
                "turret", turret, java.util.Set.of(), 60.0, 0.35,
                java.util.Map.of(
                        "construct_health_base", 10.0,
                        "construct_health_percent", 1.25,
                        "construct_turret_health_percent", 1.10,
                        "construct_turret_point_defense_health_percent", 1.40,
                        "construct_health_independent", 1.20,
                        "construct_turret_health_independent", 1.50,
                        "construct_damage_percent", 1.20,
                        "construct_turret_damage_percent", 1.30,
                        "construct_attack_speed_percent", 1.15,
                        "construct_turret_war_machine_attack_speed_percent", 1.25
                ));
        // Health: (60 + 10) * (1 + 0.25 + 0.10 + 0.40) * (1.20 * 1.50) = 70 * 1.75 * 1.80 = 220.5
        equal(220.5, turretCombined.finalMaxHealth());
        // Damage: 0.35 * (1 + 0.20 + 0.30) = 0.525
        equal(0.525, turretCombined.finalAttackDamage());
        // Attack speed: 1 + 0.15 + 0.25 = 1.40
        equal(1.40, turretCombined.attackSpeedMultiplier());

        // Negative percent stacking clamps at 0 instead of going negative
        var turretNeg = ConstructAttributeApplier.computeConstructStats(
                "turret", turret, java.util.Set.of(), 60.0, 0.35,
                java.util.Map.of("construct_health_percent", 1.25, "construct_turret_health_percent", -0.50));
        equal(0.0, turretNeg.finalMaxHealth());

        // Synced attribute plan: baseValue must always sync to entity base (60), not stay on registered default (30)
        var syncNoBuff = ConstructAttributeApplier.planSyncedAttributeValue(60.0, turretNoBuff.finalMaxHealth());
        equal(60.0, syncNoBuff.baseValue());
        equal(0.0, syncNoBuff.addModifier());
        equal(60.0, syncNoBuff.expectedValue());

        var syncPrecision = ConstructAttributeApplier.planSyncedAttributeValue(60.0, turretPrecisionOnly.finalMaxHealth());
        equal(60.0, syncPrecision.baseValue());
        equal(15.0, syncPrecision.addModifier());
        equal(75.0, syncPrecision.expectedValue());

        var syncDebuff = ConstructAttributeApplier.planSyncedAttributeValue(20.0, 15.0);
        equal(20.0, syncDebuff.baseValue());
        equal(-5.0, syncDebuff.addModifier());
        equal(15.0, syncDebuff.expectedValue());

        // 3D turret targeting: unrestricted full spherical pitch (±90°)
        Vec3 origin = new Vec3(0, 10, 0);
        if (!TurretAimMath.isWithinPitchLimit(origin, new Vec3(10, 10, 0))) {
            throw new AssertionError("horizontal 0° target must be within pitch limit");
        }
        if (!TurretAimMath.isWithinPitchLimit(origin, new Vec3(10, 20, 0))) {
            throw new AssertionError("+45° elevated target must be within pitch limit");
        }
        if (!TurretAimMath.isWithinPitchLimit(origin, new Vec3(10, 0, 0))) {
            throw new AssertionError("-45° depressed target must be within pitch limit");
        }
        if (!TurretAimMath.isWithinPitchLimit(origin, new Vec3(10, 21, 0))) {
            throw new AssertionError(">45° elevated target must be reachable with unrestricted pitch");
        }
        if (!TurretAimMath.isWithinPitchLimit(origin, new Vec3(0, 25, 0))) {
            throw new AssertionError("directly overhead 90° target must be reachable");
        }
        if (!TurretAimMath.isWithinPitchLimit(origin, new Vec3(0, -10, 0))) {
            throw new AssertionError("directly underneath -90° target must be reachable");
        }
        equal(-70.0, TurretAimMath.clampPitch(-70.0F));
        equal(70.0, TurretAimMath.clampPitch(70.0F));
        equal(-90.0, TurretAimMath.clampPitch(-120.0F));
        equal(90.0, TurretAimMath.clampPitch(120.0F));
        Vec3 freeUp = TurretAimMath.clampDirectionPitch(new Vec3(1.0, 5.0, 0.0));
        double freePitchDeg = Math.toDegrees(Math.asin(freeUp.y));
        double expectedFreePitchDeg = Math.toDegrees(Math.atan2(5.0, 1.0));
        if (Math.abs(freePitchDeg - expectedFreePitchDeg) > 1.0E-3) {
            throw new AssertionError("unrestricted direction pitch expected " + expectedFreePitchDeg + "°, got " + freePitchDeg);
        }

        // Close-range / face-hugging & overhead targeting + safe muzzle pullback verification
        AABB faceHugger = new AABB(-0.3, 9.0, -0.3, 0.3, 10.9, 0.3);
        Vec3 closeAim = TurretAimMath.selectReachableAimPoint(origin, faceHugger, 0.55);
        if (closeAim == null) {
            throw new AssertionError("face-hugging enemy overlapping turret must be targetable");
        }
        AABB highOverhead = new AABB(-0.3, 18.0, -0.3, 0.3, 19.8, 0.3);
        if (TurretAimMath.selectReachableAimPoint(origin, highOverhead, 0.55) == null) {
            throw new AssertionError("enemy directly overhead must now be targetable with unrestricted pitch");
        }
        Vec3 closeMuzzle = TurretAimMath.computeSafeMuzzlePosition(
                origin, new Vec3(0.3, 10.0, 0.0), new Vec3(1.0, 0.0, 0.0), new Vec3(0.0, 0.0, 1.0), 1.0, 1.0F);
        if (closeMuzzle.x >= 0.3) {
            throw new AssertionError("close-range muzzle must not spawn past a face-hugging target: " + closeMuzzle);
        }

        // Attack speed cap (2 bullets/tick) & 1:1 excess fire rate -> bullet damage conversion (preserves full DPS)
        double baseInterval = 1.0 / 6.5;
        var normalRate = TurretAimMath.computeFireRateAndOverflowDamage(baseInterval, 1.0);
        equal(0.325, normalRate.effectiveShotsPerTick());
        equal(1.0, normalRate.overflowDamageMultiplier());

        double exactCapMult = 40.0 / 6.5;
        var atCap = TurretAimMath.computeFireRateAndOverflowDamage(baseInterval, exactCapMult);
        equal(2.0, atCap.effectiveShotsPerTick());
        equal(1.0, atCap.overflowDamageMultiplier());

        var doubleCap = TurretAimMath.computeFireRateAndOverflowDamage(baseInterval, exactCapMult * 2.0);
        equal(2.0, doubleCap.effectiveShotsPerTick());
        equal(2.0, doubleCap.overflowDamageMultiplier());

        var slightOverflow = TurretAimMath.computeFireRateAndOverflowDamage(baseInterval, exactCapMult * 1.02);
        equal(2.0, slightOverflow.effectiveShotsPerTick());
        equal(1.02, slightOverflow.overflowDamageMultiplier());

        // Point Defense & War Machine mechanic defaults
        equal(25.0, MechanicValueDefs.defaultValueOf("turret_module_items", "attack_range", 0));
        equal(0.02, MechanicValueDefs.defaultValueOf("turret_point_defense_items", "health_per_level", 0));
        equal(5.0, MechanicValueDefs.defaultValueOf("turret_point_defense_items", "heal_radius", 0));
        equal(0.6, MechanicValueDefs.defaultValueOf("turret_point_defense_items", "health_regen_per_second", 0));
        equal(0.6, MechanicValueDefs.defaultValueOf("turret_point_defense_items", "shield_regen_per_second", 0));
        equal(0.30, MechanicValueDefs.defaultValueOf("turret_point_defense_items", "shield_power_bonus", 0));
        equal(0.30, MechanicValueDefs.defaultValueOf("turret_point_defense_items", "shield_radius_bonus", 0));

        equal(0.02, MechanicValueDefs.defaultValueOf("turret_war_machine_items", "fire_rate_per_level", 0));
        equal(0.02, MechanicValueDefs.defaultValueOf("turret_war_machine_items", "rotation_speed_per_level", 0));
        equal(80.0, MechanicValueDefs.defaultValueOf("turret_war_machine_items", "missile_interval_ticks", 0));
        equal(1.0, MechanicValueDefs.defaultValueOf("turret_war_machine_items", "missile_base_pairs", 0));
        equal(4.0, MechanicValueDefs.defaultValueOf("turret_war_machine_items", "missile_levels_per_pair", 0));
        equal(15.0, MechanicValueDefs.defaultValueOf("turret_war_machine_items", "missile_max_pairs", 0));
        equal(1.0, MechanicValueDefs.defaultValueOf("turret_war_machine_items", "missile_damage_ratio", 0));

        // War Machine missile volley: base 1 pair + 1 pair per 4 levels, cap 15 pairs, excess converts equivalently to damage
        var volleyLvl0 = TurretAimMath.computeWarMachineMissileVolley(0, 1, 4, 15);
        equal(1, volleyLvl0.actualPairs());
        equal(1.0, volleyLvl0.overflowDamageMultiplier());

        var volleyLvl4 = TurretAimMath.computeWarMachineMissileVolley(4, 1, 4, 15);
        equal(2, volleyLvl4.actualPairs());
        equal(1.0, volleyLvl4.overflowDamageMultiplier());

        var volleyLvl56 = TurretAimMath.computeWarMachineMissileVolley(56, 1, 4, 15);
        equal(15, volleyLvl56.actualPairs());
        equal(1.0, volleyLvl56.overflowDamageMultiplier());

        var volleyLvl60 = TurretAimMath.computeWarMachineMissileVolley(60, 1, 4, 15);
        equal(16, volleyLvl60.rawPairs());
        equal(15, volleyLvl60.actualPairs());
        equal(16.0 / 15.0, volleyLvl60.overflowDamageMultiplier());

        var volleyLvl116 = TurretAimMath.computeWarMachineMissileVolley(116, 1, 4, 15);
        equal(30, volleyLvl116.rawPairs());
        equal(15, volleyLvl116.actualPairs());
        equal(2.0, volleyLvl116.overflowDamageMultiplier());

        // Point Defense shield multiplier: +30% only when turret has Point Defense AND is protected by shield
        equal(1.0, TurretAimMath.computePointDefenseShieldMultiplier(false, true, 0.30));
        equal(1.0, TurretAimMath.computePointDefenseShieldMultiplier(true, false, 0.30));
        equal(1.30, TurretAimMath.computePointDefenseShieldMultiplier(true, true, 0.30));

        // Dynamic attribute parser recognizes point_defense & war_machine as source tokens (not required tags)
        var pdAttr = ConstructAttributeNameParser.parse("construct_turret_point_defense_health_percent");
        var wmFireAttr = ConstructAttributeNameParser.parse("construct_turret_war_machine_attack_speed_percent");
        var wmRotAttr = ConstructAttributeNameParser.parse("construct_turret_war_machine_rotation_speed_percent");
        var turretType = ConstructType.builder("turret")
                .categories(ConstructCategory.createOtherCategories(ConstructCategory.Tier.ADVANCED))
                .build();
        if (pdAttr == null || !"point_defense".equals(pdAttr.getSource())
                || pdAttr.getEffectType() != ConstructAttributeNameParser.EffectType.HEALTH
                || !pdAttr.matches("turret", turretType, java.util.Set.of())) {
            throw new AssertionError("point_defense dynamic attribute must match turret without extra tag");
        }
        if (wmFireAttr == null || !"war_machine".equals(wmFireAttr.getSource())
                || wmFireAttr.getEffectType() != ConstructAttributeNameParser.EffectType.ATTACK_SPEED
                || !wmFireAttr.matches("turret", turretType, java.util.Set.of())) {
            throw new AssertionError("war_machine fire-rate dynamic attribute must match turret");
        }
        if (wmRotAttr == null || !"war_machine".equals(wmRotAttr.getSource())
                || wmRotAttr.getEffectType() != ConstructAttributeNameParser.EffectType.ROTATION_SPEED
                || !wmRotAttr.matches("turret", turretType, java.util.Set.of())) {
            throw new AssertionError("war_machine rotation-speed dynamic attribute must match turret");
        }

        // Counter Artillery mechanic defaults & intercept math
        equal(3.0, MechanicValueDefs.defaultValueOf("turret_counter_artillery_items", "intercept_efficiency", 0));
        equal(2.0, MechanicValueDefs.defaultValueOf("turret_counter_artillery_items", "fallback_projectile_damage", 0));
        equal(0.45, MechanicValueDefs.defaultValueOf("turret_counter_artillery_items", "intercept_hitbox_inflate", 0));
        equal(16.0, MechanicValueDefs.defaultValueOf("turret_counter_artillery_items", "intercept_priority_range", 0));

        var partialHit = TurretAimMath.computeCounterArtilleryIntercept(4.0F, 1.0F, 0.35F);
        equal(3.0, partialHit.remainingDamage());
        equal(0.75, partialHit.remainingRatio());
        equal(0.75, partialHit.renderScale());
        if (partialHit.destroyed()) {
            throw new AssertionError("partial counter-artillery hit must not destroy projectile");
        }

        var heavyHit = TurretAimMath.computeCounterArtilleryIntercept(4.0F, 3.6F, 0.35F);
        equal(0.4, heavyHit.remainingDamage());
        equal(0.35, heavyHit.renderScale());
        if (heavyHit.destroyed()) {
            throw new AssertionError("projectile with remaining damage > 0 must stay alive");
        }

        var killHit = TurretAimMath.computeCounterArtilleryIntercept(4.0F, 4.0F, 0.35F);
        equal(0.0, killHit.remainingDamage());
        equal(0.0, killHit.renderScale());
        if (!killHit.destroyed()) {
            throw new AssertionError("projectile reduced to <= 0 damage must be destroyed");
        }

        equal(4.0, TurretAimMath.computeArrowExpectedDamage(2.0, 2.0, false));
        Vec3 lead = TurretAimMath.computeInterceptLeadPoint(
                new Vec3(0, 0, 0), new Vec3(9, 0, 0), new Vec3(0, 0, 1), 1.8);
        equal(5.0, lead.z);

        // Nova Drift War Machine missile kinematics: slow wing ejection -> progressive slow-to-fast acceleration + 3D steering
        Vec3 rot90 = TurretAimMath.rotateDirectionToward(
                new Vec3(1, 0, 0), new Vec3(0, 1, 0), Math.toRadians(30.0));
        equal(Math.cos(Math.toRadians(30.0)), rot90.x);
        equal(Math.sin(Math.toRadians(30.0)), rot90.y);
        Vec3 rot180 = TurretAimMath.rotateDirectionToward(
                new Vec3(0, 0, 1), new Vec3(0, 0, -1), Math.toRadians(45.0));
        equal(1.0, rot180.length());
        equal(Math.cos(Math.toRadians(45.0)), rot180.z);

        Vec3 mPos = Vec3.ZERO;
        Vec3 mTarget = new Vec3(0.0, 4.0, 24.0);
        Vec3 mHeading = new Vec3(0.85, 0.35, 0.40).normalize();
        Vec3 mVel = mHeading.scale(TurretAimMath.MISSILE_INITIAL_SPEED);
        double speedAtTick3 = 0.0;
        double speedAtTick12 = 0.0;
        double speedAtTick28 = 0.0;
        for (int t = 0; t <= 28; t++) {
            var next = TurretAimMath.stepNovaDriftMissile(mHeading, mVel, mTarget.subtract(mPos), t);
            mHeading = next.heading();
            mVel = next.velocity();
            mPos = mPos.add(mVel);
            if (t == 3) speedAtTick3 = mVel.length();
            if (t == 12) speedAtTick12 = mVel.length();
            if (t == 28) speedAtTick28 = mVel.length();
        }
        if (!(speedAtTick3 < TurretAimMath.MISSILE_INITIAL_SPEED && speedAtTick3 < 0.16)) {
            throw new AssertionError("missile must coast slowly during ejection, got " + speedAtTick3);
        }
        if (!(speedAtTick12 > speedAtTick3 * 2.5 && speedAtTick28 > speedAtTick12 * 2.0 && speedAtTick28 <= TurretAimMath.MISSILE_MAX_SPEED + 1e-6)) {
            throw new AssertionError("missile must accelerate smoothly from slow to fast: t3="
                    + speedAtTick3 + ", t12=" + speedAtTick12 + ", t28=" + speedAtTick28);
        }
        if (mVel.normalize().dot(mTarget.subtract(mPos).normalize()) < 0.85) {
            throw new AssertionError("missile must steer smoothly toward 3D target");
        }
        if (!(com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType.TURRET_MISSILE.maxWidth
                < com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType.DRONE_BULLET.maxWidth)) {
            throw new AssertionError("missile trail must be thinner than drone bullet trail");
        }

        // Turret burst-count reload pause & War Machine reload-window missile pacing
        equal(64.0, MechanicValueDefs.defaultValueOf("turret_module_items", "shots_per_burst", 0));
        equal(1.5, MechanicValueDefs.defaultValueOf("turret_module_items", "reload_duration_seconds", 0));
        equal(30, TurretAimMath.computeReloadDurationTicks(1.5, 1.0));
        equal(15, TurretAimMath.computeReloadDurationTicks(1.5, 2.0));
        equal(TurretAimMath.MIN_RELOAD_TICKS, TurretAimMath.computeReloadDurationTicks(1.5, 10.0));

        for (int[] cfg : new int[][]{{1, 30}, {2, 30}, {3, 30}, {5, 30}, {6, 30}, {15, 30}, {15, 8}, {15, 6}, {2, 60}}) {
            int totalPairs = cfg[0];
            int totalTicks = cfg[1];
            int fired = 0;
            int firstTickFired = 0;
            int lastLaunchTick = -1;
            int maxGap = 0;
            for (int tick = 0; tick < totalTicks; tick++) {
                int n = TurretAimMath.computeMissilePairsToFireThisTick(totalPairs, totalTicks, tick, fired);
                if (tick == 0) firstTickFired = n;
                if (n > 0) {
                    if (lastLaunchTick >= 0) {
                        maxGap = Math.max(maxGap, tick - lastLaunchTick);
                    }
                    lastLaunchTick = tick;
                }
                fired += n;
            }
            if (firstTickFired < 1 || fired != totalPairs) {
                throw new AssertionError("reload missile pacing mismatch for pairs=" + totalPairs
                        + ", ticks=" + totalTicks + ": first=" + firstTickFired + ", total=" + fired);
            }
            if (maxGap > TurretAimMath.MAX_MISSILE_PAIR_INTERVAL_TICKS) {
                throw new AssertionError("missile pair interval exceeded 7 ticks for pairs=" + totalPairs
                        + ", ticks=" + totalTicks + ": maxGap=" + maxGap);
            }
        }

        // Standby array: only ADVANCED constructs may build in standby & queue records for batch spawn on exit
        var advType = ConstructType.builder("turret")
                .categories(ConstructCategory.createOtherCategories(ConstructCategory.Tier.ADVANCED))
                .build();
        var stdType = ConstructType.builder("drone")
                .categories(ConstructCategory.createOtherCategories(ConstructCategory.Tier.STANDARD))
                .build();
        var basicType = ConstructType.builder("swarm")
                .categories(ConstructCategory.createOtherCategories(ConstructCategory.Tier.BASIC))
                .build();
        if (!com.gytrinket.gytrinket.core.entity.construct.ConstructManager.canBuildWhileStandby(advType)
                || com.gytrinket.gytrinket.core.entity.construct.ConstructManager.canBuildWhileStandby(stdType)
                || com.gytrinket.gytrinket.core.entity.construct.ConstructManager.canBuildWhileStandby(basicType)
                || com.gytrinket.gytrinket.core.entity.construct.ConstructManager.canBuildWhileStandby(null)) {
            throw new AssertionError("only ADVANCED constructs should be allowed to build while in standby");
        }

        UUID standbyTestPlayer = new UUID(0, 999);
        var dam = com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayManager.getInstance();
        dam.removeStandbyBackupsByType(standbyTestPlayer, "turret");
        var tData1 = new com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructData("turret", UUID.randomUUID(), 30.0);
        tData1.setInstanceKey("gytrinket:turret_module");
        var tData2 = new com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructData("turret", UUID.randomUUID(), 30.0);
        tData2.setInstanceKey("gytrinket:turret_module");
        var tDataOther = new com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructData("turret", UUID.randomUUID(), 30.0);
        tDataOther.setInstanceKey("gytrinket:other_turret");
        dam.addStandbyConstruct(standbyTestPlayer, tData1);
        dam.addStandbyConstruct(standbyTestPlayer, tData2);
        dam.addStandbyConstruct(standbyTestPlayer, tDataOther);
        equal(3, dam.getStandbyBackupCount(standbyTestPlayer, "turret"));
        equal(2, dam.getStandbyBackupCount(standbyTestPlayer, "turret", "gytrinket:turret_module"));
        equal(1, dam.getStandbyBackupCount(standbyTestPlayer, "turret", "gytrinket:other_turret"));
        dam.trimStandbyBackup(standbyTestPlayer, "turret", "gytrinket:turret_module", 1);
        equal(1, dam.getStandbyBackupCount(standbyTestPlayer, "turret", "gytrinket:turret_module"));
        equal(1, dam.getStandbyBackupCount(standbyTestPlayer, "turret", "gytrinket:other_turret"));
        dam.removeStandbyBackupsByInstance(standbyTestPlayer, "turret", "gytrinket:turret_module");
        equal(0, dam.getStandbyBackupCount(standbyTestPlayer, "turret", "gytrinket:turret_module"));
        equal(1, dam.getStandbyBackupCount(standbyTestPlayer, "turret", "gytrinket:other_turret"));
        dam.removeStandbyBackupsByType(standbyTestPlayer, "turret");
        equal(0, dam.getStandbyBackupCount(standbyTestPlayer, "turret"));

        // Architect Fuselage: priority ordering, preserved construct limits for cycling assembly, and standby exit trim
        int pWingman = com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager.constructPriority("wingman");
        int pTurret = com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager.constructPriority("turret");
        int pDrone = com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager.constructPriority("drone");
        int pSwarm = com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager.constructPriority("swarm");
        if (!(pWingman > pTurret && pTurret > pDrone && pDrone > pSwarm)) {
            throw new AssertionError("Architect priority order mismatch: "
                    + pWingman + " > " + pTurret + " > " + pDrone + " > " + pSwarm);
        }
        UUID archPlayer = new UUID(0, 1001);
        AttributeManager.registerAttribute("construct_drone_count_base", AttributeType.BASE);
        AttributeManager.setDynamicAttribute(archPlayer, "regression", "construct_drone_count_base", 2.0);
        equal(5.0, ConstructAttributeApplier.getEffectiveMaxCountForInstance(archPlayer, stdType, 3));
        com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager.setArchitectFuselageActive(archPlayer, true);
        try {
            // Nova Drift Architect preserves construct limits (for continued assembly/replacement & Taskmaster),
            // enforcing the 1-active-construct rule at deploy time instead of capping maxCount to 1.
            equal(5.0, ConstructAttributeApplier.getEffectiveMaxCountForInstance(archPlayer, stdType, 3));
            equal(2.0, ConstructAttributeApplier.getEffectiveMaxCountForInstance(archPlayer, advType, 2));
            equal(1.0, ConstructAttributeApplier.getEffectiveMaxCountForInstance(archPlayer, advType, 1));
        } finally {
            com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager.setArchitectFuselageActive(archPlayer, false);
        }
        equal(5.0, ConstructAttributeApplier.getEffectiveMaxCountForInstance(archPlayer, stdType, 3));

        // Standby exit under Architect retains only the single highest-priority buildable construct backup
        UUID archStandbyPlayer = new UUID(0, 1002);
        var backupDrone = new com.gytrinket.gytrinket.core.entity.construct.ConstructData("drone", UUID.randomUUID(), 5.0);
        var backupTurret1 = new com.gytrinket.gytrinket.core.entity.construct.ConstructData("turret", UUID.randomUUID(), 30.0);
        var backupTurret2 = new com.gytrinket.gytrinket.core.entity.construct.ConstructData("turret", UUID.randomUUID(), 30.0);
        var backupWingman = new com.gytrinket.gytrinket.core.entity.construct.ConstructData("wingman", UUID.randomUUID(), 24.0);
        dam.addStandbyConstruct(archStandbyPlayer, backupDrone);
        dam.addStandbyConstruct(archStandbyPlayer, backupTurret1);
        dam.addStandbyConstruct(archStandbyPlayer, backupTurret2);
        dam.addStandbyConstruct(archStandbyPlayer, backupWingman);
        // If wingman module was removed before exiting standby, turret (next highest buildable) must be kept alone
        dam.trimStandbyForArchitectExit(archStandbyPlayer, java.util.Set.of("drone", "turret"));
        equal(0, dam.getStandbyBackupCount(archStandbyPlayer, "wingman"));
        equal(0, dam.getStandbyBackupCount(archStandbyPlayer, "drone"));
        equal(1, dam.getStandbyBackupCount(archStandbyPlayer, "turret"));
        dam.removeStandbyBackupsByType(archStandbyPlayer, "turret");

        // Verify all extracted Nova Drift turret OGG files decode cleanly via Minecraft's JOrbisAudioStream
        for (String ogg : List.of(
                "turret_shoot_1.ogg", "turret_shoot_2.ogg", "turret_shoot_3.ogg", "turret_shoot_4.ogg",
                "turret_reload.ogg", "turret_missiles.ogg",
                "missile_light_1.ogg", "missile_light_2.ogg", "missile_light_3.ogg")) {
            String resPath = "/assets/gytrinket/sounds/turret/" + ogg;
            try (var in = MechanicsRegression.class.getResourceAsStream(resPath)) {
                if (in == null) {
                    throw new AssertionError("missing turret sound resource: " + resPath);
                }
                try (var stream = new net.minecraft.client.sounds.JOrbisAudioStream(in)) {
                    var pcm = stream.readAll();
                    if (pcm.remaining() < 1024) {
                        throw new AssertionError("decoded turret OGG too short: " + ogg + " (" + pcm.remaining() + "B)");
                    }
                }
            } catch (Exception e) {
                throw new AssertionError("JOrbis failed to decode " + ogg, e);
            }
        }
    }

    private static void lightning() {
        var a = new Vec3(0, 0, 0);
        var b = new Vec3(4, 0, 0);
        var c = new Vec3(4, 3, 0);
        var d = new Vec3(1, 3, 0);
        List<LightningSegment> input = new ArrayList<>(List.of(new LightningSegment(a, b),
                new LightningSegment(b, c), new LightningSegment(c, d), new LightningSegment(c, a),
                new LightningSegment(a, a)));
        var bolt = new LightningRenderData(input, 42, 8, 15);
        input.clear();
        var strokes = bolt.getStrokes();
        if (strokes.size() != 4) throw new AssertionError("changed input or degenerate segment");
        equal(strokes.get(2).startFraction(), strokes.get(3).startFraction());
        equal(7.0 / 12, strokes.get(3).startFraction());
        equal(1, strokes.get(3).endFraction());
        if (strokes.get(0).branchDepth() != 0 || strokes.get(3).branchDepth() != 1) {
            throw new AssertionError("branch depth should distinguish main trunk from fork");
        }
        if (!(strokes.get(3).startWidthFactor() < strokes.get(2).startWidthFactor())) {
            throw new AssertionError("fork root must be narrower than parent trunk at attachment");
        }

        // Scale-invariant fractal lightning across short, medium, and very long spans
        var rng = new java.util.Random(20261130L);
        for (double len : new double[]{5.0, 15.0, 35.0, 60.0}) {
            Vec3 origin = Vec3.ZERO;
            Vec3 target = new Vec3(len, 0, 0); // +X (East): also guards against old perpX singularity
            var segs = com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager
                    .generateFractalLightningSegments(origin, target, len, rng);
            if (segs.size() < 6 || segs.size() > 160) {
                throw new AssertionError("unexpected segment count " + segs.size() + " for length " + len);
            }
            double maxLateral = 0.0;
            for (LightningSegment s : segs) {
                if (!Double.isFinite(s.start().x) || !Double.isFinite(s.end().y) || s.start().distanceTo(s.end()) <= 1e-4) {
                    throw new AssertionError("degenerate or non-finite lightning segment for length " + len);
                }
                double lateral = Math.hypot(s.end().y, s.end().z);
                maxLateral = Math.max(maxLateral, lateral);
            }
            double ratio = maxLateral / len;
            if (ratio < 0.09) {
                throw new AssertionError("lightning lost macro zigzag shape at length " + len + " (ratio=" + ratio + ")");
            }
        }

        // Main path must pass cleanly through an intermediate target point
        Vec3 start = new Vec3(0, 10, 0);
        Vec3 midTarget = new Vec3(0, 10, 8);
        var passThrough = com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager
                .generateFractalLightningSegments(start, midTarget, 22.0, new java.util.Random(77L));
        boolean hitsTarget = passThrough.stream().anyMatch(s -> s.end().distanceTo(midTarget) < 1e-6);
        if (!hitsTarget) {
            throw new AssertionError("main lightning path must pass through targetPoint");
        }

        // Nova Drift faithful formulas (damage /100, self-damage /5, 3D cone chaining, 3D capsule-AABB distance)
        equal(15.0, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeRof60(4.0));
        equal(60.0, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeRof60(1.0));
        equal(0.45, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeShieldSelfDamage(4.0));
        equal(1.125, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeShieldSelfDamage(1.6));
        equal(1.80, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeShieldSelfDamage(1.0));
        equal((0.85 + 0.5125 * 60.0) * 3.0 / 100.0 * 15.0,
                com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeContactBurnCharge(1.0, 1.0, 1.0));
        double fastLen = com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeLightningLength(4.0, 1.0, 0.5);
        double slowLen = com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeLightningLength(1.0, 1.0, 0.5);
        if (!(slowLen > fastLen * 1.4)) {
            throw new AssertionError("slower attack speed must noticeably extend lightning reach");
        }

        // 3D forward-cone multi-target chaining
        Vec3 t1 = new Vec3(0, 10, 5);
        Vec3 t2 = new Vec3(1.5, 11.0, 11);
        var used = new java.util.HashSet<Integer>();
        var chained = com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager
                .generateFractalLightningWithTargets(start, new Vec3(0, 0, 1), List.of(t1, t2), 18.0, new java.util.Random(99L), used);
        if (!used.contains(0) || !used.contains(1)) {
            throw new AssertionError("3D forward-cone lightning should chain through both t1 and t2");
        }
        boolean chainsT2 = chained.stream().anyMatch(s -> s.end().distanceTo(t2) < 1e-6);
        if (!chainsT2) {
            throw new AssertionError("chained lightning segments must pass through second cone target");
        }

        // 3D segment-to-AABB exact distance checks
        var box = new net.minecraft.world.phys.AABB(0, 0, 0, 2, 2, 2);
        equal(0.0, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager
                .segmentToAabbDistSq(new Vec3(-1, 1, 1), new Vec3(3, 1, 1), box));
        equal(1.0, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager
                .segmentToAabbDistSq(new Vec3(-1, 3, 1), new Vec3(3, 3, 1), box));
    }

    private static void shieldCells() {
        for (Vec3 axis : List.of(new Vec3(0, 1, 0), new Vec3(0, -1, 0), new Vec3(0, 0, -1),
                new Vec3(0.001, 1, -0.002).normalize(), new Vec3(-0.35, -0.9, 0.25).normalize())) {
            List<Vec3> cells = new ArrayList<>();
            ShieldRingLayout.visit(axis, false, false, (cell, delay) -> cells.add(cell));
            if (cells.size() != 19) throw new AssertionError("missing honeycomb cells");
            Vec3 centreRight = ShieldRingLayout.cellRight(axis, axis);
            for (int i = 0; i < cells.size(); i++) {
                Vec3 normal = cells.get(i);
                Vec3 right = ShieldRingLayout.cellRight(axis, normal);
                equal(1, normal.length());
                equal(1, right.length());
                equal(0, normal.dot(right));
                // Inverse parallel transport recovers the very same edge orientation at the centre.
                Vec3 restored = right.subtract(normal.add(axis).scale(right.dot(axis) / (1 + normal.dot(axis))));
                equal(0, restored.distanceTo(centreRight));
                if (i >= 1 && i <= 6) {
                    Vec3 neighbour = normal.subtract(axis.scale(normal.dot(axis))).normalize();
                    equal(Math.cos((i - 1) * Math.PI / 3), centreRight.dot(neighbour));
                    equal(0.255, Math.acos(axis.dot(normal)));
                }
            }
        }
    }

    private static void amplifierAnchors() {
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
    }

    private static void shieldBypassAndSiphonNoise() {
        // Construct self-damage must bypass both the shield damage chain and shield-block invincibility markers
        if (!com.gytrinket.gytrinket.core.damage.DamageManager.bypassesShieldChain(
                com.gytrinket.gytrinket.core.damage.ModDamageTypes.CONSTRUCT_SELF_DAMAGE)) {
            throw new AssertionError("CONSTRUCT_SELF_DAMAGE must bypass shield damage chain");
        }
        if (!com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager.bypassesInvincibilityMarker(
                com.gytrinket.gytrinket.core.damage.ModDamageTypes.CONSTRUCT_SELF_DAMAGE)) {
            throw new AssertionError("CONSTRUCT_SELF_DAMAGE must bypass shield invincibility markers");
        }
        if (com.gytrinket.gytrinket.core.damage.DamageManager.bypassesShieldChain(
                com.gytrinket.gytrinket.core.damage.ModDamageTypes.DRONE_BULLET)) {
            throw new AssertionError("normal damage types must still be handled by shield chain");
        }
        if (com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager.bypassesInvincibilityMarker(
                com.gytrinket.gytrinket.core.damage.ModDamageTypes.DRONE_BULLET)) {
            throw new AssertionError("normal damage types must still respect invincibility markers");
        }

        // Verify tileable NoiseTex LUT populates non-degenerate values and wraps smoothly across edges
        int size = com.gytrinket.gytrinket.client.shield.type.ShieldFieldNoiseTexture.SIZE;
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(size * size * 4);
        com.gytrinket.gytrinket.client.shield.type.ShieldFieldNoiseTexture.fillPixels(buf);
        buf.flip();
        int minR = 255, maxR = 0, maxA = 0;
        for (int i = 0; i < size * size; i++) {
            int r = buf.get(i * 4) & 0xFF;
            int a = buf.get(i * 4 + 3) & 0xFF;
            if (r < minR) minR = r;
            if (r > maxR) maxR = r;
            if (a > maxA) maxA = a;
        }
        if (maxR - minR < 100 || maxA < 140) {
            throw new AssertionError("NoiseTex LUT has poor contrast: R=[" + minR + "," + maxR + "], maxA=" + maxA);
        }
        // Horizontal wrap seam check: column (size-1) should be close to column 0 for smooth R channel
        int maxSeamDiff = 0;
        for (int y = 0; y < size; y++) {
            int r0 = buf.get((y * size) * 4) & 0xFF;
            int rLast = buf.get((y * size + (size - 1)) * 4) & 0xFF;
            maxSeamDiff = Math.max(maxSeamDiff, Math.abs(r0 - rLast));
        }
        if (maxSeamDiff > 32) {
            throw new AssertionError("NoiseTex LUT horizontal seam discontinuity too large: " + maxSeamDiff);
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

    private static void equal(double expected, double actual) {
        if (!(Math.abs(expected - actual) < 1e-6)) {
            throw new AssertionError("expected " + expected + ", got " + actual);
        }
    }
}
