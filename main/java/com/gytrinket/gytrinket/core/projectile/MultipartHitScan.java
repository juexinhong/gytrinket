package com.gytrinket.gytrinket.core.projectile;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 多体节实体（multi-part entity）的弹道路径命中检测。
 * <p>
 * 无人机子弹、僚机爆破弹等「自实现碰撞」弹射物共用本类：沿本刻到下一刻的线段
 * 找出第一个可命中的碰撞箱。与普通实体不同，多体节生物必须逐个测体节，
 * 原因见下。
 *
 * <h2>为什么不能只测父实体 AABB</h2>
 * 体节（{@link net.minecraftforge.entity.PartEntity}）由父实体用普通对象
 * 持有，<b>不注册进 level 实体列表</b>，因此 {@code level.getEntities(...)}
 * 只会返回父实体；而父实体 AABB 往往只是一小块躯干，伸出去的头、颈、翅、尾、
 * 身体节段全落在它外面：
 * <ul>
 *   <li>原版末影龙：父实体 AABB 是 16×8 的巨型包络且 {@code isPickable() == false}
 *       （原版准星也打不到），真实可打点只有 head / neck / body / tail×3 / wing×2
 *       八个体节；</li>
 *   <li>暮色森林娜迦：父实体 AABB 只有头部 2×2，12 个身体节段沿行进方向拖出 20+ 格；</li>
 *   <li>暮色森林九头蛇、灾变等模组的 boss：同类结构。</li>
 * </ul>
 * Forge 在实体开始追踪时把体节单独登记到 {@link Level#getPartEntities()}，
 * 可直接按弹道查询普通生物并检查登记的体节，无需每发子弹外扩搜索父实体。
 *
 * <h2>父实体 AABB 何时参与判定</h2>
 * <ul>
 *   <li>普通实体（无体节）：照旧只用父实体 AABB；</li>
 *   <li>多体节实体：父实体 AABB 仅在 {@link Entity#isPickable()} 为 true 时参与
 *       ——末影龙的 16×8 包络整块不可选中，若当命中箱，子弹会在离龙身数格外的
 *       空气里“命中”；娜迦/九头蛇父实体可选中，头部 AABB 仍需保留。</li>
 * </ul>
 *
 * <h2>搜索范围</h2>
 * 区域查询的候选扫描盒按 {@link #PART_SEARCH_MARGIN} 外扩：体节可能离父实体很远
 * （娜迦尾节与头相距 20+ 格），只扫弹道邻域会连父实体都找不到、更测不到体节。
 * 外扩只影响候选数量，命中仍由精确线段裁剪决定。
 */
public final class MultipartHitScan {

    /**
     * 多体节父实体探测外扩（格）。
     * <p>
     * 体节相对父实体 AABB 的最大外伸距离：末影龙翼尖约 8 格，娜迦节段可到 20+ 格，
     * 取 16 格覆盖绝大多数多体节生物；再远的目标在弹道邻域里连父实体都扫不到，
     * 加大只会线性增加候选数量。
     */
    public static final double PART_SEARCH_MARGIN = 16.0D;

    /** 弹体自身的命中容差（格），与旧实现保持一致 */
    public static final double DEFAULT_HITBOX_INFLATE = 0.3D;

    private MultipartHitScan() {
    }

    /**
     * 一次命中结果。
     *
     * @param hitbox  真正被击中的碰撞箱实体：普通生物是父实体本身，多体节生物是体节
     * @param target  用于结算的父实体（伤害合并、击退标记、易伤等按父实体记账）
     * @param position 线段与碰撞箱的相交点（子弹停在这里）
     */
    public record Hit(Entity hitbox, LivingEntity target, Vec3 position) {
    }

    /**
     * 沿线段找第一个命中的碰撞箱。
     *
     * @param level        世界
     * @param from         本刻位置
     * @param to           下一刻位置
     * @param hitboxInflate 碰撞箱外扩（格）
     * @param canHit       目标过滤：只对父实体调用（体节继承父实体的过滤结果），
     *                     被拒绝的父实体连同其体节一并跳过
     * @return 最近的命中结果；没有命中返回 null
     */
    @Nullable
    public static Hit findFirstOnPath(Level level, Vec3 from, Vec3 to, double hitboxInflate,
                                      Predicate<Entity> canHit) {
        // AABB.intersects 不包含贴边，留出与原版 clip 相同的浮点余量。
        AABB segmentBox = new AABB(from, to).inflate(hitboxInflate + 1.0E-7D);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, segmentBox, e -> true);
        var registeredParts = level.getPartEntities();
        if (candidates.isEmpty() && registeredParts.isEmpty()) return null;

        Best best = new Best(from, canHit);
        for (LivingEntity target : candidates) {
            Entity[] parts = target.getParts();
            boolean hasParts = parts != null && parts.length > 0;
            if (!hasParts || target.isPickable()) {
                best.offer(target, target, target.getBoundingBox(), to, hitboxInflate);
            }
            // 父实体在弹道内时沿用自身的体节顺序，兼容动态体节。
            if (hasParts) {
                for (Entity part : parts) {
                    if (part != null && segmentBox.intersects(part.getBoundingBox())
                            && part.isAlive() && part.isPickable()) {
                        best.offer(part, target, part.getBoundingBox(), to, hitboxInflate);
                    }
                }
            }
        }

        // 父实体可以远离弹道（如龙翼、娜迦尾部），命中时仍由体节结算倍率。
        for (PartEntity<?> part : registeredParts) {
            if (part == null || !segmentBox.intersects(part.getBoundingBox())
                    || !part.isAlive() || !part.isPickable()) continue;
            if (part.getParent() instanceof LivingEntity target) {
                best.offer(part, target, part.getBoundingBox(), to, hitboxInflate);
            }
        }

        return best.hit;
    }

    /**
     * 区域命中（爆炸/能量波/电弧/近战横扫/蛇形火焰等范围伤害用）：每个父实体只返回一个命中箱。
     * <p>
     * 与弹道路径不同，区域伤害是「体积波及」：父实体 AABB 恒参与判定（与原版爆炸
     * 一致，也避免把末影龙这类不可选中的巨型包络漏掉），再额外测试各体节——
     * 暮色森林娜迦这类「父实体只有头、身体节段拖出 20+ 格」的 boss，爆心落在
     * 身体上时才能被波及。
     * <p>
     * 同一父实体的多个体节同时落在区域内时只取离 {@code reference}（爆心/波心）
     * 最近的一个，保证每个生物每次结算只受一次伤害。
     *
     * @param level       世界
     * @param region      区域查询盒（实际查询会再外扩 {@link #PART_SEARCH_MARGIN}）
     * @param reference   参考点：区域内多个命中箱时取最近的一个（通常是爆心）
     * @param canHit      目标过滤，只对父实体调用
     * @param hitboxTest  命中箱判定（爆炸球/能量波矩形/横扫扇形等各自的几何判定）
     * @param parentBoxRequiresPickable 多体节父实体 AABB 是否要求可选中：
     *        范围伤害传 false（与原版爆炸一致，末影龙等不可选中的巨型包络也要参与）；
     *        光束/射线/接触火焰等精确命中传 true（末影龙 16×8 的空中包络不应算命中）
     * @return 每个命中的父实体一条记录；没有命中返回空列表（可修改列表）
     */
    public static List<Hit> collectInRegion(Level level, AABB region, Vec3 reference,
                                            Predicate<Entity> canHit, Predicate<AABB> hitboxTest,
                                            boolean parentBoxRequiresPickable) {
        return collectInRegion(level, region, reference, canHit, hitboxTest, parentBoxRequiresPickable,
                PART_SEARCH_MARGIN);
    }

    /**
     * 区域查询（可指定体节探测外扩）。
     * <p>
     * 每 tick 执行的热路径（守卫撞退、脉冲索敌、近死索敌、陨石逐 tick 碰撞）应传较小的
     * {@code searchMargin}（如 1~2）：这些机制的判定距离本身很短，远处体节意义不大，
     * 避免每 tick 扫描 30+ 格的区块段。
     */
    public static List<Hit> collectInRegion(Level level, AABB region, Vec3 reference,
                                            Predicate<Entity> canHit, Predicate<AABB> hitboxTest,
                                            boolean parentBoxRequiresPickable, double searchMargin) {
        return collectInRegion(level, region, reference, canHit, hitboxTest, parentBoxRequiresPickable,
                searchMargin, e -> true);
    }

    /** 护盾先用实际形状筛掉远处的普通生物。保留父实体在范围外但体节在范围内的目标。 */
    public static List<Hit> collectShieldHits(Level level, AABB region, Vec3 reference,
                                              Predicate<Entity> canHit, Predicate<AABB> hitboxTest) {
        return collectInRegion(level, region, reference, canHit, hitboxTest, false, PART_SEARCH_MARGIN, target -> {
            if (hitboxTest.test(target.getBoundingBox())) return true;
            Entity[] parts = target.getParts();
            return parts != null && parts.length > 0;
        });
    }

    private static List<Hit> collectInRegion(Level level, AABB region, Vec3 reference,
                                             Predicate<Entity> canHit, Predicate<AABB> hitboxTest,
                                             boolean parentBoxRequiresPickable, double searchMargin,
                                             Predicate<LivingEntity> candidateFilter) {
        AABB queryBox = region.inflate(searchMargin);
        Map<LivingEntity, RegionBest> bestByTarget = new LinkedHashMap<>();

        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, queryBox, candidateFilter)) {
            if (!canHit.test(target)) {
                continue;
            }
            Entity[] parts = target.getParts();
            boolean hasParts = parts != null && parts.length > 0;
            RegionBest best = bestByTarget.get(target);
            if (shouldIncludeParentBox(parentBoxRequiresPickable, hasParts, target.isPickable())) {
                AABB parentBox = target.getBoundingBox();
                if (hitboxTest.test(parentBox)) {
                    best = offerRegionBest(bestByTarget, target, best, target, parentBox, reference);
                }
            }
            if (hasParts) {
                for (Entity part : parts) {
                    if (part == null || !part.isAlive() || !part.isPickable()) {
                        continue;
                    }
                    AABB partBox = part.getBoundingBox();
                    if (hitboxTest.test(partBox)) {
                        best = offerRegionBest(bestByTarget, target, best, part, partBox, reference);
                    }
                }
            }
        }

        // 兜底扫全图已注册 PartEntity，覆盖父实体超出 searchMargin 但额外体节落在 region 内的情况
        for (PartEntity<?> part : level.getPartEntities()) {
            if (part == null || !part.isAlive() || !part.isPickable()) {
                continue;
            }
            AABB partBox = part.getBoundingBox();
            if (!region.intersects(partBox) || !hitboxTest.test(partBox)) {
                continue;
            }
            if (!(part.getParent() instanceof LivingEntity target) || !canHit.test(target)) {
                continue;
            }
            offerRegionBest(bestByTarget, target, bestByTarget.get(target), part, partBox, reference);
        }

        List<Hit> hits = new ArrayList<>(bestByTarget.size());
        for (Map.Entry<LivingEntity, RegionBest> entry : bestByTarget.entrySet()) {
            RegionBest best = entry.getValue();
            hits.add(new Hit(best.hitbox, entry.getKey(), best.hitbox.getBoundingBox().getCenter()));
        }
        return hits;
    }

    /**
     * 区域全命中箱查询（如蓝龙涡流）：返回区域内所有命中的有效碰撞箱。
     * <p>
     * 普通单体生物返回自身；多体节生物按 {@code parentBoxRequiresPickable} 决定父实体是否参与，
     * 并返回区域内<b>每一个</b>存活且可选中的体节，按碰撞箱引用去重。
     */
    public static List<Hit> collectAllHitboxesInRegion(Level level, AABB region,
                                                       Predicate<Entity> canHit, Predicate<AABB> hitboxTest,
                                                       boolean parentBoxRequiresPickable) {
        return collectAllHitboxesInRegion(level, region, canHit, hitboxTest, parentBoxRequiresPickable,
                PART_SEARCH_MARGIN);
    }

    public static List<Hit> collectAllHitboxesInRegion(Level level, AABB region,
                                                       Predicate<Entity> canHit, Predicate<AABB> hitboxTest,
                                                       boolean parentBoxRequiresPickable, double searchMargin) {
        AABB queryBox = region.inflate(searchMargin);
        List<Hit> hits = new ArrayList<>();
        Set<Entity> seenHitboxes = Collections.newSetFromMap(new IdentityHashMap<>());

        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, queryBox, e -> true)) {
            if (!canHit.test(target)) {
                continue;
            }
            Entity[] parts = target.getParts();
            boolean hasParts = parts != null && parts.length > 0;
            if (shouldIncludeParentBox(parentBoxRequiresPickable, hasParts, target.isPickable())) {
                AABB parentBox = target.getBoundingBox();
                if (hitboxTest.test(parentBox) && seenHitboxes.add(target)) {
                    hits.add(new Hit(target, target, parentBox.getCenter()));
                }
            }
            if (hasParts) {
                for (Entity part : parts) {
                    if (part == null || !part.isAlive() || !part.isPickable()) {
                        continue;
                    }
                    AABB partBox = part.getBoundingBox();
                    if (hitboxTest.test(partBox) && seenHitboxes.add(part)) {
                        hits.add(new Hit(part, target, partBox.getCenter()));
                    }
                }
            }
        }

        for (PartEntity<?> part : level.getPartEntities()) {
            if (part == null || !part.isAlive() || !part.isPickable()) {
                continue;
            }
            AABB partBox = part.getBoundingBox();
            if (!region.intersects(partBox) || !hitboxTest.test(partBox)) {
                continue;
            }
            if (!(part.getParent() instanceof LivingEntity target) || !canHit.test(target)) {
                continue;
            }
            if (seenHitboxes.add(part)) {
                hits.add(new Hit(part, target, partBox.getCenter()));
            }
        }

        return hits;
    }

    /**
     * 返回目标离 {@code from} 最近的有效受击箱中心（多体节优先瞄准最近的可选中体节/头部，
     * 避免追踪弹射物或涡流对准末影龙 16×8 空包络中心或远端头部）。
     */
    public static Vec3 closestHitboxCenter(LivingEntity target, Vec3 from) {
        Entity[] parts = target.getParts();
        if (parts == null || parts.length == 0) {
            return target.getBoundingBox().getCenter();
        }
        Vec3 bestPos = null;
        double bestDistSqr = Double.MAX_VALUE;
        if (target.isPickable()) {
            Vec3 center = target.getBoundingBox().getCenter();
            bestPos = center;
            bestDistSqr = from.distanceToSqr(center);
        }
        for (Entity part : parts) {
            if (part == null || !part.isAlive() || !part.isPickable()) {
                continue;
            }
            Vec3 center = part.getBoundingBox().getCenter();
            double distSqr = from.distanceToSqr(center);
            if (distSqr < bestDistSqr) {
                bestDistSqr = distSqr;
                bestPos = center;
            }
        }
        return bestPos != null ? bestPos : target.getBoundingBox().getCenter();
    }

    /** 判断球体（圆心 center、半径 radius）是否与碰撞箱 AABB 相交。 */
    public static boolean intersectsSphere(Vec3 center, double radius, AABB box) {
        double clampedX = Mth.clamp(center.x, box.minX, box.maxX);
        double clampedY = Mth.clamp(center.y, box.minY, box.maxY);
        double clampedZ = Mth.clamp(center.z, box.minZ, box.maxZ);
        double dx = center.x - clampedX;
        double dy = center.y - clampedY;
        double dz = center.z - clampedZ;
        return dx * dx + dy * dy + dz * dz <= radius * radius;
    }

    /** 父实体碰撞箱是否参与区域判定：单体生物恒参与；多体节仅在不要求可选中或父实体可选中时参与。 */
    public static boolean shouldIncludeParentBox(boolean parentBoxRequiresPickable, boolean hasParts, boolean parentPickable) {
        return !parentBoxRequiresPickable || !hasParts || parentPickable;
    }

    /** 计算线段 {@code [from, to]} 与外扩后 AABB 的最近交点（起点已在盒内时返回起点）。 */
    @Nullable
    public static Vec3 clipSegmentToBox(Vec3 from, Vec3 to, AABB box, double inflate) {
        AABB expanded = box.inflate(inflate);
        if (expanded.contains(from)) {
            return from;
        }
        if (from.distanceToSqr(to) < 1.0E-9D) {
            return null;
        }
        return expanded.clip(from, to).orElse(null);
    }

    private static RegionBest offerRegionBest(Map<LivingEntity, RegionBest> bestByTarget, LivingEntity target,
                                              @Nullable RegionBest current, Entity hitbox, AABB box, Vec3 reference) {
        double distSqr = box.getCenter().distanceToSqr(reference);
        if (current == null) {
            RegionBest created = new RegionBest(hitbox, distSqr);
            bestByTarget.put(target, created);
            return created;
        }
        if (distSqr < current.distSqr) {
            current.hitbox = hitbox;
            current.distSqr = distSqr;
        }
        return current;
    }

    private static final class RegionBest {
        private Entity hitbox;
        private double distSqr;

        private RegionBest(Entity hitbox, double distSqr) {
            this.hitbox = hitbox;
            this.distSqr = distSqr;
        }
    }

    /** 最近命中累加器：同一线段上多个碰撞箱取离起点最近的一个 */
    private static final class Best {
        private final Vec3 from;
        private final Predicate<Entity> canHit;
        private Hit hit;
        private double bestDistSqr = Double.MAX_VALUE;

        private Best(Vec3 from, Predicate<Entity> canHit) {
            this.from = from;
            this.canHit = canHit;
        }

        private void offer(Entity hitbox, LivingEntity target, AABB box, Vec3 to, double inflate) {
            Vec3 position = clipSegmentToBox(from, to, box, inflate);
            if (position == null) {
                return;
            }
            double distSqr = from.distanceToSqr(position);
            if (distSqr < bestDistSqr && canHit.test(target)) {
                bestDistSqr = distSqr;
                hit = new Hit(hitbox, target, position);
            }
        }
    }
}
