package com.gytrinket.gytrinket.client.effect;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.nio.IntBuffer;

/**
 * 体积着色器场景深度辅助工具。
 * <p>
 * 使用 {@code glCopyTexSubImage2D} 将主缓冲深度复制到独立 {@code GL_DEPTH_COMPONENT} 纹理：
 * <ul>
 *   <li>避免采样当前绑定 FBO 深度附件引起的 OpenGL 反馈循环；</li>
 *   <li>不受主缓冲是否启用模板（{@code GL_DEPTH24_STENCIL8} / {@code GL_DEPTH32F_STENCIL8}）影响，
 *       避免 {@code glBlitFramebuffer} 因深度/模板格式不匹配而静默失败（{@code GL_INVALID_OPERATION}）；</li>
 *   <li>不破坏当前 {@code GL_DRAW_FRAMEBUFFER} 绑定（适配极佳画质 {@code weatherTarget} 阶段抓深，供 {@code AFTER_LEVEL} 使用）。</li>
 * </ul>
 */
public final class VolumetricDepthHelper {
    private static int depthTextureId = -1;
    private static int depthWidth = 0;
    private static int depthHeight = 0;
    private static RenderLevelStageEvent capturedStage;
    private static int capturedFramebuffer;

    private VolumetricDepthHelper() {}

    /**
     * 同一次渲染阶段事件内的体积特效只读场景深度，因此可以共享首次复制的深度纹理。
     */
    public static int getSceneDepth(RenderLevelStageEvent event, RenderTarget source) {
        if (source == null || source.width <= 0 || source.height <= 0 || source.frameBufferId <= 0) {
            return -1;
        }
        int w = source.width;
        int h = source.height;
        if (depthTextureId > 0 && depthWidth == w && depthHeight == h
                && capturedStage == event && capturedFramebuffer == source.frameBufferId) {
            return depthTextureId;
        }

        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            ensureDepthTexture(w, h);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source.frameBufferId);
            GlStateManager._bindTexture(depthTextureId);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
        } finally {
            GlStateManager._bindTexture(prevTex);
            if (prevRead == prevDraw) {
                GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevDraw);
            } else {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
            }
        }

        capturedStage = event;
        capturedFramebuffer = source.frameBufferId;
        return depthTextureId;
    }

    /**
     * 返回本帧先前阶段（如极佳画质 {@code AFTER_WEATHER}，在 {@code transparencyChain.process()} 清空主缓冲深度前）
     * 已捕获的场景深度纹理；若尺寸不匹配或尚未捕获则返回 {@code -1}。
     */
    public static int getCapturedDepthTexture(RenderTarget expectedTarget) {
        if (expectedTarget == null || depthTextureId <= 0) {
            return -1;
        }
        if (depthWidth != expectedTarget.width || depthHeight != expectedTarget.height) {
            return -1;
        }
        return depthTextureId;
    }

    private static void ensureDepthTexture(int w, int h) {
        if (depthTextureId > 0 && depthWidth == w && depthHeight == h) {
            return;
        }
        if (depthTextureId <= 0) {
            depthTextureId = TextureUtil.generateTextureId();
        }
        GlStateManager._bindTexture(depthTextureId);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_DEPTH_COMPONENT, w, h, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (IntBuffer) null);
        depthWidth = w;
        depthHeight = h;
    }

    public static void clear() {
        int oldTex = depthTextureId;
        depthTextureId = -1;
        depthWidth = 0;
        depthHeight = 0;
        capturedStage = null;
        capturedFramebuffer = 0;
        if (oldTex > 0) {
            Runnable release = () -> TextureUtil.releaseTextureId(oldTex);
            if (RenderSystem.isOnRenderThread()) {
                release.run();
            } else {
                RenderSystem.recordRenderCall(release::run);
            }
        }
    }
}
