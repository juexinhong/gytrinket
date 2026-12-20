package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

/**
 * 无人机子弹 / 爆破弹拖尾。
 * <p>
 * 全视角朝向相机（View-Aligned Billboard）的单条高能光带：
 * <ul>
 *   <li>任意视角下都保持饱满顺滑的飘带形态，彻底消除十字双面在斜角塌陷与交线重影；</li>
 *   <li>直接采样插值世界坐标并对内节点做一次中点平滑，消除客户端插值与服务端刻步进错位导致的微小弯折；</li>
 *   <li>配合 {@code gytrinket_bullet_trail} 着色器实现圆润白炽弹头、亮黄核心到暖金橙尾部的平滑色温渐变与外层辉光；</li>
 *   <li>正面/背面沿弹道方向直视时由相机朝向弹头辉光珠平滑补全，任意 360° 视角均可清晰辨识。</li>
 * </ul>
 */
public class DroneBulletTrail {
    /** Scale sampled from a live projectile whose trail fades in place when it dissipates. */
    @FunctionalInterface
    public interface DissipatingScale {
        float sample(Entity bullet, float partialTicks);
    }

    /** 历史采样节点数（含实时弹头节点 0） */
    public static final int MAX_LENGTH = 10;
    public static final float SPAWN_INTERVAL = 0.45F;
    public static final float MAX_IDLE_TICKS = 40.0F;
    public static final float MAX_DELTA_TICKS_PER_FRAME = 4.0F;
    /** 分离后持续渲染的最大 tick 数 */
    private static final float DETACHED_FADE_TICKS = 5.5F;
    /** 外光晕飘带半宽相对核心参考半宽的倍率（收紧泛光范围以突出清晰主体边缘） */
    private static final float GLOW_WIDTH_MULT = 1.70F;

    private final Entity bullet;
    private final TrailType trailType;
    private final DissipatingScale dissipatingScale;
    private final int trailLength;
    private final Vec3[] history;

    // 1.19.2 没有内置 JOML。使用双精度可变向量，保留长距离插值精度。
    static final class TrailVector {
        double x, y, z;

        TrailVector set(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        TrailVector set(TrailVector v) {
            return set(v.x, v.y, v.z);
        }

        void add(double dx, double dy, double dz) {
            set(x + dx, y + dy, z + dz);
        }

        TrailVector fma(double scale, TrailVector v) {
            return set(x + scale * v.x, y + scale * v.y, z + scale * v.z);
        }

        TrailVector sub(TrailVector v, TrailVector out) {
            return out.set(x - v.x, y - v.y, z - v.z);
        }

        double distanceSquared(TrailVector v) {
            double dx = x - v.x, dy = y - v.y, dz = z - v.z;
            return dx * dx + dy * dy + dz * dz;
        }

        double distance(TrailVector v) {
            return Math.sqrt(distanceSquared(v));
        }

        double dot(TrailVector v) {
            return x * v.x + y * v.y + z * v.z;
        }

        TrailVector cross(TrailVector v, TrailVector out) {
            return out.set(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x);
        }

        double lengthSquared() {
            return dot(this);
        }

        void normalize() {
            double inv = 1.0 / Math.sqrt(lengthSquared());
            set(x * inv, y * inv, z * inv);
        }

        TrailVector negate(TrailVector out) {
            return out.set(-x, -y, -z);
        }

        void negate() {
            negate(this);
        }
    }

    /** 同一批次逐条写入顶点，临时向量由渲染线程共用，不随弹幕数量增长。 */
    static final class MeshScratch {
        private static final int CAPACITY = Arrays.stream(TrailType.values())
                .mapToInt(type -> type.trailLength).max().orElse(MAX_LENGTH);
        final TrailVector[] points = new TrailVector[CAPACITY];
        final TrailVector[] sides = new TrailVector[CAPACITY];
        final float[] lengths = new float[CAPACITY];
        final TrailVector tangent = new TrailVector();
        final TrailVector headTangent = new TrailVector();
        final TrailVector view = new TrailVector();
        final TrailVector cap = new TrailVector();

        MeshScratch() {
            Arrays.setAll(points, i -> new TrailVector());
            Arrays.setAll(sides, i -> new TrailVector());
        }
    }

    private Vec3 lastLivePos;
    private Vec3 firstTickEnd;
    private float spawnCooldown = 0.0F;
    private long lastUpdateMs = 0;

