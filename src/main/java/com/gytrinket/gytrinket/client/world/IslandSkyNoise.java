package com.gytrinket.gytrinket.client.world;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

/** Caches the shader's original integer lattice hashes at full float precision. */
final class IslandSkyNoise {
    // Match the lattice layout in island_sky.fsh.
    private static final int GRID_SIZE = 128;
    private static final int SLICES_PER_ROW = 8;
    private static final int WIDTH = GRID_SIZE * SLICES_PER_ROW;
    private static final int HEIGHT = GRID_SIZE * (GRID_SIZE / SLICES_PER_ROW);

    private static ShaderInstance owner;
    private static int textureId;

    private IslandSkyNoise() {}

    static void bind(ShaderInstance shader, VertexBuffer quad) {
        var mode = shader.getUniform("NoiseLatticeMode");
        if (owner != shader) {
            if (textureId != 0) {
                TextureUtil.releaseTextureId(textureId);
                textureId = 0;
            }
            owner = shader;
            if (mode != null) {
                textureId = build(shader, quad);
            }
        }
        if (mode != null) {
            mode.set(textureId != 0 ? 1 : 0);
            shader.setSampler("NoiseLattice", textureId);
        }
    }

    private static int build(ShaderInstance shader, VertexBuffer quad) {
        int previousFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousUnpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        int framebuffer = GlStateManager.glGenFramebuffers();
        int texture = TextureUtil.generateTextureId();
        boolean complete = false;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            var viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            var colorMask = stack.malloc(4);
            GL30.glGetBooleani_v(GL11.GL_COLOR_WRITEMASK, 0, colorMask);

            RenderSystem.bindTexture(texture);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, WIDTH, HEIGHT,
                    0, GL11.GL_RGBA, GL11.GL_FLOAT, 0L);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            RenderSystem.bindTexture(previousTexture);

            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                    GL11.GL_TEXTURE_2D, texture, 0);
            if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                return 0;
            }

            // The quad is already bound. Use the same linked GLSL hash as the normal sky pass.
            RenderSystem.disableDepthTest();
            RenderSystem.viewport(0, 0, WIDTH, HEIGHT);
            GL30.glColorMaski(0, true, true, true, true);
            shader.safeGetUniform("NoiseLatticeMode").set(-1);
            shader.setSampler("SkyDepth", 0);
            shader.setSampler("NoiseLattice", 0);
            try {
                shader.apply();
                quad.draw();
            } finally {
                shader.clear();
                GL30.glColorMaski(0, colorMask.get(0) != 0, colorMask.get(1) != 0,
                        colorMask.get(2) != 0, colorMask.get(3) != 0);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
            }
            complete = true;
            return texture;
        } finally {
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, previousUnpackBuffer);
            RenderSystem.bindTexture(previousTexture);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousFramebuffer);
            GlStateManager._glDeleteFramebuffers(framebuffer);
            if (!complete) {
                TextureUtil.releaseTextureId(texture);
            }
        }
    }
}
