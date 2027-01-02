package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.List;

/**
 * Boid鸟群算法计算器
 * <p>
 * 提供三大核心力：
 * - 分离（Separation）：远离过近的邻居，避免碰撞和死锁
 * - 聚合（Cohesion）：向邻居群中心靠拢，保持编队紧凑
 * - 对齐（Alignment）：匹配邻居的平均速度方向，统一运动方向
 * <p>
 * 每种力返回一个Vec3向量，调用方按权重叠加后应用到无人机运动。
 */
public final class BoidCalculator {

    private BoidCalculator() {}

    // 仅复用数值工作区，不留实体、位置或结果快照。每线程最多保留约 38 KiB。
    private static final ThreadLocal<Scratch> SCRATCH = new ThreadLocal<>();
    private static final class Scratch {
        final double[] x, y, z;
        final long[] bins;
        DenseBuffers dense;
        boolean busy;

        Scratch(int size) {
            x = new double[size];
            y = new double[size];
            z = new double[size];
            bins = new long[size < 32 ? 0 : 96 * ((size + 63) >>> 6)];
        }

        static Scratch acquire(int count) {
            Scratch work = SCRATCH.get();
            if (count > 512 || (work != null && work.busy)) return new Scratch(count);
            if (work == null || work.x.length < count) {
                work = new Scratch(Integer.highestOneBit(count - 1) << 1);
                SCRATCH.set(work);
            }
            work.busy = true;
            return work;
        }
    }

    /**
     * 为全组计算近邻避让，每对构造体只比较一次。完全重叠时沿它们各自的编队位置分开。
     */
    public static Vec3[] groupSeparation(List<Vec3> positions, Vec3[] slots, double range) {
        int count = positions.size();
        if (count < 2) return count == 0 ? new Vec3[0] : new Vec3[]{Vec3.ZERO};
        Scratch work = Scratch.acquire(count);
        try {
            return groupSeparation(positions, slots, range, work);
        } finally {
            work.busy = false;
        }
    }

    private static Vec3[] groupSeparation(List<Vec3> positions, Vec3[] slots, double range, Scratch work) {
        int count = positions.size();
        double rangeSquared = range * range;

        if (count < 32 || range <= 0) {
            for (int j = 0; j < count; j++) {
                Vec3 p = positions.get(j);
                work.x[j] = work.y[j] = work.z[j] = 0.0D;
                for (int i = 0; i < j; i++) {
                    separatePair(positions.get(i), p, slots, i, j, range, rangeSquared, work);
                }
            }
        } else if (count >= 64 && isDense(positions, rangeSquared)) {
            separateDense(positions, slots, range, work);
        } else {
            separateNearby(positions, slots, range, work);
        }

        Vec3[] separation = new Vec3[count];
        for (int i = 0; i < count; i++) {
            double x = work.x[i], y = work.y[i], z = work.z[i];
            if (x == 0 && y == 0 && z == 0) {
                separation[i] = Vec3.ZERO;
                continue;
            }
            double squared = x * x + y * y + z * z;
            if (squared > 1.0D) {
                double scale = 1.0D / Math.sqrt(squared);
                x *= scale;
                y *= scale;
                z *= scale;
            }
            separation[i] = new Vec3(x, y, z);
        }
        return separation;
    }

    // 大群体聚在一起时，位集几乎无法排除候选。均匀抽取 16 对只用于选择遍历方式，
    // 两条路径都按编号从小到大累加，每一对仍按原始距离平方判断是否参与避让。
    private static boolean isDense(List<Vec3> positions, double rangeSquared) {
        int count = positions.size();
        int stride = count / 32;
        int hits = 0;
        for (int k = 0; k < 16; k++) {
            int i = stride * k + stride / 2;
            if (positions.get(i).distanceToSqr(positions.get(count - 1 - i)) < rangeSquared) hits++;
        }
        return hits >= 9;
    }

    private static final class DenseBuffers {
        final double[] px, py, pz, squared, lengths;

