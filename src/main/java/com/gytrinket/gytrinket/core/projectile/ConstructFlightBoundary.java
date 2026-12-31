package com.gytrinket.gytrinket.core.projectile;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** 只查实体模拟范围，不请求区块或添加加载票。高速弹逐一检查途中穿过的区块。 */
public final class ConstructFlightBoundary {
    private ConstructFlightBoundary() {}

    /** 返回这一刻允许飞行的比例。1 表示完整路径可用，0 表示起点无效或已在边界。 */
    public static double limit(ServerLevel level, Vec3 start, Vec3 movement) {
        return limit(level, start, movement, null);
    }

    static boolean active(ServerLevel level, int x, int z, LongOpenHashSet cache) {
        long key = ChunkPos.asLong(x, z);
        if (cache != null && cache.contains(key)) return true;
        if (!level.isPositionEntityTicking(new BlockPos(x << 4, 0, z << 4))) return false;
        if (cache != null) cache.add(key);
        return true;
    }

    static double limit(ServerLevel level, Vec3 start, Vec3 movement, LongOpenHashSet cache) {
        double dx = movement.x, dz = movement.z;
        if (!Double.isFinite(dx) || !Double.isFinite(dz) || !Double.isFinite(movement.y)) return 0;
        int x = Mth.floor(start.x) >> 4, z = Mth.floor(start.z) >> 4;
        if (!active(level, x, z, cache)) return 0;
        int toX = Mth.floor(start.x + dx) >> 4, toZ = Mth.floor(start.z + dz) >> 4;
        if (x == toX && z == toZ) return 1;

        int sx = Integer.compare(toX, x), sz = Integer.compare(toZ, z);
        while (x != toX || z != toZ) {
            double tx = x == toX ? Double.POSITIVE_INFINITY : ((x << 4) + (sx > 0 ? 16 : 0) - start.x) / dx;
            double tz = z == toZ ? Double.POSITIVE_INFINITY : ((z << 4) + (sz > 0 ? 16 : 0) - start.z) / dz;
            if (tx <= tz) x += sx;
            if (tz <= tx) z += sz;
            if (!active(level, x, z, cache)) {
                // 退回极小距离，避免坐标舍入把实体移动到刚刚拒绝的区块。
                double back = 1.0E-7D / Math.max(1.0D, Math.max(Math.abs(dx), Math.abs(dz)));
                return Math.max(0.0D, Math.min(Math.nextDown(1.0D), Math.min(tx, tz) - back));
            }
        }
        return 1;
    }
}
