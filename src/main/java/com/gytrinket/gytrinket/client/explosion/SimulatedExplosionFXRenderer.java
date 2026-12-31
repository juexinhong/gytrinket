package com.gytrinket.gytrinket.client.explosion;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.effect.VolumetricRenderGeometry;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;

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
@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class SimulatedExplosionFXRenderer {

    private static final double BASE_DURATION_NANOS = 240_000_000.0;
    private static final double DURATION_PER_RADIUS_NANOS = 12_000_000.0;
    private static final double MAX_RADIUS_FOR_DURATION = 8.0;
    private static final float EXTENT_MULTIPLIER = 1.20f;

    private static final Vec3 AXIS_X = new Vec3(1.0, 0.0, 0.0);
    private static final Vec3 AXIS_Y = new Vec3(0.0, 1.0, 0.0);
    private static final Vec3 AXIS_Z = new Vec3(0.0, 0.0, 1.0);

    private static final List<ExplosionEffect> EFFECTS = new ArrayList<>();
    private static final List<ExplosionEffect> VISIBLE = new ArrayList<>();
    private static final Comparator<ExplosionEffect> FAR_FIRST =
            Comparator.comparingDouble((ExplosionEffect effect) -> effect.distanceSq).reversed();

    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;

    private SimulatedExplosionFXRenderer() {}

    /** 清空所有活跃爆炸特效与缓存矩阵（切世界/退出时调用） */
    public static void clear() {
        EFFECTS.clear();
        VISIBLE.clear();
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedPoseStackMatrix = null;
    }

    /** 添加一个模拟爆炸 3D 特效（由网络包在客户端主线程调用） */
    public static void addEffect(double x, double y, double z, double radius) {
        if (!(radius > 0.0) || !Double.isFinite(radius)) return;
        double durationNanos = BASE_DURATION_NANOS
                + Math.min(radius, MAX_RADIUS_FOR_DURATION) * DURATION_PER_RADIUS_NANOS;
        float seed = ThreadLocalRandom.current().nextFloat();
        EFFECTS.add(new ExplosionEffect(x, y, z, radius, System.nanoTime(), durationNanos, seed));
    }

    @SubscribeEvent
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (ShaderModCompat.isRenderingShadows()) return;

        if (EFFECTS.isEmpty()) return;
        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        if (shaderActive ? stage == RenderLevelStageEvent.Stage.AFTER_WEATHER
                : stage != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
        long nowNanos = System.nanoTime();
        EFFECTS.removeIf(effect -> nowNanos - effect.startNanos >= effect.durationNanos);
        if (EFFECTS.isEmpty()) {
            VISIBLE.clear();
            return;
        }

        if (shaderActive) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                renderExplosionsIris(event, nowNanos);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            renderExplosionsVanilla(event, nowNanos);
        }
    }

    private static void renderExplosionsVanilla(RenderLevelStageEvent event, long nowNanos) {
        ShaderInstance shader = ModShaders.getExplosionVolShader();
        if (shader == null) return;
        List<ExplosionEffect> visible = visibleExplosions(event);
        if (visible.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        int sceneDepthTex = VolumetricDepthHelper.getSceneDepth(event, main);

        Matrix4f projMat = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4f invProj = new Matrix4f(projMat).invert();
        Matrix4f vertexMatrix = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f combinedMV = new Matrix4f(RenderSystem.getModelViewStack()).mul(vertexMatrix);
        Matrix4f invModelView = new Matrix4f(combinedMV).invert();

        Vec3 camPos = event.getCamera().getPosition();
        setupVolumetricState(shader, main.width, main.height, sceneDepthTex, invProj, invModelView);
        try {
            drawExplosions(shader, vertexMatrix, camPos, nowNanos, visible);
        } finally {
            restoreVolumetricState();
        }
    }

    private static void renderExplosionsIris(RenderLevelStageEvent event, long nowNanos) {
        if (savedProjectionMatrix == null || savedModelViewMatrix == null || savedPoseStackMatrix == null) {
            return;
        }
        ShaderInstance shader = ModShaders.getExplosionVolShader();
        if (shader == null) return;
        List<ExplosionEffect> visible = visibleExplosions(event);
        if (visible.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        int irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
        if (irisDepth <= 0) {
            irisDepth = ShaderModCompat.getIrisDepthTexture();
        }

        Matrix4f irisProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(savedProjectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            RenderSystem.applyModelViewMatrix();

            Matrix4f vertexMatrix = new Matrix4f(savedModelViewMatrix).mul(savedPoseStackMatrix);
            Matrix4f invModelView = new Matrix4f(vertexMatrix).invert();
            Matrix4f invProj = new Matrix4f(savedProjectionMatrix).invert();

            Vec3 camPos = event.getCamera().getPosition();
            setupVolumetricState(shader, main.width, main.height, irisDepth, invProj, invModelView);
            drawExplosions(shader, vertexMatrix, camPos, nowNanos, visible);
        } finally {
            restoreVolumetricState();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static List<ExplosionEffect> visibleExplosions(RenderLevelStageEvent event) {
        var frustum = event.getFrustum();
        Vec3 camera = event.getCamera().getPosition();
        VISIBLE.clear();
        for (ExplosionEffect effect : EFFECTS) {
            if (!VolumetricRenderGeometry.isVisible(frustum, effect.bounds)) continue;
            effect.distanceSq = effect.center.distanceToSqr(camera);
            VISIBLE.add(effect);
        }
        if (VISIBLE.size() > 1) VISIBLE.sort(FAR_FIRST);
        return VISIBLE;
    }

    private static void drawExplosions(ShaderInstance shader, Matrix4f vertexMatrix, Vec3 camPos, long nowNanos,
                                       List<ExplosionEffect> visible) {
        for (ExplosionEffect effect : visible) {
            float progress = (float) ((nowNanos - effect.startNanos) / effect.durationNanos);
            if (progress < 0.0f || progress >= 1.0f) continue;

            Vec3 relCenter = effect.center.subtract(camPos);
            float maxExtent = effect.extent;

            setUniformSafe(shader, "ExplosionCenter", (float) relCenter.x, (float) relCenter.y, (float) relCenter.z);
            setUniformSafe(shader, "MaxExtent", maxExtent);
            setUniformSafe(shader, "BlastRadius", effect.radius);
            setUniformSafe(shader, "DetailScale", VolumetricRenderGeometry.detailScale(effect.bounds, camPos));
            setUniformSafe(shader, "Progress", progress);
            setUniformSafe(shader, "Seed", effect.seed);

            BufferBuilder buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            VolumetricRenderGeometry.emitRightHandedBox(
                    vertexMatrix, buffer, relCenter, AXIS_X, AXIS_Y, AXIS_Z,
                    maxExtent, maxExtent, maxExtent);

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    private static void setupVolumetricState(ShaderInstance shader, int width, int height, int depthTexId,
                                             Matrix4f invProj, Matrix4f invModelView) {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableCull();
        GL11.glCullFace(GL11.GL_FRONT);

        if (shader.getUniform("InvModelViewMat") != null) {
            shader.getUniform("InvModelViewMat").set(invModelView);
        }
        if (shader.getUniform("InvProjMat") != null) {
            shader.getUniform("InvProjMat").set(invProj);
        }
        setUniformSafe(shader, "ViewportSize", (float) Math.max(width, 1), (float) Math.max(height, 1));
        ShaderModCompat.bindSceneDepth(shader, depthTexId);
    }

    private static void restoreVolumetricState() {
        GL11.glCullFace(GL11.GL_BACK);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(value);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1, float v2) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1, v2);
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
