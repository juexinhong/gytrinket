package com.gytrinket.gytrinket.core.entity.construct.swarm.client;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager.WaveVisualData;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVolumetricRenderer;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * 能量波 3D 体积渲染器（蜂群攻击、能量波爆炸与动态焰矛共用）。
 * <p>
 * 仅绘制包围盒背面（{@code GL_FRONT} 剔除）并在片段着色器内以 {@code SceneDepth} 完成像素级深度遮挡，
 * 呈现贴合《新星漂移》{@code sThermalLanceYellow} 的 4 层锐利立体火舌形态与克制外辉光。
 */
public class EnergyWaveVolumetricRenderer {

    /** 紧贴外焰的适度泛光范围倍率（兼顾热晕氛围与清晰锐利的主体边界） */
    private static final float BLOOM_MAX_RATIO = 0.52f;

    public static void renderWaves(RenderLevelStageEvent event, List<WaveVisualData> waveDataList) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        ShaderInstance shader = ModShaders.getEnergyWaveVolShader();
        if (shader == null) return;

        long currentTime = mc.level.getGameTime();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().getPosition();

        RenderTarget main = mc.getMainRenderTarget();
        int sceneDepthTex = VolumetricDepthHelper.getSceneDepth(event, main);
        Matrix4f projMat = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4f invProj = new Matrix4f(projMat).invert();
        Matrix4f vertexMatrix = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f combinedMV = new Matrix4f(RenderSystem.getModelViewStack()).mul(vertexMatrix);
        Matrix4f invModelView = new Matrix4f(combinedMV).invert();

        setupState(shader, main.width, main.height, sceneDepthTex, invProj, invModelView);