    /** 分离模式：子弹已销毁，拖尾继续渲染到命中点并淡出 */
    private boolean detached = false;
    private float detachedTicks = 0;
    private Vec3 finalPosition;
    private Vec3 finalForward;
    private double detachedStep;
    private float lastWidthScale = 1.0F;

    public DroneBulletTrail(Entity bullet) {
        this(bullet, TrailType.DRONE_BULLET);
    }

    public DroneBulletTrail(Entity bullet, TrailType trailType) {
        this(bullet, trailType, null);
    }

    DroneBulletTrail(Entity bullet, TrailType trailType, DissipatingScale dissipatingScale) {
        this.bullet = bullet;
        this.trailType = trailType;
        this.dissipatingScale = dissipatingScale;
        this.trailLength = Math.max(2, trailType.trailLength);
        this.history = new Vec3[this.trailLength];
        Vec3 initPos = trailType == TrailType.TURRET_BULLET && bullet.tickCount == 1
                ? new Vec3(bullet.xo, bullet.yo, bullet.zo) : bullet.position();
        this.lastLivePos = initPos;
        resetNodes(initPos);
    }

    /**
     * 标记为分离模式，计算与目标模型的相交位置作为最终位置。
     */
    public void detach() {
        if (this.detached) return;
        this.detached = true;
        this.detachedTicks = 0;

        Vec3 currentPos = bullet.position();
        Vec3 velocity = bullet.getDeltaMovement();
        this.detachedStep = Math.max(velocity.length() * 0.5, 0.3);
        this.finalForward = velocity.lengthSqr() > 1.0E-6 ? velocity.normalize() : bullet.getForward();
        if (trailType == TrailType.TURRET_BULLET) {
            // 读取最后一次网络坐标，即使命中和移除两个包跨客户端刻处理也不会多飞一步。
            this.finalPosition = bullet.getPositionCodec().decode(0L, 0L, 0L);
            stopAtImpact(history, finalPosition, finalForward);
        } else {
            this.finalPosition = this.dissipatingScale != null
                    ? currentPos : findHitPosition(currentPos, currentPos.add(velocity));
        }
    }

    /**
     * 沿射线查找第一个与碰撞箱相交的位置（与服务端共用 {@link MultipartHitScan}）。
     */
    private Vec3 findHitPosition(Vec3 currentPos, Vec3 nextPos) {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return nextPos;
        }

        Entity bulletOwner = (bullet instanceof Projectile proj) ? proj.getOwner() : null;
        MultipartHitScan.Hit hit = MultipartHitScan.findFirstOnPath(level, currentPos, nextPos,
                MultipartHitScan.DEFAULT_HITBOX_INFLATE,
                candidate -> candidate != bulletOwner && (trailType != TrailType.TURRET_BULLET
                        || (!(candidate instanceof Player) && candidate.isAlive() && !candidate.isSpectator())));
        return hit != null ? hit.position() : nextPos;
    }

    /**
     * 按帧推进拖尾历史节点（直接记录平滑插值位置，杜绝二次插值弯折）。
     */
    void updateFrame(float partialTicks, long now) {
        if (!detached && bullet.isRemoved()) detach();
        float deltaTicks;
        if (lastUpdateMs == 0) {
            deltaTicks = 0.5F;
        } else {
            long deltaMs = now - lastUpdateMs;
            deltaTicks = deltaMs / 50.0F;
            if (deltaTicks > MAX_IDLE_TICKS) {
                spawnCooldown = 0;
                Vec3 resetPos = detached && trailType == TrailType.TURRET_BULLET
                        ? finalPosition : liveBulletPos(partialTicks);
                this.lastLivePos = resetPos;
                resetNodes(resetPos);
                deltaTicks = 0.5F;
            } else if (deltaTicks > MAX_DELTA_TICKS_PER_FRAME) {
                deltaTicks = MAX_DELTA_TICKS_PER_FRAME;
            }
        }
        lastUpdateMs = now;

        if (detached) {
            detachedTicks += deltaTicks;
            if (trailType != TrailType.TURRET_BULLET) updateDetachedNodes(deltaTicks);
        } else {
            Vec3 livePos = liveBulletPos(partialTicks);
            Vec3 prevLive = (this.lastLivePos != null) ? this.lastLivePos : livePos;
            float prevCooldown = spawnCooldown;
            spawnCooldown += deltaTicks;
            while (spawnCooldown >= SPAWN_INTERVAL) {
                float stepTime = SPAWN_INTERVAL - prevCooldown;
                float frac = deltaTicks > 1.0E-4F ? Mth.clamp(stepTime / deltaTicks, 0.0F, 1.0F) : 1.0F;
                Vec3 samplePos = prevLive.lerp(livePos, frac);
                System.arraycopy(history, 1, history, 2, trailLength - 2);
                history[1] = samplePos;
                prevCooldown -= SPAWN_INTERVAL;
                spawnCooldown -= SPAWN_INTERVAL;
            }
            history[0] = livePos;
            this.lastLivePos = livePos;
        }
    }

