package com.gytrinket.gytrinket.core.shield;

import net.minecraft.world.phys.Vec3;

/** Shared unit-sphere layout for impact, idle, break and the preview scene. */
public final class ShieldRingLayout {
    public static final int POINT_COUNT = 19;
    private static final double[][] NORMAL_OFFSET = new double[3][6];
    private static final double[][] TANGENT_OFFSET = new double[3][6];

    static {
        for (int ring = 0; ring < 3; ring++) {
            // Axial hex grid: six neighbours, six intervening second-ring cells, six outer corners.
            double distance = 0.255 * (ring == 0 ? 1 : ring == 1 ? Math.sqrt(3) : 2);
            double radius = Math.tan(distance);
            for (int corner = 0; corner < 6; corner++) {
                double angle = corner * Math.PI / 3 + (ring == 1 ? Math.PI / 6 : 0);
                NORMAL_OFFSET[ring][corner] = radius * Math.cos(angle);
                TANGENT_OFFSET[ring][corner] = radius * Math.sin(angle);
            }
        }
    }

    @FunctionalInterface
    public interface PointConsumer {
        void accept(Vec3 direction, int delay);
    }

    private ShieldRingLayout() {}

    /** Carry the same horizontal hex edge normal from the centre of the patch to a cell. */
    public static Vec3 cellRight(Vec3 impact, Vec3 cell) {
        Vec3 axis = unit(impact);
        Vec3 right = patchRight(axis);
        Vec3 outward = unit(cell);
        double denominator = 1.0 + axis.dot(outward);
        if (denominator < 1e-8) return patchRight(outward);
        return right.subtract(axis.add(outward).scale(right.dot(outward) / denominator)).normalize();
    }

    private static Vec3 unit(Vec3 v) {
        return v.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0) : v.normalize();
    }

    private static Vec3 patchRight(Vec3 axis) {
        // 精确水平切向量（与世界 +Y 及球面法线 axis 同时垂直）：
        // 在任意仰角（包括无限接近南北极）与任意方位角下始终保持 right.y == 0，
        // 以水平面方向为 0° 基准实现全局 0° 旋转偏移；同时配合 cellRight() 的测地线平行移动，
        // 保证整簇 19 颗粒子即使跨越极点依然无缝拼合为完整六边形蜂巢。
        double horiz = Math.hypot(axis.x, axis.z);
        if (horiz < 1e-6) {
            return new Vec3(-1.0, 0.0, 0.0);
        }
        return new Vec3(-axis.z / horiz, 0.0, axis.x / horiz);
    }

    public static void visit(Vec3 direction, boolean inward, boolean stagger, PointConsumer sink) {
        Vec3 axis = unit(direction);
        Vec3 normal = patchRight(axis);
        Vec3 tangent = axis.cross(normal);
        if (!inward) sink.accept(axis, 0);
        for (int step = 0; step < 3; step++) {
            int ring = inward ? 2 - step : step;
            int delay = stagger ? 2 * (step + 1) : (step == 0 ? 2 : 4);
            for (int corner = 0; corner < 6; corner++) {
                double a = NORMAL_OFFSET[ring][corner], b = TANGENT_OFFSET[ring][corner];
                Vec3 dir = new Vec3(axis.x + a * normal.x + b * tangent.x,
                        axis.y + a * normal.y + b * tangent.y, axis.z + a * normal.z + b * tangent.z);
                sink.accept(dir.normalize(), delay);
            }
        }
        if (inward) sink.accept(axis, 6);
    }
}
