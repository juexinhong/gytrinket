package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** 僚机集群力计算。 */
public final class BoidHelper {

    /** 邻居扫描半径（格） */
    private static final double NEIGHBOR_SCAN_RANGE = 8.0;

    private BoidHelper() {}

    /** 候选来自同一玩家的索敌快照。仍按各机当前位置与原 8 格查询框筛选邻居。 */
    public static Vec3 calculateBoidForce(Entity self, List<? extends LivingEntity> allies, BoidConfig config) {
        if (allies.isEmpty() || (allies.size() == 1 && allies.getFirst() == self)) return Vec3.ZERO;
        AABB box = new AABB(self.position(), self.position()).inflate(NEIGHBOR_SCAN_RANGE);
        Vec3 pos = self.position();
        Vec3 separationSum = Vec3.ZERO, center = Vec3.ZERO, velocities = Vec3.ZERO;
        int nearby = 0, cohesive = 0, aligned = 0;
        for (LivingEntity other : allies) {
            if (other == self || !other.isAlive() || !box.intersects(other.getBoundingBox())) continue;
            Vec3 diff = pos.subtract(other.position());
            double distance = diff.length();
            if (distance < config.getComfortRange() || distance < 0.001) {
                Vec3 contribution = BoidCalculator.separationContribution(diff, distance, config.getComfortRange());
                if (contribution != null) {
                    separationSum = separationSum.add(contribution);
                    nearby++;
                }
            }
            if (distance >= config.getComfortRange() && distance < config.getCohesionRange()) {
                center = center.add(other.position());
                cohesive++;
            }
            velocities = velocities.add(other.getDeltaMovement());
            aligned++;
        }
        if (aligned == 0) return Vec3.ZERO;
        Vec3 separation = BoidCalculator.finishSeparation(separationSum, nearby, config.getSeparationStrength());
        Vec3 cohesion = BoidCalculator.finishCohesion(pos, center, cohesive, config.getCohesionStrength());
        Vec3 alignment = BoidCalculator.finishAlignment(self.getDeltaMovement(), velocities, aligned, config.getAlignmentStrength());
        return separation.add(cohesion).add(alignment);
    }
}