        DenseBuffers(int size) {
            px = new double[size];
            py = new double[size];
            pz = new double[size];
            squared = new double[size];
            lengths = new double[size];
        }
    }

    private static void separateDense(List<Vec3> positions, Vec3[] slots, double range, Scratch work) {
        if (work.dense == null) work.dense = new DenseBuffers(work.x.length);
        double[] px = work.dense.px, py = work.dense.py, pz = work.dense.pz;
        double[] squared = work.dense.squared, lengths = work.dense.lengths;
        double[] x = work.x, y = work.y, z = work.z;
        double rangeSquared = range * range;
        int count = positions.size();
        for (int j = 0; j < count; j++) {
            Vec3 p = positions.get(j);
            px[j] = p.x;
            py[j] = p.y;
            pz[j] = p.z;
            // 连续计算距离，避免在同一个循环内穿插分支和有顺序依赖的累加。
            for (int i = 0; i < j; i++) {
                double dx = px[i] - p.x, dy = py[i] - p.y, dz = pz[i] - p.z;
                squared[i] = dx * dx + dy * dy + dz * dz;
                lengths[i] = Math.sqrt(squared[i]);
            }
            double sx = 0, sy = 0, sz = 0;
            for (int i = 0; i < j; i++) {
                if (squared[i] >= rangeSquared) continue;
                double dx = px[i] - p.x, dy = py[i] - p.y, dz = pz[i] - p.z;
                double distance = lengths[i];
                double weight = 1.0D - distance / range;
                if (distance < 1.0E-4D) {
                    dx = slots[i].x - slots[j].x;
                    dy = slots[i].y - slots[j].y;
                    dz = slots[i].z - slots[j].z;
                    distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (distance < 1.0E-4D) continue;
                }
                double scale = weight * weight / distance;
                x[i] += dx * scale;
                y[i] += dy * scale;
                z[i] += dz * scale;
                sx -= dx * scale;
                sy -= dy * scale;
                sz -= dz * scale;
            }
            x[j] = sx;
            y[j] = sy;
            z[j] = sz;
        }
    }

    // 每轴用 32 个循环桶。先查后写，桶内只有编号小于 j 的成员。
    // 每个成员先按序与先前的成员比较，再按序参与后续计算，逐项浮点累加顺序不变。
    private static void separateNearby(List<Vec3> positions, Vec3[] slots, double range, Scratch work) {
        int count = positions.size();
        int words = (count + 63) >>> 6;
        int radius = count >= 256 ? 4 : 1;
        // 给世界边界附近的浮点取整留出余量，只扩大候选，不改变实际判定。
        double scale = radius / (range + 1.0E-7D);
        double rangeSquared = range * range;
        long[] bins = work.bins;
        Arrays.fill(bins, 0, 96 * words, 0L);
        for (int j = 0; j < count; j++) {
            Vec3 p = positions.get(j);
            work.x[j] = work.y[j] = work.z[j] = 0.0D;
            int bx = (int) Math.floor(p.x * scale);
            int by = (int) Math.floor(p.y * scale);
            int bz = (int) Math.floor(p.z * scale);
            int at = j >>> 6;
            for (int word = 0; word <= at; word++) {
                long candidates = bins[(bx & 31) * words + word]
                        & bins[(32 + (by & 31)) * words + word]
                        & bins[(64 + (bz & 31)) * words + word];
                while (candidates != 0) {
                    int i = (word << 6) + Long.numberOfTrailingZeros(candidates);
                    candidates &= candidates - 1;
                    separatePair(positions.get(i), p, slots, i, j, range, rangeSquared, work);
                }
            }
            long bit = 1L << j;
            for (int k = -radius; k <= radius; k++) {
                bins[((bx + k) & 31) * words + at] |= bit;
                bins[(32 + ((by + k) & 31)) * words + at] |= bit;
                bins[(64 + ((bz + k) & 31)) * words + at] |= bit;
            }
        }
    }