    private Vec3 liveBulletPos(float partialTicks) {
        // 首刻删除包可能还在路上。仅预测一次贴脸交点，避免先画完整一刻再回拉。
        if (trailType == TrailType.TURRET_BULLET && bullet.tickCount == 1) {
            if (firstTickEnd == null) {
                firstTickEnd = findHitPosition(new Vec3(bullet.xo, bullet.yo, bullet.zo), bullet.position());
            }
            return clampAtImpact(interpolatePosition(partialTicks), firstTickEnd, bullet.getDeltaMovement());
        }
        return interpolatePosition(partialTicks);
    }

    /** 将弹头锁定在命中点，后方采样保留，前方已越界的采样收回到交点。 */
    public static void stopAtImpact(Vec3[] nodes, Vec3 hit, Vec3 forward) {
        nodes[0] = hit;
        for (int i = 1; i < nodes.length; i++) {
            nodes[i] = clampAtImpact(nodes[i], hit, forward);
        }
    }

    private static Vec3 clampAtImpact(Vec3 point, Vec3 hit, Vec3 forward) {
        double ahead = (point.x - hit.x) * forward.x + (point.y - hit.y) * forward.y
                + (point.z - hit.z) * forward.z;
        return ahead > 0.0D ? hit : point;
    }

    private Vec3 interpolatePosition(float partialTicks) {
        return new Vec3(
                Mth.lerp(partialTicks, bullet.xo, bullet.getX()),
                Mth.lerp(partialTicks, bullet.yo, bullet.getY()),
                Mth.lerp(partialTicks, bullet.zo, bullet.getZ())
        );
    }

    /**
     * 分离模式下更新节点：头部向最终位置平滑推进，到达后冻结仅做透明度淡出。
     */
    private void updateDetachedNodes(float deltaTicks) {
        Vec3 headPos = history[0];
        double distSq = headPos.distanceToSqr(finalPosition);
        if (distSq <= 0.0025) return;

        spawnCooldown += deltaTicks;
        while (spawnCooldown >= SPAWN_INTERVAL) {
            System.arraycopy(history, 0, history, 1, trailLength - 1);
            history[0] = distSq <= detachedStep * detachedStep
                    ? finalPosition : headPos.lerp(finalPosition, detachedStep / Math.sqrt(distSq));
            spawnCooldown -= SPAWN_INTERVAL;
            headPos = history[0];
            distSq = headPos.distanceToSqr(finalPosition);
            if (distSq <= 0.0025) break;
        }
    }

    private void resetNodes(Vec3 pos) {
        Arrays.fill(history, pos);
    }

    // 包住整条曲线和弹头，弹头离开视野后仍可看见尾部。
    boolean isVisible(Frustum frustum) {
        if (frustum == null) return true;
        Vec3 head = history[0];
        double minX = head.x, minY = head.y, minZ = head.z;
        double maxX = head.x, maxY = head.y, maxZ = head.z;
        for (int i = 1; i < trailLength; i++) {
            Vec3 v = history[i];
            minX = Math.min(minX, v.x);
            minY = Math.min(minY, v.y);
            minZ = Math.min(minZ, v.z);
            maxX = Math.max(maxX, v.x);
            maxY = Math.max(maxY, v.y);
            maxZ = Math.max(maxZ, v.z);
        }
        double margin = trailType.maxWidth * GLOW_WIDTH_MULT * (dissipatingScale == null ? 2.0 : 4.0);
        return frustum.isVisible(new AABB(minX - margin, minY - margin, minZ - margin,
                maxX + margin, maxY + margin, maxZ + margin));
    }

