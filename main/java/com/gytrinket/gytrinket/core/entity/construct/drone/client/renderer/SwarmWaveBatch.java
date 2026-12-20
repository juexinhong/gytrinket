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
    private static final float SHIFT = (float) EnergyWaveVisualManager.computeForwardShift(LENGTH);
    private static final int LIFETIME = EnergyWaveVisualManager.TOTAL_DURATION_TICKS;
    private static final float END_SCALE = EnergyWaveVisualManager.END_SCALE;
    private static final int FLARE_G = channel(0.74F);
    private static final int FLARE_B = channel(0.08F);

    private record Wave(Vec3 origin, Vec3 direction, long start, AABB bounds) {}
    private final ArrayDeque<Wave> waves = new ArrayDeque<>();
    private final ArrayList<Wave> visible = new ArrayList<>();
    private long gameTime;
    private float partialTick;

    private static int channel(float value) {
        return (int) (Mth.clamp(value, 0.0F, 1.0F) * 255.0F);
    }

    void add(Vec3 origin, Vec3 direction, long start) {
        if (direction.lengthSqr() < 1.0E-8) return;
        Vec3 tip = origin.add(direction.scale((LENGTH + SHIFT) * END_SCALE));
        waves.addLast(new Wave(origin, direction, start, new AABB(origin, tip).inflate(WIDTH * END_SCALE)));
    }

    boolean isEmpty() { return waves.isEmpty(); }
    boolean hasVisible() { return !visible.isEmpty(); }

    void clear() {
        waves.clear();
        visible.clear();
    }

    void prepare(long now, float partial, Frustum frustum) {
        gameTime = now;
        partialTick = partial;
        visible.clear();
        // 所有波寿命相同，按发射顺序从队首回收。
        while (!waves.isEmpty() && now - waves.getFirst().start >= LIFETIME) waves.removeFirst();
        for (Wave wave : waves) {
            if (frustum == null || frustum.isVisible(wave.bounds)) visible.add(wave);
        }
    }

    void appendVertices(BufferBuilder buffer, Vec3 camera, Vec3 right, Vec3 up, DroneBulletTrail.MeshScratch work) {
        long lastStart = Long.MIN_VALUE;
        float scale = 0, alpha = 0;
        int r = 0, g = 0, b = 0;
        for (Wave wave : visible) {
            // 同一刻齐射只计算一次生长、膨胀和淡出。
            if (wave.start != lastStart) {
                lastStart = wave.start;
                float progress = (gameTime - wave.start + partialTick) / LIFETIME;
                var anim = EnergyWaveVisualManager.computeAnimation(progress, LIFETIME, END_SCALE);
                scale = anim.sizeMultiplier();
                alpha = anim.fadeAlpha();
                r = channel(anim.darkenFactor());
                g = FLARE_G;
                b = FLARE_B;
            }
            if (scale <= 0 || alpha <= 0.004F) continue;
            int colorAlpha = channel(alpha);

            Vec3 pos = wave.origin;
            Vec3 dir = wave.direction;
            DroneBulletTrail.TrailVector forward = work.tangent.set(dir.x, dir.y, dir.z);
            DroneBulletTrail.TrailVector root = work.points[0].set(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z)
                    .fma((RADIUS + SHIFT) * scale, forward);
            DroneBulletTrail.TrailVector side = forward.cross(root, work.sides[0]);
            double sinSquared = side.lengthSquared() / Math.max(1.0E-12, root.lengthSquared());
            float width = WIDTH * scale;
            if (sinSquared > 1.0E-6) {
                side.normalize();
                DroneBulletTrail.TrailVector cap = work.cap.set(root).fma(-width, forward);
                DroneBulletTrail.TrailVector tip = work.points[1].set(root).fma((LENGTH - RADIUS) * scale, forward);
                // u = 2 标记蜂群根部，u = 3 为尖端。等宽四边形避免梯形三角剖分造成的折痕。
                DroneBulletTrail.addRibbonQuad(buffer, cap, tip, side, side, width, width,
                        2.0F - WIDTH / (LENGTH - RADIUS), 3.0F, r, g, b, colorAlpha);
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