    private static void separatePair(Vec3 position, Vec3 other, Vec3[] slots, int i, int j, double range,
                                     double rangeSquared, Scratch work) {
        double dx = position.x - other.x;
        double dy = position.y - other.y;
        double dz = position.z - other.z;
        double distanceSquared = dx * dx + dy * dy + dz * dz;
        if (distanceSquared >= rangeSquared) {
            return;
        }

        double distance = Math.sqrt(distanceSquared);
        double weight = 1.0D - distance / range;
        if (distance < 1.0E-4D) {
            dx = slots[i].x - slots[j].x;
            dy = slots[i].y - slots[j].y;
            dz = slots[i].z - slots[j].z;
            distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (distance < 1.0E-4D) {
                return;
            }
        }
        double scale = weight * weight / distance;
        work.x[i] += dx * scale;
        work.y[i] += dy * scale;
        work.z[i] += dz * scale;
        work.x[j] -= dx * scale;
        work.y[j] -= dy * scale;
        work.z[j] -= dz * scale;
    }

    /**
     * 计算分离力（带舒适区）
     * <p>
     * 距离 < comfortRange：产生分离力，力度与距离成反比（越近越强）
     * 距离 comfortRange ~ range：舒适区，不产生力（避免抖动）
     * 距离 > range：不产生力
     *
     * @param dronePos      当前无人机位置
     * @param neighbors     邻居无人机位置列表
     * @param comfortRange  舒适区内边界（小于此距离才产生分离力）
     * @param range         分离检测外边界
     * @param strength      分离力强度
     * @return 分离力向量
     */
    public static Vec3 separation(Vec3 dronePos, List<Vec3> neighbors, double comfortRange, double range, double strength) {
        if (neighbors.isEmpty()) return Vec3.ZERO;

        Vec3 separationForce = Vec3.ZERO;
        int count = 0;

        for (Vec3 neighborPos : neighbors) {
            Vec3 diff = dronePos.subtract(neighborPos);
            double dist = diff.length();
            if (dist < comfortRange || dist < 0.001) {
                Vec3 contribution = separationContribution(diff, dist, comfortRange);
                if (contribution == null) continue;
                separationForce = separationForce.add(contribution);
                count++;
            }
        }
        return finishSeparation(separationForce, count, strength);
    }

    static Vec3 separationContribution(Vec3 diff, double dist, double comfortRange) {
        if (dist < 0.001) {
            // 完全重叠时仍以原来的随机方向打破对称。
            diff = new Vec3(Math.random() - 0.5, 0, Math.random() - 0.5).normalize().scale(comfortRange * 0.5);
            dist = diff.length();
        }
        if (dist >= comfortRange) return null;
        return diff.normalize().scale(1.0 - dist / comfortRange);
    }

    static Vec3 finishSeparation(Vec3 separationForce, int count, double strength) {
        if (count == 0) return Vec3.ZERO;

        separationForce = separationForce.scale(1.0 / count);
        double magnitude = separationForce.length();
        if (magnitude > 0.001) {
            separationForce = separationForce.normalize().scale(strength);
        }

        return separationForce;
    }

    /**
     * 计算分离力（无舒适区，兼容旧调用）
     */
    public static Vec3 separation(Vec3 dronePos, List<Vec3> neighbors, double range, double strength) {
        return separation(dronePos, neighbors, range, range, strength);
    }

    /**
     * 计算聚合力（带舒适区）
     * <p>
     * 距离 < comfortRange：不产生聚合力（避免与分离力冲突导致振荡）
     * 距离 comfortRange ~ range：产生聚合力，向群中心靠拢
     * 距离 > range：不产生聚合力
     *
     * @param dronePos      当前无人机位置
     * @param neighbors     邻居无人机位置列表
     * @param comfortRange  舒适区内边界（小于此距离不产生聚合力）
     * @param range         聚合检测外边界
     * @param strength      聚合力强度
     * @return 聚合力向量
     */
    public static Vec3 cohesion(Vec3 dronePos, List<Vec3> neighbors, double comfortRange, double range, double strength) {
        if (neighbors.isEmpty()) return Vec3.ZERO;

        Vec3 center = Vec3.ZERO;
        int count = 0;

        for (Vec3 neighborPos : neighbors) {
            double dist = dronePos.distanceTo(neighborPos);
            if (dist >= comfortRange && dist < range) {
                center = center.add(neighborPos);
                count++;
            }
        }

        return finishCohesion(dronePos, center, count, strength);
    }

