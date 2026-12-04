package com.gytrinket.gytrinket.client.effect.reflectshield;

import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.ReflectAnim;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.ReflectWaveData;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.WaveTransform;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.client.effect.VolumetricBox;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.gytrinket.gytrinket.client.effect.WorldEffectRender;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 反射护盾模块 3D 体积光线步进渲染器。
 * <p>
 * 仅绘制包围盒背面（{@code GL_FRONT} 剔除），无论相机处于包围盒内或外，每条视线仅步进一次，
 * 并通过 {@code SceneDepth} 完成方块/实体像素级遮挡。
 */
public final class ReflectShieldVolumetricRenderer {

    private ReflectShieldVolumetricRenderer() {}

    private static final BufferBuilder BUFFER = new BufferBuilder(1024);

    public static void renderWaves(WorldEffectRender.Frame frame, List<ReflectWaveData> waves,
                                   RenderTarget target, int depthTexture) {
        ShaderInstance shader = ModShaders.getReflectShieldVolShader();
        if (shader == null) return;
        WorldEffectRender.setupVolumeShader(shader, frame, target, depthTexture);
        for (var wave : waves) {
            drawSingleWave(shader, wave, frame);
        }
    }

    private static void drawSingleWave(ShaderInstance shader,
                                       ReflectWaveData wave, WorldEffectRender.Frame frame) {
        long currentTime = frame.time();
        float partialTick = frame.partialTick();
        Vec3 camPos = frame.camera();
        float progress = ReflectShieldVisualManager.getProgress(wave, currentTime, partialTick);
        ReflectAnim anim = ReflectShieldVisualManager.computeAnimation(progress, wave.targetLen, wave.sizeScale);
        if (anim.mainAlpha() <= 0.002f && anim.diffAlpha() <= 0.002f && anim.burstAlpha() <= 0.002f) return;

        WaveTransform transform = ReflectShieldVisualManager.resolveTransform(wave, partialTick);
        Vec3 anchor = transform.position().subtract(camPos);
        Vec3 forward = transform.direction();

        // 严格右手正交基：right × up = +forward，保证包围盒外法线 CCW（GL_FRONT 准确剔除正面）
        Vec3 up0 = EnergyWaveVisualManager.findUp(forward);
        Vec3 right = up0.cross(forward).normalize();
        Vec3 up = forward.cross(right).normalize();

        float mainHW = anim.mainHW();
        float rearLen = Math.max(mainHW * 0.44f, anim.diffHW() * 0.44f);
        float mainTipLen = Math.max(anim.mainLen() - mainHW * 0.44f, 0.05f);
        float diffTipLen = Math.max(anim.diffLen() - anim.diffHW() * 0.44f, 0.05f);

        // 原点爆裂球与光矛基准严格锚定在护盾受击中心 anchor，与护盾粒子环及反射粒子完全重合
        Vec3 waveCenter = anchor;

        float activeHW = Math.max(mainHW, anim.diffHW());
        float bloomMargin = Math.max(activeHW * 0.65f, 0.08f);
        float burstExtent = anim.burstAlpha() > 0.005f ? anim.burstRadius() * 2.05f : 0.0f;

        float maxSpan = Math.max((activeHW + bloomMargin) * 1.25f, burstExtent * 1.12f);
        float maxBack = Math.max((rearLen + bloomMargin) * 1.25f, burstExtent * 1.12f);
        float maxForward = Math.max(Math.max(mainTipLen, diffTipLen) * 1.10f + bloomMargin * 0.35f, burstExtent * 1.12f);

        var bounds = VolumetricBox.along(transform.position(), forward, maxSpan, maxBack, maxForward).bounds();
        if (!VolumetricBox.isVisible(frame.frustum(), bounds)) return;
        shader.safeGetUniform("DetailScale").set(VolumetricBox.detailScale(bounds, camPos));

        setUniformSafe(shader, "MaxSpan", maxSpan);
        setUniformSafe(shader, "MaxBack", maxBack);
        setUniformSafe(shader, "MaxForward", maxForward);
        setUniformSafe(shader, "OuterHW", mainHW);
        setUniformSafe(shader, "OuterLen", mainTipLen);
        setUniformSafe(shader, "DiffHW", anim.diffHW());
        setUniformSafe(shader, "DiffLen", diffTipLen);
        setUniformSafe(shader, "DiffAlpha", anim.diffAlpha());
        setUniformSafe(shader, "BurstRadius", anim.burstRadius());
        setUniformSafe(shader, "BurstAlpha", anim.burstAlpha());
        setUniformSafe(shader, "Progress", progress);
        setUniformSafe(shader, "FadeAlpha", anim.mainAlpha());
        setUniformSafe(shader, "Seed", wave.seed);

        setUniformSafe(shader, "CamRight", (float) right.x, (float) right.y, (float) right.z);
        setUniformSafe(shader, "CamUp", (float) up.x, (float) up.y, (float) up.z);
        setUniformSafe(shader, "Forward", (float) forward.x, (float) forward.y, (float) forward.z);
        setUniformSafe(shader, "WaveCenter", (float) waveCenter.x, (float) waveCenter.y, (float) waveCenter.z);

        BufferBuilder buffer = BUFFER;
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        emitRightHandedBox(buffer, waveCenter, right, up, forward, maxSpan, maxBack, maxForward);

        WorldEffectRender.draw(shader, buffer.end(), true, false);
    }

    /**
     * 发出严格右手系外向 CCW 绕序的 6 面包围盒（供 {@code GL_FRONT} 背面步进使用）。
     */
    public static void emitRightHandedBox(BufferBuilder buffer,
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
        quad(buffer, v001, v101, v111, v011);
        // -Z (forward-)
        quad(buffer, v100, v000, v010, v110);
        // +X (right+)
        quad(buffer, v101, v100, v110, v111);
        // -X (right-)
        quad(buffer, v000, v001, v011, v010);
        // +Y (up+)
        quad(buffer, v011, v111, v110, v010);
        // -Y (up-)
        quad(buffer, v000, v100, v101, v001);
    }

    private static void quad(BufferBuilder buffer, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        vtx(buffer, a, 0, 0);
        vtx(buffer, b, 1, 0);
        vtx(buffer, c, 1, 1);
        vtx(buffer, a, 0, 0);
        vtx(buffer, c, 1, 1);
        vtx(buffer, d, 0, 1);
    }

    private static void vtx(BufferBuilder buffer, Vec3 p, float u, float v) {
        buffer.vertex(p.x, p.y, p.z).uv(u, v).endVertex();
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(value);
    }


    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1, float v2) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1, v2);
    }
}
