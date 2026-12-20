package com.gytrinket.gytrinket.core.entity.construct.swarm;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 电弧命中的几何判定。候选碰撞箱较多，直接使用标量，避免每次构造中心点和单位向量。 */
public final class SwarmArc {
    private static final double FACING_COS = Math.cos(Math.toRadians(20.0));

    private SwarmArc() {}

    public static boolean inRange(Vec3 origin, AABB box, double range) {
        double radius = range + (int) box.getXsize();
        return origin.distanceToSqr((box.minX + box.maxX) * 0.5, box.minY + box.getYsize() * 0.7,
                (box.minZ + box.maxZ) * 0.5) <= radius * radius;
    }

    /** 贴脸、瞄准点在 20° 锥内、或视线投影落在碰撞箱的角度容差内。look 为单位向量。 */
    public static boolean isFacing(Vec3 origin, Vec3 look, AABB box, double aimX, double aimY, double aimZ) {
        if (origin.x >= box.minX - 0.35 && origin.x < box.maxX + 0.35
                && origin.y >= box.minY - 0.35 && origin.y < box.maxY + 0.35
                && origin.z >= box.minZ - 0.35 && origin.z < box.maxZ + 0.35) return true;
        if (inCone(look, aimX - origin.x, aimY - origin.y, aimZ - origin.z)) return true;

        double distance = Math.max(0, ((box.minX + box.maxX) * 0.5 - origin.x) * look.x
                + ((box.minY + box.maxY) * 0.5 - origin.y) * look.y
                + ((box.minZ + box.maxZ) * 0.5 - origin.z) * look.z);
        return inCone(look,
                Mth.clamp(origin.x + look.x * distance, box.minX, box.maxX) - origin.x,
                Mth.clamp(origin.y + look.y * distance, box.minY, box.maxY) - origin.y,
                Mth.clamp(origin.z + look.z * distance, box.minZ, box.maxZ) - origin.z);
    }

    private static boolean inCone(Vec3 look, double x, double y, double z) {
        double lengthSq = x * x + y * y + z * z;
        double dot = look.x * x + look.y * y + look.z * z;
        return lengthSq <= 1.0E-6 || (dot >= 0 && dot * dot >= FACING_COS * FACING_COS * lengthSq);
    }
}