    /**
     * 将本条拖尾的相机朝向飘带与弹头辉光写入共享顶点缓冲。
     */
    void appendVertices(BufferBuilder buffer, Vec3 cameraPos, Vec3 camRight, Vec3 camUp, float partialTicks, MeshScratch work) {
        float detachedFade = detached
                ? (float) Math.pow(Math.max(0.0F, 1.0F - detachedTicks / fadeTicks()), 1.35)
                : 1.0F;
        float effectiveAlpha = trailType.alphaMult * detachedFade;
        if (effectiveAlpha <= 0.004F) {
            return;
        }

        final int len = this.trailLength;
        // history[0] 已是本帧插值弹头。先减相机坐标，再平滑，避免远坐标下的精度损失。
        TrailVector[] pts = work.points;
        float[] cumLen = work.lengths;
        float totalLen = 0.0F;
        for (int i = 0; i < len; i++) {
            Vec3 v = history[i];
            TrailVector pt = pts[i].set(v.x - cameraPos.x, v.y - cameraPos.y, v.z - cameraPos.z);
            if (i > 0 && i < len - 1) {
                Vec3 prev = history[i - 1], next = history[i + 1];
                pt.add(((prev.x - v.x) + (next.x - v.x)) * 0.2,
                        ((prev.y - v.y) + (next.y - v.y)) * 0.2,
                        ((prev.z - v.z) + (next.z - v.z)) * 0.2);
            }
            if (i > 0) totalLen += (float) pts[i - 1].distance(pt);
            cumLen[i] = totalLen;
        }

        // Forge 的 color(int, int, int, int) 直接接受字节通道，每条光带只转换一次。
        final int r = (int) (trailType.r * 255.0F);
        final int g = (int) (trailType.g * 255.0F);
        final int b = (int) (trailType.b * 255.0F);
        if (!detached && this.dissipatingScale != null) {
            this.lastWidthScale = Mth.clamp(this.dissipatingScale.sample(bullet, partialTicks), 0.06F, 1.85F);
            effectiveAlpha *= Mth.clamp(this.lastWidthScale * 2.2F, 0.25F, 1.0F);
        }
        final int alpha = (int) (effectiveAlpha * 255.0F);
        final float outerMaxWidth = trailType.maxWidth * GLOW_WIDTH_MULT * this.lastWidthScale;

        TrailVector[] sides = work.sides;
        TrailVector headTangent = work.headTangent;
        TrailVector view = work.view;
        if (totalLen > 1.0E-4F) {
            TrailVector t = work.tangent;
            double tangentSq = 1.0;
            for (int i = 0; i < len; i++) {
                TrailVector prev = pts[Math.max(i - 1, 0)];
                TrailVector next = pts[Math.min(i + 1, len - 1)];
                double segmentSq = prev.distanceSquared(next);
                if (segmentSq >= 1.0E-8) {
                    prev.sub(next, t);
                    tangentSq = segmentSq;
                } else if (i == 0) {
                    fallbackForward(t);
                } // 重合节点沿用前一段切线
                if (i == 0) headTangent.set(t).normalize();

                // 只归一化叉积。用两向量的长度平方还原原先的 sin² 退化阈值。
                double viewSq = pts[i].lengthSquared();
                if (viewSq > 1.0E-8) {
                    pts[i].negate(view);
                } else {
                    view.set(camUp.x, camUp.y, camUp.z);
                    viewSq = 1.0;
                }
                TrailVector side = t.cross(view, sides[i]);
                if (side.lengthSquared() < 1.0E-4 * tangentSq * viewSq) {
                    view.normalize();
                    side.set(camRight.x, camRight.y, camRight.z);
                    side.fma(-side.dot(view), view);
                    if (side.lengthSquared() < 1.0E-6) side.set(camUp.x, camUp.y, camUp.z);
                }
                side.normalize();
                if (i > 0 && side.dot(sides[i - 1]) < 0.0) side.negate();
            }

            // 1) 圆润弹头延伸帽
            TrailVector capPos = work.cap.set(pts[0]).fma(outerMaxWidth * 0.65F, headTangent);
            addRibbonQuad(buffer,
                    capPos, pts[0],
                    sides[0], sides[0],
                    outerMaxWidth, outerMaxWidth,
                    -0.14F, 0.0F,
                    r, g, b, alpha);

            // 2) 连续全视角飘带主体（由头至尾平滑收细）
            float u0 = 0.0F, w0 = outerMaxWidth;
            for (int i = 1; i < len; i++) {
                if (pts[i - 1].distanceSquared(pts[i]) < 1.0E-9) continue;
                float u1 = cumLen[i] / totalLen;
                float w1 = outerMaxWidth * (0.14F + 0.86F * (float) Math.pow(1.0F - u1, 0.72));

                addRibbonQuad(buffer,
                        pts[i - 1], pts[i],
                        sides[i - 1], sides[i],
                        w0, w1,
                        u0, u1,
                        r, g, b, alpha);
                u0 = u1;
                w0 = w1;
            }
        } else {
            fallbackForward(headTangent);
        }

        // 3) 仅在正面/背面近轴向直视（或拖尾极短）时平滑淡入相机朝向弹头辉光珠，侧视完全由主光带圆润弹头帽呈现，避免叠层接缝
        viewDirection(pts[0], camUp, view);
        float axialAlignment = (float) Math.abs(headTangent.dot(view));
        float axialWeight = Mth.clamp((axialAlignment - 0.42F) / 0.48F, 0.0F, 1.0F);
        axialWeight = axialWeight * axialWeight * (3.0F - 2.0F * axialWeight);
        float shortWeight = Mth.clamp(1.0F - totalLen / Math.max(outerMaxWidth * 1.2F, 0.05F), 0.0F, 1.0F);
        float flareWeight = Math.max(axialWeight, shortWeight);
        if (flareWeight > 0.01F) {
            float flareRadius = outerMaxWidth * (0.88F + 0.30F * axialAlignment * axialAlignment);
            int flareAlpha = (int) (effectiveAlpha * flareWeight * 255.0F);
            addHeadFlareQuad(buffer, pts[0], camRight, camUp, flareRadius, r, g, b, flareAlpha);
        }
    }

