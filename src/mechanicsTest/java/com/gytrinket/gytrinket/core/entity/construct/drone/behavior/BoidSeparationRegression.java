package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmFlight;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public final class BoidSeparationRegression {
    public static void run() {
        Random random = new Random(83);
        for (int count : new int[]{0, 1, 2, 31, 32, 35, 63, 64, 65, 100, 128, 129, 255, 256, 257, 512, 513, 1024, 65, 8}) {
            List<Vec3> positions = new ArrayList<>();
            Vec3[] slots = new Vec3[count];
            for (int i = 0; i < count; i++) {
                // 让跨 64 位边界的成员重叠，同时覆盖负坐标和循环桶边界。
                positions.add(switch (i % 64) {
                    case 0, 63 -> Vec3.ZERO;
                    case 1 -> new Vec3(-0.01, 0, -0.01);
                    case 2 -> new Vec3(16, 0, -16);
                    default -> new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
                });
                slots[i] = new Vec3(Math.cos(i), 0, Math.sin(i));
            }
            for (double range : new double[]{0.95, 1.0, 1.5, 2.5}) {
                check(positions, slots, range);
            }
        }
        denseSeparation();
        nestedSeparation();
        independentSnapshots();
    }

    private static void denseSeparation() {
        for (int count : new int[]{63, 64, 65, 300, 513, 100}) {
            List<Vec3> positions = new ArrayList<>(count);
            Vec3[] slots = new Vec3[count];
            Vec3 origin = new Vec3(29_900_000.5, 64, -29_900_000.5);
            for (int i = 0; i < count; i++) {
                // 同一编队含重叠、接近重叠阈值的成员、边缘与距离较远的成员。
                positions.add(switch (i % 16) {
                    case 0, 1, 2 -> origin;
                    case 3 -> origin.add(0, 0.000099, 0);
                    case 4 -> origin.add(0, 0.000101, 0);
                    case 5 -> origin.add(1.5, 0, 0);
                    case 6 -> origin.add(0, 4, 0);
                    default -> origin.add(0.25 * Math.cos(i), 0.01 * (i % 9), 0.25 * Math.sin(i));
                });
                slots[i] = i % 16 < 2 ? Vec3.ZERO : new Vec3(Math.cos(i), 0, Math.sin(i));
            }
            check(positions, slots, 0.95);
            check(positions, slots, 1.5);
        }
    }

    private static void check(List<Vec3> positions, Vec3[] slots, double range) {
        Vec3[] actual = BoidCalculator.groupSeparation(positions, slots, range);
        for (int i = 0; i < positions.size(); i++) {
            if (!actual[i].equals(reference(positions, slots, range, i))) {
                throw new AssertionError("Separation mismatch at " + i + "/" + positions.size() + " range " + range);
            }
        }
    }

    private static void nestedSeparation() {
        // 外层已写入若干桶时计算另一组，确保不会覆盖外层的碰撞候选或累加值。
        List<Vec3> positions = new ArrayList<>() {
            private boolean nested;

            @Override
            public Vec3 get(int index) {
                if (!nested && index == 34) {
                    nested = true;
                    SwarmFlight.plan(Collections.nCopies(33, Vec3.ZERO));
                }
                return super.get(index);
            }
        };
        for (int i = 0; i < 65; i++) positions.add(new Vec3(i * 0.25, 0, 0));
        Vec3[] slots = positions.toArray(Vec3[]::new);
        Vec3[] actual = BoidCalculator.groupSeparation(positions, slots, 0.95);
        for (int i = 0; i < actual.length; i++) {
            if (!actual[i].equals(reference(positions, slots, 0.95, i))) throw new AssertionError("Nested call at " + i);
        }
    }

    private static void independentSnapshots() {
        var formation = new SwarmFlight.Formation(2);
        var spread = List.of(Vec3.ZERO, new Vec3(2, 0, 0));
        var first = formation.update(spread);
        var close = formation.update(List.of(Vec3.ZERO, Vec3.ZERO));
        var next = formation.update(spread);
        if (close[0].separation().equals(Vec3.ZERO) || !first[0].separation().equals(Vec3.ZERO)
                || first == next || !Arrays.equals(first, next)) {
            throw new AssertionError("Swarm snapshot overwritten across ticks");
        }
    }

    private static Vec3 reference(List<Vec3> positions, Vec3[] slots, double range, int i) {
        Vec3 force = Vec3.ZERO;
        for (int j = 0; j < positions.size(); j++) {
            if (i == j) continue;
            Vec3 delta = positions.get(i).subtract(positions.get(j));
            if (delta.lengthSqr() >= range * range) continue;
            double weight = 1 - delta.length() / range;
            if (delta.length() < 1.0E-4) delta = slots[i].subtract(slots[j]);
            if (delta.length() >= 1.0E-4) force = force.add(delta.scale(weight * weight / delta.length()));
        }
        return force.lengthSqr() > 1 ? force.scale(1 / force.length()) : force;
    }
}
