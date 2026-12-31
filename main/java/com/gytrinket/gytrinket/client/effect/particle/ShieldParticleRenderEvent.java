package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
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

    // 在AFTER_PARTICLES时保存的矩阵状态（Iris composite之前的正确值）
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;
    /** AFTER_PARTICLES 时保存的插值时间，补画时直接复用，省得再查 API */
    private static float savedPartialTicks = 0.0F;

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ShieldParticleRenderEvent::onRenderLevel);
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (ShieldParticleRenderManager.getInstance().getParticles().isEmpty() || ShaderModCompat.isRenderingShadows()) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();

        if (shaderActive) {
            // 光影下三套形象统一走两阶段矩阵保存/恢复（Iris composite 会锁 colorMask）
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                // Iris composite之前：保存正确的矩阵状态
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
                savedPartialTicks = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                ShieldParticleRenderer.renderWithSavedMatrices(event.getPoseStack(), null, event.getCamera(), savedPartialTicks,
                        savedProjectionMatrix, savedModelViewMatrix, savedPoseStackMatrix);
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            // 无光影：正常渲染
            float partialTicks = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            PoseStack poseStack = event.getPoseStack();

            ShieldParticleRenderer.render(poseStack, null, event.getCamera(), partialTicks);
        }
    }
}
