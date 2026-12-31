package com.gytrinket.gytrinket.client.effect;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * 体积着色器场景深度辅助工具。
 * <p>
 * 将主缓冲深度复制到独立离屏深度纹理，避免采样当前绑定 FBO 深度附件引起的 OpenGL 反馈循环；
 * 兼容普通深度与带模板缓冲的 {@code GL_DEPTH24_STENCIL8}/{@code GL_DEPTH32F_STENCIL8}，
 * 并在复制失败时返回 {@code -1} 避免采样到全 0 深度纹理导致特效整体被裁掉。
 */
public final class VolumetricDepthHelper {
    private static int copyDepthTexId = -1;
    private static int copyDepthWidth = 0;
    private static int copyDepthHeight = 0;
    private static int copyDepthInternalFormat = 0;
    private static TextureTarget depthCopyTarget;

    private VolumetricDepthHelper() {}

    /**
     * 将 {@code source} 的深度缓冲复制到独立纹理并返回其纹理 ID，
     * 随后恢复绑定 {@code restoreTarget} 作为写入目标；复制失败时返回 {@code -1}。
     */
    public static int copySceneDepth(RenderTarget source, RenderTarget restoreTarget) {
        if (source == null || source.width <= 0 || source.height <= 0) {
            return -1;
        }
        int srcDepthTex = source.getDepthTextureId();
        if (srcDepthTex <= 0) {
            return -1;
        }

        int texW = source.width;
        int texH = source.height;
        int internalFormat = 0;

        int activeUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, srcDepthTex);
            int queriedW = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int queriedH = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            internalFormat = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
            if (queriedW > 0 && queriedH > 0) {
                texW = queriedW;
                texH = queriedH;
            }
            if (internalFormat != 0 && GL.getCapabilities().glCopyImageSubData != MemoryUtil.NULL) {
                int copied = copyViaImageSubData(srcDepthTex, texW, texH, internalFormat);
                if (copied > 0) {
                    return copied;
                }
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0);
            RenderSystem.activeTexture(activeUnit);
        }

        return copyViaFramebufferBlit(source, restoreTarget, internalFormat);
    }

    private static int copyViaImageSubData(int srcDepthTex, int width, int height, int internalFormat) {
        int pixelFormat = pixelFormatFor(internalFormat);
        int pixelType = pixelTypeFor(internalFormat);
        if (pixelFormat == 0 || pixelType == 0) {
            return -1;
        }

        drainGlErrors();
        if (copyDepthTexId <= 0 || copyDepthWidth != width || copyDepthHeight != height
                || copyDepthInternalFormat != internalFormat) {
            if (copyDepthTexId <= 0) {
                copyDepthTexId = GlStateManager._genTexture();
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyDepthTexId);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, width, height, 0,
                    pixelFormat, pixelType, (ByteBuffer) null);
            if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                copyDepthWidth = 0;
                copyDepthHeight = 0;
                copyDepthInternalFormat = 0;
                return -1;
            }
            copyDepthWidth = width;
            copyDepthHeight = height;
            copyDepthInternalFormat = internalFormat;
        }

        GL43C.glCopyImageSubData(
                srcDepthTex, GL11.GL_TEXTURE_2D, 0, 0, 0, 0,
                copyDepthTexId, GL11.GL_TEXTURE_2D, 0, 0, 0, 0,
                width, height, 1);
        return GL11.glGetError() == GL11.GL_NO_ERROR ? copyDepthTexId : -1;
    }

    private static int copyViaFramebufferBlit(RenderTarget source, RenderTarget restoreTarget, int internalFormat) {
        int w = source.width;
        int h = source.height;
        boolean wantStencil = source.isStencilEnabled() || isCombinedStencil(internalFormat);
        boolean prevDepthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try {
            // Oculus FinalPassRenderer / AFTER_WEATHER 会留下 depthMask(false)，
            // 必须打开 depthMask(true) 才能让新建/resize 时的 clear 把深度清为 1.0。
            RenderSystem.depthMask(true);
            if (prevScissor) {
                RenderSystem.disableScissor();
            }

            if (depthCopyTarget == null || depthCopyTarget.width != w || depthCopyTarget.height != h
                    || depthCopyTarget.isStencilEnabled() != wantStencil) {
                if (depthCopyTarget != null) {
                    depthCopyTarget.destroyBuffers();
                }
                depthCopyTarget = new TextureTarget(w, h, true, Minecraft.ON_OSX);
                if (wantStencil) {
                    depthCopyTarget.enableStencil();
                }
            }

            drainGlErrors();
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, depthCopyTarget.frameBufferId);
            int mask = wantStencil
                    ? (GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT)
                    : GL11.GL_DEPTH_BUFFER_BIT;
            GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, mask, GL11.GL_NEAREST);
            boolean ok = GL11.glGetError() == GL11.GL_NO_ERROR;
            return ok ? depthCopyTarget.getDepthTextureId() : -1;
        } finally {
            RenderTarget target = restoreTarget != null ? restoreTarget : source;
            target.bindWrite(false);
            RenderSystem.depthMask(prevDepthWrite);
            if (prevScissor) {
                GlStateManager._enableScissorTest();
            }
        }
    }

    private static boolean isCombinedStencil(int internalFormat) {
        return internalFormat == GL30.GL_DEPTH_STENCIL
                || internalFormat == GL30.GL_DEPTH24_STENCIL8
                || internalFormat == GL30.GL_DEPTH32F_STENCIL8;
    }

    private static int pixelFormatFor(int internalFormat) {
        return switch (internalFormat) {
            case GL11.GL_DEPTH_COMPONENT, GL14.GL_DEPTH_COMPONENT16, GL14.GL_DEPTH_COMPONENT24,
                    GL14.GL_DEPTH_COMPONENT32, GL30.GL_DEPTH_COMPONENT32F -> GL11.GL_DEPTH_COMPONENT;
            case GL30.GL_DEPTH_STENCIL, GL30.GL_DEPTH24_STENCIL8, GL30.GL_DEPTH32F_STENCIL8 -> GL30.GL_DEPTH_STENCIL;
            default -> 0;
        };
    }

    private static int pixelTypeFor(int internalFormat) {
        return switch (internalFormat) {
            case GL11.GL_DEPTH_COMPONENT, GL14.GL_DEPTH_COMPONENT16 -> GL11.GL_UNSIGNED_SHORT;
            case GL14.GL_DEPTH_COMPONENT24, GL14.GL_DEPTH_COMPONENT32 -> GL11.GL_UNSIGNED_INT;
            case GL30.GL_DEPTH_COMPONENT32F -> GL11.GL_FLOAT;
            case GL30.GL_DEPTH_STENCIL, GL30.GL_DEPTH24_STENCIL8 -> GL30.GL_UNSIGNED_INT_24_8;
            case GL30.GL_DEPTH32F_STENCIL8 -> GL30.GL_FLOAT_32_UNSIGNED_INT_24_8_REV;
            default -> 0;
        };
    }

    private static void drainGlErrors() {
        for (int i = 0; i < 8; i++) {
            if (GL11.glGetError() == GL11.GL_NO_ERROR) {
                break;
            }
        }
    }

    public static void clear() {
        TextureTarget oldTarget = depthCopyTarget;
        depthCopyTarget = null;
        int oldTex = copyDepthTexId;
        copyDepthTexId = -1;
        copyDepthWidth = 0;
        copyDepthHeight = 0;
        copyDepthInternalFormat = 0;
        if (oldTarget != null || oldTex > 0) {
            Runnable release = () -> {
                if (oldTarget != null) {
                    oldTarget.destroyBuffers();
                }
                if (oldTex > 0) {
                    GlStateManager._deleteTexture(oldTex);
                }
            };
            if (RenderSystem.isOnRenderThread()) {
                release.run();
            } else {
                RenderSystem.recordRenderCall(release::run);
            }
        }
    }
}