        try {
            for (WaveVisualData wave : waveDataList) {
                if (wave.isExpired(currentTime)) continue;
                float progress = EnergyWaveVisualManager.getProgress(wave, currentTime, partialTick);
                EnergyWaveVisualManager.AnimationState anim = wave.isDynamic()
                        ? new EnergyWaveVisualManager.AnimationState(1.0f, 1.0f, 1.0f)
                        : EnergyWaveVisualManager.computeAnimation(progress, wave.durationTicks, wave.endScale);
                EnergyWaveVisualManager.WaveTransform t = wave.isDynamic()
                        ? EnergyWaveVisualManager.resolveDynamicTransform(wave, partialTick)
                        : EnergyWaveVisualManager.resolveTransform(wave, partialTick);

                drawSingleWave(shader, vertexMatrix, wave, anim, t, camPos, partialTick);
            }
        } finally {
            restoreState();
        }
    }

    public static void renderWavesWithSavedMatrices(RenderLevelStageEvent event,
                                                    List<WaveVisualData> waveDataList,
                                                    Matrix4f savedProjection,
                                                    Matrix4f savedModelView,
                                                    Matrix4f savedPoseStackMat) {
        if (savedProjection == null || savedModelView == null || savedPoseStackMat == null) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        ShaderInstance shader = ModShaders.getEnergyWaveVolShader();
        if (shader == null) return;

        long currentTime = mc.level.getGameTime();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().getPosition();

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

            setupState(shader, main.width, main.height, irisDepth, invProj, invModelView);

            for (WaveVisualData wave : waveDataList) {
                if (wave.isExpired(currentTime)) continue;
                float progress = EnergyWaveVisualManager.getProgress(wave, currentTime, partialTick);
                EnergyWaveVisualManager.AnimationState anim = wave.isDynamic()
                        ? new EnergyWaveVisualManager.AnimationState(1.0f, 1.0f, 1.0f)
                        : EnergyWaveVisualManager.computeAnimation(progress, wave.durationTicks, wave.endScale);
                EnergyWaveVisualManager.WaveTransform t = wave.isDynamic()
                        ? EnergyWaveVisualManager.resolveDynamicTransform(wave, partialTick)
                        : EnergyWaveVisualManager.resolveTransform(wave, partialTick);

                drawSingleWave(shader, vertexMatrix, wave, anim, t, camPos, partialTick);
            }
        } finally {
            restoreState();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void setupState(ShaderInstance shader, int width, int height, int depthTexId,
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

    private static void restoreState() {
        GL11.glCullFace(GL11.GL_BACK);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private static void drawSingleWave(ShaderInstance shader, Matrix4f vertexMatrix,
                                       WaveVisualData wave,
                                       EnergyWaveVisualManager.AnimationState anim,
                                       EnergyWaveVisualManager.WaveTransform t,
                                       Vec3 camPos, float partialTick) {
        Vec3 anchor = t.position().subtract(camPos);
        Vec3 forward = t.direction();

        // 严格右手正交基：right × up = +forward，保证包围盒外法线 CCW（GL_FRONT 准确剔除正面）
        Vec3 up0 = EnergyWaveVisualManager.findUp(forward);
        Vec3 right = up0.cross(forward).normalize();
        Vec3 up = forward.cross(right).normalize();

        WaveSizes s = computeWaveSizes(wave, anim, partialTick);
        float centerHW = s.centerHW();
        float centerLen = s.centerLen();
        float colorHW = s.colorHW();
        float colorLen = s.colorLen();
        float outerHW = s.outerHW();
        float outerLen = s.outerLen();

        float tipLen = Math.max(outerLen - outerHW, 0.001f);
        float colorTipLen = Math.max(colorLen - colorHW, 0.001f);
        float centerTipLen = Math.max(centerLen - centerHW, 0.001f);
        float forwardShift = (float) EnergyWaveVisualManager.computeForwardShift(outerLen);
        Vec3 waveCenter = anchor.add(forward.scale(outerHW + forwardShift));

        float bloomMaxDist = outerHW * BLOOM_MAX_RATIO;
        float glowRadius = centerLen * 0.5f;

        // 留出 3D 根部肩瓣（+14%）与紧贴泛光的余量
        float maxSpan = (outerHW * 1.18f + bloomMaxDist) * 1.18f;
        float maxBack = (outerHW * 1.12f + bloomMaxDist) * 1.18f;
        float maxForward = tipLen * 1.08f + bloomMaxDist * 0.35f;

        if (maxSpan <= 0 || maxForward <= 0) return;

        setUniformSafe(shader, "MaxSpan", maxSpan);
        setUniformSafe(shader, "MaxBack", maxBack);
        setUniformSafe(shader, "MaxForward", maxForward);
        setUniformSafe(shader, "OuterHW", outerHW);
        setUniformSafe(shader, "OuterLen", tipLen);
        setUniformSafe(shader, "ColorHW", colorHW);
        setUniformSafe(shader, "ColorLen", colorTipLen);
        setUniformSafe(shader, "CenterHW", centerHW);
        setUniformSafe(shader, "CenterLen", centerTipLen);

        setUniformSafe(shader, "CenterColor",
                wave.centerR * anim.darkenFactor(), wave.centerG * anim.darkenFactor(),
                wave.centerB * anim.darkenFactor(), wave.centerAlpha * anim.fadeAlpha());
        setUniformSafe(shader, "ColorLayerColor",
                wave.colorR * anim.darkenFactor(), wave.colorG * anim.darkenFactor(),
                wave.colorB * anim.darkenFactor(), wave.colorAlpha * anim.fadeAlpha());
        setUniformSafe(shader, "OuterLayerColor",
                wave.outerR * anim.darkenFactor(), wave.outerG * anim.darkenFactor(),
                wave.outerB * anim.darkenFactor(), wave.outerAlpha * anim.fadeAlpha());
        setUniformSafe(shader, "BloomColor",
                wave.bloomR * anim.darkenFactor(), wave.bloomG * anim.darkenFactor(),
                wave.bloomB * anim.darkenFactor(), wave.bloomAlpha * anim.fadeAlpha());

        setUniformSafe(shader, "BloomMaxDist", bloomMaxDist);
        setUniformSafe(shader, "GlowStrength", 1.0f);

        setUniformSafe(shader, "CamRight", (float) right.x, (float) right.y, (float) right.z);
        setUniformSafe(shader, "CamUp", (float) up.x, (float) up.y, (float) up.z);
        setUniformSafe(shader, "Forward", (float) forward.x, (float) forward.y, (float) forward.z);
        setUniformSafe(shader, "WaveCenter", (float) waveCenter.x, (float) waveCenter.y, (float) waveCenter.z);

        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        ReflectShieldVolumetricRenderer.emitRightHandedBox(
                vertexMatrix, buffer, waveCenter, right, up, forward, maxSpan, maxBack, maxForward);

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

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1, float v2, float v3) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1, v2, v3);
    }

    private record WaveSizes(float centerHW, float centerLen, float colorHW, float colorLen, float outerHW, float outerLen) {}

    private static WaveSizes computeWaveSizes(WaveVisualData wave,
                                              EnergyWaveVisualManager.AnimationState anim,
                                              float partialTick) {
        float mult = anim.sizeMultiplier();
        if (wave.isDynamic()) {
            if (!wave.displayInitialized) {
                wave.displayLen = wave.len;
                wave.displayWidth = wave.width;
                wave.displayInitialized = true;
            }
            wave.displayLen += (wave.len - wave.displayLen) * 0.35f;
            wave.displayWidth += (wave.width - wave.displayWidth) * 0.35f;
            float len = wave.displayLen;
            float hw = wave.displayWidth;
            return new WaveSizes(
                    hw * 0.60f * mult, len * 0.64f * mult,
                    hw * 0.80f * mult, len * 0.78f * mult,
                    hw * mult, len * mult);
        }
        return new WaveSizes(
                wave.targetCenterHW * mult, wave.targetCenterLen * mult,
                wave.targetColorHW * mult, wave.targetColorLen * mult,
                wave.targetOuterHW * mult, wave.targetOuterLen * mult);
    }
}
