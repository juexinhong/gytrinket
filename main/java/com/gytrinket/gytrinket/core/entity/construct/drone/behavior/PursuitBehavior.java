package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayParams;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import org.jetbrains.annotations.Nullable;

/** 追击阵列靠近目标侧翼，待机时在玩家后上方分排跟随。 */
public class PursuitBehavior implements IDroneBehavior {
    private static final double MOVE_SPEED = 0.30D;
    private static final float PRIORITY_RANGE = 6.0F;
    private static final int TARGET_REFRESH_INTERVAL = 4;
    private static final long TARGET_MEMORY_DURATION = 60L;
    /** 追击阵列默认索敌范围（格） */
    public static final float DEFAULT_PURSUIT_TARGET_RANGE = 30.0F;
    /** 追击阵列强制召回/传送距离（格）：超出此距离立即召回至玩家身旁待机位 */
    public static final double FORCE_RECALL_DISTANCE = 45.0D;
    private static final double FORCE_RECALL_DISTANCE_SQUARED = FORCE_RECALL_DISTANCE * FORCE_RECALL_DISTANCE;

    private final Map<Entity, TargetMemory> targets = new WeakHashMap<>();
    /** 每位玩家共享的追击待机索敌结果：待机追击无人机统一以玩家为中心检查一次并传递给全部待机无人机 */
    private final Map<LivingEntity, SharedStandbyScan> standbyScans = new WeakHashMap<>();

    public record TargetMemory(LivingEntity target, long expiresAt, boolean attackable) {}

    private record SharedStandbyScan(Level level, long scanTick, float range, @Nullable LivingEntity target) {}

    public static boolean shouldForceRecall(double distanceSquared) {
        return distanceSquared > FORCE_RECALL_DISTANCE_SQUARED;
    }

    @Nullable
    public TargetMemory getTrackedTarget(Entity drone) {
        TargetMemory memory = targets.get(drone);
        if (memory == null) {
            return null;
        }
        if (!memory.target().isAlive() || memory.target().getLevel() != drone.getLevel()
                || memory.expiresAt() <= drone.getLevel().getGameTime()) {
            targets.remove(drone);
            return null;
        }
        return memory;
    }

    @Override
    public Set<String> getRequiredTags() {
        return Set.of(DroneArrayType.Tags.ARRAY, DroneArrayType.Tags.PURSUIT);
    }

    @Override
    public Vec3 updatePosition(Entity drone, LivingEntity owner, float orbitAngle, float deltaTime) {
        Level level = drone.getLevel();
        if (level.isClientSide) {
            return drone.position();
        }

        ConstructGroupCache cache = ConstructGroupCache.getInstance();
        PursuitFlight.Member flight = cache.getPursuitFlight(owner, drone);
        Vec3 followDestination = owner.position().add(flight.slot().followOffset(flight.heading()));

        // 强制召唤距离（45 格）：无论处于待机还是追击状态，超出 45 格即清除目标并强制召回至玩家待机位
        if (shouldForceRecall(drone.distanceToSqr(owner.position()))) {
            targets.remove(drone);
            drone.teleportTo(followDestination.x, followDestination.y, followDestination.z);
            drone.setDeltaMovement(Vec3.ZERO);
            return drone.position();
        }

        TargetMemory memory = getTrackedTarget(drone);
        if (memory == null) {
            // 待机行为中的追击无人机：统一以玩家为中心检查一遍，并将结果传递给所有待机追击无人机
            memory = refreshStandbyTargetShared(drone, owner, cache);
        } else if ((drone.tickCount + drone.getId()) % TARGET_REFRESH_INTERVAL == 0) {
            memory = refreshCombatTarget(drone, owner, cache, memory);
        }

        Vec3 destination;
        Vec3 anchorMotion;
        double speed = MOVE_SPEED * DroneArrayParams.getMoveSpeedMultiplier(owner.getServer(), owner.getUUID());
        if (drone instanceof DroneConstructEntity construct) {
            speed *= construct.getMoveSpeedMultiplier();
        }

        if (memory == null) {
            destination = followDestination;
            anchorMotion = flight.ownerMotion();
            if (shouldForceRecall(drone.distanceToSqr(destination))) {
                drone.teleportTo(destination.x, destination.y, destination.z);
                drone.setDeltaMovement(Vec3.ZERO);
                return drone.position();
            }
        } else {
            LivingEntity target = memory.target();
            Vec3 towardOwner = new Vec3(owner.getX() - target.getX(), 0.0D, owner.getZ() - target.getZ()).normalize();
            if (towardOwner.lengthSqr() == 0.0D) {
                towardOwner = flight.heading().scale(-1.0D);
            }
            double attackRange = drone instanceof DroneConstructEntity construct
                    ? construct.getEffectiveAttackRange(DroneArrayParams.SET_PURSUIT) : 20.0D;
            destination = target.position().add(flight.slot().attackOffset(towardOwner, target.getBbHeight(), attackRange));
            anchorMotion = target.getDeltaMovement();
        }

        Vec3 movement = PursuitFlight.steer(drone.getDeltaMovement(), drone.position(), destination,
                anchorMotion, flight.separation(), Math.max(0.0D, speed));
        drone.setDeltaMovement(movement);
        return drone.position().add(movement);
    }

