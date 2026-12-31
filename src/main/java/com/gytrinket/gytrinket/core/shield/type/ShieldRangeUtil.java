package com.gytrinket.gytrinket.core.shield.type;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;

/**
 * 增幅、虹吸、光环共用的圆柱范围检测工具：
 * - 水平截面：以锚点实体 (x, z) 为圆心、radius 为半径的精确圆
 * - 垂直高度：锚点实体身高的 1.5 倍，以脚底 (y) 为中心正负各一半，即 [y - 0.75 * h, y + 0.75 * h]
 */
final class ShieldRangeUtil {
    private static final double HEIGHT_MULTIPLIER = 1.5;

    private ShieldRangeUtil() {}

    static double halfHeight(LivingEntity center) {
        return center.getBbHeight() * (HEIGHT_MULTIPLIER * 0.5);
    }

    /** 用于实体粗筛的圆柱外接 AABB */
    static AABB cylinderBroadBox(LivingEntity center, double radius) {
        double r = Math.max(0.0, radius);
        double cx = center.getX();
        double cz = center.getZ();
        double feetY = center.getY();
        double halfH = halfHeight(center);
        return new AABB(cx - r, feetY - halfH, cz - r, cx + r, feetY + halfH, cz + r);
    }

    /** 精确判定目标碰撞箱是否与圆柱体相交（水平最短距离 <= radius 且垂直区间重叠） */
    static boolean intersectsCylinder(LivingEntity center, double radius, AABB targetBox) {
        if (radius <= 0.0) return false;
        double feetY = center.getY();
        double halfH = halfHeight(center);
        if (targetBox.maxY < feetY - halfH || targetBox.minY > feetY + halfH) {
            return false;
        }
        double cx = center.getX();
        double cz = center.getZ();
        double closestX = Mth.clamp(cx, targetBox.minX, targetBox.maxX);
        double closestZ = Mth.clamp(cz, targetBox.minZ, targetBox.maxZ);
        double dx = closestX - cx;
        double dz = closestZ - cz;
        return dx * dx + dz * dz <= radius * radius;
    }
}
