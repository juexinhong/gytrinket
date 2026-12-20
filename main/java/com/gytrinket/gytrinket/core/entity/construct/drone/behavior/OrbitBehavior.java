package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayParams;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 环绕行为
 * <p>
 * 基础环绕行为，匹配标签：array + orbit
 */
public class OrbitBehavior implements IDroneBehavior {
    /** 环绕半径（格） */
    private static final float ORBIT_RADIUS = 3.0f;

    /** 垂直偏移（格，玩家上方） */
    private static final float VERTICAL_OFFSET = 1.7f;

    /** 角速度（弧度/秒） */
    private static final float ANGULAR_VELOCITY = 0.2f;

    @Override
    public Set<String> getRequiredTags() {
        return Set.of(DroneArrayType.Tags.ARRAY, DroneArrayType.Tags.ORBIT);
    }

    @Override
    public Vec3 updatePosition(Entity drone, LivingEntity owner, float orbitAngle, float deltaTime) {
        if (!(drone instanceof DroneConstructEntity member)) return Vec3.ZERO;
        int totalDrones = member.getTotalDrones();
        int droneIndex = member.getDroneIndex();

        // 使用游戏时间计算旋转角度
        double gameTime = owner.getLevel().getGameTime() / 20.0;
        // 环绕转速受 orbitSpeedMultiplier 影响（炉心融解等模块）
        double orbitMultiplier = member.getOrbitSpeedMultiplier();
        // 阵列物品级环绕速度倍率（独立乘区，客户端也按 owner 镜像解析，保证模型位置与实际一致）
        orbitMultiplier *= DroneArrayParams.getOrbitSpeedMultiplier(owner);
        double rotationAngle = gameTime * ANGULAR_VELOCITY * Math.PI * 2 * orbitMultiplier;

        // 计算每个无人机的初始角度，确保均匀分布
        // 公式：2π * (droneIndex / totalDrones)
        double initialAngle = Math.PI * 2.0D * droneIndex / Math.max(totalDrones, 1);

        // 最终角度 = 初始角度 + 旋转角度
        double finalAngle = initialAngle + rotationAngle;

        // 计算目标位置
        float verticalOffset = VERTICAL_OFFSET;
        if (member.isDefenseDrone()) {
            verticalOffset = 0.0f;
        }

        Vec3 targetPos = new Vec3(
            owner.getX() + ORBIT_RADIUS * Math.cos(finalAngle),
            owner.getY() + verticalOffset,
            owner.getZ() + ORBIT_RADIUS * Math.sin(finalAngle)
        );

        // 检查与玩家的距离，超出40格视为丢失，移除无人机
        if (!drone.getLevel().isClientSide && drone.distanceToSqr(owner) > 40.0 * 40.0) {
            UUID ownerUUID = owner.getUUID();
            String constructId = member.getConstructTypeId();
            UUID entityUUID = member.getUUID();
            member.remove(Entity.RemovalReason.DISCARDED);
            ConstructManager manager = ConstructManager.getInstance();
            manager.unregisterConstructEntity(ownerUUID, constructId, entityUUID);
            manager.removeConstruct(ownerUUID, entityUUID);
            return Vec3.ZERO;
        }

        // 所有无人机直接定位到目标位置，确保阵列刚性与连贯性
        drone.setPos(targetPos.x, targetPos.y, targetPos.z);
        drone.setDeltaMovement(Vec3.ZERO);

        return Vec3.ZERO;
    }

    @Override
    public LivingEntity nearestTarget(Entity drone, LivingEntity owner, float range) {
        return ConstructGroupCache.getInstance().findNearestTarget(owner.getUUID(), owner, drone.position(), range);
    }

    @Override
    public List<LivingEntity> searchTargets(Entity drone, LivingEntity owner, float range) {
        // 范围由调用方按实例基础索敌范围 × 阵列索敌范围倍率传入
        return ConstructGroupCache.getInstance().findTargetsInRange(
            owner.getUUID(), owner, drone.position(), range);
    }

    @Override
    public void executeAttack(Entity drone, LivingEntity owner, LivingEntity target, boolean canAttack) {
        if (!canAttack) {
            return;
        }

        Level level = drone.getLevel();
        if (level.isClientSide) {
            return;
        }

        // 先检查攻击冷却
        if (drone instanceof DroneConstructEntity droneEntity && droneEntity.getAttackCooldown() > 0) {
            return;
        }

        double distance = drone.distanceTo(target);

        // 二次防御判定：有效攻击范围（基础攻击范围 × 环绕阵列攻击范围倍率）
        float attackRange = drone instanceof DroneConstructEntity droneEntity
                ? droneEntity.getEffectiveAttackRange(DroneArrayParams.SET_ORBIT) : 8.0f;
        if (distance > attackRange && !HostileTargetManager.isMarkedBy(owner.getUUID(), target)) {
            return;
        }

        // 检测视线（朝向逻辑已迁移到 DroneConstructEntity）
        boolean hasLineOfSight = drone instanceof LivingEntity livingDrone && livingDrone.hasLineOfSight(target);

        if (!hasLineOfSight) {
            return;
        }

        // 发射子弹
        if (drone instanceof DroneConstructEntity shooter) {
            shooter.fireArrayBullet(owner, target, DroneArrayParams.SET_ORBIT);
        }
    }

    @Override
    public float getAttackInterval() {
        return (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "attack_interval", 0.5);
    }

    @Override
    public boolean isCombatMode() {
        return false;
    }
}