    static Vec3 finishCohesion(Vec3 dronePos, Vec3 center, int count, double strength) {
        if (count == 0) return Vec3.ZERO;

        center = center.scale(1.0 / count);
        Vec3 toCenter = center.subtract(dronePos);

        double dist = toCenter.length();
        if (dist < 0.001) return Vec3.ZERO;

        return toCenter.normalize().scale(strength);
    }

    /**
     * 计算聚合力（无舒适区，兼容旧调用）
     */
    public static Vec3 cohesion(Vec3 dronePos, List<Vec3> neighbors, double range, double strength) {
        return cohesion(dronePos, neighbors, 0, range, strength);
    }

    /**
     * 计算对齐力
     * <p>
     * 产生一个匹配邻居平均运动方向的力，使无人机与群体运动方向一致。
     *
     * @param droneVelocity  当前无人机速度
     * @param neighborVelocities 邻居无人机速度列表
     * @param range          对齐检测范围（这里用距离过滤，由调用方预过滤）
     * @param strength       对齐力强度
     * @return 对齐力向量
     */
    public static Vec3 alignment(Vec3 droneVelocity, List<Vec3> neighborVelocities, double range, double strength) {
        if (neighborVelocities.isEmpty()) return Vec3.ZERO;

        Vec3 avgVelocity = Vec3.ZERO;
        int count = 0;

        for (Vec3 vel : neighborVelocities) {
            avgVelocity = avgVelocity.add(vel);
            count++;
        }

        return finishAlignment(droneVelocity, avgVelocity, count, strength);
    }

    static Vec3 finishAlignment(Vec3 droneVelocity, Vec3 avgVelocity, int count, double strength) {
        if (count == 0) return Vec3.ZERO;

        avgVelocity = avgVelocity.scale(1.0 / count);
        Vec3 steering = avgVelocity.subtract(droneVelocity);

        double magnitude = steering.length();
        if (magnitude > strength) {
            steering = steering.normalize().scale(strength);
        }

        return steering;
    }

    /**
     * 计算目标吸引力
     * <p>
     * 产生一个指向目标位置的力，力度与距离成正比（越远越强，有上限）。
     *
     * @param dronePos   当前无人机位置
     * @param targetPos  目标位置
     * @param strength   吸引力强度
     * @param maxForce   最大力上限
     * @return 目标吸引力向量
     */
    public static Vec3 seek(Vec3 dronePos, Vec3 targetPos, double strength, double maxForce) {
        Vec3 toTarget = targetPos.subtract(dronePos);
        double dist = toTarget.length();
        if (dist < 0.001) return Vec3.ZERO;

        Vec3 desired = toTarget.normalize().scale(strength);
        double magnitude = desired.length();
        if (magnitude > maxForce) {
            desired = desired.normalize().scale(maxForce);
        }

        return desired;
    }

    /**
     * 计算到达力（Arrive）
     * <p>
     * 与seek类似，但在接近目标时自动减速，避免过冲震荡。
     *
     * @param dronePos    当前无人机位置
     * @param targetPos   目标位置
     * @param maxSpeed    最大速度
     * @param slowRadius  开始减速的半径
     * @return 到达力向量
     */
    public static Vec3 arrive(Vec3 dronePos, Vec3 targetPos, double maxSpeed, double slowRadius) {
        Vec3 toTarget = targetPos.subtract(dronePos);
        double dist = toTarget.length();
        if (dist < 0.001) return Vec3.ZERO;

        double speed = maxSpeed;
        if (dist < slowRadius) {
            speed = maxSpeed * (dist / slowRadius);
        }

        return toTarget.normalize().scale(speed);
    }
}
