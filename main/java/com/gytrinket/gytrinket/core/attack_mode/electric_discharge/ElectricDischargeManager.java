package com.gytrinket.gytrinket.core.attack_mode.electric_discharge;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.burn.BurnManager;
import com.gytrinket.gytrinket.core.burn.IBurnSource;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.ignite.IIgniteSource;
import com.gytrinket.gytrinket.core.ignite.IgniteManager;
import com.gytrinket.gytrinket.core.modifier.player.attack.AttackSpeedManager;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 电能释放管理器（3D 立体还原《Nova Drift》Discharge 机制）
 * <p>
 * 还原要点：
 * <ul>
 *   <li><b>自伤逻辑（原版 × 1/5）</b>：按不含模组修正的基础攻速换算 60 FPS 间隔帧 {@code rof60 = 60 / baseAttackSpeed}，
 *       护盾自伤 {@code 0.15 * rof60 / 5 = 1.8 / baseAttackSpeed}；仅护盾值 > 0 时触发。</li>
 *   <li><b>帧级接触灼烧（原版 × 1/100）</b>：每刻（= 3 帧 60 FPS）基础接触灼烧
 *       {@code (0.85 + 0.5125 * rof60) * 3 / 100 * shieldEffect * burnScale}，
 *       逐刻实时检测 3D 闪电胶囊段与敌对目标碰撞箱相交，同道闪电按 {@code rootId} 去重、
 *       不同道闪电线性叠加，并通过 {@link BurnManager#applyBurnChargeImmediate} 逐刻注入 1 秒灼烧累加器。</li>
 *   <li><b>同源刷新点燃</b>：接触灼烧命中时通过 {@link IgniteManager#applyOrRefreshIgnite} 施加/刷新
 *       3 秒（1.2/秒）不可叠加的 {@code electric_discharge} 点燃。</li>
 *   <li><b>3D 前向锥体链式索敌与尺度不变分形树</b>：射程与粗细按原版 {@code 0.775 + 0.00675 * rof60} 随攻速与护盾属性增长，
 *       主干与主分支在 3D 前向锥体内自动弧向邻近敌对目标，并保留 1/3 概率副翼电弧。</li>
 * </ul>
 */
public class ElectricDischargeManager {

    /** 单次索敌最大目标数量 */
    private static final int MAX_TARGETS = 6;

    /** 蜂群修复闪电的固定段数 */
    private static final int SWARM_REPAIR_SEGMENT_COUNT = 10;

    /** 电能释放专属点燃名称（同源不叠层，重复命中刷新持续时间） */
    public static final String IGNITE_NAME = "electric_discharge";

    // ===== 《Nova Drift》Discharge 核心数值常量与 MC 缩放比例 =====
    /** 原版基础接触灼烧（60 FPS 每帧） */
    public static final double ND_BASE_BURN_PER_FRAME60 = 0.85;
    /** 原版按 ROF 缩放的接触灼烧系数（60 FPS 每帧每 ROF 帧） */
    public static final double ND_SCALING_BURN_PER_ROF60 = 0.5125;
    /** 原版基础自伤系数（每 ROF 帧） */
    public static final double ND_SELF_DAMAGE_PER_ROF60 = 0.15;
    /** 伤害缩放：原版 1/100 */
    public static final double MC_DAMAGE_SCALE = 0.01;
    /** 自伤缩放：原版 1/5 */
    public static final double MC_SELF_DAMAGE_SCALE = 0.2;
    /** 1 MC tick (20 TPS) 对应的 Nova Drift 帧数 (60 FPS) */
    public static final double FRAMES60_PER_MC_TICK = 3.0;
    /** 最低基础攻速保护（防止外部模组极低攻速导致数值溢出） */
    public static final double MIN_BASE_ATTACK_SPEED = 0.2;

    /** 服务端活跃闪电表（rootId -> 活跃闪电实例，用于逐 tick 3D 实时接触灼烧） */
    private static final Map<UUID, ActiveLightningBolt> ACTIVE_BOLTS = new LinkedHashMap<>();

    /**
     * 单条活跃 3D 闪电段（与客户端延申进度严格同步）
     */
    private record ActiveSegment(Vec3 start, Vec3 end, AABB broadBox, float hitRadiusSq,
                                 float startTick, float endTick) {}

    /**
     * 服务端活跃闪电实例（对应 Nova Drift 中共享同一 {@code root} 的一条闪电链）
     */
    private static final class ActiveLightningBolt {
        final UUID rootId;
        final ServerLevel level;
        final Player attacker;
        final List<ActiveSegment> segments;
        final AABB boltBounds;
        final float contactBurnPerTick;
        final int maxAgeTicks;
        int ageTicks;

        ActiveLightningBolt(UUID rootId, ServerLevel level, Player attacker,
                            List<ActiveSegment> segments, AABB boltBounds,
                            float contactBurnPerTick, int maxAgeTicks) {
            this.rootId = rootId;
            this.level = level;
            this.attacker = attacker;
            this.segments = segments;
            this.boltBounds = boltBounds;
            this.contactBurnPerTick = contactBurnPerTick;
            this.maxAgeTicks = maxAgeTicks;
            this.ageTicks = 0;
        }
    }

    // ===== 纯数学换算方法（供运行时与回归测试共用） =====

    /**
     * 将 MC 基础攻速（次/秒）换算为《Nova Drift》60 FPS 下的攻击间隔帧数 {@code ROF}。
     */
    public static double computeRof60(double baseAttackSpeed) {
        return 60.0 / Math.max(MIN_BASE_ATTACK_SPEED, baseAttackSpeed);
    }

    /**
     * 计算单次电能释放的护盾自伤（原版 {@code 0.15 * ROF} 缩放 1/5 = {@code 1.8 / attackSpeed}）。
     */
    public static float computeShieldSelfDamage(double baseAttackSpeed) {
        return (float) (ND_SELF_DAMAGE_PER_ROF60 * computeRof60(baseAttackSpeed) * MC_SELF_DAMAGE_SCALE);
    }

    /**
     * 计算单道闪电每 MC tick（= 3 帧 60 FPS）注入灼烧累加器的接触灼烧量（原版 1/100 缩放）。
     */
    public static float computeContactBurnPerTick(double baseAttackSpeed, double shieldEffect, double burnScale) {
        double rof60 = computeRof60(baseAttackSpeed);
        double ndPerMcTick = (ND_BASE_BURN_PER_FRAME60 + ND_SCALING_BURN_PER_ROF60 * rof60) * FRAMES60_PER_MC_TICK;
        return (float) (ndPerMcTick * MC_DAMAGE_SCALE * Math.max(0.0, shieldEffect) * Math.max(0.0, burnScale));
    }

    /**
     * 计算闪电总射程（格）：按原版 {@code 0.775 + 0.00675 * ROF} 与链段增长叠加，并受护盾效果半径影响。
     */
    public static double computeLightningLength(double baseAttackSpeed, double shieldEffectRadius, double random01) {
        double rof60 = computeRof60(baseAttackSpeed);
        double boltScale = 0.775 + 0.00675 * rof60;
        double chainScale = 0.85 + Math.min(0.95, rof60 * 0.009);
        double reachFactor = Math.min(2.8, boltScale * chainScale);
        return (4.8 + Mth.clamp(random01, 0.0, 1.0) * 1.8) * reachFactor * Math.max(0.1, shieldEffectRadius);
    }

    /**
     * 计算视觉核心最大半径：同时随射程与 {@code shield_effect} 增长（对应原版 {@code image_yscale} 缩放）。
     */
    public static float computeVisualMaxWidth(double lightningLength, double shieldEffect) {
        double scale = Math.pow(Math.max(lightningLength, 2.0) / 6.0, 0.30)
                * Math.pow(Math.max(0.4, shieldEffect), 0.25);
        return (float) Mth.clamp(0.036 * scale, 0.024, 0.11);
    }

    /**
     * 计算单条闪电的视觉生命周期（刻），与客户端延申节奏保持一致。
     */
    public static int computeVisualDurationTicks(double mainLength, int burnDurationTicks) {
        int base = (int) Math.floor(6.0 + Math.min(6.0, 2.2 * Math.log1p(Math.max(0.0, mainLength) / 4.0)));
        return Math.max(Math.max(7, burnDurationTicks + 2), base);
    }

    /**
     * 释放电能
     */
    public static void releaseElectric(Player player) {
        if (player == null || player.getLevel().isClientSide()) {
            return;
        }

        boolean hasElectricItem = PlayerStoreUtils.hasActiveItem(player, Config::isElectricDischargeItem);
        if (!hasElectricItem) {
            return;
        }

        // 检查护盾值不为 0（破盾时无法释放）
        double currentShield = ShieldManager.getCurrentShield(player.getUUID());
        if (currentShield <= 0) {
            return;
        }

        // 不含模组修正的基础攻速
        double baseAttackSpeed = AttackSpeedManager.getBaseAttackSpeed(player);
        float shieldSelfDamage = computeShieldSelfDamage(baseAttackSpeed);

        // 应用护盾自伤（走 ShieldSelfDamageReductionHandler 与 ShieldHandler）
        DamageSource shieldSelfDamageSource = ModDamageTypes.getShieldSelfDamageSource(player.getLevel());
        player.hurt(shieldSelfDamageSource, shieldSelfDamage);

        Random random = new Random();
        double shieldEffectRadius = AttributeManager.getGroupAttribute(player.getUUID(), "shield_effect_radius");
        double shieldEffect = AttributeManager.getGroupAttribute(player.getUUID(), "shield_effect");
        double lightningLength = computeLightningLength(baseAttackSpeed, shieldEffectRadius, random.nextDouble());
        float visualMaxWidth = computeVisualMaxWidth(lightningLength, shieldEffect);

        int burnDurationTicks = Math.max(1, (int) Math.round(DefsQueries.resolveMechanicValue(
                player.getServer(), player.getUUID(),
                "electric_discharge_items", "burn_duration",
                MechanicValueDefs.defaultValueOf("electric_discharge_items", "burn_duration", 5.0))));
        double burnScale = Math.max(0.0, DefsQueries.resolveMechanicValue(
                player.getServer(), player.getUUID(),
                "electric_discharge_items", "burn_charge",
                MechanicValueDefs.defaultValueOf("electric_discharge_items", "burn_charge", 1.0)));
        float contactBurnPerTick = computeContactBurnPerTick(baseAttackSpeed, shieldEffect, burnScale);

        if (ShieldTransferManager.isShieldTransferEnabled(player.getUUID())) {
            // 护盾移植模式：在每个被保护实体位置释放（无受保护实体时玩家自身不触发）
            List<LivingEntity> protectedEntities = ShieldTransferManager.getProtectedEntities(player.getUUID(), player.getLevel());
            for (LivingEntity entity : protectedEntities) {
                if (entity == null || !entity.isAlive()) {
                    continue;
                }
                Vec3 origin = entity.position().add(0, 0.6 * entity.getBbHeight(), 0);
                Vec3 fallbackDir = entity.getLookAngle().lengthSqr() > 1e-4
                        ? entity.getLookAngle().normalize()
                        : player.getLookAngle().normalize();
                dispatchFromOrigin(player, origin, fallbackDir, lightningLength, visualMaxWidth,
                        contactBurnPerTick, burnDurationTicks, random);
            }
        } else {
            Vec3 origin = player.position().add(0, 0.6 * player.getBbHeight(), 0);
            Vec3 fallbackDir = player.getLookAngle().normalize();
            dispatchFromOrigin(player, origin, fallbackDir, lightningLength, visualMaxWidth,
                    contactBurnPerTick, burnDurationTicks, random);
        }
    }

    /**
     * 从指定护盾原点发射主闪电（3D 前向锥体链式索敌）及原版风格 1/3 概率副翼电弧。
     */
    private static void dispatchFromOrigin(Player player, Vec3 origin, Vec3 fallbackDir,
                                           double lightningLength, float visualMaxWidth,
                                           float contactBurnPerTick, int burnDurationTicks, Random random) {
        List<LivingEntity> targets = findHostileTargets(player, origin, lightningLength * 0.80);
        List<Vec3> targetCenters = new ArrayList<>(targets.size());
        for (LivingEntity target : targets) {
            targetCenters.add(target.position().add(0, target.getBbHeight() * 0.5, 0));
        }

        Set<Integer> usedTargetIndices = new HashSet<>();
        List<LightningSegment> primarySegments = generateFractalLightningWithTargets(
                origin, fallbackDir, targetCenters, lightningLength, random, usedTargetIndices);
        spawnActiveBolt(player, primarySegments, lightningLength, visualMaxWidth,
                contactBurnPerTick, burnDurationTicks);

        // 还原 Nova Drift dischargeSpawn 的 1/3 概率额外副翼电弧（优先弧向主干未覆盖的侧翼目标，避免对单目标随机双倍爆发）
        if (random.nextInt(3) == 0) {
            double sideLen = lightningLength * (0.55 + random.nextDouble() * 0.22);
            List<Vec3> flankingTargets = new ArrayList<>();
            for (int i = 0; i < targetCenters.size(); i++) {
                if (!usedTargetIndices.contains(i) && origin.distanceTo(targetCenters.get(i)) <= sideLen * 0.95) {
                    flankingTargets.add(targetCenters.get(i));
                }
            }
            Vec3 sideDir;
            if (!flankingTargets.isEmpty()) {
                sideDir = flankingTargets.get(0).subtract(origin).normalize();
            } else {
                // 3D 球面随机侧向（避开正前方主干方向）
                Vec3[] basis = buildOrthonormalBasis(fallbackDir);
                double az = random.nextDouble() * Math.PI * 2.0;
                double elev = Math.toRadians(55.0 + random.nextDouble() * 85.0);
                Vec3 perp = basis[1].scale(Math.cos(az)).add(basis[2].scale(Math.sin(az)));
                sideDir = basis[0].scale(Math.cos(elev)).add(perp.scale(Math.sin(elev))).normalize();
            }
            List<LightningSegment> sideSegments = generateFractalLightningWithTargets(
                    origin, sideDir, flankingTargets, sideLen, random, new HashSet<>());
            spawnActiveBolt(player, sideSegments, sideLen, visualMaxWidth * 0.78f,
                    contactBurnPerTick, burnDurationTicks);
        }
    }

    /**
     * 注册服务端活跃闪电并下发客户端渲染。
     */
    private static void spawnActiveBolt(Player player, List<LightningSegment> segments, double nominalLength,
                                        float visualMaxWidth, float contactBurnPerTick, int burnDurationTicks) {
        if (segments.isEmpty() || !(player.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        int visualDuration = computeVisualDurationTicks(nominalLength, burnDurationTicks);
        double totalLength = 0.0;
        for (LightningSegment seg : segments) {
            totalLength += seg.start().distanceTo(seg.end());
        }

        LightningRenderData layout = new LightningRenderData(segments, 0L, visualDuration, totalLength, visualMaxWidth);
        float extendDuration = layout.getExtendDuration();
        List<ActiveSegment> activeSegments = new ArrayList<>(layout.getStrokes().size());
        float maxEndTick = burnDurationTicks;
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;

        for (LightningRenderData.Stroke stroke : layout.getStrokes()) {
            float startTick = extendDuration * stroke.startFraction();
            float endTick = startTick + burnDurationTicks;
            maxEndTick = Math.max(maxEndTick, endTick);

            float segWidth = visualMaxWidth * Math.max(stroke.startWidthFactor(), stroke.endWidthFactor());
            float hitRadius = stroke.branchDepth() >= 2
                    ? Math.max(0.32f, 0.25f + segWidth * 3.5f)
                    : (float) Mth.clamp(0.38 + segWidth * 4.5, 0.42, 1.15);

            Vec3 a = stroke.start();
            Vec3 b = stroke.end();
            double x0 = Math.min(a.x, b.x) - hitRadius;
            double y0 = Math.min(a.y, b.y) - hitRadius;
            double z0 = Math.min(a.z, b.z) - hitRadius;
            double x1 = Math.max(a.x, b.x) + hitRadius;
            double y1 = Math.max(a.y, b.y) + hitRadius;
            double z1 = Math.max(a.z, b.z) + hitRadius;
            AABB box = new AABB(x0, y0, z0, x1, y1, z1);
            minX = Math.min(minX, x0); minY = Math.min(minY, y0); minZ = Math.min(minZ, z0);
            maxX = Math.max(maxX, x1); maxY = Math.max(maxY, y1); maxZ = Math.max(maxZ, z1);
            activeSegments.add(new ActiveSegment(a, b, box, hitRadius * hitRadius, startTick, endTick));
        }

        if (activeSegments.isEmpty()) {
            return;
        }
        AABB boltBounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        UUID rootId = UUID.randomUUID();
        int maxAge = Math.max(1, (int) Math.ceil(maxEndTick));
        ACTIVE_BOLTS.put(rootId, new ActiveLightningBolt(
                rootId, serverLevel, player, activeSegments, boltBounds, contactBurnPerTick, maxAge));

        NetworkHandler.sendLightningToAll(serverLevel, segments, visualDuration, visualMaxWidth);
    }

    /**
     * 每服务端 tick 更新：按维度合并为单次实体查询，逐级 AABB 粗筛 + 3D 胶囊精确相交判定，
     * 同道闪电按 {@code rootId} 去重、不同道闪电线性叠加注入灼烧累加器，并刷新同源 3 秒点燃。
     */
    public static void tick() {
        if (ACTIVE_BOLTS.isEmpty()) {
            return;
        }

        Map<ServerLevel, List<ActiveLightningBolt>> boltsByLevel = new HashMap<>();
        List<UUID> finishedBolts = new ArrayList<>();

        for (ActiveLightningBolt bolt : ACTIVE_BOLTS.values()) {
            if (bolt.attacker == null || !bolt.attacker.isAlive() || bolt.attacker.getLevel() != bolt.level) {
                finishedBolts.add(bolt.rootId);
                continue;
            }
            boltsByLevel.computeIfAbsent(bolt.level, k -> new ArrayList<>()).add(bolt);
        }

        Map<LivingEntity, Map<Player, Float>> tickBurnCharges = new HashMap<>();

        // 每个维度按空间聚类合并宽相查询（邻近闪电合并为 1 次实体扫描；相距较远的玩家/构造体各自局部查询，避免巨型 AABB）
        for (Map.Entry<ServerLevel, List<ActiveLightningBolt>> levelEntry : boltsByLevel.entrySet()) {
            ServerLevel level = levelEntry.getKey();
            List<ActiveLightningBolt> bolts = levelEntry.getValue();

            List<AABB> clusterBounds = new ArrayList<>();
            List<List<ActiveLightningBolt>> clusters = new ArrayList<>();
            for (ActiveLightningBolt bolt : bolts) {
                int matched = -1;
                for (int i = 0; i < clusterBounds.size(); i++) {
                    if (clusterBounds.get(i).inflate(32.0).intersects(bolt.boltBounds)) {
                        matched = i;
                        break;
                    }
                }
                if (matched >= 0) {
                    clusterBounds.set(matched, clusterBounds.get(matched).minmax(bolt.boltBounds));
                    clusters.get(matched).add(bolt);
                } else {
                    clusterBounds.add(bolt.boltBounds);
                    List<ActiveLightningBolt> group = new ArrayList<>();
                    group.add(bolt);
                    clusters.add(group);
                }
            }

            for (int c = 0; c < clusters.size(); c++) {
                // 外扩体节探测边距，保证多体节 Boss（末影龙/娜迦等）的伸出体节也能被一次性扫到
                AABB searchBox = clusterBounds.get(c).inflate(MultipartHitScan.PART_SEARCH_MARGIN);
                List<Entity> candidates = level.getEntities((Entity) null, searchBox, e -> e instanceof LivingEntity);
                if (candidates.isEmpty()) continue;

                List<ActiveLightningBolt> clusterBolts = clusters.get(c);
                for (Entity candidate : candidates) {
                    if (!(candidate instanceof LivingEntity target) || !target.isAlive()) {
                        continue;
                    }
                    Entity[] parts = target.getParts();
                    AABB parentBox = target.getBoundingBox();

                    for (ActiveLightningBolt bolt : clusterBolts) {
                        if (!isValidTarget(target, bolt.attacker)) {
                            continue;
                        }
                        // 1 级粗筛：整条闪电包围盒先排除无关目标（多体节时逐体节测粗筛）
                        if (boltIntersectsTarget(bolt, parentBox, parts)) {
                            // 同道闪电（同 rootId）命中即短路，保证每 tick 每道闪电只结算一次；不同道线性累加
                            tickBurnCharges.computeIfAbsent(target, ignored -> new LinkedHashMap<>())
                                    .merge(bolt.attacker, bolt.contactBurnPerTick, Float::sum);
                        }
                    }
                }
            }
        }

        for (ActiveLightningBolt bolt : ACTIVE_BOLTS.values()) {
            bolt.ageTicks++;
            if (bolt.ageTicks >= bolt.maxAgeTicks) {
                finishedBolts.add(bolt.rootId);
            }
        }

        // 逐刻（帧级）写入灼烧累加器（绕过 5 刻冷却）+ 刷新同源 3 秒不可叠加点燃
        for (var entry : tickBurnCharges.entrySet()) {
            LivingEntity target = entry.getKey();
            if (!target.isAlive()) continue;

            // 保留各玩家的充能贡献，点燃仍只刷新同一个电能释放效果。
            ElectricDischargeSource igniteSource = null;
            float largestCharge = -1.0f;
            for (var contribution : entry.getValue().entrySet()) {
                var source = new ElectricDischargeSource(contribution.getKey());
                float charge = contribution.getValue();
                BurnManager.applyBurnChargeImmediate(target, charge, source);
                if (charge > largestCharge) {
                    largestCharge = charge;
                    igniteSource = source;
                }
            }
            IgniteManager.applyOrRefreshIgnite(target, igniteSource, IGNITE_NAME);
        }

        for (UUID id : finishedBolts) {
            ACTIVE_BOLTS.remove(id);
        }
    }

    /**
     * 判断指定活跃闪电在当前 tick 是否与目标（含多体节实体）的任一碰撞箱相交。
     * 命中任意活跃段即刻短路返回 true（同道闪电天然去重）。
     */
    private static boolean boltIntersectsTarget(ActiveLightningBolt bolt, AABB parentBox, Entity[] parts) {
        if (boltIntersectsBox(bolt, parentBox)) {
            return true;
        }
        if (parts != null && parts.length > 0) {
            for (Entity part : parts) {
                if (part != null && part.isAlive() && boltIntersectsBox(bolt, part.getBoundingBox())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean boltIntersectsBox(ActiveLightningBolt bolt, AABB targetBox) {
        if (!bolt.boltBounds.intersects(targetBox)) {
            return false;
        }
        float age = bolt.ageTicks;
        for (ActiveSegment seg : bolt.segments) {
            if (age + 0.5f < seg.startTick || age >= seg.endTick) {
                continue;
            }
            // 2 级粗筛：单段外扩 AABB 不交则直接跳过，零开销
            if (!seg.broadBox.intersects(targetBox)) {
                continue;
            }
            // 3 级精检：3D 线段到目标 AABB 精确距离 <= 胶囊半径
            if (segmentToAabbDistSq(seg.start, seg.end, targetBox) <= seg.hitRadiusSq) {
                return true;
            }
        }
        return false;
    }

    /**
     * 计算 3D 线段 [a, b] 到轴对齐包围盒 box 的最小距离平方（零临时对象分配）。
     */
    public static double segmentToAabbDistSq(Vec3 a, Vec3 b, AABB box) {
        if (box.contains(a) || box.contains(b) || box.clip(a, b).isPresent()) {
            return 0.0;
        }
        double ax = a.x, ay = a.y, az = a.z;
        double dx = b.x - ax, dy = b.y - ay, dz = b.z - az;
        // 点到 AABB 的距离平方在 t ∈ [0,1] 上是凸单峰函数，黄金分割 7 步精度 < 1e-4
        double lo = 0.0;
        double hi = 1.0;
        double invPhi = 0.6180339887498949;
        double x1 = hi - invPhi * (hi - lo);
        double x2 = lo + invPhi * (hi - lo);
        double f1 = pointToAabbDistSq(ax + dx * x1, ay + dy * x1, az + dz * x1, box);
        double f2 = pointToAabbDistSq(ax + dx * x2, ay + dy * x2, az + dz * x2, box);
        for (int iter = 0; iter < 7; iter++) {
            if (f1 < f2) {
                hi = x2;
                x2 = x1;
                f2 = f1;
                x1 = hi - invPhi * (hi - lo);
                f1 = pointToAabbDistSq(ax + dx * x1, ay + dy * x1, az + dz * x1, box);
            } else {
                lo = x1;
                x1 = x2;
                f1 = f2;
                x2 = lo + invPhi * (hi - lo);
                f2 = pointToAabbDistSq(ax + dx * x2, ay + dy * x2, az + dz * x2, box);
            }
        }
        double bestMid = Math.min(f1, f2);
        double endMin = Math.min(pointToAabbDistSq(ax, ay, az, box), pointToAabbDistSq(b.x, b.y, b.z, box));
        return Math.min(bestMid, endMin);
    }

    private static double pointToAabbDistSq(double px, double py, double pz, AABB box) {
        double dx = px < box.minX ? box.minX - px : (px > box.maxX ? px - box.maxX : 0.0);
        double dy = py < box.minY ? box.minY - py : (py > box.maxY ? py - box.maxY : 0.0);
        double dz = pz < box.minZ ? box.minZ - pz : (pz > box.maxZ ? pz - box.maxZ : 0.0);
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * 查找附近的敌对目标（按距离升序，上限 MAX_TARGETS）
     */
    private static List<LivingEntity> findHostileTargets(Player player, Vec3 origin, double searchRadius) {
        ServerLevel level = (ServerLevel) player.getLevel();
        AABB searchBox = new AABB(
                origin.x() - searchRadius,
                origin.y() - searchRadius,
                origin.z() - searchRadius,
                origin.x() + searchRadius,
                origin.y() + searchRadius,
                origin.z() + searchRadius
        );

        return level.getEntitiesOfClass(LivingEntity.class, searchBox, entity -> {
            if (!isValidTarget(entity, player)) return false;
            boolean isAttackingPlayer = false;
            if (entity instanceof Mob mob) {
                isAttackingPlayer = mob.getTarget() == player;
            }
            return isAttackingPlayer || entity.hasLineOfSight(player);
        }).stream()
                .sorted(Comparator.comparingDouble(e -> e.position().distanceToSqr(origin)))
                .limit(MAX_TARGETS)
                .collect(Collectors.toList());
    }

    /**
     * 检查是否为有效目标
     */
    private static boolean isValidTarget(LivingEntity entity, Player player) {
        return HostileTargetManager.shouldAttackPlayer(entity, player);
    }

    /**
     * 生成尺度不变的 3D 分形闪电树（单目标快捷入口，兼容回归测试与开发命令）。
     */
    public static List<LightningSegment> generateFractalLightningSegments(Vec3 start, Vec3 targetPoint,
                                                                          double totalLength, Random random) {
        Vec3 delta = targetPoint.subtract(start);
        double dist = delta.length();
        Vec3 dir = dist > 1e-4 ? delta.normalize() : new Vec3(0, 0, 1);
        List<Vec3> targets = dist > 0.35 ? List.of(targetPoint) : List.of();
        return generateFractalLightningWithTargets(start, dir, targets, totalLength, random, new HashSet<>());
    }

    /**
     * 生成带 3D 前向锥体链式索敌的尺度不变分形闪电树（主干 + 主分支 + 2 级细支 + 先导短刺）。
     * <p>
     * 对应《Nova Drift》{@code oChain_Alarm_0} 的 2D 三角索敌并推广到 3D 锥体：
     * 主干优先命中最近目标，若有剩余长度则在前向 55° 锥体内继续链式弧向后续目标；
     * 主分支亦可在各自 48° 锥体内自动锁向侧翼未命中目标。
     */
    public static List<LightningSegment> generateFractalLightningWithTargets(
            Vec3 start, Vec3 fallbackDir, List<Vec3> targetCenters,
            double totalLength, Random random, Set<Integer> usedTargetIndices) {
        List<LightningSegment> segments = new ArrayList<>();
        double effectiveLength = Math.max(0.8, totalLength);
        double minSegLen = computeMinSegmentLength(effectiveLength);
        int maxDepth = 5;

        Vec3 dir = fallbackDir.lengthSqr() > 1e-6 ? fallbackDir.normalize() : new Vec3(0, 0, 1);
        List<Vec3> mainPath = new ArrayList<>();
        double phi = random.nextDouble() * Math.PI * 2.0;

        Vec3 cursor = start;
        double remaining = effectiveLength;
        Vec3 travelDir = dir;

        if (!targetCenters.isEmpty()) {
            // 第一跳：必定命中最近目标（下标 0）
            Vec3 firstTarget = targetCenters.get(0);
            double firstDist = cursor.distanceTo(firstTarget);
            if (firstDist > 0.35) {
                double legMinSeg = Math.min(minSegLen, Math.max(0.22, firstDist / 4.2));
                List<Vec3> leg = subdivideBolt(cursor, firstTarget, legMinSeg, maxDepth, 1.0, phi, random);
                mainPath.addAll(leg);
                travelDir = firstTarget.subtract(cursor).normalize();
                cursor = firstTarget;
                remaining = Math.max(0.0, effectiveLength - firstDist);
                usedTargetIndices.add(0);
                phi += Math.PI;
            }

            // 后续链跳（最多额外链向 2 个前向 55° 3D 锥体内的邻近目标）
            double cosMainCone = Math.cos(Math.toRadians(55.0));
            for (int hop = 0; hop < 2 && remaining > 0.85; hop++) {
                int nextIdx = findBestConeTarget(cursor, travelDir, targetCenters, usedTargetIndices,
                        0.45, remaining * 1.05, cosMainCone);
                if (nextIdx < 0) {
                    break;
                }
                Vec3 nextTarget = targetCenters.get(nextIdx);
                double hopDist = cursor.distanceTo(nextTarget);
                double legMinSeg = Math.min(minSegLen, Math.max(0.22, hopDist / 3.8));
                List<Vec3> leg = subdivideBolt(cursor, nextTarget, legMinSeg, maxDepth, 0.92, phi, random);
                for (int i = 1; i < leg.size(); i++) {
                    mainPath.add(leg.get(i));
                }
                travelDir = nextTarget.subtract(cursor).normalize();
                cursor = nextTarget;
                remaining = Math.max(0.0, remaining - hopDist);
                usedTargetIndices.add(nextIdx);
                phi += Math.PI;
            }
        }

        // 若主路径尚未生成（无目标）或穿过目标后仍有剩余长度，沿前向自然延申
        if (mainPath.isEmpty()) {
            Vec3 endPoint = start.add(travelDir.scale(effectiveLength));
            mainPath.addAll(subdivideBolt(start, endPoint, minSegLen, maxDepth, 1.0, phi, random));
        } else if (remaining > 0.35) {
            Vec3 prev = mainPath.size() >= 2 ? mainPath.get(mainPath.size() - 2) : start;
            Vec3 arriveDir = cursor.subtract(prev);
            Vec3 baseDir = arriveDir.lengthSqr() > 1e-6
                    ? travelDir.scale(0.78).add(arriveDir.normalize().scale(0.22)).normalize()
                    : travelDir;
            Vec3[] basis = buildOrthonormalBasis(baseDir);
            double deflectAngle = Math.toRadians(12.0 + random.nextDouble() * 20.0);
            double deflectPhi = phi + (random.nextDouble() - 0.5) * 1.4;
            Vec3 side = basis[1].scale(Math.cos(deflectPhi)).add(basis[2].scale(Math.sin(deflectPhi)));
            Vec3 continueDir = basis[0].scale(Math.cos(deflectAngle)).add(side.scale(Math.sin(deflectAngle))).normalize();
            Vec3 farEnd = cursor.add(continueDir.scale(remaining));

            double tailMinSeg = Math.min(minSegLen, Math.max(0.22, remaining / 4.2));
            List<Vec3> after = subdivideBolt(cursor, farEnd, tailMinSeg, maxDepth, 1.0, deflectPhi + Math.PI, random);
            for (int i = 1; i < after.size(); i++) {
                mainPath.add(after.get(i));
            }
        }

        for (int i = 0; i < mainPath.size() - 1; i++) {
            segments.add(new LightningSegment(mainPath.get(i), mainPath.get(i + 1)));
        }

        if (mainPath.size() >= 4) {
            generateHierarchicalBranches(mainPath, effectiveLength, minSegLen, targetCenters,
                    usedTargetIndices, segments, random);
        }

        return segments;
    }

    private static int findBestConeTarget(Vec3 origin, Vec3 forwardDir, List<Vec3> targets,
                                          Set<Integer> used, double minDist, double maxDist, double minCosAngle) {
        int bestIdx = -1;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < targets.size(); i++) {
            if (used.contains(i)) continue;
            Vec3 to = targets.get(i).subtract(origin);
            double dist = to.length();
            if (dist < minDist || dist > maxDist) continue;
            double cos = to.scale(1.0 / dist).dot(forwardDir);
            if (cos < minCosAngle) continue;
            // 综合距离与对准度择优
            double score = dist * (1.35 - 0.35 * cos);
            if (score < bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private static double computeMinSegmentLength(double totalLength) {
        // 细腻亚线性段长底限：L=4->0.35, L=7->0.46, L=18->0.74, L=40->1.11, L=60->1.36
        return Math.max(0.26, 0.175 * Math.pow(Math.max(totalLength, 1.0), 0.50));
    }

    /**
     * 构造无奇异点的右手正交基 {forward, right, up}。
     */
    private static Vec3[] buildOrthonormalBasis(Vec3 dir) {
        Vec3 forward = dir.lengthSqr() > 1e-10 ? dir.normalize() : new Vec3(0, 0, 1);
        Vec3 ref = Math.abs(forward.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 right = forward.cross(ref).normalize();
        Vec3 up = right.cross(forward).normalize();
        return new Vec3[]{forward, right, up};
    }

    /**
     * 递归中点偏移生成分形闪电折线（严格固定起点与终点）。
     */
    private static List<Vec3> subdivideBolt(Vec3 a, Vec3 b, double minSegLen, int maxDepth,
                                            double jitterScale, double initialPhi, Random random) {
        List<Vec3> points = new ArrayList<>();
        points.add(a);
        subdivideRecursive(a, b, minSegLen, 0, maxDepth, jitterScale, initialPhi, random, points);
        points.add(b);
        return points;
    }

    private static void subdivideRecursive(Vec3 a, Vec3 b, double minSegLen, int depth, int maxDepth,
                                           double jitterScale, double preferredPhi, Random random, List<Vec3> out) {
        Vec3 delta = b.subtract(a);
        double len = delta.length();
        if (depth >= maxDepth || len <= minSegLen * 1.35) {
            return;
        }

        double splitT = 0.34 + random.nextDouble() * 0.32;
        Vec3 baseMid = a.add(delta.scale(splitT));

        double minJitter;
        double maxJitter;
        if (depth == 0) {
            minJitter = 0.13;
            maxJitter = 0.23;
        } else if (depth == 1) {
            minJitter = 0.11;
            maxJitter = 0.20;
        } else if (depth == 2) {
            minJitter = 0.09;
            maxJitter = 0.17;
        } else if (depth == 3) {
            minJitter = 0.07;
            maxJitter = 0.14;
        } else {
            minJitter = 0.055;
            maxJitter = 0.115;
        }

        double offsetMag = len * (minJitter + random.nextDouble() * (maxJitter - minJitter)) * jitterScale;
        Vec3[] basis = buildOrthonormalBasis(delta);
        double phi = depth == 0
                ? preferredPhi
                : preferredPhi + Math.PI + (random.nextDouble() - 0.5) * 1.9;
        Vec3 perp = basis[1].scale(Math.cos(phi)).add(basis[2].scale(Math.sin(phi)));
        Vec3 mid = baseMid.add(perp.scale(offsetMag));

        double leftPhi = phi + (random.nextBoolean() ? 1.0 : -1.0) * (0.65 + random.nextDouble() * 0.55);
        double rightPhi = phi + Math.PI + (random.nextDouble() - 0.5) * 1.1;

        subdivideRecursive(a, mid, minSegLen, depth + 1, maxDepth, jitterScale, leftPhi, random, out);
        out.add(mid);
        subdivideRecursive(mid, b, minSegLen, depth + 1, maxDepth, jitterScale, rightPhi, random, out);
    }

    /**
     * 从主干高曲率拐点生长层次化主分支与次级细支（支持在 3D 锥体内自动弧向侧翼未命中目标）。
     */
    private static void generateHierarchicalBranches(List<Vec3> mainPath, double totalLength, double minSegLen,
                                                     List<Vec3> targetCenters, Set<Integer> usedTargetIndices,
                                                     List<LightningSegment> segments, Random random) {
        int n = mainPath.size();
        double[] cumLen = new double[n];
        for (int i = 1; i < n; i++) {
            cumLen[i] = cumLen[i - 1] + mainPath.get(i).distanceTo(mainPath.get(i - 1));
        }
        double mainArcLen = cumLen[n - 1];
        if (mainArcLen < 1e-4) {
            return;
        }

        int minPrimary = totalLength < 5.0 ? 2 : (totalLength < 12.0 ? 3 : (totalLength < 25.0 ? 4 : 5));
        int maxPrimary = totalLength < 5.0 ? 3 : (totalLength < 12.0 ? 5 : (totalLength < 25.0 ? 6 : 7));
        int primaryCount = minPrimary + random.nextInt(maxPrimary - minPrimary + 1);
        int maxSecondary = totalLength < 8.0 ? 2 : (totalLength < 20.0 ? 4 : 6);

        Vec3 trunkForward = mainPath.get(n - 1).subtract(mainPath.get(0));
        trunkForward = trunkForward.lengthSqr() > 1e-8 ? trunkForward.normalize() : new Vec3(0, 0, 1);

        record ForkCandidate(int index, double progress, double score, Vec3 localDir, Vec3 bendOut) {}
        List<ForkCandidate> candidates = new ArrayList<>();
        for (int i = 1; i < n - 1; i++) {
            double progress = cumLen[i] / mainArcLen;
            if (progress < 0.10 || progress > 0.86) {
                continue;
            }
            Vec3 inVec = mainPath.get(i).subtract(mainPath.get(i - 1));
            Vec3 outVec = mainPath.get(i + 1).subtract(mainPath.get(i));
            if (inVec.lengthSqr() < 1e-8 || outVec.lengthSqr() < 1e-8) {
                continue;
            }
            Vec3 inDir = inVec.normalize();
            Vec3 outDir = outVec.normalize();
            Vec3 localDir = inDir.add(outDir);
            localDir = localDir.lengthSqr() > 1e-8 ? localDir.normalize() : outDir;
            Vec3 forwardBias = localDir.scale(0.55).add(trunkForward.scale(0.45));
            localDir = forwardBias.lengthSqr() > 1e-8 ? forwardBias.normalize() : trunkForward;

            double bendSharpness = Math.max(0.0, 1.0 - inDir.dot(outDir));
            Vec3 bendOut = inDir.subtract(outDir);
            double score = bendSharpness * 1.45 + random.nextDouble() * 0.55;
            candidates.add(new ForkCandidate(i, progress, score, localDir, bendOut));
        }

        candidates.sort(Comparator.comparingDouble(ForkCandidate::score).reversed());

        List<ForkCandidate> chosen = new ArrayList<>();
        double minSpacing = Math.max(0.42, mainArcLen * 0.085);
        for (ForkCandidate candidate : candidates) {
            if (chosen.size() >= primaryCount) {
                break;
            }
            boolean tooClose = false;
            for (ForkCandidate existing : chosen) {
                if (Math.abs(cumLen[candidate.index] - cumLen[existing.index]) < minSpacing) {
                    tooClose = true;
                    break;
                }
            }
            if (!tooClose) {
                chosen.add(candidate);
            }
        }
        chosen.sort(Comparator.comparingInt(ForkCandidate::index));

        double goldenAngle = 2.399963229728653;
        double azimuth = random.nextDouble() * Math.PI * 2.0;
        double cosBranchCone = Math.cos(Math.toRadians(48.0));
        int secondaryGenerated = 0;

        for (int bIdx = 0; bIdx < chosen.size(); bIdx++) {
            ForkCandidate fork = chosen.get(bIdx);
            Vec3 forkPoint = mainPath.get(fork.index);
            Vec3[] basis = buildOrthonormalBasis(fork.localDir);

            azimuth += goldenAngle + (random.nextDouble() - 0.5) * 0.6;
            Vec3 radial = basis[1].scale(Math.cos(azimuth)).add(basis[2].scale(Math.sin(azimuth)));
            Vec3 bendPerp = fork.bendOut.subtract(fork.localDir.scale(fork.bendOut.dot(fork.localDir)));
            if (bendPerp.lengthSqr() > 1e-6) {
                Vec3 combined = bendPerp.normalize().scale(0.48).add(radial.scale(0.52));
                if (combined.lengthSqr() > 1e-6) {
                    radial = combined.normalize();
                }
            }

            double forkAngle = Math.toRadians(18.0 + random.nextDouble() * 20.0);
            Vec3 branchDir = fork.localDir.scale(Math.cos(forkAngle)).add(radial.scale(Math.sin(forkAngle))).normalize();

            double remainingTrunk = Math.max(totalLength * 0.16, (1.0 - fork.progress) * totalLength);
            boolean isMajorFork = (bIdx == 0 || (bIdx == 1 && chosen.size() >= 4)) && fork.progress < 0.62;
            boolean isShortSpur = !isMajorFork && (fork.progress > 0.68 || random.nextDouble() < 0.38);

            double branchLen;
            if (isMajorFork) {
                branchLen = Math.min(totalLength * 0.48, remainingTrunk * (0.42 + random.nextDouble() * 0.24));
            } else if (isShortSpur) {
                branchLen = Math.max(0.45, Math.min(totalLength * 0.16, remainingTrunk * (0.16 + random.nextDouble() * 0.16)));
            } else {
                branchLen = Math.min(totalLength * 0.34, remainingTrunk * (0.26 + random.nextDouble() * 0.22));
            }
            branchLen = Math.max(Math.min(0.45, totalLength * 0.10), branchLen);

            // 若分支前向 48° 3D 锥体内存在未命中的敌对目标，则将分支末梢精准弧向该目标
            Vec3 branchEnd = forkPoint.add(branchDir.scale(branchLen));
            if (!isShortSpur && !targetCenters.isEmpty()) {
                int flankIdx = findBestConeTarget(forkPoint, branchDir, targetCenters, usedTargetIndices,
                        branchLen * 0.25, branchLen * 1.15, cosBranchCone);
                if (flankIdx >= 0) {
                    branchEnd = targetCenters.get(flankIdx);
                    branchLen = forkPoint.distanceTo(branchEnd);
                    branchDir = branchEnd.subtract(forkPoint).normalize();
                    usedTargetIndices.add(flankIdx);
                }
            }

            double branchMinSeg = Math.max(0.20, Math.min(minSegLen * 0.78, branchLen / (isShortSpur ? 2.6 : 4.2)));
            int branchMaxDepth = isShortSpur ? 3 : 4;
            List<Vec3> branchPath = subdivideBolt(forkPoint, branchEnd, branchMinSeg, branchMaxDepth,
                    isShortSpur ? 0.85 : 0.96, azimuth + Math.PI * 0.5, random);
            for (int j = 0; j < branchPath.size() - 1; j++) {
                segments.add(new LightningSegment(branchPath.get(j), branchPath.get(j + 1)));
            }

            if (!isShortSpur && secondaryGenerated < maxSecondary && branchPath.size() >= 4 && branchLen >= totalLength * 0.15) {
                int twigsOnBranch = (isMajorFork && secondaryGenerated + 1 < maxSecondary && branchPath.size() >= 7) ? 2 : 1;
                for (int tIdx = 0; tIdx < twigsOnBranch; tIdx++) {
                    int minNode = tIdx == 0 ? 1 : Math.max(2, branchPath.size() / 2);
                    int maxNode = tIdx == 0 ? Math.max(minNode, (branchPath.size() * 2) / 3) : Math.max(minNode, branchPath.size() - 2);
                    int twigNode = minNode + random.nextInt(Math.max(1, maxNode - minNode + 1));
                    twigNode = Math.min(branchPath.size() - 2, Math.max(1, twigNode));

                    Vec3 twigStart = branchPath.get(twigNode);
                    Vec3 bPrev = branchPath.get(twigNode - 1);
                    Vec3 bNext = branchPath.get(Math.min(branchPath.size() - 1, twigNode + 1));
                    Vec3 twigParentDir = bNext.subtract(bPrev);
                    if (twigParentDir.lengthSqr() <= 1e-6) continue;

                    twigParentDir = twigParentDir.normalize().scale(0.6).add(branchDir.scale(0.4)).normalize();
                    Vec3[] twigBasis = buildOrthonormalBasis(twigParentDir);
                    double twigAz = azimuth + (tIdx % 2 == 0 ? 1.0 : -1.0) * (0.85 + random.nextDouble() * 1.1);
                    Vec3 twigSide = twigBasis[1].scale(Math.cos(twigAz)).add(twigBasis[2].scale(Math.sin(twigAz)));
                    double twigAngle = Math.toRadians(22.0 + random.nextDouble() * 24.0);
                    Vec3 twigDir = twigParentDir.scale(Math.cos(twigAngle)).add(twigSide.scale(Math.sin(twigAngle))).normalize();

                    double twigProgress = (double) twigNode / (branchPath.size() - 1);
                    double twigLen = Math.max(0.38, branchLen * (1.0 - twigProgress) * (0.36 + random.nextDouble() * 0.30));
                    Vec3 twigEnd = twigStart.add(twigDir.scale(twigLen));

                    double twigMinSeg = Math.max(0.18, Math.min(minSegLen * 0.60, twigLen / 2.6));
                    List<Vec3> twigPath = subdivideBolt(twigStart, twigEnd, twigMinSeg, 3, 1.02, twigAz, random);
                    for (int k = 0; k < twigPath.size() - 1; k++) {
                        segments.add(new LightningSegment(twigPath.get(k), twigPath.get(k + 1)));
                    }
                    secondaryGenerated++;
                }
            }
        }
    }

    /**
     * 生成并发送蜂群修复闪电（使用本项目闪电渲染管线）。
     */
    public static void generateAndSendSwarmRepairLightning(ServerLevel level, Vec3 start, Vec3 end) {
        NetworkHandler.sendLightningToAll(level, generateFixedSegmentLightning(start, end, SWARM_REPAIR_SEGMENT_COUNT));
    }

    /**
     * 生成无分支的两点间分形闪电路径（两端精确锚定 start/end）。
     */
    private static List<LightningSegment> generateFixedSegmentLightning(Vec3 start, Vec3 end, int segmentCount) {
        List<LightningSegment> segments = new ArrayList<>();
        double length = start.distanceTo(end);
        if (length < 1e-4) {
            return segments;
        }
        Random random = new Random();
        double minSeg = Math.max(0.24, length / Math.max(4.0, segmentCount * 1.15));
        List<Vec3> path = subdivideBolt(start, end, minSeg, 4, 0.72, random.nextDouble() * Math.PI * 2.0, random);
        for (int i = 0; i < path.size() - 1; i++) {
            segments.add(new LightningSegment(path.get(i), path.get(i + 1)));
        }
        return segments;
    }

    /**
     * 闪电线段记录
     */
    public record LightningSegment(Vec3 start, Vec3 end) {}

    /**
     * 电能释放来源（同时实现灼烧和点燃接口）
     */
    public static class ElectricDischargeSource implements IBurnSource, IIgniteSource {
        private final Player player;

        public ElectricDischargeSource(Player player) {
            this.player = player;
        }

        @Override
        public Entity getInitiator() {
            return player;
        }

        @Override
        public String getName() {
            return "electric_discharge";
        }

        @Override
        public UUID getInitiatorUUID() {
            return player.getUUID();
        }
    }
}
