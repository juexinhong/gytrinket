package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;

/**
 * 护盾粒子渲染事件分发。
 * <p>
 * 光影模式下采用两阶段渲染（与1.20.1对齐）：
 * - AFTER_PARTICLES（Iris composite之前）：仅保存正确的矩阵，不渲染
 * - AFTER_LEVEL（Iris composite之后）：使用保存的矩阵渲染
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
        NeoForge.EVENT_BUS.addListener(ShieldParticleRenderEvent::onRenderLevel);
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            renderDeferred(event);
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ShaderModCompat.isRenderingShadows()) return;
        deferred = null;
        if (ShieldParticleRenderManager.getInstance().getParticles().isEmpty()) return;

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        if (ShaderModCompat.isShaderPackInUse()) {
            // Iris 合成前锁住颜色写入，所有护盾样式都在合成后使用本帧矩阵补画。
            deferred = new Frame(new Matrix4f(RenderSystem.getProjectionMatrix()),
                    new Matrix4f(RenderSystem.getModelViewStack()),
                    new Matrix4f(event.getPoseStack().last().pose()), partialTick);
        } else {
            ShieldParticleRenderer.render(event.getPoseStack(), null, event.getCamera(), partialTick);
        }
    }

    private static void renderDeferred(RenderLevelStageEvent event) {
        if (deferred == null || ShaderModCompat.isRenderingShadows()) return;
        Frame frame = deferred;
        deferred = null;
        if (!ShaderModCompat.isShaderPackInUse() || ShieldParticleRenderManager.getInstance().getParticles().isEmpty()) return;
        ShieldParticleRenderer.renderWithSavedMatrices(event.getPoseStack(), null, event.getCamera(), frame.partialTick(),
                frame.projection(), frame.modelView(), frame.pose());
    }
}
