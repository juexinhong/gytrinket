package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.core.shield.ShieldRingLayout;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 护盾粒子的客户端容器。
 * <p>
 * 让位规则（连续受击时的"波浪涌动"）：
 * <ul>
 *   <li>每次受击由服务端分配一个 {@code burstId}，同一批 19 颗共用；</li>
 *   <li>某只实体出现更新的 burstId 时，它<b>之前那批</b>的粒子（包括还在延迟队列里
 *       没出场的）全部标记为让位 —— 但只针对这只实体，别的实体不受影响；</li>
 *   <li>被标记的粒子不会立刻消失：先把出现动画走完，再在 2 刻内淡出。</li>
 * </ul>
 * <p>
 * 护盾破裂（{@link ShieldParticleData#KIND_BREAK}）以受击圈为蓝本：
 * <ul>
 *   <li>破裂时现场撤掉"刚刚这一下"的受击圈（同一个位置，留着会和破裂环叠成两层），
 *       由破裂环原地接管；</li>
 *   <li>破裂环 = 与受击粒子完全相同的「中心 + 三圈六边形」，只是这一批会后退 / 扩散 / 翻滚 / 渐隐；</li>
 *   <li>同一只实体 {@link #BREAK_DEDUPE_TICKS} 刻内只播一次破裂：
 *       多个护盾实例同时碎（或同一个 tick 连收两包）都并成一次动画。</li>
 * </ul>
 */
public class ShieldParticleRenderManager {

    /** 安全上限：防止异常情况下粒子无限堆积拖垮渲染 */
    private static final int MAX_PARTICLES = 360;

    /** 出现动画的时长（刻）：0.14 × 寿命 20 ≈ 2.8，取 3 */
    public static final int APPEAR_TICKS = 3;
    /** 让位淡出的时长（刻） */
    public static final int FADE_TICKS = 2;

    /** 护盾壳半径（格）：受击环与破裂环都落在这层球面上 */
    public static final double BUBBLE_RADIUS = 1.0;

    /** 破裂时允许被"现场撤掉"的受击圈最大年龄（刻）：再旧的就让它自己让位 */
    private static final int CANCEL_BURST_MAX_AGE = 3;
    /** 同一只实体两次破裂之间的最小间隔（刻）：多实例同时碎只播一次 */
    private static final int BREAK_DEDUPE_TICKS = 2;

    private static ShieldParticleRenderManager instance;
    private final List<ShieldParticleData> particles = new ArrayList<>();

    /** 每只实体当前最新的受击编号 */
    private final Map<Integer, Integer> currentBurstId = new HashMap<>();
    /** 每只实体最近一次破裂的编号：比它更旧的受击粒子一律丢弃 */
    private final Map<Integer, Integer> breakCutoff = new HashMap<>();
    /** 每只实体最近一次播放破裂的时刻（容器自己的刻计数，冻结年龄时也能用） */
    private final Map<Integer, Integer> lastBreakTick = new HashMap<>();

    /** 容器自己的刻计数：不依赖世界时间，开发用冻结年龄时也照常走 */
    private int tickCounter = 0;

    private ShieldParticleRenderManager() {}

    public static ShieldParticleRenderManager getInstance() {
        if (instance == null) {
            instance = new ShieldParticleRenderManager();
        }
        return instance;
    }

    public void addParticle(int entityId,
                           double originOffsetX, double originOffsetY, double originOffsetZ,
                           double offsetX, double offsetY, double offsetZ,
                           double dirX, double dirY, double dirZ) {
        addParticle(entityId, originOffsetX, originOffsetY, originOffsetZ,
                    offsetX, offsetY, offsetZ, dirX, dirY, dirZ, 0);
    }

    /**
     * @param burstId 这一次受击的编号；&lt;= 0 表示不参与让位体系（待机粒子等）
     */
    public void addParticle(int entityId,
                           double originOffsetX, double originOffsetY, double originOffsetZ,
                           double offsetX, double offsetY, double offsetZ,
                           double dirX, double dirY, double dirZ,
                           int burstId) {
        addParticle(entityId, originOffsetX, originOffsetY, originOffsetZ,
                    offsetX, offsetY, offsetZ, dirX, dirY, dirZ, burstId, 0);
    }

    /**
     * @param startAge 初始年龄：负数 = 还没出场
     */
    public void addParticle(int entityId,
                           double originOffsetX, double originOffsetY, double originOffsetZ,
                           double offsetX, double offsetY, double offsetZ,
                           double dirX, double dirY, double dirZ,
                           int burstId, int startAge) {
        addParticle(entityId, originOffsetX, originOffsetY, originOffsetZ, offsetX, offsetY, offsetZ,
                dirX, dirY, dirZ, burstId, startAge, null);
    }

    public void addParticle(int entityId,
                           double originOffsetX, double originOffsetY, double originOffsetZ,
                           double offsetX, double offsetY, double offsetZ,
                           double dirX, double dirY, double dirZ,
                           int burstId, int startAge, Vec3 ringAxis) {
        if (burstId > 0) {
            // 护盾已经碎了：这一下更旧的受击粒子（含还在延迟队列里的）直接不要了
            if (burstId < breakCutoff.getOrDefault(entityId, 0)) {
                return;
            }
            beginBurst(entityId, burstId);
        }

        if (particles.size() >= MAX_PARTICLES) {
            return;
        }

        ShieldParticleData particle = new ShieldParticleData(entityId,
                originOffsetX, originOffsetY, originOffsetZ,
                offsetX, offsetY, offsetZ, dirX, dirY, dirZ,
                ThreadLocalRandom.current().nextFloat(),
                ThreadLocalRandom.current().nextFloat(),
                burstId, ShieldParticleData.KIND_HIT, startAge, ringAxis);

        // 迟到的旧圈（延迟队列里排它后面的）：一出现就标记让位，
        // 但它照样会先完整播完出现动画，再淡出。
        if (burstId > 0 && burstId < currentBurstId.getOrDefault(entityId, 0)) {
            markYield(particle);
        }
        particles.add(particle);
    }

    // ======================== 护盾破裂 ========================

    /**
     * 播放一次护盾破裂：以 {@code (cx,cy,cz)} 为球心、{@code impact} 为受击轴，
     * 在冲击点重新长出一圈和受击粒子一模一样的六边形环，然后让整圈被打飞。
     * <p>
     * 同一只实体短时间内重复请求只会播第一次（多实例同时碎裂 = 一次动画）。
     */
    public void spawnBreakBurst(int entityId, double cx, double cy, double cz,
                                double impactX, double impactY, double impactZ,
                                int burstId, long seed) {
        // 多实例同时碎 / 同一个 tick 收到两包：并成一次
        Integer last = lastBreakTick.get(entityId);
        if (last != null && tickCounter - last < BREAK_DEDUPE_TICKS) {
            return;
        }
        lastBreakTick.put(entityId, tickCounter);

        // 归一化冲击方向（没有方向就从正上方来一下）
        double il = Math.sqrt(impactX * impactX + impactY * impactY + impactZ * impactZ);
        double ix, iy, iz;
        if (il > 1.0E-6) {
            ix = impactX / il;
            iy = impactY / il;
            iz = impactZ / il;
        } else {
            ix = 0.0;
            iy = 1.0;
            iz = 0.0;
        }

        // 刚刚那一下的受击圈就长在这个位置：现场撤掉，交给破裂环接管
        cancelFreshHitBurst(entityId);

        beginBurst(entityId, burstId);
        breakCutoff.put(entityId, burstId);
        ShieldParticleTimerManager.getInstance().dropAllPending(entityId);

        Random random = new Random(seed);

        // Evict the oldest idle points first so a crowded scene can still show the break.
        int needed = ShieldRingLayout.POINT_COUNT - (MAX_PARTICLES - particles.size());
        for (var it = particles.iterator(); needed > 0 && it.hasNext();) {
            ShieldParticleData old = it.next();
            if (old.burstId == 0 && !old.anchored) {
                it.remove();
                needed--;
            }
        }
        ShieldRingLayout.visit(new Vec3(ix, iy, iz), false, false, (dir, delay) ->
                addBreakShard(entityId, cx, cy, cz, dir.x, dir.y, dir.z, ix, iy, iz, burstId, random));
    }

    /**
     * 撤掉"刚刚这一下"的受击圈（同一个位置，留着会和破裂环叠成两层）。
     * 只撤年龄还很小、且属于最新批次的那圈；更旧的受击圈照常让位淡出。
     */
    private void cancelFreshHitBurst(int entityId) {
        int current = currentBurstId.getOrDefault(entityId, 0);
        if (current <= 0) {
            return;
        }
        particles.removeIf(p -> p.entityId == entityId
                && !p.isBreak()
                && p.burstId == current
                && p.age <= CANCEL_BURST_MAX_AGE);
    }

    /** 铺一颗破裂碎片：锚在球心，带受击轴（后退方向）与个体散开量 */
    private void addBreakShard(int entityId, double cx, double cy, double cz,
                               double dirX, double dirY, double dirZ,
                               double axisX, double axisY, double axisZ,
                               int burstId, Random random) {
        if (particles.size() >= MAX_PARTICLES) {
            return;
        }
        ShieldParticleData particle = new ShieldParticleData(entityId,
                0.0, 0.0, 0.0,
                dirX * BUBBLE_RADIUS, dirY * BUBBLE_RADIUS, dirZ * BUBBLE_RADIUS,
                dirX, dirY, dirZ,
                random.nextFloat(), random.nextFloat(),
                burstId, ShieldParticleData.KIND_BREAK, 0, new Vec3(axisX, axisY, axisZ));
        particle.anchorX = cx;
        particle.anchorY = cy;
        particle.anchorZ = cz;
        particle.anchored = true;
        particle.axisX = axisX;
        particle.axisY = axisY;
        particle.axisZ = axisZ;
        particles.add(particle);
    }

    /** 这一批比当前那批新：之前那批全部让位（延迟队列里的更旧粒子由破裂路径单独清） */
    private void beginBurst(int entityId, int burstId) {
        int current = currentBurstId.getOrDefault(entityId, 0);
        if (burstId <= current) {
            return;
        }
        currentBurstId.put(entityId, burstId);
        for (ShieldParticleData p : particles) {
            if (p.entityId == entityId && p.burstId < burstId) {
                markYield(p);
            }
        }
    }

    private static void markYield(ShieldParticleData particle) {
        if (!particle.yielding) {
            particle.yielding = true;
            particle.yieldMarkAge = particle.age;
        }
    }

    /** 该粒子所属的批次是否已经被更晚的破裂作废（延迟队列出队时用来丢弃） */
    boolean isObsolete(int entityId, int burstId) {
        return burstId > 0 && burstId < breakCutoff.getOrDefault(entityId, 0);
    }

    public List<ShieldParticleData> getParticles() {
        return particles;
    }

    public void tick() {
        tickCounter++;
        particles.removeIf(p -> {
            p.tick();
            if (p.yielding) {
                int startAge = Math.max(p.yieldMarkAge, APPEAR_TICKS);
                if (p.age >= startAge + FADE_TICKS) {
                    return true;
                }
            }
            return p.age >= p.lifetime;
        });
    }

    public void forgetEntity(int entityId) {
        currentBurstId.remove(entityId);
        breakCutoff.remove(entityId);
        lastBreakTick.remove(entityId);
        particles.removeIf(p -> p.entityId == entityId && p.kind != ShieldParticleData.KIND_BREAK);
        ShieldParticleTimerManager.getInstance().dropAllPending(entityId);
    }

    public void clear() {
        ShieldParticleTimerManager.getInstance().clear();
        particles.clear();
        currentBurstId.clear();
        breakCutoff.clear();
        lastBreakTick.clear();
    }
}
