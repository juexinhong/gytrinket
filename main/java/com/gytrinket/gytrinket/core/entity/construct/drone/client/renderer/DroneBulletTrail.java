package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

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
    /** 复用每帧顶点构建临时缓冲，消除弹幕场景下每帧大量数组分配与 GC 压力 */
    private final Vec3[] rawPtsBuf;
    private final Vec3[] ptsBuf;
    private final Vec3[] tangentsBuf;
    private final Vec3[] sidesBuf;
    private final float[] cumLenBuf;
    private Vec3 lastLivePos;
    private float spawnCooldown = 0.0F;
    private long lastUpdateMs = 0;

    /** 分离模式：子弹已销毁，拖尾继续渲染到命中点并淡出 */
    private boolean detached = false;
    private float detachedTicks = 0;
    private Vec3 finalPosition;
    private Vec3 finalForward;
    private Vec3 detachedVelocity;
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
        this.rawPtsBuf = new Vec3[this.trailLength];
        this.ptsBuf = new Vec3[this.trailLength];
        this.tangentsBuf = new Vec3[this.trailLength];
        this.sidesBuf = new Vec3[this.trailLength];
        this.cumLenBuf = new float[this.trailLength];
        Vec3 initPos = bullet.position();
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
        this.detachedVelocity = bullet.getDeltaMovement();

        Vec3 currentPos = bullet.position();
        Vec3 velocity = bullet.getDeltaMovement();
        this.finalPosition = this.dissipatingScale != null
                ? currentPos : findHitPosition(currentPos, currentPos.add(velocity));
        this.finalForward = velocity.lengthSqr() > 1.0E-6 ? velocity.normalize() : bullet.getForward();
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
                candidate -> candidate != bulletOwner);
        return hit != null ? hit.position() : nextPos;
    }

    /**
     * 按帧推进拖尾历史节点（直接记录平滑插值位置，杜绝二次插值弯折）。
     */
    public void updateFrame(float partialTicks) {
        long now = System.nanoTime() / 1_000_000L;
        float deltaTicks;
        if (lastUpdateMs == 0) {
            deltaTicks = 0.5F;
        } else {
            long deltaMs = now - lastUpdateMs;
            deltaTicks = deltaMs / 50.0F;
            if (deltaTicks > MAX_IDLE_TICKS) {
                spawnCooldown = 0;
                Vec3 resetPos = liveBulletPos(partialTicks);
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
            updateDetachedNodes(deltaTicks);
        } else {
            Vec3 livePos = liveBulletPos(partialTicks);
            Vec3 prevLive = (this.lastLivePos != null) ? this.lastLivePos : livePos;
            float prevCooldown = spawnCooldown;
            spawnCooldown += deltaTicks;
            while (spawnCooldown >= SPAWN_INTERVAL) {
                float stepTime = SPAWN_INTERVAL - prevCooldown;
                float frac = deltaTicks > 1.0E-4F ? Mth.clamp(stepTime / deltaTicks, 0.0F, 1.0F) : 1.0F;
                Vec3 samplePos = prevLive.lerp(livePos, frac);
                for (int i = this.trailLength - 1; i > 1; i--) {
                    history[i] = history[i - 1];
                }
                history[1] = samplePos;
                prevCooldown -= SPAWN_INTERVAL;
                spawnCooldown -= SPAWN_INTERVAL;
            }
            history[0] = livePos;
            this.lastLivePos = livePos;
        }
    }

    private Vec3 liveBulletPos(float partialTicks) {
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
        boolean reachedFinal = finalPosition == null || headPos.distanceTo(finalPosition) <= 0.05;
        if (reachedFinal) {
            return;
        }

        spawnCooldown += deltaTicks;
        while (spawnCooldown >= SPAWN_INTERVAL) {
            for (int i = this.trailLength - 1; i > 0; i--) {
                history[i] = history[i - 1];
            }

            Vec3 toFinal = finalPosition.subtract(headPos).normalize();
            double speed = Math.max(detachedVelocity.length() * 0.5, 0.3);
            double dist = headPos.distanceTo(finalPosition);
            Vec3 newPos = dist < speed ? finalPosition : headPos.add(toFinal.scale(speed));
            history[0] = newPos;
            spawnCooldown -= SPAWN_INTERVAL;

            headPos = newPos;
            if (headPos.distanceTo(finalPosition) <= 0.05) {
                break;
            }
        }
    }

    private void resetNodes(Vec3 pos) {
        for (int i = 0; i < this.trailLength; i++) {
            this.history[i] = pos;
        }
    }

    /**
     * 将本条拖尾的相机朝向飘带与弹头辉光写入共享顶点缓冲。
     */
    public void appendVertices(BufferBuilder buffer, Vec3 cameraPos, Vec3 camRight, Vec3 camUp, float partialTicks) {
        float detachedFade = detached
                ? (float) Math.pow(Math.max(0.0F, 1.0F - detachedTicks / DETACHED_FADE_TICKS), 1.35)
                : 1.0F;
        float effectiveAlpha = trailType.alphaMult * detachedFade;
        if (effectiveAlpha <= 0.004F) {
            return;
        }

        final int len = this.trailLength;
        // 收集相机相对脊线点，并对非端点做一次轻度平滑消除采样微抖动（复用实例数组，零每帧堆分配）
        Vec3[] rawPts = this.rawPtsBuf;
        Vec3 headWorld = detached ? history[0] : liveBulletPos(partialTicks);
        rawPts[0] = headWorld.subtract(cameraPos);
        for (int i = 1; i < len; i++) {
            rawPts[i] = history[i].subtract(cameraPos);
        }

        Vec3[] pts = this.ptsBuf;
        pts[0] = rawPts[0];
        pts[len - 1] = rawPts[len - 1];
        for (int i = 1; i < len - 1; i++) {
            pts[i] = rawPts[i - 1].scale(0.20)
                    .add(rawPts[i].scale(0.60))
                    .add(rawPts[i + 1].scale(0.20));
        }

        Vec3 fallbackDir = getFallbackForward();

        float[] cumLen = this.cumLenBuf;
        cumLen[0] = 0.0F;
        float totalLen = 0.0F;
        for (int i = 1; i < len; i++) {
            totalLen += (float) pts[i - 1].distanceTo(pts[i]);
            cumLen[i] = totalLen;
        }

        final float r = trailType.r;
        final float g = trailType.g;
        final float b = trailType.b;
        if (!detached && this.dissipatingScale != null) {
            this.lastWidthScale = Mth.clamp(this.dissipatingScale.sample(bullet, partialTicks), 0.06F, 1.85F);
            effectiveAlpha *= Mth.clamp(this.lastWidthScale * 2.2F, 0.25F, 1.0F);
        }
        final float outerMaxWidth = trailType.maxWidth * GLOW_WIDTH_MULT * this.lastWidthScale;

        Vec3[] tangents = this.tangentsBuf;
        Vec3[] sides = this.sidesBuf;
        Vec3 headTangent = fallbackDir;

        if (totalLen > 1.0E-4F) {
            for (int i = 0; i < len; i++) {
                Vec3 t;
                if (i == 0) {
                    t = pts[0].subtract(pts[1]);
                } else if (i == len - 1) {
                    t = pts[i - 1].subtract(pts[i]);
                } else {
                    t = pts[i - 1].subtract(pts[i + 1]);
                }
                if (t.lengthSqr() < 1.0E-8) {
                    t = (i > 0) ? tangents[i - 1] : fallbackDir;
                } else {
                    t = t.normalize();
                }
                tangents[i] = t;

                Vec3 viewDir = pts[i].lengthSqr() > 1.0E-8 ? pts[i].scale(-1.0).normalize() : camUp;
                Vec3 side = t.cross(viewDir);
                double sideLenSq = side.lengthSqr();
                if (sideLenSq < 1.0E-4) {
                    Vec3 fallbackSide = camRight.subtract(viewDir.scale(camRight.dot(viewDir)));
                    if (fallbackSide.lengthSqr() < 1.0E-6) {
                        fallbackSide = camUp;
                    }
                    side = fallbackSide.normalize();
                } else {
                    side = side.scale(1.0 / Math.sqrt(sideLenSq));
                }

                if (i > 0 && side.dot(sides[i - 1]) < 0.0) {
                    side = side.scale(-1.0);
                }
                sides[i] = side;
            }
            headTangent = tangents[0];

            // 1) 圆润弹头延伸帽
            float capAdvance = outerMaxWidth * 0.65F;
            Vec3 capPos = pts[0].add(headTangent.scale(capAdvance));
            addRibbonQuad(buffer,
                    capPos, pts[0],
                    sides[0], sides[0],
                    outerMaxWidth, outerMaxWidth,
                    -0.14F, 0.0F,
                    r, g, b, effectiveAlpha);

            // 2) 连续全视角飘带主体（由头至尾平滑收细）
            for (int i = 1; i < len; i++) {
                if (pts[i - 1].distanceToSqr(pts[i]) < 1.0E-9) {
                    continue;
                }
                float u0 = cumLen[i - 1] / totalLen;
                float u1 = cumLen[i] / totalLen;
                float w0 = outerMaxWidth * (0.14F + 0.86F * (float) Math.pow(1.0F - u0, 0.72));
                float w1 = outerMaxWidth * (0.14F + 0.86F * (float) Math.pow(1.0F - u1, 0.72));

                addRibbonQuad(buffer,
                        pts[i - 1], pts[i],
                        sides[i - 1], sides[i],
                        w0, w1,
                        u0, u1,
                        r, g, b, effectiveAlpha);
            }
        }

        // 3) 仅在正面/背面近轴向直视（或拖尾极短）时平滑淡入相机朝向弹头辉光珠，侧视完全由主光带圆润弹头帽呈现，避免叠层接缝
        Vec3 headView = pts[0].lengthSqr() > 1.0E-8 ? pts[0].scale(-1.0).normalize() : camUp;
        float axialAlignment = (float) Math.abs(headTangent.dot(headView));
        float axialWeight = Mth.clamp((axialAlignment - 0.42F) / 0.48F, 0.0F, 1.0F);
        axialWeight = axialWeight * axialWeight * (3.0F - 2.0F * axialWeight);
        float shortWeight = Mth.clamp(1.0F - totalLen / Math.max(outerMaxWidth * 1.2F, 0.05F), 0.0F, 1.0F);
        float flareWeight = Math.max(axialWeight, shortWeight);
        if (flareWeight > 0.01F) {
            float flareRadius = outerMaxWidth * (0.88F + 0.30F * axialAlignment * axialAlignment);
            float flareAlpha = effectiveAlpha * flareWeight;
            addHeadFlareQuad(buffer, pts[0], camRight, camUp, flareRadius, r, g, b, flareAlpha);
        }
    }

    private Vec3 getFallbackForward() {
        if (detached && finalForward != null && finalForward.lengthSqr() > 1.0E-6) {
            return finalForward;
        }
        Vec3 vel = bullet.getDeltaMovement();
        if (vel.lengthSqr() > 1.0E-6) {
            return vel.normalize();
        }
        Vec3 fwd = bullet.getForward();
        return fwd.lengthSqr() > 1.0E-6 ? fwd.normalize() : new Vec3(0, 0, 1);
    }

    private static void addRibbonQuad(BufferBuilder buffer,
                                      Vec3 p0, Vec3 p1,
                                      Vec3 s0, Vec3 s1,
                                      float w0, float w1,
                                      float u0, float u1,
                                      float r, float g, float b, float a) {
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

    private static void addHeadFlareQuad(BufferBuilder buffer, Vec3 center,
                                         Vec3 camRight, Vec3 camUp, float radius,
                                         float r, float g, float b, float a) {
        Vec3 rx = camRight.scale(radius);
        Vec3 uy = camUp.scale(radius);

        Vec3 bl = center.subtract(rx).subtract(uy);
        Vec3 br = center.add(rx).subtract(uy);
        Vec3 tr = center.add(rx).add(uy);
        Vec3 tl = center.subtract(rx).add(uy);

        buffer.vertex((float) bl.x, (float) bl.y, (float) bl.z).uv(-3.0F, -1.0F).color(r, g, b, a).endVertex();
        buffer.vertex((float) br.x, (float) br.y, (float) br.z).uv(-1.0F, -1.0F).color(r, g, b, a).endVertex();
        buffer.vertex((float) tr.x, (float) tr.y, (float) tr.z).uv(-1.0F,  1.0F).color(r, g, b, a).endVertex();
        buffer.vertex((float) tl.x, (float) tl.y, (float) tl.z).uv(-3.0F,  1.0F).color(r, g, b, a).endVertex();
    }

    public boolean shouldBeRemoved() {
        if (Minecraft.getInstance().level == null) return true;
        if (detached) {
            return detachedTicks >= DETACHED_FADE_TICKS;
        }
        return bullet.isRemoved();
    }

    public boolean isDetached() {
        return detached;
    }
}
