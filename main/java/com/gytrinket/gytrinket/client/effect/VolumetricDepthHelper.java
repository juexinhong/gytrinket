package com.gytrinket.gytrinket.client.effect;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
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

    private VolumetricDepthHelper() {}

    /**
     * 将 {@code source} 的深度缓冲复制到独立离屏目标并返回其深度纹理 ID，
     * 随后恢复绑定 {@code restoreTarget} 作为写入目标。
     */
    public static int copySceneDepth(RenderTarget source, RenderTarget restoreTarget) {
        if (source == null || source.width <= 0 || source.height <= 0) {
            return -1;
        }
        int w = source.width;
        int h = source.height;
        if (depthCopyTarget == null) {
            depthCopyTarget = new TextureTarget(w, h, true, Minecraft.ON_OSX);
        } else if (depthCopyTarget.width != w || depthCopyTarget.height != h) {
            depthCopyTarget.resize(w, h, Minecraft.ON_OSX);
        }

        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, depthCopyTarget.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);

        RenderTarget target = restoreTarget != null ? restoreTarget : source;
        target.bindWrite(false);
        return depthCopyTarget.getDepthTextureId();
    }

    public static void clear() {
        TextureTarget old = depthCopyTarget;
        depthCopyTarget = null;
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
