package com.gy_mod.gy_trinket.client.effect.particle;

import com.gy_mod.gy_trinket.client.compat.ShaderModCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * 护盾粒子渲染事件分发。
 * <p>
 * 光影模式下采用两阶段渲染（与 1.21.1 对齐）：
 * - AFTER_PARTICLES（Iris composite 之前）：仅保存正确的矩阵，不渲染
 * - AFTER_LEVEL（Iris composite 之后）：使用保存的矩阵渲染
 * <p>
 * 原因：AFTER_PARTICLES 阶段 Iris 的 shouldOverrideShaders()=true，
 * 未知着色器 apply() 的 TAIL 会调用 DepthColorStorage.disableDepthColor() 禁用 colorMask，
 * 导致颜色无法写入。AFTER_LEVEL 阶段 shouldOverrideShaders()=false，colorMask 不受影响。
 */
public class ShieldParticleRenderEvent {

    private record Frame(Matrix4f projection, Matrix4f modelView, Matrix4f pose, float partialTick) {}

    private static Frame deferred;

    static void clear() {
        deferred = null;
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleRenderEvent::onRenderLevel);
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            renderDeferred(event);
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ShaderModCompat.isRenderingShadows()) return;
        deferred = null;
        if (ShieldParticleRenderManager.getInstance().getParticles().isEmpty()) return;

        float partialTick = event.getPartialTick();
        if (ShaderModCompat.isShaderPackInUse()) {
            // Iris 合成前锁住颜色写入，所有护盾样式都在合成后使用本帧矩阵补画。
            deferred = new Frame(new Matrix4f(RenderSystem.getProjectionMatrix()),
                    new Matrix4f(RenderSystem.getModelViewStack().last().pose()),
                    new Matrix4f(event.getPoseStack().last().pose()), partialTick);
        } else {
            ShieldParticleRenderer.render(event.getPoseStack(), null, null, partialTick);
        }
    }

    private static void renderDeferred(RenderLevelStageEvent event) {
        if (deferred == null || ShaderModCompat.isRenderingShadows()) return;
        Frame frame = deferred;
        deferred = null;
        if (!ShaderModCompat.isShaderPackInUse() || ShieldParticleRenderManager.getInstance().getParticles().isEmpty()) return;
        ShieldParticleRenderer.renderWithSavedMatrices(event.getPoseStack(), null, null, frame.partialTick(),
                frame.projection(), frame.modelView(), frame.pose());
    }
}
