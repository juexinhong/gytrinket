package com.gytrinket.gytrinket.core.entity.construct;

import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidCalculator;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.PursuitFlight;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmFlight;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.shield.ShieldData;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 构造体组共享缓存
 * <p>
 * 将同玩家的构造体每tick重复计算的数据缓存为每玩家每tick计算一次，
 * 所有同类型构造体实体共享结果，避免 O(N²) 重复计算。
 * <p>
 * 缓存项：
 * <ul>
 *   <li>Boid邻居快照 — 同类构造体的位置/速度列表，每tick只做一次 getEntitiesOfClass</li>
 *   <li>索敌结果 — 同玩家构造体共享的敌人列表，以玩家位置为中心只查询一次</li>
 *   <li>护盾状态 — 避免每个蜂群独立读取 ShieldManager</li>
 *   <li>修复分配 — 预计算哪些蜂群参与修复，O(1)查询</li>
 * </ul>
 */
public final class ConstructGroupCache {

    private static final ConstructGroupCache INSTANCE = new ConstructGroupCache();

    /** 缓存过期阈值：超过此tick数自动失效 */
    private static final long CACHE_TTL = 2;

    // ===== 缓存存储 =====

    /** 玩家UUID → Boid邻居快照（按构造体类型分） */
    private final Map<UUID, Map<String, CachedBoidSnapshot>> boidSnapshots = new ConcurrentHashMap<>();

    /** 玩家UUID → 索敌结果快照 */
    private final Map<UUID, CachedTargetSnapshot> targetSnapshots = new ConcurrentHashMap<>();

    /** 玩家UUID → 护盾状态快照 */
    private final Map<UUID, CachedShieldState> shieldStates = new ConcurrentHashMap<>();

    /** 玩家UUID → 蜂群修复分配集合 */
    private final Map<UUID, CachedRepairAssignment> repairAssignments = new ConcurrentHashMap<>();

    private final Map<UUID, CachedSwarmFlight> swarmFlights = new ConcurrentHashMap<>();

    private final Map<UUID, CachedPursuitFlight> pursuitFlights = new ConcurrentHashMap<>();

    private ConstructGroupCache() {}

    public static ConstructGroupCache getInstance() {
        return INSTANCE;
    }

    // ===== Boid 邻居快照 =====

    /**
     * 获取指定玩家、指定类型构造体的Boid邻居数据。
     * 只在缓存过期时重新查询 getEntitiesOfClass，否则直接返回缓存。
     */
    public CachedBoidSnapshot getBoidSnapshot(UUID ownerUUID, String constructTypeId, Level level, Vec3 groupCenter) {
        long currentTick = level.getGameTime();

        Map<String, CachedBoidSnapshot> typeMap = boidSnapshots.computeIfAbsent(ownerUUID, k -> new ConcurrentHashMap<>());
        CachedBoidSnapshot snapshot = typeMap.get(constructTypeId);

        if (snapshot != null && snapshot.isValid(currentTick)) {
            return snapshot;
        }

        snapshot = computeBoidSnapshot(ownerUUID, constructTypeId, level, groupCenter, currentTick);
        typeMap.put(constructTypeId, snapshot);
        return snapshot;
    }

    private CachedBoidSnapshot computeBoidSnapshot(UUID ownerUUID, String constructTypeId, Level level, Vec3 groupCenter, long currentTick) {
        double scanRange = 8.0;
        Vec3 center = groupCenter != null ? groupCenter : Vec3.ZERO;
        AABB scanBox = new AABB(
            center.x - scanRange, center.y - scanRange, center.z - scanRange,
            center.x + scanRange, center.y + scanRange, center.z + scanRange
        );

        List<Vec3> positions = new ArrayList<>();
        List<Vec3> velocities = new ArrayList<>();
        Map<UUID, Integer> entityIndexMap = new HashMap<>();

        int index = 0;
        if (SwarmConstructTypes.SWARM.equals(constructTypeId)) {
            List<SwarmConstructEntity> nearby = level.getEntitiesOfClass(
                SwarmConstructEntity.class, scanBox,
                other -> other.isAlive()
                         && other.getOwnerUUID() != null
                         && other.getOwnerUUID().equals(ownerUUID)
            );
            for (SwarmConstructEntity entity : nearby) {
                entityIndexMap.put(entity.getUUID(), index++);
                positions.add(entity.position());
                velocities.add(entity.getDeltaMovement());
            }
        } else if (DroneConstructTypes.DRONE.equals(constructTypeId)) {
            List<DroneConstructEntity> nearby = level.getEntitiesOfClass(
                DroneConstructEntity.class, scanBox,
                other -> other.isAlive()
                         && other.getOwnerUUID() != null
                         && other.getOwnerUUID().equals(ownerUUID)
            );
            for (DroneConstructEntity entity : nearby) {
                entityIndexMap.put(entity.getUUID(), index++);
                positions.add(entity.position());
                velocities.add(entity.getDeltaMovement());
            }
        }

        return new CachedBoidSnapshot(positions, velocities, entityIndexMap, currentTick);
    }

