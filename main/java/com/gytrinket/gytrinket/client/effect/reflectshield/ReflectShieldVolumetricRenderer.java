package com.gytrinket.gytrinket.client.effect.reflectshield;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricBox;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.ReflectAnim;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.ReflectWaveData;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.WaveTransform;
import com.gytrinket.gytrinket.client.shader.ModShaders;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

/**
 * 反射护盾模块 3D 体积光线步进渲染器。
 * <p>
 * 仅绘制包围盒背面（{@code GL_FRONT} 剔除），无论相机处于包围盒内或外，每条视线仅步进一次，
 * 并通过 {@code SceneDepth} 完成方块/实体像素级遮挡。
 */
public final class ReflectShieldVolumetricRenderer {

    private ReflectShieldVolumetricRenderer() {}

    public static void renderWavesVanilla(RenderLevelStageEvent event, List<ReflectWaveData> waveList) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ShaderInstance shader = ModShaders.getReflectShieldVolShader();
        if (shader == null) return;

        long currentTime = mc.level.getGameTime();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().getPosition();
        List<VisibleWave> visible = visibleWaves(event, waveList, currentTime, partialTick);
        if (visible.isEmpty()) return;

        RenderTarget main = mc.getMainRenderTarget();
        int sceneDepthTex = VolumetricDepthHelper.getSceneDepth(event, main);
        Matrix4f projMat = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4f invProj = new Matrix4f(projMat).invert();
        Matrix4f vertexMatrix = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f combinedMV = new Matrix4f(RenderSystem.getModelViewStack()).mul(vertexMatrix);
        Matrix4f invModelView = new Matrix4f(combinedMV).invert();

        setupVolumetricState(shader, main.width, main.height, sceneDepthTex, invProj, invModelView);

