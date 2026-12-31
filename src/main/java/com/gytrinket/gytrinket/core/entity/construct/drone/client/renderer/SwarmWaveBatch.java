package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;

/** 蜂群短波与子弹共用一次光带绘制。仅在客户端主线程收包、更新和提交顶点。 */
final class SwarmWaveBatch {
    // 原体积波生长结束时的外焰半宽和长度。光带着色器的实体边界在 UV 半宽的 55%。
    private static final float RADIUS = 0.036F;
    private static final float LENGTH = 0.525F;
    private static final float WIDTH = RADIUS / 0.55F;
    private static final int LIFETIME = EnergyWaveVisualManager.TOTAL_DURATION_TICKS;
    private static final int GROWTH = EnergyWaveVisualManager.GROWTH_TICKS;
    private final float endScale;
    // 上一帧视锥内的波数决定新余辉时长；已开始的波不随相机转动或负载波动而跳帧。
    private float fadeScale = 1.0F;

    float fadeScale() { return fadeScale; }
    private static final int FLARE_G = channel(0.74F);
    private static final int FLARE_B = channel(0.08F);

    private record Wave(Vec3 origin, Vec3 direction, long start, AABB bounds, float length, float width,
                        float shift, float fadeScale) {}

    SwarmWaveBatch() {
        this(EnergyWaveVisualManager.END_SCALE);
    }

    SwarmWaveBatch(float endScale) {
        this.endScale = endScale;
    }
    private final ArrayDeque<Wave> waves = new ArrayDeque<>();
    private final ArrayList<Wave> visible = new ArrayList<>();
    private long gameTime;
    private float partialTick;

    private static int channel(float value) {
        return (int) (Mth.clamp(value, 0.0F, 1.0F) * 255.0F);
    }

    void add(Vec3 origin, Vec3 direction, long start) {
        add(origin, direction, start, LENGTH, WIDTH);
    }

    void addExplosion(Vec3 origin, Vec3 splash, long start) {
        float length = (float) splash.length();
        if (!Float.isFinite(length) || length < 1.0E-4F) return;
        add(origin, splash.normalize(), start, length, (float) EnergyWaveVisualManager.waveWidth(length) / 0.55F);
    }

    private void add(Vec3 origin, Vec3 direction, long start, float length, float width) {
        if (direction.lengthSqr() < 1.0E-8) return;
        float shift = (float) EnergyWaveVisualManager.computeForwardShift(length);
        double extent = (length + shift) * endScale;
        double pad = width * endScale;
        double x = origin.x + direction.x * extent;
        double y = origin.y + direction.y * extent;
        double z = origin.z + direction.z * extent;
        AABB bounds = new AABB(Math.min(origin.x, x) - pad, Math.min(origin.y, y) - pad, Math.min(origin.z, z) - pad,
                Math.max(origin.x, x) + pad, Math.max(origin.y, y) + pad, Math.max(origin.z, z) + pad);
        waves.addLast(new Wave(origin, direction, start, bounds, length, width, shift, fadeScale));
    }

    boolean isEmpty() { return waves.isEmpty(); }
    boolean hasVisible() { return !visible.isEmpty(); }

    void clear() {
        waves.clear();
        fadeScale = 1.0F;
        visible.clear();
    }

    void prepare(long now, float partial, Frustum frustum) {
        gameTime = now;
        partialTick = partial;
        visible.clear();
        // 按原始寿命计数，避免缩短余辉后计数降低、反复切换档位。保留完整的三刻生长动画。
        if (!waves.isEmpty() && now < waves.getFirst().start) clear();
        while (!waves.isEmpty() && now - waves.getFirst().start >= LIFETIME) waves.removeFirst();
        int count = 0;
        for (Wave wave : waves) {
            if (frustum != null && !frustum.isVisible(wave.bounds)) continue;
            count++;
            if (now - wave.start + partial < GROWTH + (LIFETIME - GROWTH) * wave.fadeScale) visible.add(wave);
        }
        // 128 个以内完整表现；到 320 个时，淡出段从 8 刻平滑缩短至 4 刻。
        fadeScale = 1.0F - Mth.clamp((count - 128) / 384.0F, 0, 0.5F);
    }

    void appendVertices(BufferBuilder buffer, Vec3 camera, Vec3 right, Vec3 up, DroneBulletTrail.MeshScratch work) {
        long lastStart = Long.MIN_VALUE;
        float scale = 0, alpha = 0, lastFadeScale = 0;
        int r = 0, g = 0, b = 0;
        for (int i = 0; i < visible.size(); i++) {
            Wave wave = visible.get(i);
            // 同一刻齐射只计算一次生长、膨胀和淡出。
            if (wave.start != lastStart || wave.fadeScale != lastFadeScale) {
                lastStart = wave.start;
                lastFadeScale = wave.fadeScale;
                float age = gameTime - wave.start + partialTick;
                if (age > GROWTH) age = GROWTH + (age - GROWTH) / wave.fadeScale;
                float progress = age / LIFETIME;
                var anim = EnergyWaveVisualManager.computeAnimation(progress, LIFETIME, endScale);
                scale = anim.sizeMultiplier();
                alpha = anim.fadeAlpha();
                r = channel(anim.darkenFactor());
                g = FLARE_G;
                b = FLARE_B;
            }
            if (scale <= 0 || alpha <= 0.004F) continue;
            int colorAlpha = channel(alpha);

            float radius = wave.width * 0.55F;
            Vec3 pos = wave.origin;
            Vec3 dir = wave.direction;
            DroneBulletTrail.TrailVector forward = work.tangent.set(dir.x, dir.y, dir.z);
            DroneBulletTrail.TrailVector root = work.points[0].set(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z)
                    .fma((radius + wave.shift) * scale, forward);
            DroneBulletTrail.TrailVector side = forward.cross(root, work.sides[0]);
            double sinSquared = side.lengthSquared() / Math.max(1.0E-12, root.lengthSquared());
            float width = wave.width * scale;
            if (sinSquared > 1.0E-6) {
                side.normalize();
                DroneBulletTrail.TrailVector cap = work.cap.set(root).fma(-width, forward);
                DroneBulletTrail.TrailVector tip = work.points[1].set(root).fma((wave.length - radius) * scale, forward);
                // 同步收窄几何和 UV，包住着色器的最大外焰及 1 / 2.3 的辉光。
                DroneBulletTrail.addTaperedRibbon(buffer, cap, tip, side, width, 1.10F, 0.66F,
                        2.0F - wave.width / (wave.length - radius), 3.0F, r, g, b, colorAlpha);
            }
            // 沿轴观察时主光带投影接近零，用同一着色器的圆形辉光补足根部。
            if (sinSquared < 0.36) {
                float weight = Mth.clamp(1.0F - (float) sinSquared / 0.36F, 0, 1);
                int flareAlpha = channel(alpha * weight);
                DroneBulletTrail.addHeadFlareQuad(buffer, root, right, up, width,
                        255, FLARE_G, FLARE_B, flareAlpha);
            }
        }
    }
}
