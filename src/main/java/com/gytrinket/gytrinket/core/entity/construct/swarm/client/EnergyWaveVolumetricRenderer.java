package com.gytrinket.gytrinket.core.entity.construct.swarm.client;

import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager.WaveVisualData;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVolumetricRenderer;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.gytrinket.gytrinket.client.effect.WorldEffectRender;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;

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

    private static final BufferBuilder BUFFER = new BufferBuilder(1024);

    public static void renderWaves(WorldEffectRender.Frame frame, List<WaveVisualData> waves,
                                   RenderTarget target, int depthTexture) {
        ShaderInstance shader = ModShaders.getEnergyWaveVolShader();
        if (shader == null) return;
        WorldEffectRender.setupVolumeShader(shader, frame, target, depthTexture);
        for (var wave : waves) {
            float progress = EnergyWaveVisualManager.getProgress(wave, frame.time(), frame.partialTick());
            EnergyWaveVisualManager.AnimationState anim = wave.isDynamic()
                    ? new EnergyWaveVisualManager.AnimationState(1.0f, 1.0f, 1.0f)
                    : EnergyWaveVisualManager.computeAnimation(progress, wave.durationTicks, wave.endScale);
            EnergyWaveVisualManager.WaveTransform transform = wave.isDynamic()
                    ? EnergyWaveVisualManager.resolveDynamicTransform(wave, frame.partialTick())
                    : EnergyWaveVisualManager.resolveTransform(wave, frame.partialTick());
            drawSingleWave(shader, wave, anim, transform, frame.camera());
        }
    }

    private static void drawSingleWave(ShaderInstance shader,
                                       WaveVisualData wave,
                                       EnergyWaveVisualManager.AnimationState anim,
                                       EnergyWaveVisualManager.WaveTransform t,
                                       Vec3 camPos) {
        Vec3 anchor = t.position().subtract(camPos);
        Vec3 forward = t.direction();

        // 严格右手正交基：right × up = +forward，保证包围盒外法线 CCW（GL_FRONT 准确剔除正面）
        Vec3 up0 = EnergyWaveVisualManager.findUp(forward);
        Vec3 right = up0.cross(forward).normalize();
        Vec3 up = forward.cross(right).normalize();

        WaveSizes s = computeWaveSizes(wave, anim);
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

        BufferBuilder buffer = BUFFER;
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        ReflectShieldVolumetricRenderer.emitRightHandedBox(
                buffer, waveCenter, right, up, forward, maxSpan, maxBack, maxForward);

        WorldEffectRender.draw(shader, buffer.end(), true, false);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(value);
    }


    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1, float v2) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1, v2);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1, float v2, float v3) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1, v2, v3);
    }

    private record WaveSizes(float centerHW, float centerLen, float colorHW, float colorLen, float outerHW, float outerLen) {}

    private static WaveSizes computeWaveSizes(WaveVisualData wave,
                                              EnergyWaveVisualManager.AnimationState anim) {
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
