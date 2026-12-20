package com.gytrinket.gytrinket.core.entity.construct.drone;

import java.util.ArrayList;

public final class DroneLayoutRegression {
    public static void run() {
        // 原算法按 ID 排序、将指挥官分到两翼、普通成员优先补齐左翼。
        for (int count = 1; count <= 64; count++) {
            for (int commanders = 0; commanders <= count; commanders++) {
                var left = new ArrayList<Integer>();
                var right = new ArrayList<Integer>();
                for (int i = 0; i < commanders; i++) (i % 2 == 0 ? left : right).add(i);
                for (int i = commanders; i < count; i++) (left.size() < (count + 1) / 2 ? left : right).add(i);
                left.addAll(right);
                for (int slot = 0; slot < count; slot++) {
                    if (DroneLayout.formationIndex(left.get(slot), count, commanders) != slot) {
                        throw new AssertionError("Drone order changed for " + count + " drones, " + commanders + " commanders");
                    }
                }
            }
        }
    }
}
