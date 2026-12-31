package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class BoidSeparationRegression {
    public static void run() {
        Random random = new Random(83);
        for (int count : new int[]{0, 1, 31, 32, 35, 63, 64, 65, 100, 128, 129, 255, 256, 257, 513, 1024}) {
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
                Vec3[] actual = BoidCalculator.groupSeparation(positions, slots, range);
                for (int i = 0; i < count; i++) {
                    if (!actual[i].equals(reference(positions, slots, range, i))) {
                        throw new AssertionError("Separation mismatch at " + i + "/" + count + " range " + range);
                    }
                }
            }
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
