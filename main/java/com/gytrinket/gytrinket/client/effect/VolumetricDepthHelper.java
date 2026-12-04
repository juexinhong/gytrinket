package com.gytrinket.gytrinket.client.effect;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * 体积着色器场景深度辅助工具。
 * <p>
 * 在原生渲染管线中将主缓冲深度按需 blit 到独立离屏目标，避免采样当前绑定 FBO 深度附件
 * 引起的 OpenGL 反馈循环；跨多个体积特效复用同一份离屏缓冲。
 */
public final class VolumetricDepthHelper {
    private static TextureTarget depthCopyTarget;
    private static RenderLevelStageEvent capturedStage;
    private static int capturedFramebuffer;

    private VolumetricDepthHelper() {}

    /**
     * 同一次渲染阶段事件内的体积特效只读场景深度，因此可以共享首次复制的深度纹理。
     */
    public static int getSceneDepth(RenderLevelStageEvent event, RenderTarget source) {
        if (source == null || source.width <= 0 || source.height <= 0) {
            return -1;
        }
        int w = source.width;
        int h = source.height;
        if (depthCopyTarget == null) {
            depthCopyTarget = new TextureTarget(w, h, true, Minecraft.ON_OSX);
        } else if (depthCopyTarget.width != w || depthCopyTarget.height != h) {
            depthCopyTarget.resize(w, h, Minecraft.ON_OSX);
        } else if (capturedStage == event && capturedFramebuffer == source.frameBufferId) {
            source.bindWrite(false);
            return depthCopyTarget.getDepthTextureId();
        }

        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, depthCopyTarget.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);

        source.bindWrite(false);
        capturedStage = event;
        capturedFramebuffer = source.frameBufferId;
        return depthCopyTarget.getDepthTextureId();
    }

    public static void clear() {
        TextureTarget old = depthCopyTarget;
        depthCopyTarget = null;
        capturedStage = null;
        if (old != null) {
            Runnable release = old::destroyBuffers;
            if (RenderSystem.isOnRenderThread()) {
                release.run();
            } else {
                RenderSystem.recordRenderCall(release::run);
            }
        }
    }
}
