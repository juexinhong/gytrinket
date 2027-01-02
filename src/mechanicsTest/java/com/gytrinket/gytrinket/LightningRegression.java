package com.gytrinket.gytrinket;

import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.LightningSegment;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.LightningRenderData;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class LightningRegression {
    public static void main(String[] args) {
        run();
    }

    static void run() {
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
        equal(15.0, ElectricDischargeManager.computeRof60(4.0));
        equal(60.0, ElectricDischargeManager.computeRof60(1.0));
        equal(0.45, ElectricDischargeManager.computeShieldSelfDamage(4.0));
        equal(1.125, ElectricDischargeManager.computeShieldSelfDamage(1.6));
        equal(1.80, ElectricDischargeManager.computeShieldSelfDamage(1.0));
        equal((0.85 + 0.5125 * 60.0) * 3.0 / 100.0 * 15.0,
                ElectricDischargeManager.computeContactBurnCharge(1.0, 1.0, 1.0));
        double fastLen = ElectricDischargeManager.computeLightningLength(4.0, 1.0, 0.5);
        double slowLen = ElectricDischargeManager.computeLightningLength(1.0, 1.0, 0.5);
        com.gytrinket.shared.combat.DischargeRangeRegression.run();
        // The same 12-step budget reaches the cutoff at step 10 only at base radius.
        equal(13.65179658354828, ElectricDischargeManager.computeLightningLength(1.6, 1.0, 0.5));
        equal(21.87069079742045, ElectricDischargeManager.computeLightningLength(1.6, 1.5, 0.5));
        equal(29.16092106322727, ElectricDischargeManager.computeLightningLength(1.6, 2.0, 0.5));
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
        var shortBolt = ElectricDischargeManager.generateFractalLightningWithTargets(
                start, new Vec3(0, 0, 1), List.of(t1), 4.9, new java.util.Random(77L), new java.util.HashSet<>());
        if (shortBolt.stream().noneMatch(s -> s.end().distanceTo(start.add(0, 0, 4.9)) < 1e-6)) {
            throw new AssertionError("first target must respect the length budget");
        }

        // An overlapping neighbour can skip the first leg. The next leg must still start inside the hit target.
        var overlap = ElectricDischargeManager.generateFractalLightningWithTargets(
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

    private static void equal(double expected, double actual) {
        if (Math.abs(expected - actual) > 1e-6) throw new AssertionError(expected + " != " + actual);
    }
}
