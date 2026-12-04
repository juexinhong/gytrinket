package com.gytrinket.gytrinket.client.effect.dronebeam;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricBox;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.effect.dronebeam.DroneBeamVisualManager.BeamVisualData;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVolumetricRenderer;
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

import java.util.List;

/**
 * 无人机光束炮 3D 体积解析渲染器。
 * <p>
 * 仅绘制包围盒背面（{@code GL_FRONT} 剔除），在片段着色器 {@code gytrinket_drone_beam_vol} 中以解析求交渲染：
 * <ul>
 *   <li>短促高冲击四段动效（瞬发预闪细丝 → 白炽过压爆发与轴向超音速能量浪 → 高压收束成光针 → 由炮口向尖端定向燃尽）；</li>
 *   <li>白炽金白内芯 → 淡柠檬金 → 高能明黄 → 暖金边缘的连续平滑内部热辐射过渡，同时保持利落清晰的光柱外轮廓；</li>
 *   <li>极稀疏断续的电离尾迹流屑（爆发后轻盈剥离，不抢光柱主视觉）；</li>
 *   <li>炮口带后坐力反馈的双层 3 瓣变宽雕琢聚能环，配合 {@code SceneDepth} 完成方块/实体像素级遮挡。</li>
 * </ul>
 */
public final class DroneBeamVolumetricRenderer {

    private DroneBeamVolumetricRenderer() {}

    public static void renderBeamsVanilla(RenderLevelStageEvent event, List<BeamVisualData> beamList) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ShaderInstance shader = ModShaders.getDroneBeamVolShader();
        if (shader == null) return;

        long currentTime = mc.level.getGameTime();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().getPosition();
        List<BeamVisualData> visible = visibleBeams(event, beamList, currentTime);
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
            for (BeamVisualData beam : visible) {
                drawSingleBeam(shader, vertexMatrix, beam, currentTime, partialTick, camPos);
            }
        } finally {
            restoreVolumetricState();
        }
    }

    public static void renderBeamsIris(RenderLevelStageEvent event,
                                       List<BeamVisualData> beamList,
                                       Matrix4f savedProjection,
                                       Matrix4f savedModelView,
                                       Matrix4f savedPoseStackMat) {
        if (savedProjection == null || savedModelView == null || savedPoseStackMat == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ShaderInstance shader = ModShaders.getDroneBeamVolShader();
        if (shader == null) return;

        long currentTime = mc.level.getGameTime();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().getPosition();
        List<BeamVisualData> visible = visibleBeams(event, beamList, currentTime);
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

            for (BeamVisualData beam : visible) {
                drawSingleBeam(shader, vertexMatrix, beam, currentTime, partialTick, camPos);
            }
        } finally {
            restoreVolumetricState();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static List<BeamVisualData> visibleBeams(RenderLevelStageEvent event, List<BeamVisualData> beams, long time) {
        var frustum = event.getFrustum();
        return beams.stream()
                .filter(beam -> !beam.isExpired(time) && VolumetricBox.isVisible(frustum, beam.box.bounds()))
                .toList();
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

    private static void drawSingleBeam(ShaderInstance shader, Matrix4f vertexMatrix,
                                       BeamVisualData beam, long currentTime, float partialTick, Vec3 camPos) {
        float progress = DroneBeamVisualManager.getProgress(beam, currentTime, partialTick);
        if (progress >= 1.0f) return;

        VolumetricBox box = beam.box;
        Vec3 beamOrigin = box.origin().subtract(camPos);
        Vec3 forward = box.forward();
        Vec3 right = box.right();
        Vec3 up = box.up();

        setUniformSafe(shader, "MaxSpan", box.span());
        setUniformSafe(shader, "MaxBack", box.back());
        setUniformSafe(shader, "MaxForward", box.front());
        setUniformSafe(shader, "DetailScale", VolumetricBox.detailScale(box.bounds(), camPos));
        setUniformSafe(shader, "BeamLength", beam.length);
        setUniformSafe(shader, "Progress", progress);
        setUniformSafe(shader, "Seed", beam.seed);
        setUniformSafe(shader, "IsCommander", beam.isCommander ? 1.0f : 0.0f);

        setUniformSafe(shader, "CamRight", (float) right.x, (float) right.y, (float) right.z);
        setUniformSafe(shader, "CamUp", (float) up.x, (float) up.y, (float) up.z);
        setUniformSafe(shader, "Forward", (float) forward.x, (float) forward.y, (float) forward.z);
        setUniformSafe(shader, "BeamOrigin", (float) beamOrigin.x, (float) beamOrigin.y, (float) beamOrigin.z);

        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        ReflectShieldVolumetricRenderer.emitRightHandedBox(
                vertexMatrix, buffer, beamOrigin, right, up, forward, box.span(), box.back(), box.front());

        RenderSystem.setShader(() -> shader);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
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