    /**
     * 获取指定实体在邻居列表中的位置和速度数据（排除自身）。
     */
    public NeighborData getNeighborData(UUID ownerUUID, String constructTypeId, UUID selfUUID, Level level, Vec3 groupCenter) {
        CachedBoidSnapshot snapshot = getBoidSnapshot(ownerUUID, constructTypeId, level, groupCenter);

        Integer selfIndex = snapshot.entityIndexMap.get(selfUUID);
        if (selfIndex == null) {
            return new NeighborData(snapshot.positions, snapshot.velocities);
        }

        // 以只读视图跳过自身，不再为每个构造体每 tick 复制两份邻居列表。
        // 顺序、数量和取值与原过滤列表完全一致，Boid 计算行为不变。
        return new NeighborData(
                new SkipIndexList(snapshot.positions, selfIndex),
                new SkipIndexList(snapshot.velocities, selfIndex));
    }

    /**
     * 每位玩家每刻共享一次蜂群位置快照，注册表包含已飞出玩家附近的蜂群。
     */
    public SwarmFlight.Member getSwarmFlight(UUID ownerUUID, SwarmConstructEntity self, Level level) {
        long tick = level.getGameTime();
        CachedSwarmFlight snapshot = swarmFlights.get(ownerUUID);
        if (snapshot == null || snapshot.level != level || snapshot.tick != tick) {
            List<SwarmConstructEntity> swarms = new ArrayList<>();
            for (Entity entity : ConstructManager.getInstance().getActiveConstructEntities(ownerUUID, SwarmConstructTypes.SWARM).values()) {
                if (entity instanceof SwarmConstructEntity swarm && swarm.getLevel() == level && swarm.isAlive()) {
                    swarms.add(swarm);
                }
            }
            swarms.sort(Comparator.comparingInt(Entity::getId));
            List<Vec3> positions = new ArrayList<>(swarms.size());
            for (SwarmConstructEntity swarm : swarms) {
                positions.add(swarm.position());
            }
            SwarmFlight.Member[] flight = SwarmFlight.plan(positions);
            Map<UUID, SwarmFlight.Member> members = new HashMap<>(swarms.size());
            for (int i = 0; i < swarms.size(); i++) {
                members.put(swarms.get(i).getUUID(), flight[i]);
            }
            snapshot = new CachedSwarmFlight(level, tick, members);
            swarmFlights.put(ownerUUID, snapshot);
        }
        SwarmFlight.Member member = snapshot.members.get(self.getUUID());
        if (member != null) {
            return member;
        }
        // 刚生成、尚未进入快照的蜂群也有独立的朝外方向。
        double angle = Math.floorMod(self.getId(), 37) * (2.0D * Math.PI / 37);
        return new SwarmFlight.Member(new SwarmFlight.Slot(angle, 0.0D), Vec3.ZERO);
    }

    private record CachedSwarmFlight(Level level, long tick, Map<UUID, SwarmFlight.Member> members) {}

