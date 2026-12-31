package com.gytrinket.gytrinket.client.explosion;

import com.gytrinket.gytrinket.client.effect.WorldEffectRender;
import com.gytrinket.gytrinket.client.effect.VolumetricRenderGeometry;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 模拟爆炸 3D 球形脉冲渲染器（仿《新星漂移》Nova Drift 暖色热能脉冲风格，低遮挡高可读性）。
 * <p>
 * 以不遮挡爆炸内部怪物与弹道视野为首要原则：
 * <ul>
 *   <li>外层为极薄中空 3D 球形脉冲壳：中心近乎完全透明，外轮廓边缘清晰锐利，精准膨胀至物理爆炸半径 {@code radius}；</li>
 *   <li>不透明度在起爆瞬间最高，随爆炸进程从第 0 帧起单调立即衰减，连发导弹齐爆亦不遮挡判断；</li>
 *   <li>辅以极淡的次级内环、瞬时低不透明度中心微闪与地面/墙面三维交线脉冲环，完整支持 Vanilla 与 Iris {@code SceneDepth} 像素级遮挡。</li>
 * </ul>
 */
public class SimulatedExplosionFXRenderer {

    private static final double BASE_DURATION_NANOS = 240_000_000.0;
    private static final double DURATION_PER_RADIUS_NANOS = 12_000_000.0;
    private static final double MAX_RADIUS_FOR_DURATION = 8.0;
    private static final float EXTENT_MULTIPLIER = 1.20f;

    private static final Vec3 AXIS_X = new Vec3(1.0, 0.0, 0.0);
    private static final Vec3 AXIS_Y = new Vec3(0.0, 1.0, 0.0);
    private static final Vec3 AXIS_Z = new Vec3(0.0, 0.0, 1.0);

    private static final BufferBuilder BUFFER = new BufferBuilder(4096);
    private static final List<ExplosionEffect> EFFECTS = new ArrayList<>();
    private static final List<ExplosionEffect> VISIBLE = new ArrayList<>();
    private static final Comparator<ExplosionEffect> FAR_FIRST =
            Comparator.comparingDouble((ExplosionEffect effect) -> effect.distanceSq).reversed();


    private SimulatedExplosionFXRenderer() {}

    /** 清空所有活跃爆炸特效与缓存矩阵（切世界/退出时调用） */
    public static void clear() {
        EFFECTS.clear();
        VISIBLE.clear();
    }

    /** 添加一个模拟爆炸 3D 特效（由网络包在客户端主线程调用） */
    public static void addEffect(double x, double y, double z, double radius) {
        if (!(radius > 0.0) || !Double.isFinite(radius)) return;
        double durationNanos = BASE_DURATION_NANOS
                + Math.min(radius, MAX_RADIUS_FOR_DURATION) * DURATION_PER_RADIUS_NANOS;
        float seed = ThreadLocalRandom.current().nextFloat();
        EFFECTS.add(new ExplosionEffect(x, y, z, radius, System.nanoTime(), durationNanos, seed));
    }

    public static boolean hasEffects(long nowNanos) {
        if (EFFECTS.isEmpty()) return false;
        EFFECTS.removeIf(effect -> nowNanos - effect.startNanos >= effect.durationNanos);
        if (EFFECTS.isEmpty()) VISIBLE.clear();
        return !EFFECTS.isEmpty();
    }

    public static void render(WorldEffectRender.Frame frame, RenderTarget target, int depthTexture) {
        ShaderInstance shader = ModShaders.getExplosionVolShader();
        if (shader == null) return;
        Vec3 camera = frame.camera();
        VISIBLE.clear();
        for (ExplosionEffect effect : EFFECTS) {
            if (!VolumetricRenderGeometry.isVisible(frame.frustum(), effect.bounds)) continue;
            effect.distanceSq = effect.center.distanceToSqr(camera);
            VISIBLE.add(effect);
        }
        if (VISIBLE.size() > 1) VISIBLE.sort(FAR_FIRST);
        List<ExplosionEffect> visible = VISIBLE;
        if (visible.isEmpty()) return;
        WorldEffectRender.setupVolumeShader(shader, frame, target, depthTexture);
        drawExplosions(shader, camera, frame.nowNanos(), visible);
    }

    private static void drawExplosions(ShaderInstance shader, Vec3 camPos, long nowNanos,
                                       List<ExplosionEffect> visible) {
        for (ExplosionEffect effect : visible) {
            float progress = (float) ((nowNanos - effect.startNanos) / effect.durationNanos);
            if (progress < 0.0f || progress >= 1.0f) continue;

            Vec3 relCenter = effect.center.subtract(camPos);
            float maxExtent = effect.extent;

            shader.safeGetUniform("ExplosionCenter").set((float) relCenter.x, (float) relCenter.y, (float) relCenter.z);
            shader.safeGetUniform("MaxExtent").set(maxExtent);
            shader.safeGetUniform("BlastRadius").set(effect.radius);
            shader.safeGetUniform("DetailScale").set(VolumetricRenderGeometry.detailScale(effect.bounds, camPos));
            shader.safeGetUniform("Progress").set(progress);
            shader.safeGetUniform("Seed").set(effect.seed);

            BufferBuilder buffer = BUFFER;
            buffer.begin(
                    VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            VolumetricRenderGeometry.emitRightHandedBox(
                    buffer, relCenter, AXIS_X, AXIS_Y, AXIS_Z,
                    maxExtent, maxExtent, maxExtent);

            WorldEffectRender.draw(shader, buffer.end(), true, false);
        }
    }

    private static final class ExplosionEffect {
        private final Vec3 center;
        private double distanceSq;
        private final AABB bounds;
        private final float radius;
        private final float extent;
        private final long startNanos;
        private final double durationNanos;
        private final float seed;

        private ExplosionEffect(double x, double y, double z, double radius,
                                long startNanos, double durationNanos, float seed) {
            this.center = new Vec3(x, y, z);
            this.radius = (float) Math.max(radius, 0.25);
            this.extent = this.radius * EXTENT_MULTIPLIER;
            this.bounds = new AABB(center, center).inflate(extent);
            this.startNanos = startNanos;
            this.durationNanos = durationNanos;
            this.seed = seed;
        }
    }
}