        try {
            for (VisibleWave wave : visible) {
                drawSingleWave(shader, vertexMatrix, wave, camPos);
            }
        } finally {
            restoreVolumetricState();
        }
    }

    public static void renderWavesIris(RenderLevelStageEvent event,
                                       List<ReflectWaveData> waveList,
                                       Matrix4f savedProjection,
                                       Matrix4f savedModelView,
                                       Matrix4f savedPoseStackMat) {
        if (savedProjection == null || savedModelView == null || savedPoseStackMat == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ShaderInstance shader = ModShaders.getReflectShieldVolShader();
        if (shader == null) return;

        long currentTime = mc.level.getGameTime();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().getPosition();
        List<VisibleWave> visible = visibleWaves(event, waveList, currentTime, partialTick);
        if (visible.isEmpty()) return;

        RenderTarget main = mc.getMainRenderTarget();
        int irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
        if (irisDepth <= 0) irisDepth = ShaderModCompat.getIrisDepthTexture();

        Matrix4f irisProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();

        try {
            RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            RenderSystem.applyModelViewMatrix();

            Matrix4f vertexMatrix = new Matrix4f(savedModelView).mul(savedPoseStackMat);
            Matrix4f invModelView = new Matrix4f(vertexMatrix).invert();
            Matrix4f invProj = new Matrix4f(savedProjection).invert();

            setupVolumetricState(shader, main.width, main.height, irisDepth, invProj, invModelView);

            for (VisibleWave wave : visible) {
                drawSingleWave(shader, vertexMatrix, wave, camPos);
            }
        } finally {
            restoreVolumetricState();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);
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
        if (depthTexId > 0) {
            shader.setSampler("SceneDepth", depthTexId);
            setUniformSafe(shader, "UseSceneDepth", 1.0f);
        } else {
            setUniformSafe(shader, "UseSceneDepth", 0.0f);
        }
    }

    private static void restoreVolumetricState() {
        GL11.glCullFace(GL11.GL_BACK);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private record VisibleWave(VolumetricBox box, ReflectAnim animation,
                               float mainTipLength, float diffTipLength, float progress, float seed) {}

    private static List<VisibleWave> visibleWaves(RenderLevelStageEvent event, List<ReflectWaveData> waveList,
                                                  long time, float partialTick) {
        var frustum = event.getFrustum();
        List<VisibleWave> visible = new ArrayList<>();
        for (ReflectWaveData wave : waveList) {
            if (wave.isExpired(time)) continue;
            float progress = ReflectShieldVisualManager.getProgress(wave, time, partialTick);
            ReflectAnim anim = ReflectShieldVisualManager.computeAnimation(progress, wave.targetLen, wave.sizeScale);
            if (anim.mainAlpha() <= 0.002f && anim.diffAlpha() <= 0.002f && anim.burstAlpha() <= 0.002f) continue;

            float mainTip = Math.max(anim.mainLen() - anim.mainHW() * 0.44f, 0.05f);
            float diffTip = Math.max(anim.diffLen() - anim.diffHW() * 0.44f, 0.05f);
            float halfWidth = Math.max(anim.mainHW(), anim.diffHW());
            float bloom = Math.max(halfWidth * 0.65f, 0.08f);
            float burstExtent = anim.burstAlpha() > 0.005f ? anim.burstRadius() * 2.05f * 1.12f : 0.0f;
            float span = Math.max((halfWidth + bloom) * 1.25f, burstExtent);
            float back = Math.max((halfWidth * 0.44f + bloom) * 1.25f, burstExtent);
            float front = Math.max(Math.max(mainTip, diffTip) * 1.10f + bloom * 0.35f, burstExtent);

            WaveTransform transform = ReflectShieldVisualManager.resolveTransform(wave, partialTick);
            VolumetricBox box = VolumetricBox.along(transform.position(), transform.direction(), span, back, front);
            if (VolumetricBox.isVisible(frustum, box.bounds())) {
                visible.add(new VisibleWave(box, anim, mainTip, diffTip, progress, wave.seed));
            }
        }
        return visible;
    }

    private static void drawSingleWave(ShaderInstance shader, Matrix4f vertexMatrix, VisibleWave wave, Vec3 camPos) {
        VolumetricBox box = wave.box();
        ReflectAnim anim = wave.animation();
        Vec3 waveCenter = box.origin().subtract(camPos);
        Vec3 forward = box.forward();
        Vec3 right = box.right();
        Vec3 up = box.up();

        setUniformSafe(shader, "MaxSpan", box.span());
        setUniformSafe(shader, "MaxBack", box.back());
        setUniformSafe(shader, "MaxForward", box.front());
        setUniformSafe(shader, "DetailScale", VolumetricBox.detailScale(box.bounds(), camPos));
        setUniformSafe(shader, "OuterHW", anim.mainHW());
        setUniformSafe(shader, "OuterLen", wave.mainTipLength());
        setUniformSafe(shader, "DiffHW", anim.diffHW());
        setUniformSafe(shader, "DiffLen", wave.diffTipLength());
        setUniformSafe(shader, "DiffAlpha", anim.diffAlpha());
        setUniformSafe(shader, "BurstRadius", anim.burstRadius());
        setUniformSafe(shader, "BurstAlpha", anim.burstAlpha());
        setUniformSafe(shader, "Progress", wave.progress());
        setUniformSafe(shader, "FadeAlpha", anim.mainAlpha());
        setUniformSafe(shader, "Seed", wave.seed());

        setUniformSafe(shader, "CamRight", (float) right.x, (float) right.y, (float) right.z);
        setUniformSafe(shader, "CamUp", (float) up.x, (float) up.y, (float) up.z);
        setUniformSafe(shader, "Forward", (float) forward.x, (float) forward.y, (float) forward.z);
        setUniformSafe(shader, "WaveCenter", (float) waveCenter.x, (float) waveCenter.y, (float) waveCenter.z);

        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        emitRightHandedBox(vertexMatrix, buffer, waveCenter, right, up, forward, box.span(), box.back(), box.front());

        RenderSystem.setShader(() -> shader);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    /**
     * 发出严格右手系外向 CCW 绕序的 6 面包围盒（供 {@code GL_FRONT} 背面步进使用）。
     */
    public static void emitRightHandedBox(Matrix4f matrix, BufferBuilder buffer,
                                          Vec3 center, Vec3 right, Vec3 up, Vec3 forward,
                                          float maxSpan, float maxBack, float maxForward) {
        Vec3 rP = right.scale(maxSpan);
        Vec3 rN = right.scale(-maxSpan);
        Vec3 uP = up.scale(maxSpan);
        Vec3 uN = up.scale(-maxSpan);
        Vec3 fP = forward.scale(maxForward);
        Vec3 fN = forward.scale(-maxBack);

        Vec3 v000 = center.add(rN).add(uN).add(fN);
        Vec3 v001 = center.add(rN).add(uN).add(fP);
        Vec3 v010 = center.add(rN).add(uP).add(fN);
        Vec3 v011 = center.add(rN).add(uP).add(fP);
        Vec3 v100 = center.add(rP).add(uN).add(fN);
        Vec3 v101 = center.add(rP).add(uN).add(fP);
        Vec3 v110 = center.add(rP).add(uP).add(fN);
        Vec3 v111 = center.add(rP).add(uP).add(fP);

        // +Z (forward+)
        quad(matrix, buffer, v001, v101, v111, v011);
        // -Z (forward-)
        quad(matrix, buffer, v100, v000, v010, v110);
        // +X (right+)
        quad(matrix, buffer, v101, v100, v110, v111);
        // -X (right-)
        quad(matrix, buffer, v000, v001, v011, v010);
        // +Y (up+)
        quad(matrix, buffer, v011, v111, v110, v010);
        // -Y (up-)
        quad(matrix, buffer, v000, v100, v101, v001);
    }

    private static void quad(Matrix4f matrix, BufferBuilder buffer, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        vtx(matrix, buffer, a, 0, 0);
        vtx(matrix, buffer, b, 1, 0);
        vtx(matrix, buffer, c, 1, 1);
        vtx(matrix, buffer, a, 0, 0);
        vtx(matrix, buffer, c, 1, 1);
        vtx(matrix, buffer, d, 0, 1);
    }

    private static void vtx(Matrix4f matrix, BufferBuilder buffer, Vec3 p, float u, float v) {
        buffer.addVertex(matrix, (float) p.x, (float) p.y, (float) p.z).setUv(u, v);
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
}