    public PursuitFlight.Member getPursuitFlight(LivingEntity owner, Entity self) {
        UUID ownerId = owner.getUUID();
        Level level = owner.getLevel();
        long tick = level.getGameTime();
        CachedPursuitFlight frame = pursuitFlights.get(ownerId);
        if (frame == null || frame.level != level || frame.tick != tick) {
            Vec3 ownerPos = owner.position();
            boolean continuous = frame != null && frame.level == level && frame.tick == tick - 1;
            Vec3 ownerMotion = continuous ? ownerPos.subtract(frame.ownerPos) : Vec3.ZERO;
            if (ownerMotion.lengthSqr() > 4.0D) {
                ownerMotion = Vec3.ZERO;
            }
            Vec3 previousHeading = continuous ? frame.heading : Vec3.directionFromRotation(0.0F, owner.getYRot());
            Vec3 heading = PursuitFlight.followHeading(previousHeading, ownerMotion);

            List<DroneConstructEntity> drones = new ArrayList<>();
            for (Entity entity : ConstructManager.getInstance().getActiveConstructEntities(ownerId, DroneConstructTypes.DRONE).values()) {
                if (entity instanceof DroneConstructEntity drone && drone.getLevel() == level
                        && drone.isAlive() && !drone.isExploding() && drone.isPursuitArray()) {
                    drones.add(drone);
                }
            }
            drones.sort(Comparator.comparingInt(Entity::getId));
            int count = drones.size();
            List<Vec3> positions = new ArrayList<>(count);
            Vec3[] offsets = new Vec3[count];
            PursuitFlight.Slot[] slots = new PursuitFlight.Slot[count];
            for (int i = 0; i < count; i++) {
                positions.add(drones.get(i).position());
                slots[i] = new PursuitFlight.Slot(i, count);
                offsets[i] = slots[i].followOffset(heading);
            }
            Vec3[] separation = BoidCalculator.groupSeparation(positions, offsets, 1.5D);
            Map<UUID, PursuitFlight.Member> members = new HashMap<>(count);
            for (int i = 0; i < count; i++) {
                members.put(drones.get(i).getUUID(), new PursuitFlight.Member(slots[i], separation[i], heading, ownerMotion));
            }
            frame = new CachedPursuitFlight(level, tick, ownerPos, heading, members);
            pursuitFlights.put(ownerId, frame);
        }
        PursuitFlight.Member member = frame.members.get(self.getUUID());
        return member != null ? member : new PursuitFlight.Member(new PursuitFlight.Slot(0, 1), Vec3.ZERO, frame.heading, Vec3.ZERO);
    }

    private record CachedPursuitFlight(Level level, long tick, Vec3 ownerPos, Vec3 heading,
                                       Map<UUID, PursuitFlight.Member> members) {}

    // ===== 索敌结果快照 =====

    /**
     * 获取指定玩家为中心的索敌结果。
     */
    public CachedTargetSnapshot getTargetSnapshot(UUID ownerUUID, LivingEntity owner, Level level, float searchRange) {
        long currentTick = level.getGameTime();

        CachedTargetSnapshot snapshot = targetSnapshots.get(ownerUUID);
        if (snapshot != null && snapshot.isValid(currentTick) && snapshot.searchRange >= searchRange) {
            return snapshot;
        }

        Vec3 ownerPos = owner.position();
        AABB searchBox = new AABB(
            ownerPos.x - searchRange, ownerPos.y - searchRange, ownerPos.z - searchRange,
            ownerPos.x + searchRange, ownerPos.y + searchRange, ownerPos.z + searchRange
        );

        Player player = owner instanceof Player p ? p : null;

        Predicate<LivingEntity> canTarget = entity -> {
            if (entity == owner) return false;
            if (!entity.isAlive()) return false;
            if (entity instanceof AbstractGolem) return false;
            if (entity instanceof IConstructEntity ce) {
                UUID entOwner = ce.getOwnerUUID();
                if (entOwner != null && entOwner.equals(ownerUUID)) return false;
            }
            if (player != null && HostileTargetManager.isEntityProtectedByPlayer(entity, player)) return false;
            return HostileTargetManager.shouldAttackPlayer(entity, player);
        };
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, searchBox, canTarget);
        HostileTargetManager.includeMarkedTargets(level, ownerUUID, targets, canTarget);

        targets.sort(Comparator.comparingDouble(t -> ownerPos.distanceToSqr(t.position())));

