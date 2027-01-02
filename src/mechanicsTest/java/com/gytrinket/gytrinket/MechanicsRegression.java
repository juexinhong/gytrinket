package com.gytrinket.gytrinket;

import com.gytrinket.shared.combat.ConstructTickWindow;
import com.gytrinket.shared.construct.FormationRelay;
import com.gytrinket.shared.combat.ConstructFireRate;
import com.gytrinket.gytrinket.core.shield.ShieldRingLayout;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.attribute.AttributeType;
import com.gytrinket.gytrinket.core.attack_mode.GrudgeManager;
import com.gytrinket.gytrinket.core.attack_mode.assault.AssaultManager;
import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackManager;
import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackSweepHandler;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.LightningSegment;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.LightningRenderData;
import com.gytrinket.gytrinket.core.damage.AdaptiveArmorManager;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossBarHudEvent;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossEntity;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossRenderer;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusContactRegression;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusKinematics;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusMaelstromEntity;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusProjectileEntity;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusVenomSpitEntity;
import com.gytrinket.gytrinket.core.explosion.SecondaryExplosionHandler;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.world.terrain.GlaucusLairLayout;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAnimationMath;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeNameParser;
import com.gytrinket.gytrinket.core.entity.construct.ConstructCategory;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.IdleFade;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayParams;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBeamManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrail;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidCalculator;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.CounterPulseBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.PursuitBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.PursuitFlight;
import com.gytrinket.gytrinket.core.ghost_fuselage.GhostFuselageManager;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmFlight;
import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRepairMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretAimMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretAnimationPose;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode.InterceptorChargedHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Regression cases for data pack composition, live construct lookups, and forked effects. */
public final class MechanicsRegression {
    private static final UUID PLAYER = new UUID(0, 17);

    private static void testFormationRelay() {
        for (int delay : new int[]{1, 3, 60}) {
            var relay = new FormationRelay();
            for (int tick = 0; tick < 150 + delay; tick++) {
                if (tick < 150 && tick % 2 == 0) relay.send(tick, delay);
                if (relay.ready(tick) != (tick >= delay)) throw new AssertionError("Lost formation volley");
                relay.consume();
                if (tick < 150 && tick % 2 != 0) relay.send(tick, delay);
                if (relay.ready(tick)) throw new AssertionError("Duplicate formation volley");
            }
            relay.send(300, delay);
            relay.clear();
            if (relay.ready(301)) throw new AssertionError("Stale formation volley");
        }
    }

    private static void testConstructTiming() {
        ConstructTickWindow ticks = new ConstructTickWindow();
        // 38 刻射击周期与 12 刻补偿窗口不对齐。跨过环形数组回绕、突变和追赶。
        {
            long time = 1;
            double[] issued = new double[560];
            boolean recovered = false;
            for (int j = 0; j < issued.length; j++) {
                ticks.begin(time);
                issued[j] = ticks.multiplier();
                if (issued[j] < 1) recovered = true;
                for (int period : new int[]{1, 6, 38, 128, 300}) {
                    int n = Math.min(128, Math.min(period, j - 19));
                    if (n <= 0) continue;
                    double sum = 0;
                    for (int k = 0; k < n; k++) sum += issued[j - k];
                    if (Math.abs(ticks.burstMultiplier(period) - sum / n) > 1e-7)
                        throw new AssertionError("Burst compensation mismatch at " + j + " / " + period);
                }
                long duration = (j < 100 ? 100L : j < 160 ? 5L : j % 38 < 15 ? 95L : 15L) * 1_000_000L;
                ticks.sample(duration);
                time += duration;
            }
            if (!recovered) throw new AssertionError("Expected catch-up debits");
            ticks.reset();
            if (ticks.burstMultiplier(38) != 1) throw new AssertionError("Stale burst on reset");
        }
        for (int tps : new int[]{20, 15, 10, 5, 1}) {
            ticks.reset();
            for (int j = 0; j < 19; j++) ticks.sample(1_000_000_000L / tps);
            if (ticks.multiplier() != 1) throw new AssertionError("Timing warmup");
            ticks.sample(1_000_000_000L / tps);
            if (Math.abs(ticks.multiplier() - Math.min(4, 20.0 / tps)) > 1e-6) {
                throw new AssertionError("Construct lag compensation " + tps);
            }
            for (int j = 0; j < 3; j++) ticks.sample(30_000_000);
            if (ticks.multiplier() != 1) throw new AssertionError("Timing recovery");
        }
        for (int j = 0; j < 40; j++) ticks.sample(j % 12 == 0 ? 900_000_000L : 49_000_000L);
        if (ticks.multiplier() != 1) throw new AssertionError("Isolated hitch");
        for (int j = 0; j < 21; j++) ticks.sample(j == 10 ? 900_000_000L : 100_000_000L);
        if (ticks.multiplier() != 2) throw new AssertionError("Hitch during sustained load");
        ticks.reset();
        if (ticks.multiplier() != 1) throw new AssertionError("Timing reset");

        // 两种平均 65 ms 的节奏都应补到 1.3 倍，覆盖整个循环的每个相位。
        for (int[] ms : new int[][]{{200, 20, 20, 20}, {120, 120, 120, 10, 10, 10}}) {
            ticks.reset();
            for (int j = 0; j < 60; j++) {
                ticks.sample(ms[j % ms.length] * 1_000_000L);
                if (j >= 20 && Math.abs(ticks.multiplier() - 1.3) > 1e-8) {
                    throw new AssertionError("Periodic lag at " + j + ": " + ticks.multiplier());
                }
            }
        }
        ticks.reset();
        for (int j = 0; j < 32; j++) ticks.sample(50_000_000);
        for (int j = 0; j < 32; j++) {
            ticks.sample(100_000_000);
            if (j == 0 && ticks.multiplier() != 1) throw new AssertionError("One slow tick");
            if (j >= 1 && ticks.multiplier() != 2) throw new AssertionError("Step down to 10 TPS");
        }
        for (int j = 0; j < 32; j++) {
            ticks.sample(50_000_000);
            if (j >= 1 && ticks.multiplier() != 1) throw new AssertionError("Step up to 20 TPS");
        }
        for (int j = 0; j < 10; j++) {
            ticks.sample(110_000_000);
            for (int k = 0; k < 3; k++) ticks.sample(20_000_000);
            if (ticks.multiplier() != 1) throw new AssertionError("Fully recovered time");
        }
        ticks.sample(-1);
        if (ticks.multiplier() != 1) throw new AssertionError("Invalid sample");

        // 同样是短活动刻，正常等待与实测追赶必须分开处理。
        long start = 0;
        double credit = 0;
        for (int i = 0; i < 32; i++) {
            ticks.begin(start);
            credit += ticks.multiplier() - 1;
            ticks.sample(60_000_000);
            start += 60_000_000;
        }
        double debit = 0;
        for (int i = 0; i < 48; i++) {
            ticks.begin(start);
            if (ticks.multiplier() < 0.5) throw new AssertionError("Catch-up floor");
            credit += Math.max(0, ticks.multiplier() - 1);
            debit += Math.max(0, 1 - ticks.multiplier());
            ticks.sample(45_000_000);
            start += 45_000_000;
        }
        // 最多抵扣已经补偿的部分，追赶超过该额度不会继续减伤。
        if (credit <= 0 || Math.abs(debit - credit) > 1e-6) throw new AssertionError("Catch-up budget " + debit);
        ticks.reset();
        for (int i = 0; i < 64; i++) {
            ticks.begin(start);
            if (i >= 36 && ticks.multiplier() != 1) throw new AssertionError("Idle is not catch-up");
            ticks.sample(i < 32 ? 100_000_000 : 12_000_000);
            start += i < 32 ? 100_000_000 : 50_000_000;
        }
        ticks.reset();
        for (int i = 0; i < 80; i++) {
            ticks.begin(start);
            if (i >= 20 && Math.abs(ticks.multiplier() - 1.3) > 1e-8) {
                throw new AssertionError("Periodic catch-up double debit");
            }
            long cost = i % 4 == 0 ? 200_000_000 : 20_000_000;
            ticks.sample(cost);
            start += cost;
        }
        // 非整除窗口的周期中有连续短刻，不能按均值补偿后再次抵扣。
        for (int[] ms : new int[][]{{200, 200, 20, 20, 20, 20, 20, 20, 20}, {180, 180, 5, 5, 5, 5, 5}}) {
            ticks.reset();
            double expected = 0, actual = 0;
            for (int j = 0; j < 120 * ms.length; j++) {
                long cost = ms[j % ms.length] * 1_000_000L;
                ticks.begin(start);
                if (j >= 20 * ms.length) {
                    expected += cost / 50_000_000.0;
                    actual += ticks.multiplier();
                }
                ticks.sample(cost);
                start += cost;
            }
            if (Math.abs(actual - expected) > 1e-5) throw new AssertionError("Periodic debit " + actual + "/" + expected);
        }
        // 突卸负载后，1 ms 的追赶刻不应在一瞬间多结算半秒伤害。
        ticks.reset();
        double grant = 0;
        for (int j = -40; j < 66; j++) {
            int active = j < 0 ? 2 : j < 22 ? 100 : 1;
            int elapsed = j < 0 ? 50 : j < 22 ? 100 : j < 44 ? 1 : j == 44 ? 28 : 50;
            ticks.begin(start);
            if (j >= 0) grant += ticks.multiplier();
            if (ticks.multiplier() < 0.049999 || (j > 45 && ticks.multiplier() != 1)) {
                throw new AssertionError("Rapid catch-up guard");
            }
            ticks.sample(active * 1_000_000L);
            start += elapsed * 1_000_000L;
        }
        if (Math.abs(grant - 66) > 3) throw new AssertionError("Load removal " + grant);
        // 慢刻有波动，12 刻平均值滞后于实际卸载。即使上刻预测还在增伤也能抵扣。
        ticks.reset();
        for (int j = 0; j < 40; j++) {
            ticks.begin(start);
            ticks.sample((j % 2 == 0 ? 130 : 145) * 1_000_000L);
            start += (j % 2 == 0 ? 130 : 145) * 1_000_000L;
        }
        for (int j = 0; j < 5; j++) {
            ticks.begin(start);
            if (j == 4 && ticks.multiplier() >= 1) throw new AssertionError("Stale slow forecast");
            ticks.sample(1_000_000);
            start += 1_000_000;
        }
    }

    private static void testConstructFireRates() {
        for (double cap : new double[]{0.5, 1.0, 2.0}) {
            for (double raw : new double[]{0.1, cap, cap * 1.02, cap * 2, cap * 1000}) {
                var rate = ConstructFireRate.compute(0.5, raw * 10, cap);
                if (Math.abs(rate.effectiveShotsPerTick() - Math.min(raw, cap)) > 1e-9
                        || Math.abs(rate.effectiveShotsPerTick() * rate.overflowDamageMultiplier() - raw) > 1e-9
                        || rate.cooldownTicks() != Math.max(1, (int) (1 / Math.min(raw, cap)))) {
                    throw new AssertionError("Construct rate " + raw + " / " + cap + " => " + rate);
                }
            }
        }
        if (ConstructFireRate.compute(0.5, 0, 1).cooldownTicks() != Integer.MAX_VALUE
                || ConstructFireRate.compute(0.5, 40, 1).scaleDamage(0.5) != 2.0F) {
            throw new AssertionError("Stopped or overloaded construct");
        }
    }

    public static void main(String[] args) {
        testConstructFireRates();
        testConstructTiming();
        testFormationRelay();
        com.gytrinket.shared.combat.GhostMovementRegression.run();
        com.gytrinket.gytrinket.core.shield.RecoveryRegression.run();
        com.gytrinket.shared.client.SharedFrameworkRegression.run();
        // Close-range hit reported after a full client tick, including backwards and vertical shots.
        for (Vec3 direction : new Vec3[]{new Vec3(1, 0, 0), new Vec3(0, -1, 0), new Vec3(-1, 1, -1)}) {
            Vec3 muzzle = new Vec3(1.0E6, 75, -1.0E6);
            Vec3 hit = muzzle.add(direction.scale(0.15));
            Vec3[] trail = {muzzle.add(direction.scale(1.8)), muzzle.add(direction), hit, muzzle};
            DroneBulletTrail.stopAtImpact(trail, hit, direction);
            if (!trail[0].equals(hit) || !trail[1].equals(hit) || !trail[2].equals(hit) || !trail[3].equals(muzzle)) {
                throw new AssertionError("Turret trail must stop at the impact and retain its tail");
            }
            DroneBulletTrail.stopAtImpact(trail, muzzle, direction);
            for (Vec3 node : trail) {
                if (!node.equals(muzzle)) throw new AssertionError("Overlapping target must not leave a forward streak");
            }
        }
        com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackRegression.run();
        com.gytrinket.gytrinket.client.FovRegression.run();
        com.gytrinket.shared.defs.DefinitionsRegression.run();
        com.gytrinket.shared.defs.ExpeditionOverridesRegression.run();
        com.gytrinket.shared.construct.ConstructAttributesRegression.run();
        com.gytrinket.shared.combat.PlayerTargetMarksRegression.run();
        com.gytrinket.shared.network.MessageValidationRegression.run();
        com.gytrinket.shared.crafting.RecipeVariantRulesRegression.run();
        networkSamples();
        com.gytrinket.gytrinket.core.defs.DefsSnapshotRegression.run();
        attributes();
        displayedAttributes();
        equal(600.0D, GlaucusBossEntity.MAX_HEALTH);
        equal(30.0D, GlaucusKinematics.BASE_ATTACK_DAMAGE);
        equal(1.0F, GlaucusKinematics.computeDamageOutputMultiplier(30.0D));
        equal(2.0F, GlaucusKinematics.computeDamageOutputMultiplier(60.0D));
        equal(0.5F, GlaucusKinematics.computeDamageOutputMultiplier(15.0D));
        equal(0.0F, GlaucusKinematics.computeDamageOutputMultiplier(0.0D));
        equal(0.0F, GlaucusKinematics.computeDamageOutputMultiplier(-5.0D));
        equal(1.80F * 0.70F, GlaucusMaelstromEntity.BASE_TICK_DAMAGE);
        equal(2, GlaucusKinematics.BODY_COLLISION_DAMAGE);
        equal(3, GlaucusKinematics.FIN_COLLISION_DAMAGE);
        constructDefinitions();
        lightning();
        shieldCells();
        amplifierAnchors();
        shieldBypassAndSiphonNoise();
        portableTurretPackMath();
        chargedAttackNovaDrift();
        adaptiveArmorNovaDrift();
        ghostFuselageNovaDrift();
        com.gytrinket.gytrinket.core.defs.MechanicValuesRegression.run();
        projectileSplash();
        counterPulseNovaDrift();
        swarmFlight();
        swarmClientMotion();
        com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.SwarmWaveRegression.run();
        idleFade();
        pursuitFormation();
        com.gytrinket.gytrinket.core.entity.construct.drone.DroneLayoutRegression.run();
        com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidSeparationRegression.run();
        com.gytrinket.gytrinket.client.effect.particle.ShieldShardMeshRegression.run();
        com.gytrinket.gytrinket.core.attack_mode.electric_discharge.client.LightningVisibilityRegression.run();
        com.gytrinket.gytrinket.core.attack_mode.electric_discharge.InfuseRegression.run();
        com.gytrinket.shared.client.EmissiveModelRegression.run();
        com.gytrinket.shared.display.SuperModulePaletteRegression.run();
        droneBeamCollision();
        constructSpawnAndDeathAnimations();
        glaucusKinematicsAnd3DNavigation();
        GlaucusContactRegression.run();
        glaucusNovaDriftBehaviors();
        glaucusSounds();
        com.gytrinket.gytrinket.core.world.GoldenIslandRegression.run();
        com.gytrinket.gytrinket.client.world.CloudRenderingRegression.run();
    }

