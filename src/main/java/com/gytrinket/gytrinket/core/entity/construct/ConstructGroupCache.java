package com.gytrinket.gytrinket.core.entity.construct;

import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayParams;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidCalculator;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidHelper;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.PursuitFlight;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmFlight;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructEntity;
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

    private final Map<UUID, WingmanScan> wingmanScans = new HashMap<>();

    // 列队光束按玩家中心的立方体和各机视角筛选，不能套用普通索敌的球形距离和敌对过滤。
    private final Map<UUID, FormationCandidates> formationCandidates = new HashMap<>();

    /** 玩家UUID → 护盾状态快照 */
    private final Map<UUID, CachedShieldState> shieldStates = new ConcurrentHashMap<>();

    /** 玩家UUID → 蜂群修复分配集合 */
    private final Map<UUID, CachedRepairAssignment> repairAssignments = new ConcurrentHashMap<>();

    private final Map<UUID, CachedSwarmFlight> swarmFlights = new ConcurrentHashMap<>();

    private final Map<UUID, CachedPursuitFlight> pursuitFlights = new ConcurrentHashMap<>();

    private final Map<UUID, SwarmAttackFrame> swarmAttacks = new HashMap<>();

    public SwarmAttackFrame swarmAttacks(UUID owner, Level level) {
        SwarmAttackFrame frame = swarmAttacks.get(owner);
        long tick = level.getGameTime();
        if (frame == null || frame.level != level || frame.tick != tick) {
            frame = new SwarmAttackFrame(owner, level, tick);
            swarmAttacks.put(owner, frame);
        }
        return frame;
    }

    /** 同主人的蜂群共用一刻的粗筛，不缓存命中、存活、护盾保护或敌对结果。 */
    public static final class SwarmAttackFrame {
        private final UUID owner;
        private final Level level;
        private final long tick;
        private AABB bounds;
        private List<LivingEntity> candidates;
        private final List<Vec3> sounds = new ArrayList<>(3);
        private boolean repairSound;

        private SwarmAttackFrame(UUID owner, Level level, long tick) {
            this.owner = owner;
            this.level = level;
            this.tick = tick;
        }

        public List<LivingEntity> candidates(AABB query) {
            if (bounds == null || query.minX < bounds.minX || query.minY < bounds.minY || query.minZ < bounds.minZ
                    || query.maxX > bounds.maxX || query.maxY > bounds.maxY || query.maxZ > bounds.maxZ) {
                bounds = query.inflate(8.0D);
                // 逐蜂扫描前直接排除主人、傀儡和同主构造体。动态敌我关系仍由每次攻击检查。
                candidates = level.getEntitiesOfClass(LivingEntity.class, bounds, entity ->
                        !(entity instanceof AbstractGolem) && !owner.equals(entity.getUUID())
                                && !(entity instanceof IConstructEntity construct && owner.equals(construct.getOwnerUUID())));
            }
            return candidates;
        }

        /** 保留不同位置的声源，合并同刻在六格内叠响的第四声及后续电弧声。 */
        public boolean playArcSound(Vec3 origin) {
            int nearby = 0;
            for (Vec3 other : sounds) {
                if (origin.distanceToSqr(other) <= 36 && ++nearby == 3) return false;
            }
            sounds.add(origin);
            return true;
        }

        public boolean playRepairSound() {
            if (repairSound) return false;
            repairSound = true;
            return true;
        }
    }

    public void endAttackTick() {
        swarmAttacks.clear();
        DroneArrayParams.endTick();
    }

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
            var active = ConstructManager.getInstance().activeEntityView(ownerUUID, SwarmConstructTypes.SWARM);
            if (snapshot == null || snapshot.level != level || !snapshot.matches(active)) {
                snapshot = new CachedSwarmFlight(level, active);
                swarmFlights.put(ownerUUID, snapshot);
            }
            snapshot.update(tick);
        }
        Integer index = snapshot.indices.get(self);
        if (index != null) return snapshot.members[index];
        // 刚生成、尚未进入快照的蜂群也有独立的朝外方向。
        double angle = Math.floorMod(self.getId(), 37) * (2.0D * Math.PI / 37);
        return new SwarmFlight.Member(new SwarmFlight.Slot(angle, 0.0D), Vec3.ZERO);
    }

    // 复用排序和下标，但每刻先确认实体身份，兼容相同 UUID 的实体重建和同数量换员。
    private static final class CachedSwarmFlight {
        final Level level;
        final List<SwarmConstructEntity> ordered = new ArrayList<>();
        final Map<SwarmConstructEntity, Integer> indices = new IdentityHashMap<>();
        final List<Vec3> positions = new ArrayList<>();
        final SwarmFlight.Formation formation;
        SwarmFlight.Member[] members;
        long tick;

        CachedSwarmFlight(Level level, Map<UUID, Entity> active) {
            this.level = level;
            for (Entity entity : active.values()) {
                if (entity instanceof SwarmConstructEntity swarm && swarm.getLevel() == level && swarm.isAlive()) {
                    ordered.add(swarm);
                }
            }
            ordered.sort(Comparator.comparingInt(Entity::getId));
            formation = new SwarmFlight.Formation(ordered.size());
            for (int i = 0; i < ordered.size(); i++) indices.put(ordered.get(i), i);
        }

        boolean matches(Map<UUID, Entity> active) {
            int count = 0;
            for (Entity entity : active.values()) {
                if (entity instanceof SwarmConstructEntity swarm && swarm.getLevel() == level && swarm.isAlive()) {
                    if (!indices.containsKey(swarm)) return false;
                    count++;
                }
            }
            return count == ordered.size();
        }

        void update(long tick) {
            positions.clear();
            for (var swarm : ordered) positions.add(swarm.position());
            members = formation.update(positions);
            this.tick = tick;
        }
    }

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
            for (Entity entity : ConstructManager.getInstance().activeEntityView(ownerId, DroneConstructTypes.DRONE).values()) {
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

    /** 僚机共用一次世界查询。仅当查询框完全覆盖本机的索敌范围才可复用。 */
    public record WingmanScan(Level level, long tick, AABB bounds, List<LivingEntity> targets,
                              List<WingmanConstructEntity> allies, BoidHelper.Neighbors neighbors) {
        boolean covers(Vec3 pos, double range) {
            return pos.x - range >= bounds.minX && pos.x + range <= bounds.maxX
                    && pos.y - range >= bounds.minY && pos.y + range <= bounds.maxY
                    && pos.z - range >= bounds.minZ && pos.z + range <= bounds.maxZ;
        }
    }

    public WingmanScan wingmanScan(LivingEntity owner, Vec3 pos, double range) {
        Level level = owner.getLevel();
        UUID id = owner.getUUID();
        long tick = level.getGameTime();
        WingmanScan previous = wingmanScans.get(id);
        if (previous != null && previous.level == level && previous.tick == tick && previous.covers(pos, range)) {
            return previous;
        }

        AABB bounds = new AABB(pos, pos).inflate(range + 4.0D);
        // 编队绕目标分散时拓展本刻已查范围，避免左右两侧的僚机交替淘汰缓存。
        // 必须重新查询并保留世界顺序。跨区域时重新起算，限制查询体积。
        if (previous != null && previous.level == level && previous.tick == tick) {
            AABB combined = previous.bounds.minmax(bounds);
            double limit = 2 * range + 32;
            if (combined.getXsize() <= limit && combined.getYsize() <= limit && combined.getZsize() <= limit) {
                bounds = combined;
            }
        }
        List<WingmanConstructEntity> allies = new ArrayList<>();
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, bounds, entity -> {
            if (entity == owner || !entity.isAlive() || entity instanceof AbstractGolem) return false;
            if (entity instanceof IConstructEntity construct && id.equals(construct.getOwnerUUID())) {
                if (entity instanceof WingmanConstructEntity ally) allies.add(ally);
                return false;
            }
            return true;
        });
        // 标记目标可以在查询框外。具体敌友、距离和存活判定仍在各机选敌时进行。
        HostileTargetManager.includeMarkedTargets(level, id, targets, t -> HostileTargetManager.withinMarkedFollowRange(owner, t));
        WingmanScan scan = new WingmanScan(level, tick, bounds, targets, allies, BoidHelper.Neighbors.prepare(allies, tick));
        wingmanScans.put(id, scan);
        return scan;
    }

    private record FormationCandidates(Level level, long tick, Vec3 center, float range, List<LivingEntity> targets) {}

    public List<LivingEntity> formationCandidates(LivingEntity owner, float range) {
        Level level = owner.getLevel();
        long tick = level.getGameTime();
        Vec3 pos = owner.position();
        UUID id = owner.getUUID();
        FormationCandidates frame = formationCandidates.get(id);
        if (frame != null && frame.level == level && frame.tick == tick && frame.range == range
                && frame.center.equals(pos)) return frame.targets;

        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, new AABB(pos, pos).inflate(range));
        HostileTargetManager.includeMarkedTargets(level, id, targets,
                t -> HostileTargetManager.withinMarkedFollowRange(owner, t)
                        && owner instanceof Player player && HostileTargetManager.shouldAttackPlayer(t, player));
        frame = new FormationCandidates(level, tick, pos, range, List.copyOf(targets));
        formationCandidates.put(id, frame);
        return frame.targets;
    }

    // ===== 索敌结果快照 =====

    /**
     * 获取指定玩家为中心的索敌结果。
     */
    public CachedTargetSnapshot getTargetSnapshot(UUID ownerUUID, LivingEntity owner, Level level, float searchRange) {
        long currentTick = level.getGameTime();

        CachedTargetSnapshot snapshot = targetSnapshots.get(ownerUUID);
        if (snapshot != null && snapshot.level == level && snapshot.isValid(currentTick) && snapshot.searchRange >= searchRange) {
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
            return HostileTargetManager.shouldAttackPlayer(entity, player);
        };
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, searchBox, canTarget);
        HostileTargetManager.includeMarkedTargets(level, ownerUUID, targets,
                t -> HostileTargetManager.withinMarkedFollowRange(owner, t) && canTarget.test(t));

        snapshot = new CachedTargetSnapshot(level, targets, ownerPos, searchRange, currentTick);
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
        double tieDistance = Double.MAX_VALUE;
        double rangeSq = (double) searchRange * searchRange;
        for (int i = 0; i < snapshot.targets.size(); i++) {
            LivingEntity target = snapshot.targets.get(i);
            if (!target.isAlive() || !HostileTargetManager.withinMarkedFollowRange(owner, target)) continue;
            double dist = queryPos.distanceToSqr(target.position());
            if ((dist < nearestDist || (dist == nearestDist && snapshot.ownerDistances[i] < tieDistance))
                    && (dist <= rangeSq
                    || (allowRangeBypass && HostileTargetManager.isMarkedBy(ownerUUID, target)))) {
                nearestDist = dist;
                tieDistance = snapshot.ownerDistances[i];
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
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < snapshot.targets.size(); i++) {
            LivingEntity target = snapshot.targets.get(i);
            if (!target.isAlive() || !HostileTargetManager.withinMarkedFollowRange(owner, target)) continue;
            if (queryPos.distanceToSqr(target.position()) <= rangeSq || HostileTargetManager.isMarkedBy(ownerUUID, target)) {
                hits.add(i);
            }
        }
        hits.sort(Comparator.<Integer>comparingDouble(i -> queryPos.distanceToSqr(snapshot.targets.get(i).position()))
                .thenComparingDouble(i -> snapshot.ownerDistances[i]));
        List<LivingEntity> result = new ArrayList<>(hits.size());
        for (int i : hits) result.add(snapshot.targets.get(i));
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
        Map<UUID, Entity> swarmEntities = cm.activeEntityView(ownerUUID, SwarmConstructTypes.SWARM);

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
        swarmAttacks.remove(ownerUUID);
        DroneArrayParams.invalidate(ownerUUID);
        pursuitFlights.remove(ownerUUID);
        targetSnapshots.remove(ownerUUID);
        formationCandidates.remove(ownerUUID);
        wingmanScans.remove(ownerUUID);
        shieldStates.remove(ownerUUID);
        repairAssignments.remove(ownerUUID);
    }

    /**
     * 强制使指定玩家的索敌缓存失效
     */
    public void invalidateTargetCache(UUID ownerUUID) {
        targetSnapshots.remove(ownerUUID);
        formationCandidates.remove(ownerUUID);
        wingmanScans.remove(ownerUUID);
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
        // 只在需要完整排序列表时排序。单目标查询用快照建立时的距离处理等距情况。
        private final double[] ownerDistances;
        public final Vec3 queryCenter;
        public final float searchRange;
        private final long createdTick;

        private final Level level;

        CachedTargetSnapshot(Level level, List<LivingEntity> targets, Vec3 queryCenter, float searchRange, long createdTick) {
            this.level = level;
            this.targets = targets;
            ownerDistances = new double[targets.size()];
            for (int i = 0; i < targets.size(); i++) {
                ownerDistances[i] = queryCenter.distanceToSqr(targets.get(i).position());
            }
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
