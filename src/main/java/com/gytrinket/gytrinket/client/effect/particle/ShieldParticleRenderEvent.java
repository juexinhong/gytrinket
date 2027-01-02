package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.client.event.RenderLevelLastEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import com.mojang.math.Matrix4f;

/**
 * 护盾粒子渲染事件分发。
 * <p>
 * 光影模式下采用两阶段渲染（与 1.20.1 对齐）：
 * - AFTER_PARTICLES（Iris composite 之前）：仅保存正确的矩阵，不渲染
 * - 渲染放到 Iris composite 之后：1.20.1 用 {@code Stage.AFTER_LEVEL}，但 1.19.2 没有这个
 *   Stage，等价时机是 {@link RenderLevelLastEvent}（由 GameRenderer 在
 *   {@code LevelRenderer.renderLevel} 返回后派发，晚于 Iris 的 finalizeLevelRendering）。
 * <p>
 * 原因：AFTER_PARTICLES 阶段 Iris 的 shouldOverrideShaders()=true，
 * 未知着色器 apply() 的 TAIL 会调用 DepthColorStorage.disableDepthColor() 禁用 colorMask，
 * 导致颜色无法写入。composite 之后 shouldOverrideShaders()=false，colorMask 不受影响。
 */
public class ShieldParticleRenderEvent {

    private record Frame(Matrix4f projection, Matrix4f modelView, Matrix4f pose, float partialTick) {}

    private static Frame deferred;

    static void clear() {
        deferred = null;
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleRenderEvent::onRenderLevel);
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleRenderEvent::onRenderLevelLast);
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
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

    /**
     * 1.19.2 的"composite 之后"渲染入口（对应 1.20.1 的 AFTER_LEVEL）。
     * <p>
     * 该事件由 GameRenderer 在 LevelRenderer.renderLevel 返回后派发：
     * Iris 已在 renderLevel 的 RETURN 处执行 finalizeLevelRendering（composite），
     * 因此此时 shouldOverrideShaders()=false，自定义 ShaderInstance 可以正常写颜色。
     */
    public static void onRenderLevelLast(RenderLevelLastEvent event) {
        if (deferred == null || ShaderModCompat.isRenderingShadows()) return;
        Frame frame = deferred;
        deferred = null;
        if (!ShaderModCompat.isShaderPackInUse() || ShieldParticleRenderManager.getInstance().getParticles().isEmpty()) return;
        ShieldParticleRenderer.renderWithSavedMatrices(event.getPoseStack(), null, null, frame.partialTick(),
                frame.projection(), frame.modelView(), frame.pose());
    }
}