    private static void glaucusSounds() {
        try (var in = MechanicsRegression.class.getResourceAsStream("/assets/gytrinket/sounds.json")) {
            if (in == null) throw new AssertionError("Missing gytrinket sounds.json");
            var events = com.google.gson.JsonParser.parseReader(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            for (String removed : List.of("maelstrom_release", "barrage_charge", "venom_charge",
                    "flight", "dart", "spiral")) {
                if (events.has("glaucus_" + removed)) {
                    throw new AssertionError("Removed Glaucus sound still present: " + removed);
                }
            }
            for (String cue : List.of("summon", "arrival", "maelstrom_charge", "maelstrom_loop",
                    "venom_spit", "impact", "hurt", "death", "shatter", "collapse")) {
                var event = events.getAsJsonObject("glaucus_" + cue);
                if (event == null || event.getAsJsonArray("sounds").isEmpty()) {
                    throw new AssertionError("Missing Glaucus sound: " + cue);
                }
                for (var entry : event.getAsJsonArray("sounds")) {
                    var sound = entry.getAsJsonObject();
                    if (!sound.has("attenuation_distance") || sound.get("attenuation_distance").getAsInt() <= 20) {
                        throw new AssertionError("Glaucus sound falls silent at orbit distance: " + cue);
                    }
                    checkPositionalSound(sound.get("name").getAsString());
                }
            }
        } catch (java.io.IOException e) {
            throw new AssertionError("Failed to load Glaucus sounds", e);
        }
    }

    private static void checkPositionalSound(String name) throws java.io.IOException {
        var id = net.minecraft.resources.ResourceLocation.parse(name);
        String path = "/assets/" + id.getNamespace() + "/sounds/" + id.getPath() + ".ogg";
        try (var data = MechanicsRegression.class.getResourceAsStream(path)) {
            if (data == null) throw new AssertionError("Missing sound resource: " + path);
            try (var stream = new net.minecraft.client.sounds.JOrbisAudioStream(data)) {
                if (stream.getFormat().getChannels() != 1 || stream.readAll().remaining() < 1024) {
                    throw new AssertionError("Expected positional mono audio: " + path);
                }
            }
        }
    }

    private static void glaucusKinematicsAnd3DNavigation() {
        // 1. 校验《新星漂移》蓝龙 28 节缩放曲线与峰值位置（seg_7 = 1.000，尾尖 ~0.103）
        float peak = GlaucusKinematics.segmentRelScale(7);
        float first = GlaucusKinematics.segmentRelScale(0);
        float tail = GlaucusKinematics.segmentRelScale(GlaucusKinematics.SEGMENT_COUNT - 1);
        if (Math.abs(peak - 1.0F) > 1.0E-4F || first < 0.72F || first > 0.76F || tail < 0.09F || tail > 0.12F) {
            throw new AssertionError("Glaucus segment scale curve drifted: first=" + first + ", peak=" + peak + ", tail=" + tail);
        }
        // 2. 校验悬浮鳍刺留隙（安装半径必须显著大于圆盘外甲半径）与鳍上下摆幅 / 移动微抖 30% 弱化常量
        if (GlaucusKinematics.FIN_FINGER_MOUNT_RADIUS_UNITS - GlaucusKinematics.FIN_DISC_OUTER_RADIUS_UNITS < 2.5F) {
            throw new AssertionError("Glaucus fin fingers should maintain a visible floating gap outside the fin disc");
        }
        if (Math.abs(GlaucusKinematics.FIN_VERTICAL_SWING_SCALE - 0.70F) > 1.0E-5F
                || Math.abs(GlaucusKinematics.CHAIN_WAVE_LATERAL_AMPLITUDE - 0.065D * 0.70D) > 1.0E-7D
                || Math.abs(GlaucusKinematics.CHAIN_WAVE_VERTICAL_AMPLITUDE - 0.022D * 0.70D) > 1.0E-7D) {
            throw new AssertionError("Glaucus fin vertical swing or movement wave damping drifted from 0.70x");
        }
        // 3. 校验三维跟随链在螺旋上升/盘旋运动中严格保持节距与俯仰/滚转限幅
        GlaucusKinematics.NodePose[] segs = new GlaucusKinematics.NodePose[GlaucusKinematics.SEGMENT_COUNT];
        GlaucusKinematics.initChain(segs, 0.0D, 80.0D, 0.0D, 0.0F);
        Vec3 headPos = new Vec3(0.0D, 80.0D, 0.0D);
        Vec3 vel = new Vec3(0.0D, 0.0D, 0.6D);
        for (int tick = 1; tick <= 120; tick++) {
            double ang = tick * 0.16D;
            Vec3 goal = new Vec3(Math.cos(ang) * 14.0D, 84.0D + Math.sin(tick * 0.12D) * 5.0D, Math.sin(ang) * 14.0D);
            vel = GlaucusKinematics.steerVelocity3D(vel, goal.subtract(headPos), 0.72D, 8.0D, 5.5D, 0.22D);
            headPos = headPos.add(vel);
            float yaw = GlaucusKinematics.yawFromVector(vel);
            float pitch = GlaucusKinematics.pitchFromVector(vel);
            GlaucusKinematics.stepChain(segs, headPos.x, headPos.y, headPos.z, yaw, pitch, 0.0F, tick, 1.0F);
            for (int i = 0; i < segs.length; i++) {
                Vec3 prev = (i == 0) ? headPos : segs[i - 1].pos();
                double expected = (i == 0) ? GlaucusKinematics.headToFirstSegmentBlocks() : GlaucusKinematics.segmentStepBlocks(i);
                double actual = segs[i].pos().distanceTo(prev);
                if (Math.abs(actual - expected) > 1.0E-3D) {
                    throw new AssertionError("Glaucus chain spacing broke at seg " + i + ": actual=" + actual + " expected=" + expected);
                }
                if (Math.abs(segs[i].pitch) > GlaucusKinematics.MAX_PITCH_DEG + 0.01F
                        || Math.abs(segs[i].roll) > GlaucusKinematics.MAX_ROLL_DEG + 0.01F) {
                    throw new AssertionError("Glaucus segment attitude exceeded 3D limits at seg " + i);
                }
            }
        }
        // 4. 校验三维离地安全高度（目标贴地时仍保证最小安全净空）
        double safeY = GlaucusKinematics.desiredCombatAltitude(64.0D, 68.0D, 64.0D, 4.0D, 4.5D);
        if (safeY < 72.5D - 1.0E-6D) {
            throw new AssertionError("Glaucus combat altitude failed to keep ground clearance: " + safeY);
        }

        // 5. 校验紧致大角度盘旋下弹性自适应拉绳体链（严格保节距、后半段与尾尖持续滑行、无断点剧烈翻转且不向圆心塌缩）
        GlaucusKinematics.NodePose[] swirlSegs = new GlaucusKinematics.NodePose[GlaucusKinematics.SEGMENT_COUNT];
        GlaucusKinematics.initChain(swirlSegs, 3.2D, 80.0D, 0.0D, 0.0F);
        GlaucusKinematics.TrailHistory trail = new GlaucusKinematics.TrailHistory();
        trail.resetLinear(3.2D, 80.0D, 0.0D, 0.0F);
        double tailTravel = 0.0D;
        double maxAdjYawJump = 0.0D;
        double maxTickYawJump = 0.0D;
        double minSwirlRadius = Double.POSITIVE_INFINITY;
        for (int tick = 1; tick <= 120; tick++) {
            double ang = tick * 0.19D; // ~10.9 deg/tick 紧致盘旋
            double hx = Math.cos(ang) * 3.2D;
            double hz = Math.sin(ang) * 3.2D;
            float hyaw = (float) Math.toDegrees(Math.atan2(Math.sin(ang), Math.cos(ang)));
            Vec3 headPosNow = new Vec3(hx, 80.0D, hz);
            Vec3 prevTail = swirlSegs[swirlSegs.length - 1].pos();
            GlaucusKinematics.stepChainAlongTrail(trail, swirlSegs, hx, 80.0D, hz, hyaw, 0.0F, 0.0F, tick, 0.55F);
            if (tick > 60) {
                tailTravel += swirlSegs[swirlSegs.length - 1].pos().distanceTo(prevTail);
                for (int i = 0; i < swirlSegs.length; i++) {
                    Vec3 prev = (i == 0) ? headPosNow : swirlSegs[i - 1].pos();
                    double expected = (i == 0) ? GlaucusKinematics.headToFirstSegmentBlocks() : GlaucusKinematics.segmentStepBlocks(i);
                    double actual = swirlSegs[i].pos().distanceTo(prev);
                    if (Math.abs(actual - expected) > 1.0E-3D) {
                        throw new AssertionError("Glaucus adaptive chain spacing broke during tight swirl at seg " + i
                                + ": actual=" + actual + " expected=" + expected);
                    }
                    double tickJump = Math.abs(net.minecraft.util.Mth.wrapDegrees(swirlSegs[i].yaw - swirlSegs[i].prevYaw));
                    maxTickYawJump = Math.max(maxTickYawJump, tickJump);
                    minSwirlRadius = Math.min(minSwirlRadius, Math.hypot(swirlSegs[i].x, swirlSegs[i].z));
                    if (i > 0) {
                        double jump = Math.abs(net.minecraft.util.Mth.wrapDegrees(swirlSegs[i - 1].yaw - swirlSegs[i].yaw));
                        maxAdjYawJump = Math.max(maxAdjYawJump, jump);
                    }
                    if (Math.abs(swirlSegs[i].pitch) > GlaucusKinematics.MAX_PITCH_DEG + 0.01F
                            || Math.abs(swirlSegs[i].roll) > GlaucusKinematics.MAX_ROLL_DEG + 0.01F) {
                        throw new AssertionError("Glaucus adaptive chain attitude exceeded limits at seg " + i);
                    }
                }
            }
        }
        if (tailTravel < 25.0D || maxAdjYawJump > 40.0D || maxTickYawJump > 18.0D || minSwirlRadius < 2.0D) {
            throw new AssertionError("Glaucus trail chain broke during tight swirl: tailTravel="
                    + tailTravel + ", maxAdjYawJump=" + maxAdjYawJump
                    + ", maxTickYawJump=" + maxTickYawJump + ", minRadius=" + minSwirlRadius);
        }

        // 5b. 校验中半径盘旋（R=6.5，纯拉绳历史塌缩区）同样不塌缩、不断裂、无单刻急转且尾尖持续滑行
        GlaucusKinematics.NodePose[] medSegs = new GlaucusKinematics.NodePose[GlaucusKinematics.SEGMENT_COUNT];
        GlaucusKinematics.initChain(medSegs, 6.5D, 80.0D, 0.0D, 0.0F);
        GlaucusKinematics.TrailHistory medTrail = new GlaucusKinematics.TrailHistory();
        medTrail.resetLinear(6.5D, 80.0D, 0.0D, 0.0F);
        double medTailTravel = 0.0D;
        double medMaxAdjYaw = 0.0D;
        double medMaxTickYaw = 0.0D;
        double medMinRadius = Double.POSITIVE_INFINITY;
        for (int tick = 1; tick <= 140; tick++) {
            double ang = tick * 0.10D;
            double hx = Math.cos(ang) * 6.5D;
            double hz = Math.sin(ang) * 6.5D;
            float hyaw = (float) Math.toDegrees(Math.atan2(Math.sin(ang), Math.cos(ang)));
            Vec3 prevTail = medSegs[medSegs.length - 1].pos();
            GlaucusKinematics.stepChainAlongTrail(medTrail, medSegs, hx, 80.0D, hz, hyaw, 0.0F, 0.0F, tick, 0.55F);
            if (tick > 60) {
                medTailTravel += medSegs[medSegs.length - 1].pos().distanceTo(prevTail);
                for (int i = 0; i < medSegs.length; i++) {
                    medMaxTickYaw = Math.max(medMaxTickYaw,
                            Math.abs(net.minecraft.util.Mth.wrapDegrees(medSegs[i].yaw - medSegs[i].prevYaw)));
                    medMinRadius = Math.min(medMinRadius, Math.hypot(medSegs[i].x, medSegs[i].z));
                    if (i > 0) {
                        medMaxAdjYaw = Math.max(medMaxAdjYaw,
                                Math.abs(net.minecraft.util.Mth.wrapDegrees(medSegs[i - 1].yaw - medSegs[i].yaw)));
                    }
                }
            }
        }
        if (medTailTravel < 40.0D || medMaxAdjYaw > 26.0D || medMaxTickYaw > 14.0D || medMinRadius < 4.0D) {
            throw new AssertionError("Glaucus adaptive chain broke during medium swirl: tailTravel="
                    + medTailTravel + ", maxAdjYaw=" + medMaxAdjYaw
                    + ", maxTickYaw=" + medMaxTickYaw + ", minRadius=" + medMinRadius);
        }

        // 5c. 校验宽半径绕飞（R=20）保留逐节拉绳的自然切弯与灵动甩尾，而非僵硬锁死在历史轨迹轨道上
        GlaucusKinematics.NodePose[] wideSegs = new GlaucusKinematics.NodePose[GlaucusKinematics.SEGMENT_COUNT];
        GlaucusKinematics.initChain(wideSegs, 20.0D, 80.0D, 0.0D, 0.0F);
        GlaucusKinematics.TrailHistory wideTrail = new GlaucusKinematics.TrailHistory();
        wideTrail.resetLinear(20.0D, 80.0D, 0.0D, 0.0F);
        double wideMaxAdjYaw = 0.0D;
        double wideMaxTickYaw = 0.0D;
        for (int tick = 1; tick <= 160; tick++) {
            double ang = tick * 0.03D;
            double hx = Math.cos(ang) * 20.0D;
            double hy = 80.0D + Math.sin(tick * 0.09D) * 1.4D;
            double hz = Math.sin(ang) * 20.0D;
            float hyaw = (float) Math.toDegrees(Math.atan2(Math.sin(ang), Math.cos(ang)));
            GlaucusKinematics.stepChainAlongTrail(wideTrail, wideSegs, hx, hy, hz, hyaw, 0.0F, 0.0F, tick, 1.0F);
            if (tick > 80) {
                for (int i = 0; i < wideSegs.length; i++) {
                    wideMaxTickYaw = Math.max(wideMaxTickYaw,
                            Math.abs(net.minecraft.util.Mth.wrapDegrees(wideSegs[i].yaw - wideSegs[i].prevYaw)));
                    if (i > 0) {
                        wideMaxAdjYaw = Math.max(wideMaxAdjYaw,
                                Math.abs(net.minecraft.util.Mth.wrapDegrees(wideSegs[i - 1].yaw - wideSegs[i].yaw)));
                    }
                }
            }
        }
        double wideTailRadius = Math.hypot(wideSegs[wideSegs.length - 1].x, wideSegs[wideSegs.length - 1].z);
        if (wideMaxAdjYaw > 15.0D || wideMaxTickYaw > 12.0D || wideTailRadius > 18.8D || wideTailRadius < 15.5D) {
            throw new AssertionError("Glaucus wide-orbit chain lost rope-like corner-cutting or smoothness: tailRadius="
                    + wideTailRadius + ", maxAdjYaw=" + wideMaxAdjYaw + ", maxTickYaw=" + wideMaxTickYaw);
        }

        // 盘旋位置缺失/损坏兜底：以蓝龙当前位置沿水平朝向延伸 5 格处作为盘旋点
        if (GlaucusKinematics.isValidAnchor(null)
                || GlaucusKinematics.isValidAnchor(new Vec3(Double.NaN, 64.0D, 0.0D))
                || GlaucusKinematics.isValidAnchor(new Vec3(0.0D, Double.POSITIVE_INFINITY, 0.0D))) {
            throw new AssertionError("invalid conglobulate anchors must be rejected");
        }
        Vec3 fallbackFromForward = GlaucusKinematics.computeConglobulateFallbackAnchor(
                new Vec3(10.0D, 75.0D, -20.0D), new Vec3(0.6D, 0.8D, 0.0D), 0.0F);
        equal(15.0D, fallbackFromForward.x);
        equal(75.0D, fallbackFromForward.y);
        equal(-20.0D, fallbackFromForward.z);
        Vec3 fallbackFromYaw = GlaucusKinematics.computeConglobulateFallbackAnchor(
                new Vec3(10.0D, 75.0D, -20.0D), new Vec3(0.0D, 1.0D, 0.0D), 90.0F);
        equal(5.0D, fallbackFromYaw.x);
        equal(75.0D, fallbackFromYaw.y);
        equal(-20.0D, fallbackFromYaw.z);
    }

    private static void constructSpawnAndDeathAnimations() {
        // 1. 工业直线执行器梯形速度曲线：严格单调 [0, 1]，绝无果冻过冲或回弹
        equal(0.0, ConstructAnimationMath.computeSpawnProgress(0.0F));
        equal(1.0, ConstructAnimationMath.computeSpawnProgress(ConstructAnimationMath.SPAWN_ANIM_DURATION_TICKS));
        float prevRail = -1.0F;
        float prevLatch = -1.0F;
        for (int step = 0; step <= 40; step++) {
            float u = step / 40.0F;
            float rail = ConstructAnimationMath.mechanicalRail(u);
            float latch = ConstructAnimationMath.interlockLatch(u);
            if (rail < prevRail - 1.0E-6F || rail < 0.0F || rail > 1.0F) {
                throw new AssertionError("mechanicalRail must be strictly monotonic in [0,1] with zero overshoot: u=" + u + ", val=" + rail);
            }
            if (latch < prevLatch - 1.0E-6F || latch < 0.0F || latch > 1.0F) {
                throw new AssertionError("interlockLatch must be strictly monotonic in [0,1] with zero overshoot: u=" + u + ", val=" + latch);
            }
            prevRail = rail;
            prevLatch = latch;
        }
        for (ConstructAnimationMath.SpawnStyle style : ConstructAnimationMath.SpawnStyle.values()) {
            var end = ConstructAnimationMath.computeChassisSpawnPose(1.0F, style);
            if (!end.equals(ConstructAnimationMath.ChassisSpawnPose.IDENTITY)) {
                throw new AssertionError("Spawn chassis pose did not converge to identity for " + style + ": " + end);
            }
        }

        // 2. 飞行构造体刚体双轴滑轨 + 垂直卡槽咬合：核心保持静止基准，外围件两段位移推进且终态归零
        var coreChunk = ConstructAnimationMath.computeSpawnChunkPose(0.2F, ConstructAnimationMath.SpawnStyle.DRONE, 0.02F, 0.0F, 0.01F, 0.05F, 0);
        if (!coreChunk.equals(ConstructAnimationMath.SpawnChunkPose.IDENTITY)) {
            throw new AssertionError("Core anchor chunk must remain rigid and stationary during deployment: " + coreChunk);
        }
        var droneArmStart = ConstructAnimationMath.computeSpawnChunkPose(0.0F, ConstructAnimationMath.SpawnStyle.DRONE, 0.50F, 0.0F, 0.0F, 0.85F, 1);
        var droneArmMid = ConstructAnimationMath.computeSpawnChunkPose(0.55F, ConstructAnimationMath.SpawnStyle.DRONE, 0.50F, 0.0F, 0.0F, 0.85F, 1);
        var droneArmEnd = ConstructAnimationMath.computeSpawnChunkPose(1.0F, ConstructAnimationMath.SpawnStyle.DRONE, 0.50F, 0.0F, 0.0F, 0.85F, 1);
        // 阶段 1 结束（t=0.55）时主轨 X 已推到位（offsetX==0），但正交卡槽 Z 咬合尚未完成（offsetZ!=0），体现两段啮合
        if (!(droneArmStart.offsetX() < -0.30F && Math.abs(droneArmMid.offsetX()) < 1.0E-5F && Math.abs(droneArmMid.offsetZ()) > 0.05F)) {
            throw new AssertionError("Drone arm must complete primary X rail first, then interlock along Z: start=" + droneArmStart + ", mid=" + droneArmMid);
        }
        if (!droneArmEnd.equals(ConstructAnimationMath.SpawnChunkPose.IDENTITY)) {
            throw new AssertionError("Spawn chunk pose must converge to identity at progress=1: " + droneArmEnd);
        }

        // 3. 炮台四阶段纯刚体机械传动：四足先滑出着地 → 转盘升起旋锁 → 侧翼双轨咬合 → 左管先于右管前推锁死
        var turretStart = ConstructAnimationMath.computeTurretSpawnPose(0.0F);
        var turretAfterLegs = ConstructAnimationMath.computeTurretSpawnPose(0.35F);
        var turretBarrelTrack = ConstructAnimationMath.computeTurretSpawnPose(0.84F);
        var turretEnd = ConstructAnimationMath.computeTurretSpawnPose(1.0F);
        if (!(turretStart.legRetractDiagPx() > 3.0F && turretStart.yawOffsetY() > 4.5F && turretStart.leftBarrelOffsetZ() > 9.0F)) {
            throw new AssertionError("Turret should start compactly retracted along rigid rails: " + turretStart);
        }
        if (!(Math.abs(turretAfterLegs.legRetractDiagPx()) < 1.0E-5F && Math.abs(turretAfterLegs.legDropOffsetY()) < 1.0E-5F && turretAfterLegs.yawOffsetY() > 1.5F)) {
            throw new AssertionError("Turret legs must finish locking to ground before turntable completes lift: " + turretAfterLegs);
        }
        if (!(Math.abs(turretBarrelTrack.barrelTrackOffsetX()) < 1.0E-5F && turretBarrelTrack.leftBarrelOffsetZ() < turretBarrelTrack.rightBarrelOffsetZ())) {
            throw new AssertionError("Turret barrels must lock onto track before staggered forward slide: " + turretBarrelTrack);
        }
        if (!turretEnd.equals(ConstructAnimationMath.TurretSpawnPose.IDENTITY)) {
            throw new AssertionError("Turret spawn pose must converge to identity at progress=1: " + turretEnd);
        }

        // 4. 死亡碎裂消散动画：t=0 精确无跳变恒等，中段碎裂外飞+翻滚+重力下坠(+Y)，末段断电熄灭并完全透明
        equal(0.0, ConstructAnimationMath.computeDeathProgress(0, 0.5F));
        equal(1.0, ConstructAnimationMath.computeDeathProgress(21, 0.0F));

        var gFlash = ConstructAnimationMath.computeDeathGlobal(0.09F, 42L);
        var gCool = ConstructAnimationMath.computeDeathGlobal(0.30F, 42L);
        var gDark = ConstructAnimationMath.computeDeathGlobal(0.65F, 42L);
        if (!(gFlash.whiteOverlay() > 0.80F && gCool.whiteOverlay() == 0.0F && gDark.glowIntensity() == 0.0F)) {
            throw new AssertionError("Death global flash/power-down curve invalid: flash=" + gFlash
                    + ", cool=" + gCool + ", dark=" + gDark);
        }

        var dStart = ConstructAnimationMath.computeDeathChunk(0.0F, 1.0F, 0.0F, 0.0F, 1.2F, 0.2F, 0.44F, 2.5F, 2.0F, -2.5F, 0.05F, 1.0F);
        var dLightMid = ConstructAnimationMath.computeDeathChunk(0.60F, 1.0F, 0.0F, 0.0F, 1.2F, 0.2F, 0.44F, 2.5F, 2.0F, -2.5F, 0.05F, 0.2F);
        var dHeavyMid = ConstructAnimationMath.computeDeathChunk(0.60F, 1.0F, 0.0F, 0.0F, 1.2F, 0.2F, 1.55F, 2.5F, 2.0F, -2.5F, 0.05F, 0.2F);
        var dEnd = ConstructAnimationMath.computeDeathChunk(1.0F, 1.0F, 0.0F, 0.0F, 1.2F, 0.2F, 0.44F, 2.5F, 2.0F, -2.5F, 0.05F, 0.0F);
        if (!dStart.equals(ConstructAnimationMath.DeathChunkSample.IDENTITY)) {
            throw new AssertionError("Death chunk must be exact identity at progress=0: " + dStart);
        }
        if (!(dLightMid.dispX() > 0.85F && Math.abs(dLightMid.rotXRad()) > 1.0F)) {
            throw new AssertionError("Death chunk should separate outward and tumble mid-animation: " + dLightMid);
        }
        if (!(dHeavyMid.dispY() > dLightMid.dispY() + 0.10F)) {
            throw new AssertionError("Heavier gravity should pull shattered chunks further downward (+Y in model space)");
        }
        if (!(dEnd.alpha() == 0.0F && dEnd.glowAlpha() == 0.0F && dEnd.scale() < 0.25F)) {
            throw new AssertionError("Death chunk must fully vanish at progress=1: " + dEnd);
        }

        // 5. 无人机 / 僚机开火后坐力包络校验
        equal(0.0, ConstructAnimationMath.computeAttackRecoilFactor(-1.0F, 0.7F, 4.2F));
        equal(1.0, ConstructAnimationMath.computeAttackRecoilFactor(
                ConstructAnimationMath.DRONE_ATTACK_RECOIL_PEAK_TICKS,
                ConstructAnimationMath.DRONE_ATTACK_RECOIL_PEAK_TICKS,
                ConstructAnimationMath.DRONE_ATTACK_RECOIL_DURATION_TICKS));
        equal(0.0, ConstructAnimationMath.computeAttackRecoilFactor(
                ConstructAnimationMath.WINGMAN_ATTACK_RECOIL_DURATION_TICKS,
                ConstructAnimationMath.WINGMAN_ATTACK_RECOIL_PEAK_TICKS,
                ConstructAnimationMath.WINGMAN_ATTACK_RECOIL_DURATION_TICKS));
        float midRecoil = ConstructAnimationMath.computeAttackRecoilFactor(
                2.5F,
                ConstructAnimationMath.WINGMAN_ATTACK_RECOIL_PEAK_TICKS,
                ConstructAnimationMath.WINGMAN_ATTACK_RECOIL_DURATION_TICKS);
        if (!(midRecoil > 0.2F && midRecoil < 0.8F)) {
            throw new AssertionError("Wingman attack recoil should decay smoothly mid-cycle: " + midRecoil);
        }

        // 6. 蓝龙自头向尾 0.1 秒（2 tick）逐节碎裂时序校验
        equal(2, GlaucusKinematics.DEATH_NODE_INTERVAL_TICKS);
        equal(29, GlaucusKinematics.DEATH_NODE_COUNT);
        equal(0, GlaucusKinematics.deathNodeStartTick(0));
        equal(2, GlaucusKinematics.deathNodeStartTick(1));
        equal(56, GlaucusKinematics.deathNodeStartTick(GlaucusKinematics.DEATH_NODE_COUNT - 1));
        equal(74, GlaucusKinematics.DEATH_TOTAL_TICKS);
        if (!(GlaucusKinematics.computeDeathNodeProgress(1.0F, 0) > 0.0F
                && GlaucusKinematics.computeDeathNodeProgress(1.0F, 1) < 0.0F
                && GlaucusKinematics.computeDeathNodePreCrackGlow(1.0F, 1) > 0.2F)) {
            throw new AssertionError("Glaucus head should shatter first while segment 0 pre-cracks before 2 ticks");
        }
        if (!(GlaucusKinematics.computeDeathNodeProgress(GlaucusKinematics.DEATH_TOTAL_TICKS, GlaucusKinematics.DEATH_NODE_COUNT - 1) >= 1.0F)) {
            throw new AssertionError("Glaucus tail tip must be fully vanished at DEATH_TOTAL_TICKS");
        }

        // 7. 无人机追击阵列 30 格索敌范围与 45 格强制召回距离校验
        equal(3.75, DroneArrayParams.defaultTargetRangeMultiplier(DroneArrayParams.SET_PURSUIT));
        equal(3.75, MechanicValueDefs.defaultValueOf(DroneArrayParams.SET_PURSUIT, DroneArrayParams.KEY_TARGET_RANGE, 0.0));
        equal(30.0, MechanicValueDefs.defaultValueOf("drone_module_items", "target_range", 8.0)
                * DroneArrayParams.defaultTargetRangeMultiplier(DroneArrayParams.SET_PURSUIT));
        equal(2.5, DroneArrayParams.defaultRangeMultiplier(DroneArrayParams.SET_PURSUIT));
        equal(45.0, PursuitBehavior.FORCE_RECALL_DISTANCE);
        if (PursuitBehavior.shouldForceRecall(44.9D * 44.9D) || !PursuitBehavior.shouldForceRecall(45.1D * 45.1D)) {
            throw new AssertionError("Pursuit force recall threshold must be exactly 45 blocks");
        }
    }

    private static void glaucusNovaDriftBehaviors() {
        // 1. 涡流原版递减衰减曲线：释放后应持续 ~995 tick (~49.75s) 且严格单调缩小直至消散
        double mScale = 1.0D;
        double mRate = GlaucusKinematics.MAELSTROM_INITIAL_DECAY_RATE;
        double mAmount = GlaucusKinematics.MAELSTROM_INITIAL_DECAY_AMOUNT;
        int mTicks = 0;
        while (mScale > GlaucusKinematics.MAELSTROM_MIN_SCALE_THRESHOLD && mTicks < 2000) {
            double prevScale = mScale;
            double[] next = GlaucusKinematics.stepMaelstromDecayOneTick(mScale, mRate, mAmount);
            mScale = next[0];
            mRate = next[1];
            mAmount = next[2];
            if (mScale >= prevScale) {
                throw new AssertionError("Glaucus maelstrom scale must strictly shrink at tick " + mTicks);
            }
            mTicks++;
        }
        if (mTicks < 950 || mTicks > 1050) {
            throw new AssertionError("Glaucus maelstrom post-release lifetime drifted from ~995 ticks: " + mTicks);
        }

        // 2. 半追踪飞镖三段式曲线：先慢后快 + 0..14 tick 无追踪 -> 15..29 渐增追踪 -> >=30 衰减至 0 且指数加速
        double bSpeed = GlaucusKinematics.BARRAGE_INITIAL_SPEED;
        double bRot = 0.0D;
        double speedAtTick14 = 0.0D;
        double speedAtTick30 = 0.0D;
        double speedAtTick85 = 0.0D;
        double peakTurnTick29 = 0.0D;
        double turnAtTick70 = -1.0D;
        for (int t = 0; t < 90; t++) {
            double[] step = GlaucusKinematics.stepBarrageDynamicsOneTick(t, bSpeed, bRot);
            bSpeed = step[0];
            bRot = step[1];
            double turn = step[2];
            if (t < 15 && turn != 0.0D) {
                throw new AssertionError("Barrage dart should not home during stage 1 (tick " + t + "), turn=" + turn);
            }
            if (t == 14) {
                speedAtTick14 = bSpeed;
            } else if (t == 29) {
                peakTurnTick29 = turn;
            } else if (t == 30) {
                speedAtTick30 = bSpeed;
            } else if (t == 70) {
                turnAtTick70 = turn;
            } else if (t == 85) {
                speedAtTick85 = bSpeed;
            }
        }
        if (peakTurnTick29 < 7.5D || turnAtTick70 > 1.0E-6D) {
            throw new AssertionError("Barrage dart must ramp homing then decay to 0 (semi-homing): peak=" + peakTurnTick29 + ", t70=" + turnAtTick70);
        }
        if (!(speedAtTick14 < 0.35D && speedAtTick30 < 0.35D && speedAtTick85 > 1.25D)) {
            throw new AssertionError("Barrage dart must accelerate from slow to fast: t14=" + speedAtTick14 + ", t30=" + speedAtTick30 + ", t85=" + speedAtTick85);
        }

        // 3. 蛇形火焰弹正弦摆动与 Rodrigues 旋转保长度
        double phase = 0.0D;
        boolean sawPos = false;
        boolean sawNeg = false;
        Vec3 spitDir = new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 upAxis = new Vec3(0.0D, 1.0D, 0.0D);
        for (int t = 0; t < 25; t++) {
            double[] serp = GlaucusKinematics.stepSpitSerpentineOneTick(phase, 0.0333D, 2.0D);
            phase = serp[0];
            if (serp[1] > 0.5D) sawPos = true;
            if (serp[1] < -0.5D) sawNeg = true;
            spitDir = GlaucusKinematics.rotateAroundAxis(spitDir, upAxis, Math.toRadians(serp[1]));
            if (Math.abs(spitDir.length() - 1.0D) > 1.0E-6D) {
                throw new AssertionError("Serpentine rotation did not preserve vector norm");
            }
        }
        if (!sawPos || !sawNeg) {
            throw new AssertionError("Venom spit serpentine wave must oscillate in both directions");
        }

        // 4. 蓝龙原版四阶段循环、28 节 Barrage 覆盖、Venom 减速发射恢复、Conglobulate 螺旋外扩
        if (GlaucusKinematics.nextCombatPhase(GlaucusKinematics.PHASE_MAELSTROM) != GlaucusKinematics.PHASE_BARRAGE
                || GlaucusKinematics.nextCombatPhase(GlaucusKinematics.PHASE_BARRAGE) != GlaucusKinematics.PHASE_VENOM
                || GlaucusKinematics.nextCombatPhase(GlaucusKinematics.PHASE_VENOM) != GlaucusKinematics.PHASE_CONGLOBULATE
                || GlaucusKinematics.nextCombatPhase(GlaucusKinematics.PHASE_CONGLOBULATE) != GlaucusKinematics.PHASE_MAELSTROM) {
            throw new AssertionError("Glaucus 4-phase cycle order drifted");
        }
        int prevFire = -1;
        for (int i = 0; i < GlaucusKinematics.SEGMENT_COUNT; i++) {
            int fireTick = GlaucusKinematics.barrageFireTick(i);
            if (fireTick <= prevFire || fireTick >= GlaucusKinematics.BARRAGE_DURATION_TICKS) {
                throw new AssertionError("Barrage fire timing invalid for segment " + i + ": " + fireTick);
            }
            prevFire = fireTick;
        }
        double vApproach = GlaucusKinematics.computeVenomTargetSpeed(5);
        double vFire = GlaucusKinematics.computeVenomTargetSpeed(GlaucusKinematics.VENOM_INITIAL_APPROACH_TICKS + GlaucusKinematics.VENOM_FIRE_SUB_START);
        double vResume = GlaucusKinematics.computeVenomTargetSpeed(GlaucusKinematics.VENOM_INITIAL_APPROACH_TICKS + GlaucusKinematics.VENOM_CYCLE_TICKS - 1);
        if (!(vApproach > 0.45D && vFire < 0.15D && vResume > 0.45D)) {
            throw new AssertionError("Venom must slow down to fire then resume moving: approach=" + vApproach + ", fire=" + vFire + ", resume=" + vResume);
        }
        int fireStart = GlaucusKinematics.VENOM_INITIAL_APPROACH_TICKS + GlaucusKinematics.VENOM_FIRE_SUB_START;
        int chargeCount = 0;
        for (int tick = 0; tick <= GlaucusKinematics.VENOM_DURATION_TICKS; tick++) {
            if (GlaucusKinematics.startsVenomChargeAt(tick)) {
                equal(fireStart + chargeCount * GlaucusKinematics.VENOM_CYCLE_TICKS - 12, tick);
                chargeCount++;
            }
        }
        equal(4, chargeCount);
        if (GlaucusKinematics.isVenomFiringAt(fireStart - 1)
                || !GlaucusKinematics.isVenomFiringAt(fireStart)
                || !GlaucusKinematics.isVenomFiringAt(fireStart + 2)
                || GlaucusKinematics.isVenomFiringAt(fireStart + 3)
                || GlaucusKinematics.isVenomFiringAt(fireStart + 4 * GlaucusKinematics.VENOM_CYCLE_TICKS)) {
            throw new AssertionError("Venom's mouth effect must match its three-tick firing window and four volleys");
        }
        float orbPre = GlaucusKinematics.computeVenomMouthOrbIntensity(fireStart - 6.0F);
        float orbPeak = GlaucusKinematics.computeVenomMouthOrbIntensity(fireStart + 1.0F);
        float orbPost = GlaucusKinematics.computeVenomMouthOrbIntensity(fireStart + 7.0F);
        float orbOff = GlaucusKinematics.computeVenomMouthOrbIntensity(fireStart + 14.0F);
        if (!(orbPre > 0.15F && orbPre < 0.85F && Math.abs(orbPeak - 1.0F) < 1.0E-4F
                && orbPost > 0.15F && orbPost < 0.85F && orbOff == 0.0F)) {
            throw new AssertionError("Venom mouth orb must smoothly fade in and out: pre=" + orbPre
                    + ", peak=" + orbPeak + ", post=" + orbPost + ", off=" + orbOff);
        }
        double[] cStart = GlaucusKinematics.computeConglobulateKinematics(0);
        double[] cEnd = GlaucusKinematics.computeConglobulateKinematics(GlaucusKinematics.CONGLOBULATE_ROT_RAMP_TICKS);
        double startRadius = cStart[0] / Math.toRadians(cStart[1]);
        double endRadius = cEnd[0] / Math.toRadians(cEnd[1]);
        if (!(cEnd[0] > cStart[0] * 1.9D && cEnd[1] < cStart[1] * 0.25D && endRadius > startRadius * 8.0D)) {
            throw new AssertionError("Conglobulate swirl must ramp speed up and turn rate down to unwind spiral");
        }

        // 蓝龙整体缩放、固定部位撞击伤害、冷却与冷色光带拖尾。
        if (Math.abs(GlaucusKinematics.WORLD_SCALE - 2.484F) > 1.0E-4F) {
            throw new AssertionError("Glaucus WORLD_SCALE expected 2.484F, got " + GlaucusKinematics.WORLD_SCALE);
        }
        if (Math.abs(GlaucusMaelstromEntity.MAX_RADIUS - 9.36F) > 1.0E-4F) {
            throw new AssertionError("GlaucusMaelstrom MAX_RADIUS expected 9.36F, got " + GlaucusMaelstromEntity.MAX_RADIUS);
        }
        if (Math.abs(GlaucusVenomSpitEntity.SPIT_MIN_SCALE - 1.04F) > 1.0E-4F
                || Math.abs(GlaucusVenomSpitEntity.SPIT_MAX_SCALE - 2.275F) > 1.0E-4F) {
            throw new AssertionError("GlaucusVenomSpit scale range expected [1.04, 2.275]");
        }
        if (GlaucusKinematics.computeCollisionCooldownTicks(0.50D) != 10
                || GlaucusKinematics.computeCollisionCooldownTicks(1.10D) != 8) {
            throw new AssertionError("Glaucus collision cooldown expected 10 (normal) and 8 (fast)");
        }
        if (!(TrailType.GLAUCUS_BARRAGE_DART.b > TrailType.GLAUCUS_BARRAGE_DART.r
                && TrailType.GLAUCUS_VENOM_SPIT.b > TrailType.GLAUCUS_VENOM_SPIT.r)) {
            throw new AssertionError("Glaucus trail types must use Nova Drift cool cyan/blue palette");
        }

        // 5. 校验蓝龙各部位受击倍率（仅头部范围 1.0，鳍盘单体 1.0 / 范围 0.30，体节 0.88^(i+1) 单体 / 0.30*0.88^(i+1) 范围，鳍刺继承宿主节段）
        float headSingle = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.HEAD, -1, false);
        float headArea = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.HEAD, -1, true);
        float palmSingle = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.FIN_PALM, GlaucusKinematics.FORE_FIN_SEGMENT, false);
        float palmArea = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.FIN_PALM, GlaucusKinematics.HIND_FIN_SEGMENT, true);
        float seg0Single = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.SEGMENT, 0, false);
        float seg0Area = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.SEGMENT, 0, true);
        float segTailSingle = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.SEGMENT, 27, false);
        float foreFingerSingle = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.FIN_FINGER, GlaucusKinematics.FORE_FIN_SEGMENT, false);
        float hindFingerArea = GlaucusKinematics.damageMultiplierForPart(GlaucusKinematics.PartKind.FIN_FINGER, GlaucusKinematics.HIND_FIN_SEGMENT, true);
        if (Math.abs(headSingle - 1.0F) > 1.0E-4F || Math.abs(headArea - 1.0F) > 1.0E-4F
                || Math.abs(palmSingle - 1.0F) > 1.0E-4F || Math.abs(palmArea - (float) GlaucusKinematics.SEGMENT_AREA_DAMAGE_RATIO) > 1.0E-4F
                || Math.abs(seg0Single - 0.88F) > 1.0E-4F || Math.abs(seg0Area - 0.88F * 0.30F) > 1.0E-4F
                || Math.abs(segTailSingle - (float) Math.pow(0.88D, 28)) > 1.0E-4F
                || Math.abs(foreFingerSingle - (float) Math.pow(0.88D, 3)) > 1.0E-4F
                || Math.abs(hindFingerArea - (float) (0.30D * Math.pow(0.88D, 9))) > 1.0E-4F) {
            throw new AssertionError("Glaucus part damage multipliers drifted from expected formula");
        }

        // 5b. 校验同刻范围伤害保护与动态多部件判定（仅在本刻将同源多部件伤害视为范围伤害）
        GlaucusKinematics.AreaDamageGuard guard = new GlaucusKinematics.AreaDamageGuard();
        var expFirst = guard.evaluateHit(10, "explosion", 101, true);
        guard.recordHurtApplied(10, "explosion", true);
        var expSecond = guard.evaluateHit(10, "explosion", 102, true);
        var expNextTick = guard.evaluateHit(11, "explosion", 101, true);
        if (expFirst.blocked() || !expFirst.areaDamage() || !expSecond.blocked() || !expSecond.areaDamage()
                || expNextTick.blocked() || !expNextTick.areaDamage()) {
            throw new AssertionError("Static area damage guard failed");
        }
        var samePart1 = guard.evaluateHit(20, "single_src", 201, false);
        guard.recordHurtApplied(20, "single_src", true);
        var samePart2 = guard.evaluateHit(20, "single_src", 201, false);
        if (samePart1.blocked() || samePart1.areaDamage() || samePart2.blocked() || samePart2.areaDamage()) {
            throw new AssertionError("Repeated hits on the same part must stay single-target");
        }
        var multiPartBlocked = guard.evaluateHit(20, "single_src", 202, false);
        var nextTickReset = guard.evaluateHit(21, "single_src", 201, false);
        if (!multiPartBlocked.blocked() || !multiPartBlocked.areaDamage()
                || nextTickReset.blocked() || nextTickReset.areaDamage()) {
            throw new AssertionError("Same-tick multi-part promotion must apply only on that tick");
        }
        var failedFirst = guard.evaluateHit(30, "aoe_src", 301, false);
        guard.recordHurtApplied(30, "aoe_src", false);
        var promotedSecond = guard.evaluateHit(30, "aoe_src", 302, false);
        guard.recordHurtApplied(30, "aoe_src", true);
        var blockedThird = guard.evaluateHit(30, "aoe_src", 303, false);
        if (failedFirst.areaDamage() || promotedSecond.blocked() || !promotedSecond.areaDamage() || !blockedThird.blocked()) {
            throw new AssertionError("Promoted area source should scale unapplied second hit as area and block third");
        }

        // 6. 校验涡流释放方向严格遵循蓝龙朝向，且牵引力不会把地面生物拉离地面或锁死创造飞行
        Vec3 facing = new Vec3(0.6D, -0.2D, 0.8D).normalize();
        Vec3 launchVel = GlaucusKinematics.computeMaelstromLaunchVelocity(facing, 0.30D);
        if (launchVel.normalize().dot(facing) < 0.9999D || Math.abs(launchVel.length() - 0.30D) > 1.0E-5D) {
            throw new AssertionError("Maelstrom launch velocity must strictly align with Glaucus facing: " + launchVel);
        }
        Vec3 groundedPull = GlaucusKinematics.computeMaelstromPullImpulse(
                new Vec3(0.0D, 84.0D, 0.0D), new Vec3(2.0D, 80.0D, 0.0D), 6.24F, 1.0F, true, false);
        if (groundedPull.y > 0.0D || groundedPull.x >= 0.0D) {
            throw new AssertionError("Grounded vortex pull must not lift entity off ground: " + groundedPull);
        }
        Vec3 outOfPullRange = GlaucusKinematics.computeMaelstromPullImpulse(
                new Vec3(0.0D, 84.0D, 0.0D), new Vec3(9.5D, 84.0D, 0.0D), 6.24F, 1.0F, false, false);
        if (outOfPullRange.lengthSqr() > 1.0E-10D) {
            throw new AssertionError("Maelstrom must not pull beyond close pullRadius after removing outer pull: " + outOfPullRange);
        }
        Vec3 flyingPull = GlaucusKinematics.computeMaelstromPullImpulse(
                new Vec3(0.0D, 84.0D, 0.0D), new Vec3(0.5D, 84.0D, 0.0D), 6.24F, 1.0F, false, true);
        if (!(flyingPull.length() > 0.005D && flyingPull.length() < 0.035D)) {
            throw new AssertionError("Creative flying pull must remain cleanly escapable (< 0.05 flight accel): " + flyingPull.length());
        }

        // 6b. 校验对空限高/返地高度、碰撞盒缩小 20%、Venom 喷射转向限制与近距弧线避体
        double highTargetAlt = GlaucusKinematics.desiredCombatAltitude(120.0D, 64.0D, 64.0D, 4.5D, 3.5D);
        double groundReturnAlt = GlaucusKinematics.desiredGroundReturnAltitude(64.0D, 64.0D, 3.5D);
        if (!(highTargetAlt <= 64.0D + GlaucusKinematics.MAX_COMBAT_HEIGHT_ABOVE_GROUND + 1.0E-6D
                && groundReturnAlt < 75.0D)) {
            throw new AssertionError("Glaucus anti-skyward altitude cap/return failed: high=" + highTargetAlt + ", groundReturn=" + groundReturnAlt);
        }
        net.minecraft.world.phys.AABB enlargedHitbox = GlaucusKinematics.scaleAabbAroundCenter(
                new net.minecraft.world.phys.AABB(-1.0D, -1.0D, -1.0D, 1.0D, 1.0D, 1.0D),
                GlaucusKinematics.HITBOX_SCALE);
        net.minecraft.world.phys.AABB shrunk = GlaucusKinematics.scaleAabbAroundCenter(
                enlargedHitbox, GlaucusKinematics.CONTACT_HITBOX_SCALE);
        if (Math.abs(shrunk.getXsize() - 1.6D) > 1.0E-6D || Math.abs(shrunk.getYsize() - 1.6D) > 1.0E-6D) {
            throw new AssertionError("Enlarged (+13%) hitbox scaled by CONTACT_HITBOX_SCALE must preserve 1.6 contact box, got " + shrunk);
        }
        // 校验蓝龙全阶段飞行速度整体提升 30%，Venom 阶段额外提升 30%（减速喷吐速度不变），涡流速度减慢 20%
        equal(0.52D * 1.30D, GlaucusKinematics.ENTRANCE_MIN_SPEED);
        equal(1.05D * 1.30D, GlaucusKinematics.ENTRANCE_MAX_SPEED);
        equal(0.30D * 1.30D, GlaucusKinematics.MAELSTROM_ORBIT_SPEED);
        equal(0.56D * 1.30D, GlaucusKinematics.BARRAGE_ORBIT_SPEED);
        equal(0.50D * 1.30D * 1.30D * 1.30D, GlaucusKinematics.VENOM_CRUISE_SPEED);
        equal(0.10D * 0.65D * 1.30D * 1.30D, GlaucusKinematics.VENOM_FIRE_SLOW_SPEED);
        equal(0.60D * 1.30D, GlaucusKinematics.CONGLOBULATE_SPEED_MIN);
        equal(1.24D * 1.30D, GlaucusKinematics.CONGLOBULATE_SPEED_MAX);
        equal(0.21D * 0.80D, GlaucusKinematics.MAELSTROM_HOMING_SPEED);
        equal(0.42D * 0.80D, GlaucusKinematics.MAELSTROM_MAX_LAUNCH_SPEED);
        // 校验 Venom 阶段转向限制放宽 30%
        equal(1.30D, GlaucusKinematics.VENOM_TURN_LIMIT_RELAXATION);
        equal(3.6D * 1.30D, GlaucusKinematics.VENOM_FIRE_MAX_YAW_TURN_DEG);
        equal(2.4D * 1.30D, GlaucusKinematics.VENOM_FIRE_MAX_PITCH_TURN_DEG);
        equal(24.0D * 1.30D, GlaucusKinematics.VENOM_FIRE_MAX_TOTAL_YAW_DEG);
        equal(16.0D * 1.30D, GlaucusKinematics.VENOM_FIRE_MAX_TOTAL_PITCH_DEG);
        equal(6.2D * 1.30D, GlaucusKinematics.VENOM_MAX_YAW_DEG_PER_BLOCK);
        equal(4.5D * 1.30D, GlaucusKinematics.VENOM_MAX_PITCH_DEG_PER_BLOCK);
        // 校验相对速度撞击机制：蓝龙自身速度仅记录 50%，每 0.1 格/刻提升 30% 并按 ^0.9 亚线性增长，且击退随相对速度递增
        equal(1.0D, GlaucusKinematics.computeRelativeImpactDamageMultiplier(0.0D));
        equal(1.50D, GlaucusKinematics.computeRelativeImpactDamageMultiplier(0.1D));
        equal(3.0F, GlaucusKinematics.computeRelativeImpactDamage(GlaucusKinematics.BODY_COLLISION_DAMAGE, 0.1D));
        equal(4.5F, GlaucusKinematics.computeRelativeImpactDamage(GlaucusKinematics.FIN_COLLISION_DAMAGE, 0.1D));
        double mult05 = GlaucusKinematics.computeRelativeImpactDamageMultiplier(0.5D);
        double mult10 = GlaucusKinematics.computeRelativeImpactDamageMultiplier(1.0D);
        if (!(mult05 > 3.10D && mult05 < 3.16D && mult10 > 4.90D && mult10 < 5.05D)) {
            throw new AssertionError("Relative impact damage multiplier should start at 0 with +50% per 0.1 block/tick sublinearly (^0.9): m0.5="
                    + mult05 + ", m1.0=" + mult10);
        }
        equal(0.25D, GlaucusKinematics.RELATIVE_IMPACT_GLAUCUS_SPEED_WEIGHT);
        double kb0 = GlaucusKinematics.computeRelativeImpactKnockback(0.0D);
        double kb05 = GlaucusKinematics.computeRelativeImpactKnockback(0.5D);
        double kb12 = GlaucusKinematics.computeRelativeImpactKnockback(1.2D);
        if (!(kb0 < kb05 && kb05 < kb12)) {
            throw new AssertionError("Relative impact knockback must increase with relative speed: " + kb0 + ", " + kb05 + ", " + kb12);
        }
        Vec3 clampedFireDir = GlaucusKinematics.clampVenomFiringDirection(new Vec3(1.0D, 0.0D, 0.0D), 0.0F, 0.0F);
        if (Math.abs(GlaucusKinematics.yawFromVector(clampedFireDir)) > GlaucusKinematics.VENOM_FIRE_MAX_TOTAL_YAW_DEG + 0.1D) {
            throw new AssertionError("Venom firing direction exceeded yaw clamp: " + clampedFireDir);
        }
        Vec3 closeSteer = GlaucusKinematics.computeVenomSteerDirection(
                new Vec3(0.0D, 70.0D, 0.0D), new Vec3(0.0D, 0.0D, 1.0D),
                new Vec3(-0.3D, 70.0D, -1.5D), new Vec3(0.0D, 70.0D, -2.0D), 1);
        if (closeSteer.z < -0.2D) {
            throw new AssertionError("Venom steer should arc smoothly instead of snapping straight back into body: " + closeSteer);
        }
        // 校验 Venom 曲率受限平滑转向：低速时不折出急角（度/格 <= 上限），且巡航转向能缓入缓出并完整到达目标角
        var slowTurn = GlaucusKinematics.steerVenomVelocity3D(
                new Vec3(0.0D, 0.0D, GlaucusKinematics.VENOM_FIRE_SLOW_SPEED),
                new Vec3(1.0D, 0.0D, 0.0D),
                GlaucusKinematics.VENOM_FIRE_SLOW_SPEED,
                GlaucusKinematics.VENOM_FIRE_MAX_YAW_TURN_DEG,
                GlaucusKinematics.VENOM_FIRE_MAX_PITCH_TURN_DEG,
                0.24D, 0.0D, 0.0D);
        double slowCurvatureDegPerBlock = Math.abs(slowTurn.yawRateDeg()) / Math.max(1.0E-4D, slowTurn.velocity().length());
        if (slowCurvatureDegPerBlock > GlaucusKinematics.VENOM_MAX_YAW_DEG_PER_BLOCK + 1.0E-6D) {
            throw new AssertionError("Venom low-speed curvature exceeded cap: " + slowCurvatureDegPerBlock);
        }
        Vec3 simVel = new Vec3(0.0D, 0.0D, GlaucusKinematics.VENOM_CRUISE_SPEED);
        double simYawRate = 0.0D;
        double simPitchRate = 0.0D;
        double maxCurvature = 0.0D;
        double firstTickTurn = 0.0D;
        double peakTickTurn = 0.0D;
        for (int t = 0; t < 45; t++) {
            var step = GlaucusKinematics.steerVenomVelocity3D(
                    simVel, new Vec3(1.0D, 0.0D, 0.0D),
                    GlaucusKinematics.VENOM_CRUISE_SPEED,
                    5.5D * GlaucusKinematics.VENOM_TURN_LIMIT_RELAXATION,
                    4.2D * GlaucusKinematics.VENOM_TURN_LIMIT_RELAXATION,
                    0.24D, simYawRate, simPitchRate);
            simVel = step.velocity();
            simYawRate = step.yawRateDeg();
            simPitchRate = step.pitchRateDeg();
            double absRate = Math.abs(simYawRate);
            if (t == 0) {
                firstTickTurn = absRate;
            }
            peakTickTurn = Math.max(peakTickTurn, absRate);
            maxCurvature = Math.max(maxCurvature, absRate / Math.max(1.0E-4D, simVel.length()));
        }
        double finalYawError = Math.abs(net.minecraft.util.Mth.wrapDegrees(
                GlaucusKinematics.yawFromVector(new Vec3(1.0D, 0.0D, 0.0D)) - GlaucusKinematics.yawFromVector(simVel)));
        if (!(firstTickTurn < peakTickTurn * 0.55D
                && maxCurvature <= GlaucusKinematics.VENOM_MAX_YAW_DEG_PER_BLOCK + 1.0E-6D
                && finalYawError < 5.0D)) {
            throw new AssertionError("Venom smooth steering failed ramp/curvature/convergence: first="
                    + firstTickTurn + ", peak=" + peakTickTurn + ", maxCurv=" + maxCurvature + ", finalErr=" + finalYawError);
        }

        // 7. 校验蓝龙鳍姿态仅响应战斗动作（待机静止不乱摆、涡流蓄力微收/释放微张、毒液减速微张/追击微收、高速螺旋后掠收缩）
        GlaucusKinematics.FinPosture idleA = GlaucusKinematics.computeTargetFinPosture(-1, 10.0F, false);
        GlaucusKinematics.FinPosture idleB = GlaucusKinematics.computeTargetFinPosture(-1, 85.0F, false);
        if (!idleA.equals(GlaucusKinematics.FinPosture.NEUTRAL) || !idleB.equals(GlaucusKinematics.FinPosture.NEUTRAL)) {
            throw new AssertionError("Idle Glaucus fins must stay calm without periodic flapping: " + idleA + ", " + idleB);
        }
        GlaucusKinematics.FinPosture maelCharge = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_MAELSTROM, 110.0F, false);
        GlaucusKinematics.FinPosture maelRelease = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_MAELSTROM, 134.0F, false);
        if (!(maelCharge.sweepDeltaDeg() > 5.0F && maelCharge.fingerSpread() < 0.94F
                && maelRelease.sweepDeltaDeg() < -4.0F && maelRelease.fingerSpread() > 1.06F)) {
            throw new AssertionError("Maelstrom fins should subtly contract on charge and flare on release: charge="
                    + maelCharge + ", release=" + maelRelease);
        }
        GlaucusKinematics.FinPosture venomFire = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_VENOM, fireStart + 1.0F, false);
        GlaucusKinematics.FinPosture venomChase = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_VENOM, fireStart + 15.0F, false);
        if (!(venomFire.sweepDeltaDeg() < -5.0F && venomFire.fingerSpread() > 1.06F
                && venomChase.sweepDeltaDeg() > 3.0F && venomChase.fingerSpread() < 0.95F)) {
            throw new AssertionError("Venom fins should flare while braking/spitting and tuck while chasing: fire="
                    + venomFire + ", chase=" + venomChase);
        }
        GlaucusKinematics.FinPosture congloFast = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_CONGLOBULATE, GlaucusKinematics.CONGLOBULATE_SPEED_RAMP_TICKS, false);
        if (!(congloFast.sweepDeltaDeg() > 12.0F && congloFast.fingerSpread() <= 0.82F)) {
            throw new AssertionError("Conglobulate high-speed swirl must sweep back and contract fins: " + congloFast);
        }
        GlaucusKinematics.FinPosture barragePeak = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_BARRAGE, GlaucusKinematics.barrageFireTick(GlaucusKinematics.FORE_FIN_SEGMENT), false);
        GlaucusKinematics.FinPosture barrageSettled = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_BARRAGE, GlaucusKinematics.barrageFireTick(GlaucusKinematics.FORE_FIN_SEGMENT) + 30.0F, false);
        if (!(barragePeak.fingerSpread() > 1.06F && Math.abs(barrageSettled.fingerSpread() - 1.0F) < 1.0E-4F)) {
            throw new AssertionError("Barrage fins should subtly open on wave pass then settle: peak="
                    + barragePeak + ", settled=" + barrageSettled);
        }

        // 8. 校验蓝龙漩涡与蛇形火焰弹均不是 Projectile（避免被炮火反制/反射护盾抵消），而半追踪飞镖仍为 Projectile
        if (!Entity.class.isAssignableFrom(GlaucusMaelstromEntity.class)
                || !TraceableEntity.class.isAssignableFrom(GlaucusMaelstromEntity.class)
                || Projectile.class.isAssignableFrom(GlaucusMaelstromEntity.class)) {
            throw new AssertionError("GlaucusMaelstromEntity must be a non-Projectile TraceableEntity");
        }
        if (!Entity.class.isAssignableFrom(GlaucusVenomSpitEntity.class)
                || !TraceableEntity.class.isAssignableFrom(GlaucusVenomSpitEntity.class)
                || Projectile.class.isAssignableFrom(GlaucusVenomSpitEntity.class)) {
            throw new AssertionError("GlaucusVenomSpitEntity must be a non-Projectile TraceableEntity");
        }
        if (!Projectile.class.isAssignableFrom(GlaucusProjectileEntity.class)) {
            throw new AssertionError("GlaucusProjectileEntity (barrage dart) must remain a Projectile");
        }

        // 9. 校验发光层亮度 12、原版专属金属着色路径（光影包激活时严格回退标准渲染）、纯白无装饰血条常量、入场流线鳍姿与孤岛蓝龙巢穴范围/避让城镇规则
        if (GlaucusBossRenderer.EMISSIVE_LIGHT_LEVEL != 12) {
            throw new AssertionError("Glaucus emissive light level expected 12, got " + GlaucusBossRenderer.EMISSIVE_LIGHT_LEVEL);
        }
        if (!GlaucusBossRenderer.shouldUseVanillaMetallicPath(false, true)
                || GlaucusBossRenderer.shouldUseVanillaMetallicPath(true, true)
                || GlaucusBossRenderer.shouldUseVanillaMetallicPath(false, false)) {
            throw new AssertionError("Glaucus vanilla metallic path must activate only when no shader pack is active and shader is loaded");
        }
        // 校验客户端速度引导平滑飞行：在 [0, 2] 与 [2, 0] 包抖动下保持匀速无明显时快时慢
        int[] jitterArrivals = {1, 1, 1, 2, 0, 1, 1, 0, 2, 1, 0, 0, 3, 1, 1};
        Vec3 simSrv = Vec3.ZERO;
        Vec3 simCli = Vec3.ZERO;
        Vec3 simNet = Vec3.ZERO;
        Vec3 constVel = new Vec3(0.0D, 0.0D, 1.0D);
        int simNoPkt = 0;
        double minCliStep = Double.POSITIVE_INFINITY;
        double maxCliStep = 0.0D;
        for (int idx = 0; idx < jitterArrivals.length; idx++) {
            int arrivals = jitterArrivals[idx];
            boolean pkt = arrivals > 0;
            if (pkt) {
                simSrv = simSrv.add(constVel.scale(arrivals));
                simNet = simSrv;
                simNoPkt = 0;
            } else {
                simNoPkt++;
            }
            Vec3 next = GlaucusKinematics.stepClientFlightPosition(simCli, constVel, simNet, pkt, simNoPkt);
            double stepDist = next.distanceTo(simCli);
            if (idx >= 3) {
                minCliStep = Math.min(minCliStep, stepDist);
                maxCliStep = Math.max(maxCliStep, stepDist);
            }
            simCli = next;
        }
        if (!(minCliStep >= 0.94D && maxCliStep <= 1.16D)) {
            throw new AssertionError("Glaucus client flight smoothing drifted under packet jitter: minStep="
                    + minCliStep + ", maxStep=" + maxCliStep);
        }
        if (GlaucusBossBarHudEvent.BAR_WIDTH != 182
                || GlaucusBossBarHudEvent.BAR_HEIGHT != 3
                || Math.abs(GlaucusBossBarHudEvent.BANNER_DURATION_SEC - 2.4F) > 1.0E-5F
                || GlaucusBossBarHudEvent.BAR_COLOR_ARGB != 0xFF2FA8FF
                || GlaucusBossBarHudEvent.BAR_BG_COLOR_ARGB != 0xFF0A1D3D) {
            throw new AssertionError("Glaucus boss bar dimensions, banner duration, or colors drifted");
        }
        if (!(GlaucusBossBarHudEvent.computeBannerAlpha(0.0F) == 0.0F
                && GlaucusBossBarHudEvent.computeBannerAlpha(0.5F) == 1.0F
                && GlaucusBossBarHudEvent.computeBannerAlpha(1.0F) == 0.0F
                && GlaucusBossBarHudEvent.computeBannerColorRgb(0.0F) == 0xFFFFFF
                && GlaucusBossBarHudEvent.computeBannerColorRgb(1.0F) == 0xFF2020
                && GlaucusBossBarHudEvent.computeBannerShakeAmplitude(0.8F)
                > GlaucusBossBarHudEvent.computeBannerShakeAmplitude(0.2F))) {
            throw new AssertionError("Glaucus entrance title banner animation curves drifted");
        }
        GlaucusKinematics.FinPosture entranceFin = GlaucusKinematics.computeTargetFinPosture(
                GlaucusKinematics.PHASE_ENTRANCE, 10.0F, false);
        if (!(entranceFin.sweepDeltaDeg() > 10.0F && entranceFin.fingerSpread() < 0.90F)) {
            throw new AssertionError("Entrance dive posture should sweep fins back: " + entranceFin);
        }
        if (GlaucusLairLayout.ARENA_RADIUS != 100
                || GlaucusLairLayout.OUTER_EXTENT > 112
                || GlaucusLairLayout.isValidSite(0, 0)
                || GlaucusLairLayout.isValidSite(250, 250)
                || !GlaucusLairLayout.isValidSite(450, 0)) {
            throw new AssertionError("Glaucus lair arena geometry or site validation drifted");
        }

        // 10. 校验多体节技能几何判定（涡流全段球体判定、多体节父盒可选中过滤、流弹线段裁剪）
        Vec3 vortexCenter = new Vec3(0.0D, 80.0D, 0.0D);
        AABB largePartTouchingSphere = new AABB(8.5D, 78.0D, -2.0D, 13.5D, 82.0D, 2.0D);
        AABB partOutsideVortex = new AABB(11.0D, 78.0D, -1.0D, 13.0D, 82.0D, 1.0D);
        if (!MultipartHitScan.intersectsSphere(vortexCenter, 9.36D, largePartTouchingSphere)
                || !GlaucusKinematics.isMaelstromHitboxInRange(vortexCenter, 9.36F, largePartTouchingSphere)
                || GlaucusKinematics.isMaelstromHitboxInRange(vortexCenter, 9.36F, partOutsideVortex)) {
            throw new AssertionError("Glaucus maelstrom sphere-hitbox multipart range check failed");
        }
        if (!MultipartHitScan.shouldIncludeParentBox(true, false, false)
                || MultipartHitScan.shouldIncludeParentBox(true, true, false)
                || !MultipartHitScan.shouldIncludeParentBox(true, true, true)
                || !MultipartHitScan.shouldIncludeParentBox(false, true, false)) {
            throw new AssertionError("Multipart parent hitbox inclusion rules drifted");
        }
        AABB partBox = new AABB(4.0D, 79.0D, -1.0D, 6.0D, 81.0D, 1.0D);
        Vec3 dartHit = MultipartHitScan.clipSegmentToBox(new Vec3(0.0D, 80.0D, 0.0D), new Vec3(10.0D, 80.0D, 0.0D), partBox, 0.18D);
        Vec3 dartInside = MultipartHitScan.clipSegmentToBox(new Vec3(5.0D, 80.0D, 0.0D), new Vec3(6.0D, 80.0D, 0.0D), partBox, 0.18D);
        Vec3 dartMiss = MultipartHitScan.clipSegmentToBox(new Vec3(0.0D, 85.0D, 0.0D), new Vec3(10.0D, 85.0D, 0.0D), partBox, 0.18D);
        if (dartHit == null || Math.abs(dartHit.x - 3.82D) > 1.0E-5D
                || dartInside == null || dartInside.distanceToSqr(new Vec3(5.0D, 80.0D, 0.0D)) > 1.0E-9D
                || dartMiss != null) {
            throw new AssertionError("Glaucus dart segment-to-part clip failed: hit=" + dartHit + ", inside=" + dartInside + ", miss=" + dartMiss);
        }
    }

    private static void idleFade() {
        IdleFade fade = new IdleFade();
        long start = 100_000_000L; // world age must not lose partial ticks to float precision
        for (int i = 1; i <= 100; i++) {
            equal(1, IdleFade.opacity(fade.tick(true, start + i), start + i, 0));
        }
        long out = fade.tick(true, start + 101);
        equal(0.625, IdleFade.opacity(out, start + 107, 0.5F));
        equal(0, IdleFade.opacity(out, start + 120, 0));
        long in = fade.tick(false, start + 140);
        equal(0, IdleFade.opacity(in, start + 140, 0));
        equal(0.5, IdleFade.opacity(in, start + 150, 0));
        equal(1, IdleFade.opacity(in, start + 160, 0));

        for (int i = 1; i <= 100; i++) out = fade.tick(true, start + 160 + i);
        long interrupted = fade.tick(false, start + 265);
        equal(0.75, IdleFade.opacity(out, start + 265, 0));
        equal(0.75, IdleFade.opacity(interrupted, start + 265, 0));
        equal(1, IdleFade.opacity(interrupted, start + 270, 0));
        for (int i = 1; i < 100; i++) {
            equal(1, IdleFade.opacity(fade.tick(true, start + 265 + i), start + 265 + i + 20, 0));
        }
    }

    private static void swarmClientMotion() {
        var flight = new SwarmFlight.ClientMotion();
        var slot = new SwarmFlight.Slot(0, 0);
        Vec3 current = slot.offset(-1, 3.4, 0.8);
        Vec3 direction = Vec3.ZERO;
        Vec3 network = current;
        for (int tick = 0; tick < 400; tick++) {
            // Every fourth packet arrives one tick late, giving 4/2/3/3-tick gaps.
            int phase = tick % 12;
            if (phase == 0 || phase == 4 || phase == 6 || phase == 9) {
                int sent = tick - tick % 3;
                network = slot.offset(sent, 3.4, 0.8);
                flight.accept(network, slot.offset(sent + 1, 3.4, 0.8).subtract(network));
            }
            Vec3 next = flight.advance(current);
            double speed = next.distanceTo(current);
            Vec3 heading = flight.direction();
            double turn = Math.toDegrees(Math.atan2(direction.x * heading.z - direction.z * heading.x,
                    direction.x * heading.x + direction.z * heading.z));
            if (tick > 20 && (speed < 0.095 || speed > 0.12 || turn < 1 || turn > 2.6
                    || next.distanceTo(slot.offset(tick, 3.4, 0.8)) > 0.10)) {
                throw new AssertionError("Swarm orbit jitter at " + tick + " speed=" + speed + " turn=" + turn);
            }
            current = next;
            direction = heading;
        }
        // Tick 399 was delayed. Skipping it entirely must still bridge to the next scheduled packet.
        for (int i = 0; i < 2; ++i) {
            Vec3 next = flight.advance(current);
            if (next.distanceTo(current) < 0.09) throw new AssertionError("Swarm stalled on a missed packet");
            current = next;
        }
        for (int i = 0; i < 60; ++i) current = flight.advance(current);
        if (current.distanceTo(network) > 0.001 || flight.direction().lengthSqr() != 0) {
            throw new AssertionError("Swarm should settle after missing packets");
        }
        Vec3 teleport = current.add(40, 0, 0);
        flight.accept(teleport, Vec3.ZERO);
        equal(0, flight.advance(current).distanceTo(teleport));
        flight.reset();
        equal(0, flight.advance(current).distanceTo(current));
    }

    private static void swarmFlight() {
        int count = 40;
        List<Vec3> positions = new ArrayList<>(count);
        List<Vec3> velocities = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            positions.add(Vec3.ZERO);
            velocities.add(Vec3.ZERO);
        }

        Vec3 targetVelocity = new Vec3(0.18D, 0.0D, 0.0D);
        for (int tick = 0; tick < 240; tick++) {
            Vec3 target = new Vec3(12.0D + targetVelocity.x * tick, 1.25D, 0.0D);
            SwarmFlight.Member[] members = SwarmFlight.plan(positions);
            for (int i = 0; i < count; i++) {
                SwarmFlight.Member member = members[i];
                Vec3 velocity = SwarmFlight.steer(positions.get(i), velocities.get(i).multiply(0.91D, 0.98D, 0.91D),
                        target, targetVelocity, member.slot().offset(tick, 2.9D, 0.64D), member.separation(), 0.25D);
                positions.set(i, positions.get(i).add(velocity));
                velocities.set(i, velocity);
            }

            if (tick >= 160) {
                for (int i = 0; i < count; i++) {
                    Vec3 position = positions.get(i);
                    if (position.distanceToSqr(target) >= 16.0D) {
                        throw new AssertionError("An orbiting swarm member fell outside attack range");
                    }
                    for (int j = i + 1; j < count; j++) {
                        if (position.distanceToSqr(positions.get(j)) < 0.55D * 0.55D) {
                            throw new AssertionError("Two orbiting swarm members clumped together at tick " + tick);
                        }
                    }
                }
            }
        }
    }

    private static void pursuitFormation() {
        int count = 12;
        List<Vec3> positions = new ArrayList<>(count);
        List<Vec3> velocities = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            positions.add(Vec3.ZERO);
            velocities.add(Vec3.ZERO);
        }

        Vec3 owner = Vec3.ZERO;
        Vec3 heading = new Vec3(0.0D, 0.0D, 1.0D);
        Vec3[] offsets = new Vec3[count];
        for (int tick = 0; tick < 160; tick++) {
            Vec3 ownerMotion = tick < 75 ? new Vec3(0.27D, 0.0D, 0.0D) : Vec3.ZERO;
            owner = owner.add(ownerMotion);
            heading = PursuitFlight.followHeading(heading, ownerMotion);
            for (int i = 0; i < count; i++) {
                offsets[i] = new PursuitFlight.Slot(i, count).followOffset(heading);
            }
            Vec3[] separation = BoidCalculator.groupSeparation(positions, offsets, 1.5D);
            for (int i = 0; i < count; i++) {
                Vec3 velocity = PursuitFlight.steer(velocities.get(i).scale(0.91D), positions.get(i),
                        owner.add(offsets[i]), ownerMotion, separation[i], 0.30D);
                positions.set(i, positions.get(i).add(velocity));
                velocities.set(i, velocity);
            }
        }

        for (int i = 0; i < count; i++) {
            if (positions.get(i).distanceToSqr(owner.add(offsets[i])) > 0.04D || velocities.get(i).lengthSqr() > 1.0E-5D) {
                throw new AssertionError("A pursuit drone did not settle into its stationary follow position");
            }
            for (int j = i + 1; j < count; j++) {
                if (positions.get(i).distanceToSqr(positions.get(j)) < 1.1D * 1.1D) {
                    throw new AssertionError("Pursuit drones clumped together during follow");
                }
            }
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

    private static void networkSamples() {
        if (!com.gytrinket.gytrinket.network.packet.ConfigValueUpdatePayload.TYPE.id().toString()
                .equals("gytrinket:config_value_update")
                || !com.gytrinket.gytrinket.network.packet.SelectPlayModePayload.TYPE.id().toString()
                .equals("gytrinket:select_play_mode")
                || !com.gytrinket.gytrinket.network.packet.ConfigValuesSyncPayload.TYPE.id().toString()
                .equals("gytrinket:config_values_sync")
                || !com.gytrinket.gytrinket.network.packet.ClientSyncRequestPayload.TYPE.id().toString()
                .equals("gytrinket:client_sync_request")
                || !com.gytrinket.gytrinket.network.packet.ConfigDefsSyncPayload.TYPE.id().toString()
                .equals("gytrinket:config_defs_sync")) {
            throw new AssertionError("Config sync packet IDs changed");
        }
        var buf = new net.minecraft.network.RegistryFriendlyByteBuf(
                io.netty.buffer.Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
        try {
            var update = new com.gytrinket.gytrinket.network.packet.ConfigValueUpdatePayload(
                    "crafting_disable.expensiveRecipes", 1.0);
            com.gytrinket.gytrinket.network.packet.ConfigValueUpdatePayload.STREAM_CODEC.encode(buf, update);
            if (!update.equals(com.gytrinket.gytrinket.network.packet.ConfigValueUpdatePayload.STREAM_CODEC.decode(buf))) {
                throw new AssertionError("Config value update sample round trip");
            }
            var mode = new com.gytrinket.gytrinket.network.packet.SelectPlayModePayload(3);
            com.gytrinket.gytrinket.network.packet.SelectPlayModePayload.STREAM_CODEC.encode(buf, mode);
            if (!mode.equals(com.gytrinket.gytrinket.network.packet.SelectPlayModePayload.STREAM_CODEC.decode(buf))) {
                throw new AssertionError("Select play mode sample round trip");
            }
            var sync = new com.gytrinket.gytrinket.network.packet.ConfigValuesSyncPayload(
                    List.of("crafting_disable.disableCraftingMode", "random_build.enabled"),
                    List.of(1.0, 1.0), false);
            com.gytrinket.gytrinket.network.packet.ConfigValuesSyncPayload.STREAM_CODEC.encode(buf, sync);
            if (!sync.equals(com.gytrinket.gytrinket.network.packet.ConfigValuesSyncPayload.STREAM_CODEC.decode(buf))) {
                throw new AssertionError("Config values sync sample round trip");
            }
            var request = new com.gytrinket.gytrinket.network.packet.ClientSyncRequestPayload();
            com.gytrinket.gytrinket.network.packet.ClientSyncRequestPayload.STREAM_CODEC.encode(buf, request);
            com.gytrinket.gytrinket.network.packet.ClientSyncRequestPayload.STREAM_CODEC.decode(buf);
            if (buf.isReadable()) {
                throw new AssertionError("Unread network sample bytes");
            }
        } finally {
            buf.release();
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
        var normalRate = ConstructFireRate.compute(baseInterval, 1.0, 2);
        equal(0.325, normalRate.effectiveShotsPerTick());
        equal(1.0, normalRate.overflowDamageMultiplier());

        double exactCapMult = 40.0 / 6.5;
        var atCap = ConstructFireRate.compute(baseInterval, exactCapMult, 2);
        equal(2.0, atCap.effectiveShotsPerTick());
        equal(1.0, atCap.overflowDamageMultiplier());

        var doubleCap = ConstructFireRate.compute(baseInterval, exactCapMult * 2.0, 2);
        equal(2.0, doubleCap.effectiveShotsPerTick());
        equal(2.0, doubleCap.overflowDamageMultiplier());

        var slightOverflow = ConstructFireRate.compute(baseInterval, exactCapMult * 1.02, 2);
        equal(2.0, slightOverflow.effectiveShotsPerTick());
        equal(1.02, slightOverflow.overflowDamageMultiplier());

        // Point Defense & War Machine mechanic defaults
        equal(40.0, MechanicValueDefs.defaultValueOf("turret_module_items", "attack_range", 0));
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
        com.gytrinket.shared.combat.DischargeRangeRegression.run();
        // The same 12-step budget reaches the cutoff at step 10 only at base radius.
        equal(13.65179658354828, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeLightningLength(1.6, 1.0, 0.5));
        equal(21.87069079742045, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeLightningLength(1.6, 1.5, 0.5));
        equal(29.16092106322727, com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.computeLightningLength(1.6, 2.0, 0.5));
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

        // A target just outside the range must not extend the trunk.
        var shortBolt = com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.generateFractalLightningWithTargets(
                start, new Vec3(0, 0, 1), List.of(t1), 4.9, new java.util.Random(77L), new java.util.HashSet<>());
        if (shortBolt.stream().noneMatch(s -> s.end().distanceTo(start.add(0, 0, 4.9)) < 1e-6)) {
            throw new AssertionError("first target must respect the length budget");
        }

        // An overlapping neighbour can skip the first leg. The next leg must still start inside the hit target.
        var overlap = com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.generateFractalLightningWithTargets(
                start, new Vec3(0, 0, 1), List.of(start.add(0, 0, 0.1), t1),
                8.0, new java.util.Random(77L), new java.util.HashSet<>());
        if (!overlap.get(0).start().equals(start) || overlap.stream().noneMatch(s -> s.end().equals(t1))) {
            throw new AssertionError("overlapping targets must preserve the origin of the chain");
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
        equal(2.15, PortableTurretRepairMath.eternalRepairStep(1.0F, 30.0F));
        equal(12.0, PortableTurretRepairMath.eternalRepairStep(10.0F, 200.0F));
        equal(30.0, PortableTurretRepairMath.eternalRepairStep(29.5F, 30.0F));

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

    private static void chargedAttackNovaDrift() {
        // 1. Player charging curve vs exact Nova Drift 60 FPS recurrence (chargeWeapons)
        double mcCharge1x = 0.0;
        double ndCharge1x = 0.0;
        for (int tick = 1; tick <= 200; tick++) {
            mcCharge1x = ChargedAttackManager.stepChargeTick(mcCharge1x, 1.0);
            for (int f = 0; f < 3; f++) {
                ndCharge1x += Math.max(0.014 * 1.0 * ndCharge1x * (1.0 - ndCharge1x / 2.5) + 0.006, 0.00125 * 1.0);
            }
            equal(ndCharge1x, mcCharge1x);
            if (tick == 20 && Math.abs(mcCharge1x - 0.5284) > 0.002) {
                throw new AssertionError("1s charge at 1x ROF diverged from Nova Drift: " + mcCharge1x);
            }
            if (tick == 40 && Math.abs(mcCharge1x - 1.3563) > 0.002) {
                throw new AssertionError("2s charge at 1x ROF diverged from Nova Drift: " + mcCharge1x);
            }
            if (tick == 60 && Math.abs(mcCharge1x - 2.1355) > 0.002) {
                throw new AssertionError("3s charge at 1x ROF diverged from Nova Drift: " + mcCharge1x);
            }
            if (tick == 100 && Math.abs(mcCharge1x - 2.7703) > 0.002) {
                throw new AssertionError("5s charge at 1x ROF diverged from Nova Drift: " + mcCharge1x);
            }
        }

        // Higher ROF multiplier (2.0x) accelerates early curve and post-knee floor creep
        double mcCharge2x = 0.0;
        for (int tick = 0; tick < 40; tick++) {
            mcCharge2x = ChargedAttackManager.stepChargeTick(mcCharge2x, 2.0);
        }
        if (Math.abs(mcCharge2x - 2.062) > 0.01) {
            throw new AssertionError("2s charge at 2x ROF diverged from Nova Drift: " + mcCharge2x);
        }
        // Past diminishing-returns knee (charge >= 3.0), per-frame creep equals floor 0.00125 * rate
        equal(3.0 + 0.00125 * 2.0, ChargedAttackManager.stepChargeFrame60(3.0, 2.0));

        // 2. Damage & secondary scaling
        equal(3.5, ChargedAttackManager.computeDamageMultiplier(2.5));
        equal(1.5, ChargedAttackSweepHandler.getSweepRangeMultiplier(2.5));

        // 3. Release decay (0.975 per 60fps frame, zeroing below 0.005)
        double afterOneTick = ChargedAttackManager.stepReleaseDecayTick(2.0);
        equal(2.0 * 0.975 * 0.975 * 0.975, afterOneTick);
        equal(0.0, ChargedAttackManager.stepReleaseDecayFrame60(0.005));
        double decayed = 2.0;
        for (int tick = 0; tick < 100; tick++) {
            decayed = ChargedAttackManager.stepReleaseDecayTick(decayed);
        }
        equal(0.0, decayed);

        // 4. Grudge / Rancor direct stored charge pool & decay
        equal((4.0 * 0.0875) / 1.2, GrudgeManager.computeRancorGain(4.0, 0.0875, 0.5));
        equal((4.0 * 0.0875) / 2.4, GrudgeManager.computeRancorGain(4.0, 0.0875, 2.4));
        equal(0.999 - 0.00166666, GrudgeManager.stepRancorDecayFrame60(1.0, 0.001, 0.00166666));
        double mcRancor = 1.0;
        double ndRancor = 1.0;
        for (int tick = 0; tick < 60; tick++) {
            mcRancor = GrudgeManager.stepRancorDecayTick(
                    mcRancor, GrudgeManager.DEFAULT_FADE_PERCENT_PER_TICK, GrudgeManager.DEFAULT_FADE_BASE_PER_TICK);
            for (int f = 0; f < 3; f++) {
                ndRancor = Math.max(0.0, ndRancor * 0.999 - 0.00166666);
            }
        }
        if (Math.abs(mcRancor - ndRancor) > 2e-4) {
            throw new AssertionError("3s Rancor decay diverged from Nova Drift: mc=" + mcRancor + ", nd=" + ndRancor);
        }
        equal(0.0875, MechanicValueDefs.defaultValueOf("grudge_items", "conversion_ratio", -1.0));
        equal(0.005, MechanicValueDefs.defaultValueOf("grudge_items", "fade_base", -1.0));
        equal(0.003, MechanicValueDefs.defaultValueOf("grudge_items", "fade_percent", -1.0));

        // 5. Ally Interceptor charging curve (oConstructAlly) & 1 + 1.15 * charge damage scaling
        double allyCharge = 0.0;
        double allyRate = InterceptorChargedHandler.initialChargeRate(1.0);
        equal(0.025, allyRate);
        double ndAllyCharge = 0.0;
        double ndAllyRate = 0.025;
        for (int tick = 0; tick < 60; tick++) {
            double[] next = InterceptorChargedHandler.stepAllyChargeTick(allyCharge, allyRate);
            allyCharge = next[0];
            allyRate = next[1];
            for (int f = 0; f < 3; f++) {
                ndAllyCharge += ndAllyRate;
                ndAllyRate += (0.0015 - ndAllyRate) / 50.0;
            }
        }
        equal(ndAllyCharge, allyCharge);
        equal(ndAllyRate, allyRate);
        equal(1.0 + 1.15 * allyCharge, InterceptorChargedHandler.computeAllyDamageMultiplier(allyCharge));

        // 6. Assault / Siege Weaponry time-driven ROF curve & 1/5-scaled exponential self-damage
        int siegeFrames = 0;
        double siegeRamp = 1.0;
        double totalMcSelfDmg = 0.0;
        int ndFrames = 0;
        double ndBurn = 0.0;
        double ndBurnRamp = 1.0;
        double totalNdSelfDmg = 0.0;
        for (int tick = 1; tick <= 200; tick++) {
            var next = AssaultManager.stepSiegeTick(
                    siegeFrames, siegeRamp,
                    AssaultManager.ND_SIEGE_ROF_SCALE,
                    AssaultManager.DEFAULT_BASE_SELF_DAMAGE_PER_SECOND,
                    AssaultManager.ND_SIEGE_BURN_RAMP_PER_FRAME60);
            siegeFrames = next.elapsedFrames();
            siegeRamp = next.burnRamp();
            double speedMult = next.speedMultiplier();
            totalMcSelfDmg += next.selfDamage();

            double ndSpeedMult = 1.0;
            for (int f = 0; f < 3; f++) {
                ndFrames++;
                ndSpeedMult = 1.0 + 1.9 * Math.atan(ndFrames * 0.004166);
                if (ndBurn == 0.0) {
                    ndBurn = 0.02;
                    ndBurnRamp = 1.0;
                } else {
                    ndBurnRamp *= 1.006;
                    ndBurn = 0.02 * ndBurnRamp;
                }
                totalNdSelfDmg += ndBurn;
            }
            equal(ndSpeedMult, speedMult);
            equal(totalNdSelfDmg / 5.0, totalMcSelfDmg);
            if (tick == 20 && Math.abs(speedMult - 1.4654) > 0.002) {
                throw new AssertionError("1s Siege speed diverged: " + speedMult);
            }
            if (tick == 80 && Math.abs(speedMult - 2.4921) > 0.002) {
                throw new AssertionError("4s Siege speed diverged: " + speedMult);
            }
        }
        // Asymptotic cap stays below 1 + 1.9 * pi / 2 (~3.9845)
        double farSpeed = AssaultManager.computeSpeedMultiplier(1_000_000, AssaultManager.ND_SIEGE_ROF_SCALE);
        if (farSpeed >= 3.985 || farSpeed < 3.98) {
            throw new AssertionError("Siege asymptotic cap mismatch: " + farSpeed);
        }
        // Siege + Charged Attack synergy accelerates charge strictly faster than unboosted charge
        double chargePlain = 0.0;
        double chargeWithSiege = 0.0;
        int sf = 0;
        double sr = 1.0;
        for (int tick = 0; tick < 40; tick++) {
            var sNext = AssaultManager.stepSiegeTick(sf, sr, 1.9, 0.24, 1.006);
            sf = sNext.elapsedFrames();
            sr = sNext.burnRamp();
            chargePlain = ChargedAttackManager.stepChargeTick(chargePlain, 1.0);
            chargeWithSiege = ChargedAttackManager.stepChargeTick(chargeWithSiege, sNext.speedMultiplier());
        }
        if (chargeWithSiege <= chargePlain + 0.3) {
            throw new AssertionError("Siege must accelerate Charged Attack substantially: plain=" + chargePlain + ", siege=" + chargeWithSiege);
        }
        // Ally Interceptor Charged + Siege synergy
        double[] allyNoSiege = InterceptorChargedHandler.stepAllyChargeTick(0.0, 0.025, 1.0);
        double[] allyWithSiege = InterceptorChargedHandler.stepAllyChargeTick(0.0, 0.025, 2.0);
        equal(allyNoSiege[0] * 2.0, allyWithSiege[0]);
        // Default registered values for assault_items
        equal(1.9, MechanicValueDefs.defaultValueOf("assault_items", "speed_scale", -1.0));
        equal(0.24, MechanicValueDefs.defaultValueOf("assault_items", "base_self_damage_per_second", -1.0));
        equal(1.006, MechanicValueDefs.defaultValueOf("assault_items", "burn_ramp_per_frame60", -1.0));
        equal(-0.6, MechanicValueDefs.defaultValueOf("assault_items", "move_speed_penalty", 0.0));

        // 7. Burst + Assault packaged cycle self-damage matches exact continuous ramp integral
        int[] burstCycles = {40, 30, 25};
        int pkgFrames = 0;
        double pkgRamp = 1.0;
        double totalPackagedDmg = 0.0;
        int contFrames = 0;
        double contRamp = 1.0;
        double totalContinuousDmg = 0.0;
        for (int cycleTicks : burstCycles) {
            totalPackagedDmg += AssaultManager.computePackagedCycleSelfDamage(
                    pkgFrames, pkgRamp, cycleTicks,
                    AssaultManager.DEFAULT_BASE_SELF_DAMAGE_PER_SECOND,
                    AssaultManager.ND_SIEGE_BURN_RAMP_PER_FRAME60);
            for (int t = 0; t < cycleTicks; t++) {
                var stepPkg = AssaultManager.stepSiegeTick(
                        pkgFrames, pkgRamp,
                        AssaultManager.ND_SIEGE_ROF_SCALE,
                        AssaultManager.DEFAULT_BASE_SELF_DAMAGE_PER_SECOND,
                        AssaultManager.ND_SIEGE_BURN_RAMP_PER_FRAME60);
                pkgFrames = stepPkg.elapsedFrames();
                pkgRamp = stepPkg.burnRamp();

                var stepCont = AssaultManager.stepSiegeTick(
                        contFrames, contRamp,
                        AssaultManager.ND_SIEGE_ROF_SCALE,
                        AssaultManager.DEFAULT_BASE_SELF_DAMAGE_PER_SECOND,
                        AssaultManager.ND_SIEGE_BURN_RAMP_PER_FRAME60);
                contFrames = stepCont.elapsedFrames();
                contRamp = stepCont.burnRamp();
                totalContinuousDmg += stepCont.selfDamage();
            }
        }
        equal(contFrames, pkgFrames);
        equal(contRamp, pkgRamp);
        equal(totalContinuousDmg, totalPackagedDmg);
        equal(0.0, AssaultManager.computePackagedCycleSelfDamage(0, 1.0, 0, 0.24, 1.006));
        equal(0.48, AssaultManager.computePackagedCycleSelfDamage(0, 1.0, 40, 0.24, 1.0));
        equal(Float.MAX_VALUE, AssaultManager.computePackagedCycleSelfDamage(0, 1.0, Integer.MAX_VALUE, 0.24, 1.006));
    }

    private static void adaptiveArmorNovaDrift() {
        // 1. Compounding damage reduction formula: 1 - (1 - 0.01)^stacks = 1 - 0.99^stacks
        equal(0.0, AdaptiveArmorManager.computeDamageReduction(0));
        equal(0.0, AdaptiveArmorManager.computeDamageReduction(-5));
        equal(0.01, AdaptiveArmorManager.computeDamageReduction(1));
        equal(1.0 - Math.pow(0.99, 10), AdaptiveArmorManager.computeDamageReduction(10));
        equal(1.0 - Math.pow(0.99, 25), AdaptiveArmorManager.computeDamageReduction(25));
        equal(1.0 - Math.pow(0.99, 50), AdaptiveArmorManager.computeDamageReduction(50));
        if (Math.abs(AdaptiveArmorManager.computeDamageReduction(50) - 0.39499393286246365) > 1e-9) {
            throw new AssertionError("50-stack reduction mismatch");
        }

        // 2. Bond / Channeling linear bonus: +1% per stack (+50% at 50 stacks)
        equal(0.0, AdaptiveArmorManager.computeBondBonus(0));
        equal(0.01, AdaptiveArmorManager.computeBondBonus(1));
        equal(0.25, AdaptiveArmorManager.computeBondBonus(25));
        equal(0.50, AdaptiveArmorManager.computeBondBonus(50));

        // 3. 1:5 MC damage scaling (0.875 = 5 * 0.175) & fractional accumulator carryover
        double lpd = AdaptiveArmorManager.DEFAULT_LAYERS_PER_DAMAGE;
        int cap = AdaptiveArmorManager.ND_MAX_STACKS;
        equal(0.875, lpd);
        equal(50.0, cap);

        // 4 MC damage (20 ND) -> 3.5 -> spawns 3 stacks, keeps 0.5 fraction
        double[] hit1 = AdaptiveArmorManager.computeSpawnedStacks(0, 0.0, 4.0, lpd, cap, true);
        equal(3.0, hit1[0]);
        equal(0.5, hit1[1]);
        // Next 4 MC damage (20 ND) -> 0.5 + 3.5 = 4.0 -> spawns 4 stacks, keeps 0.0 fraction
        double[] hit2 = AdaptiveArmorManager.computeSpawnedStacks(3, hit1[1], 4.0, lpd, cap, true);
        equal(4.0, hit2[0]);
        equal(0.0, hit2[1]);
        // Full 20 MC HP bar (= 100 ND hull) -> 17.5 -> 17 stacks + 0.5 fraction
        double[] fullBar = AdaptiveArmorManager.computeSpawnedStacks(0, 0.0, 20.0, lpd, cap, true);
        equal(17.0, fullBar[0]);
        equal(0.5, fullBar[1]);

        // 4. Direct hit minimum-1 guarantee vs DOT/self-damage fractional-only accumulation
        double[] tinyDirect = AdaptiveArmorManager.computeSpawnedStacks(0, 0.0, 0.5, lpd, cap, true);
        equal(1.0, tinyDirect[0]);
        equal(0.0, tinyDirect[1]);

        int dotStacks = 0;
        double dotFrac = 0.0;
        // 100 ticks of 0.012 MC self-damage = 1.2 MC damage -> 1.05 stacks -> exactly 1 stack + 0.05 fraction
        for (int t = 0; t < 100; t++) {
            double[] step = AdaptiveArmorManager.computeSpawnedStacks(dotStacks, dotFrac, 0.012, lpd, cap, false);
            dotStacks += (int) step[0];
            dotFrac = step[1];
        }
        equal(1.0, dotStacks);
        equal(0.05, dotFrac);

        // 5. Hard total active stack cap at 50
        double[] nearCap = AdaptiveArmorManager.computeSpawnedStacks(48, 0.5, 10.0, lpd, cap, true);
        equal(2.0, nearCap[0]);
        equal(0.0, nearCap[1]);
        double[] atCap = AdaptiveArmorManager.computeSpawnedStacks(50, 0.25, 10.0, lpd, cap, true);
        equal(0.0, atCap[0]);
        equal(0.25, atCap[1]);
    }

    private static void ghostFuselageNovaDrift() {
        // 1. 保持原模组完全隐身阈值（95%/90% 滞回）与 2 秒（40 tick）入隐时间
        equal(0.95, GhostFuselageManager.STEALTH_ENTER_THRESHOLD);
        equal(0.90, GhostFuselageManager.STEALTH_EXIT_THRESHOLD);
        equal(40.0, MechanicValueDefs.defaultValueOf("ghost_fuselage_items", "full_stealth_ticks", 0));
        equal(0.075, MechanicValueDefs.defaultValueOf("ghost_fuselage_items", "decay_rate", 0));
        equal(0.005, MechanicValueDefs.defaultValueOf("ghost_fuselage_items", "stealth_speed_bonus_per_level", 0));
        equal(0.005, MechanicValueDefs.defaultValueOf("ghost_fuselage_items", "max_bonus_per_level", 0));
        equal(3.0, MechanicValueDefs.defaultValueOf("ghost_fuselage_items", "base_max_damage_bonus", 0));
        equal(20.0, GhostFuselageManager.PROJECTILE_FIRING_TICKS);

        // 2. 0 -> 100% 在 0 级下需 40 tick（2.0 秒）
        double p = 0.0;
        for (int t = 0; t < 40; t++) {
            p = GhostFuselageManager.stepStealthProgress(p, false, 0.075, 40, 0, 0.005);
        }
        equal(1.0, p);

        // 3. 消退机制对齐原版：线性 0.075/tick（约 13.33 tick 从 1.0 到 0），不强制归零、停止即续涨
        double after5TicksDecay = 1.0;
        for (int t = 0; t < 5; t++) {
            after5TicksDecay = GhostFuselageManager.stepStealthProgress(after5TicksDecay, true, 0.075, 40, 0, 0.005);
        }
        equal(0.625, after5TicksDecay);
        double resumed = GhostFuselageManager.stepStealthProgress(after5TicksDecay, false, 0.075, 40, 0, 0.005);
        equal(0.65, resumed);

        // 持续消退 14 tick 归零并钳制在 0
        double fullDecay = 1.0;
        for (int t = 0; t < 14; t++) {
            fullDecay = GhostFuselageManager.stepStealthProgress(fullDecay, true, 0.075, 40, 0, 0.005);
        }
        equal(0.0, fullDecay);

        // 4. 等级成长对齐原版加算公式，但数值保持砍半（0.5%/级）：
        // 100 级：隐身速度 ×1.50，满隐身伤害加成 = 3.0 + 100 * 0.005 = 3.5（而非乘算 3.0 * 1.5 = 4.5）
        double lvl100Gain = GhostFuselageManager.stepStealthProgress(0.0, false, 0.075, 40, 100, 0.005);
        equal(0.025 * 1.5, lvl100Gain);
        equal(3.0, GhostFuselageManager.computeDamageBonus(1.0, 0, 3.0, 0.005));
        equal(3.5, GhostFuselageManager.computeDamageBonus(1.0, 100, 3.0, 0.005));
        equal(1.75, GhostFuselageManager.computeDamageBonus(0.5, 100, 3.0, 0.005));
    }

    private static void projectileSplash() {
        String set = "projectile_explosion_items";
        double base = MechanicValueDefs.defaultValueOf(set, "radius_base", -1);
        double scale = MechanicValueDefs.defaultValueOf(set, "radius_per_damage", -1);
        equal(0.15, MechanicValueDefs.defaultValueOf(set, "damage_fraction", -1));
        equal(2, SecondaryExplosionHandler.baseRadius(0, base, scale));
        equal(4, SecondaryExplosionHandler.baseRadius(16, base, scale));
        equal(7, SecondaryExplosionHandler.baseRadius(100, base, scale));
        equal(12, SecondaryExplosionHandler.baseRadius(400, base, scale));
    }

    private static void counterPulseNovaDrift() {
        // 1. 基础参数（原版 100 伤害按 1/100 换算为 1.0；基础冷却 3 秒 = 60 tick）
        equal(1.0, MechanicValueDefs.defaultValueOf("counter_pulse_items", "explosion_damage", 0));
        equal(60.0, MechanicValueDefs.defaultValueOf("counter_pulse_items", "cooldown", 0));
        equal(1.3, MechanicValueDefs.defaultValueOf("counter_pulse_items", "explosion_radius", 0));
        equal(1.0, CounterPulseBehavior.DAMAGE_TRIGGER_MULTIPLIER);

        // 2. 充能曲线精确对齐原版 inverseFunction(time, 3.2, 0.08, 0.75, 0.01)
        // t = 0s -> 0.75
        equal(0.75, CounterPulseBehavior.computeChargeMultiplier(0));
        // t = 3s (60 tick): 0.75 + 2.45 * (0.24 / 1.24) + 0.03
        equal(0.75 + 2.45 * (0.24 / 1.24) + 0.03, CounterPulseBehavior.computeChargeMultiplier(60));
        // t = 10s (200 tick): 0.75 + 2.45 * (0.8 / 1.8) + 0.10
        equal(0.75 + 2.45 * (0.8 / 1.8) + 0.10, CounterPulseBehavior.computeChargeMultiplier(200));
        // t = 30s (600 tick): 0.75 + 2.45 * (2.4 / 3.4) + 0.30
        equal(0.75 + 2.45 * (2.4 / 3.4) + 0.30, CounterPulseBehavior.computeChargeMultiplier(600));
        // t = 60s (1200 tick): 0.75 + 2.45 * (4.8 / 5.8) + 0.60
        equal(0.75 + 2.45 * (4.8 / 5.8) + 0.60, CounterPulseBehavior.computeChargeMultiplier(1200));

        // 3. 索敌半径倍率：charge >= 1 时对齐原版 mean(1, 1, charge) = (2 + charge)/3；charge < 1 时钳制不超过实际爆炸倍率
        equal(0.75, CounterPulseBehavior.computeDetectRadiusMultiplier(0.75));
        equal(1.0, CounterPulseBehavior.computeDetectRadiusMultiplier(1.0));
        equal((2.0 + 2.5) / 3.0, CounterPulseBehavior.computeDetectRadiusMultiplier(2.5));
    }

    private static void equal(double expected, double actual) {
        if (!(Math.abs(expected - actual) < 1e-6)) {
            throw new AssertionError("expected " + expected + ", got " + actual);
        }
    }
}