    private static void viewDirection(TrailVector pt, Vec3 camUp, TrailVector out) {
        if (pt.lengthSquared() > 1.0E-8) pt.negate(out).normalize();
        else out.set(camUp.x, camUp.y, camUp.z);
    }

    private void fallbackForward(TrailVector out) {
        Vec3 dir = detached ? finalForward : bullet.getDeltaMovement();
        if (dir.lengthSqr() <= 1.0E-6) dir = bullet.getForward();
        if (dir.lengthSqr() > 1.0E-6) out.set(dir.x, dir.y, dir.z).normalize();
        else out.set(0, 0, 1);
    }

    static void addRibbonQuad(BufferBuilder buffer,
                                      TrailVector p0, TrailVector p1,
                                      TrailVector s0, TrailVector s1,
                                      float w0, float w1,
                                      float u0, float u1,
                                      int r, int g, int b, int a) {
        buffer.vertex((float) (p0.x - s0.x * w0), (float) (p0.y - s0.y * w0), (float) (p0.z - s0.z * w0))
                .uv(u0, -1.0F)
                .color(r, g, b, a).endVertex();
        buffer.vertex((float) (p0.x + s0.x * w0), (float) (p0.y + s0.y * w0), (float) (p0.z + s0.z * w0))
                .uv(u0, 1.0F)
                .color(r, g, b, a).endVertex();
        buffer.vertex((float) (p1.x + s1.x * w1), (float) (p1.y + s1.y * w1), (float) (p1.z + s1.z * w1))
                .uv(u1, 1.0F)
                .color(r, g, b, a).endVertex();
        buffer.vertex((float) (p1.x - s1.x * w1), (float) (p1.y - s1.y * w1), (float) (p1.z - s1.z * w1))
                .uv(u1, -1.0F)
                .color(r, g, b, a).endVertex();
    }

    static void addHeadFlareQuad(BufferBuilder buffer, TrailVector center,
                                         Vec3 camRight, Vec3 camUp, float radius,
                                         int r, int g, int b, int a) {
        for (int i = 0; i < 4; i++) {
            float x = i == 1 || i == 2 ? 1.0F : -1.0F;
            float y = i >= 2 ? 1.0F : -1.0F;
            buffer.vertex((float) (center.x + (camRight.x * x + camUp.x * y) * radius),
                            (float) (center.y + (camRight.y * x + camUp.y * y) * radius),
                            (float) (center.z + (camRight.z * x + camUp.z * y) * radius))
                    .uv(x - 2.0F, y).color(r, g, b, a).endVertex();
        }
    }

    private float fadeTicks() {
        // 机炮命中后只留一刻余光，避免贴脸的短光带变成悬停光点。
        return trailType == TrailType.TURRET_BULLET ? 1.0F : DETACHED_FADE_TICKS;
    }

    public boolean shouldBeRemoved() {
        if (Minecraft.getInstance().level == null) return true;
        if (detached) {
            return detachedTicks >= fadeTicks();
        }
        return bullet.isRemoved();
    }
}
