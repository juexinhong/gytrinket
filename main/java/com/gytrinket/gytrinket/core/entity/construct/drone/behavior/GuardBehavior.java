package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayParams;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public class GuardBehavior implements IDroneBehavior {

    private static final float ORBIT_RADIUS = 3.0f;
    private static final float DEFENSE_ORBIT_RADIUS = 2.0f;
    private static final float VERTICAL_OFFSET = 0.3f;
    private static final float ARC_LENGTH_PER_DRONE = (float) (Math.PI * 0.26);
    private static final float THREAT_SEARCH_RANGE = 30.0f;
    // 编队半径 2~3 格，复用附近 8 格的候选，外沿留两格移动余量。
    private static final double CONTACT_RANGE = 8.0;
    private static final float REPEL_SPEED = 0.05f;
    private static final double HORIZONTAL_SPEED = 0.7;
    private static final double VERTICAL_SPEED_NORMAL = 0.04;
    private static final double VERTICAL_SPEED_FAST = 0.7;
    private static final double FAST_VERTICAL_THRESHOLD = 1.5;
    private static final double SPEED_BOOST_DISTANCE = 3.0;
    private static final double SPEED_BOOST_PER_BLOCK = 0.2;
    // 每个守卫更新时的最大转向步长为 2 度。
    private static final double MAX_TURN_STEP = Math.toRadians(2.0);
    // 丢失距离：超出40格自毁
    private static final double LOST_DISTANCE = 40.0;

    // 集成服和客户端可能使用相同的实体 ID，分开保存朝向和危险物快照。
    private final ThreadLocal<Map<LivingEntity, Heading>> headings = ThreadLocal.withInitial(WeakHashMap::new);

    private static final class Heading {
        long tick = Long.MIN_VALUE;
        double desired = Double.NaN;
        double current = Double.NaN;
        // 弱键缓存仅保留 ID，避免通过实体或世界反向持有玩家。
        final IntArrayList contacts = new IntArrayList();
        AABB coverage;
        boolean multipart;
    }

    @Override
    public Set<String> getRequiredTags() {
        Set<String> tags = new HashSet<>();
        tags.add(DroneArrayType.Tags.ARRAY);
        tags.add(DroneArrayType.Tags.GUARD);
        return tags;
    }

    @Override
    public Vec3 updatePosition(Entity drone, LivingEntity owner, float orbitAngle, float deltaTime) {
        if (!(drone instanceof DroneConstructEntity droneEntity)) return Vec3.ZERO;
        if (owner == null || !owner.isAlive()) return Vec3.ZERO;

        int totalDrones = droneEntity.getTotalDrones();
        int droneIndex = droneEntity.getDroneIndex();

        Heading heading = headings.get().computeIfAbsent(owner, ignored -> new Heading());
        double targetAngle = computeTargetAngle(owner, heading);

        boolean isDefenseDrone = droneEntity.isDefenseDrone();
        double radius = isDefenseDrone ? DEFENSE_ORBIT_RADIUS : ORBIT_RADIUS;

        double totalArcLength = ARC_LENGTH_PER_DRONE * totalDrones;
        double startAngle = targetAngle - (totalArcLength / 2.0) / radius;
        double droneAngle = startAngle + (droneIndex * ARC_LENGTH_PER_DRONE) / radius;

        double targetX = owner.getX() + Math.cos(droneAngle) * radius;
        double targetZ = owner.getZ() + Math.sin(droneAngle) * radius;
        double targetY = owner.getY() + VERTICAL_OFFSET;

        double dx = targetX - drone.getX();
        double dz = targetZ - drone.getZ();
        double dy = targetY - drone.getY();

        double horizontalDist = Math.sqrt(dx * dx + dz * dz);
        double verticalDist = Math.abs(dy);

        double currentHorizontalSpeed = HORIZONTAL_SPEED;
        if (horizontalDist > SPEED_BOOST_DISTANCE) {
            double extraDistance = horizontalDist - SPEED_BOOST_DISTANCE;
            currentHorizontalSpeed *= (1.0 + extraDistance * SPEED_BOOST_PER_BLOCK);
        }

        double verticalSpeed = verticalDist >= FAST_VERTICAL_THRESHOLD ? VERTICAL_SPEED_FAST : VERTICAL_SPEED_NORMAL;

        double motionX, motionY, motionZ;

        if (horizontalDist <= currentHorizontalSpeed) {
            motionX = dx;
            motionZ = dz;
        } else {
            double horizontalDirX = dx / horizontalDist;
            double horizontalDirZ = dz / horizontalDist;
            motionX = horizontalDirX * currentHorizontalSpeed;
            motionZ = horizontalDirZ * currentHorizontalSpeed;
        }

        if (Math.abs(dy) <= verticalSpeed) {
            motionY = dy;
        } else {
            motionY = Math.signum(dy) * verticalSpeed;
        }

        droneEntity.getNavigation().stop();

        // 检查与玩家距离，超出40格视为丢失，移除无人机
        if (!drone.getLevel().isClientSide && drone.distanceToSqr(owner) > LOST_DISTANCE * LOST_DISTANCE) {
            UUID ownerUUID = owner.getUUID();
            String constructId = droneEntity.getConstructTypeId();
            UUID entityUUID = droneEntity.getUUID();
            droneEntity.remove(Entity.RemovalReason.DISCARDED);
            ConstructManager manager = ConstructManager.getInstance();
            manager.unregisterConstructEntity(ownerUUID, constructId, entityUUID);
            manager.removeConstruct(ownerUUID, entityUUID);
            return Vec3.ZERO;
        }

        if (isDefenseDrone) {
            // 防御无人机：直接传送到目标位置，无距离限制
            droneEntity.setPos(targetX, targetY, targetZ);
            droneEntity.setDeltaMovement(0, 0, 0);
        } else {
            droneEntity.setDeltaMovement(motionX, motionY, motionZ);
        }

        if (!drone.getLevel().isClientSide) repelEnemiesOnCollision(droneEntity, owner, heading);

        return new Vec3(targetX, targetY, targetZ);
    }

    private double computeTargetAngle(LivingEntity owner, Heading heading) {
        if (!(owner instanceof Player player)) return 0;
        long tick = owner.getLevel().getGameTime();
        if (heading.tick != tick) {
            heading.tick = tick;
            Optional<Vec3> threat = scanNearestThreat(player, heading);
            heading.desired = Double.NaN;
            if (threat.isPresent()) {
                Vec3 pos = threat.get();
                heading.desired = Math.atan2(pos.z - owner.getZ(), pos.x - owner.getX());
                if (Double.isNaN(heading.current)) heading.current = heading.desired;
            }
        }
        // 保持原有的逐机转向步长，避免改变整队拦截速度。
        if (!Double.isNaN(heading.desired)) {
            double diff = heading.desired - heading.current;
            if (diff > Math.PI) diff -= 2 * Math.PI;
            if (diff < -Math.PI) diff += 2 * Math.PI;
            heading.current += Math.max(-MAX_TURN_STEP, Math.min(MAX_TURN_STEP, diff));
        }
        return Double.isNaN(heading.current) ? 0.0 : heading.current;
    }

    /** 扫描玩家中心 THREAT_SEARCH_RANGE 内最近的危险物（敌对生物 + 危险弹射物） */
    private Optional<Vec3> scanNearestThreat(Player player, Heading heading) {
        AABB searchBox = new AABB(
            player.getX() - THREAT_SEARCH_RANGE,
            player.getY() - THREAT_SEARCH_RANGE,
            player.getZ() - THREAT_SEARCH_RANGE,
            player.getX() + THREAT_SEARCH_RANGE,
            player.getY() + THREAT_SEARCH_RANGE,
            player.getZ() + THREAT_SEARCH_RANGE);

        heading.contacts.clear();
        boolean server = !player.getLevel().isClientSide;
        AABB contactBox = searchBox.deflate(THREAT_SEARCH_RANGE - CONTACT_RANGE);
        if (server) {
            heading.coverage = contactBox.deflate(2.0D);
            heading.multipart = false;
            // 父实体可能远在搜索范围外，附近有注册体节时走原精确检测。
            for (var part : player.getLevel().getPartEntities()) {
                if (part != null && part.getBoundingBox().intersects(contactBox)) {
                    heading.multipart = true;
                    break;
                }
            }
        }
        Entity nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        for (Entity entity : player.getLevel().getEntities(player, searchBox,
                e -> HostileTargetManager.shouldAttackPlayer(e, player))) {
            if (server && entity instanceof LivingEntity living && contactBox.intersects(living.getBoundingBox())) {
                heading.contacts.add(entity.getId());
                var parts = living.getParts();
                if (parts != null && parts.length != 0) heading.multipart = true;
            }
            double distSq = entity.distanceToSqr(player.getX(), player.getY(), player.getZ());
            if (distSq < nearestDistSq) {
                nearestDistSq = distSq;
                nearest = entity;
            }
        }
        return nearest != null
                ? Optional.of(new Vec3(nearest.getX(), 0, nearest.getZ()))
                : Optional.empty();
    }

    private void repelEnemiesOnCollision(DroneConstructEntity drone, LivingEntity owner, Heading heading) {
        if (!(owner instanceof Player player)) return;

        AABB droneAABB = drone.getBoundingBox();
        AABB area = heading.coverage;
        if (!heading.multipart && area != null
                && area.contains(droneAABB.minX, droneAABB.minY, droneAABB.minZ)
                && area.contains(droneAABB.maxX, droneAABB.maxY, droneAABB.maxZ)) {
            // 复用本刻朝向扫描的候选，仍按每架无人机的实时碰撞箱独立结算。
            for (int i = 0; i < heading.contacts.size(); i++) {
                Entity entity = drone.getLevel().getEntity(heading.contacts.getInt(i));
                if (entity instanceof LivingEntity living && living != drone && living != owner
                        && droneAABB.intersects(living.getBoundingBox())
                        && HostileTargetManager.shouldAttackPlayer(living, player)) {
                    repel(living, owner);
                }
            }
            return;
        }
        // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段；
        // 击退施加在父实体上（每个父实体只结算一次）。
        // 本方法每 tick 执行，体节探测外扩取 1 格（接触判定距离本身只有 0 格）
        for (MultipartHitScan.Hit hit : MultipartHitScan.collectInRegion(
                drone.getLevel(), droneAABB, drone.position(),
                entity -> entity != drone && entity != owner
                        && HostileTargetManager.shouldAttackPlayer(entity, player),
                droneAABB::intersects,
                false,
                1.0D)) {
            repel(hit.target(), owner);
        }
    }

    private static void repel(LivingEntity entity, LivingEntity owner) {
        Vec3 awayDir = entity.position().subtract(owner.position()).normalize();
        entity.setDeltaMovement(entity.getDeltaMovement().add(awayDir.scale(REPEL_SPEED)));
    }

    @Override
    public LivingEntity nearestTarget(Entity drone, LivingEntity owner, float range) {
        return ConstructGroupCache.getInstance().findNearestTarget(owner.getUUID(), owner, drone.position(), range);
    }

    @Override
    public List<LivingEntity> searchTargets(Entity drone, LivingEntity owner, float range) {
        // 范围由调用方按实例基础索敌范围 × 守卫阵列索敌范围倍率传入
        return ConstructGroupCache.getInstance().findTargetsInRange(
            owner.getUUID(), owner, drone.position(), range);
    }

    @Override
    public void executeAttack(Entity drone, LivingEntity owner, LivingEntity target, boolean canAttack) {
        if (!canAttack) return;

        Level level = drone.getLevel();
        if (level.isClientSide) return;

        if (drone instanceof DroneConstructEntity droneEntity && droneEntity.getAttackCooldown() > 0) return;

        double distance = drone.distanceTo(target);
        // 二次防御判定：有效攻击范围（基础攻击范围 × 守卫阵列攻击范围倍率）
        float attackRange = drone instanceof DroneConstructEntity guardDrone
                ? guardDrone.getEffectiveAttackRange(DroneArrayParams.SET_GUARD) : 8.0f;
        if (distance > attackRange && !HostileTargetManager.isMarkedBy(owner.getUUID(), target)) return;

        boolean hasLineOfSight = drone instanceof LivingEntity livingDrone && livingDrone.hasLineOfSight(target);
        if (!hasLineOfSight) return;

        if (drone instanceof DroneConstructEntity shooter) {
            shooter.fireArrayBullet(owner, target, DroneArrayParams.SET_GUARD);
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
