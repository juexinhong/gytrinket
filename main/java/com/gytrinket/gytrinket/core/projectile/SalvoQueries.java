package com.gytrinket.gytrinket.core.projectile;

import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMissileEntity;
import com.gytrinket.gytrinket.core.explosion.SimulatedExplosion;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 每个维度的连续齐射复用粗筛列表和重复的可视效果。精确命中、敌我关系和体节均随每次判定重算。
 * 维度 tick 结束、跨刻和生物加入时失效。导弹与光束分开，避免长短区域交替淘汰。
 */
public final class SalvoQueries {
    private final ServerLevel level;
    private final Region beams = new Region();
    private final Region blasts = new Region();
    private Map<UUID, SimulatedExplosion.BlastQuery> missileBlasts;
    private Map<UUID, MultipartHitScan.PathCandidates> missilePaths;
    private Map<Launch, List<TurretMissileEntity>> launches;
    private AABB contactArea;
    private List<Entity> neighbors;

    SalvoQueries(ServerLevel level) {
        this.level = level;
    }

    private record Launch(UUID commander, int target, int side, int x, int y, int z) {}
    private static final int DENSE_LAUNCH_COUNT = 4;
    private static final int MAX_LAUNCH_CHECKS = 16;

    /**
     * 同刻、同主、同目标、同一侧的导弹按发射点分格。稀疏时仅合并近乎重合的轨迹。
     * 一格已有四条轨迹后允许相距 0.4 格、方向差约 6.7°（初速 0.18）。
     * 每次最多比较 16 条，超量且没有匹配时仍独立显示。
     */
    @Nullable
    public TurretMissileEntity matchingLaunch(TurretMissileEntity missile, UUID commander,
                                              @Nullable LivingEntity target, int side) {
        if (commander == null || target == null || !target.isAlive()) return null;
        if (launches == null) launches = new HashMap<>();
        Vec3 pos = missile.position();
        Launch key = new Launch(commander, target.getId(), side,
                (int) Math.round(pos.x), (int) Math.round(pos.y), (int) Math.round(pos.z));
        var trails = launches.computeIfAbsent(key, ignored -> new ArrayList<>(DENSE_LAUNCH_COUNT));
        boolean dense = trails.size() >= DENSE_LAUNCH_COUNT;
        double distanceSq = dense ? 0.4 * 0.4 : 0.08 * 0.08;
        double velocitySq = dense ? 0.021 * 0.021 : 0.002 * 0.002;
        Vec3 velocity = missile.getDeltaMovement();
        for (int i = 0; i < trails.size(); i++) {
            var first = trails.get(i);
            if (first != missile && first.position().distanceToSqr(pos) <= distanceSq
                    && first.getDeltaMovement().distanceToSqr(velocity) <= velocitySq
                    && !first.isRemoved() && first.isAddedToWorld()) return first;
        }
        if (trails.size() < MAX_LAUNCH_CHECKS) trails.add(missile);
        return null;
    }

    public MultipartHitScan.PathCandidates missilePaths() {
        return missilePaths(null);
    }

    /** 敌方构造体依然可命中，按指挥者隔离同刻路径粗筛。 */
    public MultipartHitScan.PathCandidates missilePaths(UUID commander) {
        if (missilePaths == null) missilePaths = new HashMap<>();
        var paths = missilePaths.get(commander);
        if (paths == null) {
            paths = new MultipartHitScan.PathCandidates(level, commander);
            missilePaths.put(commander, paths);
        }
        return paths;
    }

    /** 同主炮台密集时，爆炸半径外的多体节搜索也会覆盖整排友军。每位主人只做一次粗筛。 */
    public SimulatedExplosion.BlastQuery missileBlasts(UUID commander) {
        if (commander == null) return this::blastHits;
        if (missileBlasts == null) missileBlasts = new HashMap<>();
        var hits = missileBlasts.get(commander);
        if (hits == null) {
            Region region = new Region();
            region.filter = target -> !(target instanceof Player)
                    && !(target instanceof AbstractConstructEntity c && commander.equals(c.getOwnerUUID()));
            hits = new MissileBlasts(region);
            missileBlasts.put(commander, hits);
        }
        return hits;
    }

    void invalidateContacts() {
        contactArea = null;
    }

    /** 只剔除固定无碰撞的导弹。载具、玩家和其它模组实体仍逐台检查实时碰撞规则。 */
    List<Entity> neighbors(AABB box) {
        if (contactArea == null || contactArea.minX > box.minX || contactArea.maxX < box.maxX
                || contactArea.minY > box.minY || contactArea.maxY < box.maxY
                || contactArea.minZ > box.minZ || contactArea.maxZ < box.maxZ) {
            contactArea = box.inflate(5);
            neighbors = level.getEntities((Entity) null, contactArea, e -> e.getClass() != TurretMissileEntity.class);
        }
        return neighbors;
    }

    public List<MultipartHitScan.Hit> beamHits(AABB region, Vec3 start, Predicate<Entity> eligible,
                                                Predicate<AABB> intersects) {
        return beams.scan(region, start, eligible, intersects, true);
    }

    public List<MultipartHitScan.Hit> blastHits(AABB region, Vec3 center, Predicate<Entity> eligible,
                                                 Predicate<AABB> intersects) {
        return blasts.scan(region, center, eligible, intersects, false);
    }

    /** 一位指挥者一刻一份。先按中心定位小格，再检查最终半径和距离。 */
    private static final class MissileBlasts implements SimulatedExplosion.BlastQuery {
        private record Pulse(int x, int y, int z, double radius) {}
        private final Region region;
        private final Map<Pulse, Vec3> pulses = new HashMap<>();

        MissileBlasts(Region region) {
            this.region = region;
        }

        @Override
        public boolean showEffect(Vec3 center, double radius) {
            double spacing = Math.max(0.125, Math.min(1.0, radius * 0.32));
            Pulse key = new Pulse((int) Math.round(center.x / spacing), (int) Math.round(center.y / spacing),
                    (int) Math.round(center.z / spacing), radius);
            Vec3 first = pulses.putIfAbsent(key, center);
            return first == null || first.distanceToSqr(center) > spacing * spacing;
        }

        @Override
        public List<MultipartHitScan.Hit> find(AABB area, Vec3 center, Predicate<Entity> eligible,
                                                Predicate<AABB> intersects) {
            return region.scan(area, center, eligible, intersects, false);
        }
    }

    private final class Region {
        private AABB area;
        private List<LivingEntity> targets;
        private Predicate<LivingEntity> filter;

        List<MultipartHitScan.Hit> scan(AABB region, Vec3 reference, Predicate<Entity> eligible,
                                         Predicate<AABB> intersects, boolean requirePickable) {
            AABB query = region.inflate(MultipartHitScan.PART_SEARCH_MARGIN);
            if (area == null || area.minX > query.minX || area.maxX < query.maxX
                    || area.minY > query.minY || area.maxY < query.maxY
                    || area.minZ > query.minZ || area.maxZ < query.maxZ) {
                area = query.inflate(8.0);
                targets = filter == null ? level.getEntitiesOfClass(LivingEntity.class, area)
                        : level.getEntitiesOfClass(LivingEntity.class, area, filter);
            }
            return MultipartHitScan.collectCandidates(level, region, reference, eligible, intersects,
                    requirePickable, targets, query);
        }
    }
}
