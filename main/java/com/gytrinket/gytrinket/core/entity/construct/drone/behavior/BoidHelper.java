package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** 僚机集群力计算。 */
public final class BoidHelper {

    /** 邻居扫描半径（格） */
    private static final double NEIGHBOR_SCAN_RANGE = 8.0;

    private BoidHelper() {}

    /**
     * 普通队伍保持原遍历。大队伍按局部密度轮换代表，稀疏侧翼始终逐机处理。
     * 每段保留实际数量和替补，只用于运动力，索敌、射击和碰撞仍逐机处理。
     */
    public static final class Neighbors {
        private final List<? extends LivingEntity> members;
        private final int[] weights;
        private final LivingEntity[] alternate;
        private final IdentityHashMap<Entity, Integer> group;

        private Neighbors(List<? extends LivingEntity> members, int[] weights, LivingEntity[] alternate,
                          IdentityHashMap<Entity, Integer> group) {
            this.members = members;
            this.weights = weights;
            this.alternate = alternate;
            this.group = group;
        }

        public static Neighbors prepare(List<? extends LivingEntity> allies, long tick) {
            if (allies.size() < 192) return new Neighbors(allies, null, null, null);
            // 512 架以上绕飞会把机群摊开，改用半格单元（仍只有舒适距离的四分之一）。
            // 对单元独立限额，防止密集主体挤掉少数远端邻居。
            boolean large = allies.size() >= 512;
            int scale = large ? 2 : 4;
            int perCell = large ? 8 : 32;
            var cells = new Long2ObjectOpenHashMap<List<LivingEntity>>();
            int count = 0;
            for (LivingEntity ally : allies) {
                Vec3 p = ally.position();
                long key = BlockPos.asLong((int) Math.floor(p.x * scale), (int) Math.floor(p.y * scale), (int) Math.floor(p.z * scale));
                List<LivingEntity> cell = cells.get(key);
                if (cell == null) {
                    cell = new ArrayList<>();
                    cells.put(key, cell);
                }
                if (cell.size() < perCell) count++;
                cell.add(ally);
            }
            if (count == allies.size()) return new Neighbors(allies, null, null, null);

            List<LivingEntity> sampled = new ArrayList<>(count);
            int[] weights = new int[count];
            LivingEntity[] alternate = new LivingEntity[count];
            var group = new IdentityHashMap<Entity, Integer>(allies.size());
            for (var cell : cells.values()) {
                int size = cell.size();
                int groups = Math.min(size, perCell);
                for (int j = 0; j < groups; j++) {
                    int first = j * size / groups;
                    int end = (j + 1) * size / groups;
                    int slot = sampled.size();
                    int pick = first + Math.floorMod(tick + j, end - first);
                    sampled.add(cell.get(pick));
                    weights[slot] = end - first;
                    if (end - first > 1) {
                        alternate[slot] = cell.get(pick + 1 < end ? pick + 1 : first);
                        for (int k = first; k < end; k++) group.put(cell.get(k), slot);
                    }
                }
            }
            return new Neighbors(sampled, weights, alternate, group);
        }
    }

    public static Vec3 calculateBoidForce(Entity self, List<? extends LivingEntity> allies, BoidConfig config) {
        return calculateBoidForce(self, new Neighbors(allies, null, null, null), config);
    }

    public static Vec3 calculateBoidForce(Entity self, Neighbors neighbors, BoidConfig config) {
        var allies = neighbors.members;
        int own = neighbors.group == null ? -1 : neighbors.group.getOrDefault(self, -1);
        if (allies.isEmpty() || (allies.size() == 1 && allies.getFirst() == self)) return Vec3.ZERO;
        AABB box = new AABB(self.position(), self.position()).inflate(NEIGHBOR_SCAN_RANGE);
        Vec3 pos = self.position();
        // 每次使用当前坐标、速度和碰撞箱，避免每对邻居生成临时向量。
        double sx = 0, sy = 0, sz = 0, cx = 0, cy = 0, cz = 0, vx = 0, vy = 0, vz = 0;
        int nearby = 0, cohesive = 0, aligned = 0;
        double comfort = config.getComfortRange();
        double comfortSq = comfort * comfort;
        double reach = config.getCohesionRange();
        double reachSq = reach * reach;
        for (int i = 0; i < allies.size(); i++) {
            LivingEntity other = allies.get(i);
            int weight = 1;
            if (neighbors.weights != null) {
                weight = neighbors.weights[i] - (i == own ? 1 : 0);
                if (neighbors.alternate[i] != null && (other == self || !other.isAlive())) {
                    other = neighbors.alternate[i];
                }
            }
            if (other == self || !other.isAlive() || !box.intersects(other.getBoundingBox())) continue;
            Vec3 p = other.position();
            double dx = pos.x - p.x, dy = pos.y - p.y, dz = pos.z - p.z;
            double squared = dx * dx + dy * dy + dz * dz;
            if (squared < 1.0E-6) {
                // 同位时仍随机向水平方向脱离，保留原来归一化后半强度的分离力。
                ThreadLocalRandom random = ThreadLocalRandom.current();
                double rx = random.nextDouble() - 0.5, rz = random.nextDouble() - 0.5;
                double length = Math.sqrt(rx * rx + rz * rz);
                if (comfort > 0) {
                    if (length >= 1.0E-4 && comfort >= 2.0E-4) {
                        // 独立随机方向求和的均方根与数量的平方根成正比。
                        double factor = 0.5 * Math.sqrt(weight) / length;
                        sx += rx * factor;
                        sz += rz * factor;
                    }
                    nearby += weight;
                }
            } else if (squared < comfortSq && comfort > 0) {
                double distance = Math.sqrt(squared);
                double strength = (1.0 - distance / comfort) * weight;
                sx += dx / distance * strength;
                sy += dy / distance * strength;
                sz += dz / distance * strength;
                nearby += weight;
            }
            if ((squared >= comfortSq || comfort <= 0) && squared < reachSq && reach > 0) {
                cx += p.x * weight;
                cy += p.y * weight;
                cz += p.z * weight;
                cohesive += weight;
            }
            Vec3 velocity = other.getDeltaMovement();
            vx += velocity.x * weight;
            vy += velocity.y * weight;
            vz += velocity.z * weight;
            aligned += weight;
        }
        if (aligned == 0) return Vec3.ZERO;
        Vec3 separation = BoidCalculator.finishSeparation(new Vec3(sx, sy, sz), nearby, config.getSeparationStrength());
        Vec3 cohesion = BoidCalculator.finishCohesion(pos, new Vec3(cx, cy, cz), cohesive, config.getCohesionStrength());
        Vec3 alignment = BoidCalculator.finishAlignment(self.getDeltaMovement(), new Vec3(vx, vy, vz), aligned, config.getAlignmentStrength());
        return separation.add(cohesion).add(alignment);
    }
}