    /**
     * 待机追击无人机统一索敌：
     * 每刷新周期以玩家位置为中心仅检查一遍（先 6 格高优目标，再 30 格追击索敌范围），
     * 命中后立即广播并缓存传递给该玩家所有处于追击阵列的待机无人机。
     */
    @Nullable
    private TargetMemory refreshStandbyTargetShared(Entity drone, LivingEntity owner, ConstructGroupCache cache) {
        UUID ownerId = owner.getUUID();
        Level level = owner.getLevel();
        long currentTick = level.getGameTime();
        float range = drone instanceof DroneConstructEntity construct
                ? construct.getEffectiveTargetRange(DroneArrayParams.SET_PURSUIT) : DEFAULT_PURSUIT_TARGET_RANGE;

        SharedStandbyScan cached = standbyScans.get(owner);
        boolean cacheValid = cached != null
                && cached.level() == level
                && cached.range() >= range
                && (currentTick - cached.scanTick()) >= 0L
                && (currentTick - cached.scanTick()) < TARGET_REFRESH_INTERVAL
                && (cached.target() == null || (cached.target().isAlive() && cached.target().getLevel() == level));

        LivingEntity found;
        if (cacheValid) {
            found = cached.target();
        } else {
            // 先按完整索敌半径（30 格）预热一次共享快照，使 6 格高优检查与 30 格索敌合并为单次世界查询
            cache.getTargetSnapshot(ownerId, owner, level, Math.max(range, PRIORITY_RANGE));
            found = cache.findNearestTarget(ownerId, owner, owner.position(), PRIORITY_RANGE, false);
            if (found == null) {
                found = cache.findNearestTarget(ownerId, owner, owner.position(), range);
            }
            standbyScans.put(owner, new SharedStandbyScan(level, currentTick, range, found));

            // 发现目标时立即传递给该玩家所有处于追击阵列的待机无人机
            if (found != null) {
                long expiresAt = currentTick + TARGET_MEMORY_DURATION;
                TargetMemory sharedMemory = new TargetMemory(found, expiresAt, true);
                Map<UUID, Entity> activeDrones = ConstructManager.getInstance()
                        .getActiveConstructEntities(ownerId, DroneConstructTypes.DRONE);
                for (Entity candidate : activeDrones.values()) {
                    if (candidate instanceof DroneConstructEntity d
                            && d.getLevel() == level
                            && d.isAlive()
                            && !d.isExploding()
                            && d.isPursuitArray()
                            && getTrackedTarget(d) == null) {
                        targets.put(d, sharedMemory);
                    }
                }
            }
        }

        if (found != null) {
            TargetMemory acquired = new TargetMemory(found, currentTick + TARGET_MEMORY_DURATION, true);
            targets.put(drone, acquired);
            return acquired;
        }
        return null;
    }

    @Nullable
    private TargetMemory refreshCombatTarget(Entity drone, LivingEntity owner, ConstructGroupCache cache,
                                             @Nullable TargetMemory memory) {
        UUID ownerId = owner.getUUID();
        float range = drone instanceof DroneConstructEntity construct
                ? construct.getEffectiveTargetRange(DroneArrayParams.SET_PURSUIT) : DEFAULT_PURSUIT_TARGET_RANGE;
        LivingEntity target = cache.findNearestTarget(ownerId, owner, owner.position(), PRIORITY_RANGE, false);
        if (target == null) {
            target = cache.findNearestTarget(ownerId, owner, drone.position(), range);
        }
        if (target != null) {
            TargetMemory acquired = new TargetMemory(target, drone.getLevel().getGameTime() + TARGET_MEMORY_DURATION, true);
            targets.put(drone, acquired);
            return acquired;
        }
        if (memory != null && memory.attackable()) {
            memory = new TargetMemory(memory.target(), memory.expiresAt(), false);
            targets.put(drone, memory);
        }
        return memory;
    }

    @Override
    public List<LivingEntity> searchTargets(Entity drone, LivingEntity owner, float range) {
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

        // 检查攻击冷却
        if (drone instanceof DroneConstructEntity droneEntity && droneEntity.getAttackCooldown() > 0) {
            return;
        }

        double distance = drone.distanceTo(target);
        // 二次防御判定：有效攻击范围（基础攻击范围 × 追击阵列攻击范围倍率）
        float attackRange = drone instanceof DroneConstructEntity droneEntity
                ? droneEntity.getEffectiveAttackRange(DroneArrayParams.SET_PURSUIT) : 20.0f;
        if (distance > attackRange && !HostileTargetManager.isMarkedBy(owner.getUUID(), target)) {
            return;
        }

        // 追击阵列子弹可穿透方块，无需视线检查
        fireBullet(drone, owner, target);
    }

    /**
     * 发射无人机子弹
     * 子弹从无人机身高一半位置发射
     */
    private void fireBullet(Entity drone, LivingEntity owner, LivingEntity target) {
        if (drone.getLevel().isClientSide) {
            return;
        }

        Vec3 dronePos = drone.position();
        Vec3 targetPos = target.position().add(0, target.getEyeHeight() * 0.5, 0);

        Vec3 direction = targetPos.subtract(dronePos).normalize();

        float damage = DroneBullet.getBaseDamage();

        if (drone instanceof DroneConstructEntity droneEntity) {
            damage = (float) droneEntity.getAttributeValue(Attributes.ATTACK_DAMAGE);
            // 阵列伤害倍率（独立乘区）：最终伤害 = 攻击力属性 × 追击阵列伤害倍率
            damage *= (float) DroneArrayParams.getDamageMultiplier(
                    owner.getServer(), owner.getUUID(), DroneArrayParams.SET_PURSUIT);
            // 阵列攻速修正：基础间隔 × 追击阵列倍率（独立乘区）
            droneEntity.applyArrayAttackCooldown(DroneArrayParams.SET_PURSUIT);

            // 创建并发射子弹
            DroneBullet bullet = new DroneBullet(drone.getLevel(), droneEntity, damage);
            bullet.setPos(dronePos.x, dronePos.y + 0.4, dronePos.z);
            bullet.shoot(direction.x, direction.y, direction.z, 1.3f, 0.0f);
            drone.getLevel().addFreshEntity(bullet);
            droneEntity.triggerAttackAnimation();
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