        snapshot = new CachedTargetSnapshot(targets, ownerPos, searchRange, currentTick);
        targetSnapshots.put(ownerUUID, snapshot);
        return snapshot;
    }

    /**
     * 从共享索敌缓存中查找距离指定位置最近的敌人。
     */
    @Nullable
    public LivingEntity findNearestTarget(UUID ownerUUID, LivingEntity owner, Vec3 queryPos, float searchRange) {
        return findNearestTarget(ownerUUID, owner, queryPos, searchRange, true);
    }

    @Nullable
    public LivingEntity findNearestTarget(UUID ownerUUID, LivingEntity owner, Vec3 queryPos,
                                          float searchRange, boolean allowRangeBypass) {
        CachedTargetSnapshot snapshot = getTargetSnapshot(ownerUUID, owner, owner.getLevel(), searchRange);

        LivingEntity nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (LivingEntity target : snapshot.targets) {
            if (!target.isAlive() || target.getLevel() != owner.getLevel()) continue;
            double dist = queryPos.distanceToSqr(target.position());
            if (dist < nearestDist && (dist <= (double) searchRange * searchRange
                    || (allowRangeBypass && HostileTargetManager.isMarkedBy(ownerUUID, target)))) {
                nearestDist = dist;
                nearest = target;
            }
        }
        return nearest;
    }

    /**
     * 从共享索敌缓存中查找指定位置范围内的所有敌人。
     */
    public List<LivingEntity> findTargetsInRange(UUID ownerUUID, LivingEntity owner, Vec3 queryPos, float range) {
        CachedTargetSnapshot snapshot = getTargetSnapshot(ownerUUID, owner, owner.getLevel(), range);

        double rangeSq = (double) range * range;
        List<LivingEntity> result = new ArrayList<>();
        for (LivingEntity target : snapshot.targets) {
            if (!target.isAlive() || target.getLevel() != owner.getLevel()) continue;
            if (HostileTargetManager.isMarkedBy(ownerUUID, target) || queryPos.distanceToSqr(target.position()) <= rangeSq) {
                result.add(target);
            }
        }
        result.sort(Comparator.comparingDouble(t -> queryPos.distanceToSqr(t.position())));
        return result;
    }

    // ===== 护盾状态快照 =====

    /**
     * 获取指定玩家的护盾状态缓存。
     */
    public CachedShieldState getShieldState(UUID ownerUUID, Level level) {
        long currentTick = level.getGameTime();

        CachedShieldState state = shieldStates.get(ownerUUID);
        if (state != null && state.isValid(currentTick)) {
            return state;
        }

        ShieldData shieldData = ShieldManager.getShieldData(ownerUUID);
        double currentShield = shieldData != null ? shieldData.getCurrentShield() : 0.0;
        double maxShield = shieldData != null ? shieldData.getMaxShield() : 0.0;

        boolean broken = shieldData == null || currentShield <= 0.0;
        boolean transferred = ShieldTransferManager.hasTransferredShield(ownerUUID);
        boolean canRepair = !transferred && currentShield > 0.0 && currentShield < maxShield;

        state = new CachedShieldState(broken, canRepair, transferred, currentShield, maxShield, currentTick);
        shieldStates.put(ownerUUID, state);
        return state;
    }

    // ===== 修复分配 =====

    /**
     * 获取蜂群修复分配结果。
     */
    public CachedRepairAssignment getRepairAssignment(UUID ownerUUID, Level level) {
        long currentTick = level.getGameTime();

        CachedRepairAssignment assignment = repairAssignments.get(ownerUUID);
        if (assignment != null && assignment.isValid(currentTick)) {
            return assignment;
        }

        CachedShieldState shieldState = getShieldState(ownerUUID, level);

        ConstructManager cm = ConstructManager.getInstance();
        Map<UUID, Entity> swarmEntities = cm.getActiveConstructEntities(ownerUUID, SwarmConstructTypes.SWARM);

        List<SwarmConstructEntity> swarms = new ArrayList<>();
        for (Entity entity : swarmEntities.values()) {
            if (entity instanceof SwarmConstructEntity swarm && swarm.isAlive()) {
                swarms.add(swarm);
            }
        }
        swarms.sort(Comparator.comparing(Entity::getUUID));

        Set<UUID> repairSet = new HashSet<>();

        if (!swarms.isEmpty() && shieldState.canRepair) {
            double damageRatio = shieldState.maxShield > 0.0
                    ? (shieldState.maxShield - shieldState.currentShield) / shieldState.maxShield
                    : 0.0;

            if (damageRatio > 0.0) {
                double repairRatio = 0.25 + 0.25 * damageRatio;
                int repairCount = (int) Math.round(swarms.size() * repairRatio);
                repairCount = Math.max(1, Math.min(repairCount, swarms.size()));

                for (int i = 0; i < repairCount; i++) {
                    repairSet.add(swarms.get(i).getUUID());
                }
            }
        }

        assignment = new CachedRepairAssignment(repairSet, currentTick);
        repairAssignments.put(ownerUUID, assignment);
        return assignment;
    }

    // ===== 清理 =====

    /**
     * 清理指定玩家的所有缓存（玩家退出时调用）
     */
    public void clearPlayerCache(UUID ownerUUID) {
        boidSnapshots.remove(ownerUUID);
        swarmFlights.remove(ownerUUID);
        pursuitFlights.remove(ownerUUID);
        targetSnapshots.remove(ownerUUID);
        shieldStates.remove(ownerUUID);
        repairAssignments.remove(ownerUUID);
    }

    /**
     * 强制使指定玩家的索敌缓存失效
     */
    public void invalidateTargetCache(UUID ownerUUID) {
        targetSnapshots.remove(ownerUUID);
    }

    // ===== 缓存数据结构 =====

    public static final class CachedBoidSnapshot {
        public final List<Vec3> positions;
        public final List<Vec3> velocities;
        public final Map<UUID, Integer> entityIndexMap;
        private final long createdTick;

        CachedBoidSnapshot(List<Vec3> positions, List<Vec3> velocities, Map<UUID, Integer> entityIndexMap, long createdTick) {
            this.positions = positions;
            this.velocities = velocities;
            this.entityIndexMap = entityIndexMap;
            this.createdTick = createdTick;
        }

        boolean isValid(long currentTick) {
            return currentTick - createdTick < CACHE_TTL;
        }
    }

    public static final class NeighborData {
        public final List<Vec3> positions;
        public final List<Vec3> velocities;

        NeighborData(List<Vec3> positions, List<Vec3> velocities) {
            this.positions = positions;
            this.velocities = velocities;
        }
    }

    /** 只读跳过指定下标的列表视图；避免每实体每 tick 复制邻居列表。 */
    private static final class SkipIndexList extends AbstractList<Vec3> {
        private final List<Vec3> source;
        private final int skipIndex;

        private SkipIndexList(List<Vec3> source, int skipIndex) {
            this.source = source;
            this.skipIndex = skipIndex;
        }

        @Override
        public Vec3 get(int index) {
            return this.source.get(index < this.skipIndex ? index : index + 1);
        }

        @Override
        public int size() {
            return Math.max(0, this.source.size() - 1);
        }
    }

    public static final class CachedTargetSnapshot {
        public final List<LivingEntity> targets;
        public final Vec3 queryCenter;
        public final float searchRange;
        private final long createdTick;

        CachedTargetSnapshot(List<LivingEntity> targets, Vec3 queryCenter, float searchRange, long createdTick) {
            this.targets = targets;
            this.queryCenter = queryCenter;
            this.searchRange = searchRange;
            this.createdTick = createdTick;
        }

        boolean isValid(long currentTick) {
            return currentTick - createdTick < CACHE_TTL;
        }
    }

    public static final class CachedShieldState {
        public final boolean broken;
        public final boolean canRepair;
        public final boolean transferred;
        public final double currentShield;
        public final double maxShield;
        private final long createdTick;

        CachedShieldState(boolean broken, boolean canRepair, boolean transferred, double currentShield, double maxShield, long createdTick) {
            this.broken = broken;
            this.canRepair = canRepair;
            this.transferred = transferred;
            this.currentShield = currentShield;
            this.maxShield = maxShield;
            this.createdTick = createdTick;
        }

        boolean isValid(long currentTick) {
            return currentTick - createdTick < CACHE_TTL;
        }
    }

    public static final class CachedRepairAssignment {
        public final Set<UUID> repairEntityUUIDs;
        private final long createdTick;

        CachedRepairAssignment(Set<UUID> repairEntityUUIDs, long createdTick) {
            this.repairEntityUUIDs = repairEntityUUIDs;
            this.createdTick = createdTick;
        }

        boolean isValid(long currentTick) {
            return currentTick - createdTick < CACHE_TTL;
        }

        public boolean isAssigned(UUID entityUUID) {
            return repairEntityUUIDs.contains(entityUUID);
        }
    }
}
