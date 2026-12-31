package com.gytrinket.gytrinket.client.shield.type;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * 256x256 无缝平铺 RGBA8 程序化噪声查找表（NoiseTex），用硬件双线性/三线性纹理滤波替代
 * 片元着色器内高成本的逐像素多八度 ALU hash fBm，大幅降低近距离观看虹吸涡流时的 GPU 负载。
 * <ul>
 *   <li>R: 3-octave 周期 fBm（基频 8，用于流体主体与域扭曲 X）</li>
 *   <li>G: 独立种子 3-octave 周期 fBm（基频 8，用于域扭曲 Y）</li>
 *   <li>B: 2x 高频 3-octave 周期 fBm（基频 16，用于细沫/焦散细节）</li>
 *   <li>A: 高频点状微闪噪声（24x48 双层乘积，用于涡流唇缘微光闪烁）</li>
 * </ul>
 */
public final class ShieldFieldNoiseTexture {
    public static final int SIZE = 256;
    private static int textureId = -1;

    private ShieldFieldNoiseTexture() {}

    static int getTextureId() {
        if (textureId > 0 && GL11.glIsTexture(textureId)) {
            return textureId;
        }
        textureId = createTexture();
        return textureId;
    }

    static void release() {
        int id = textureId;
        textureId = -1;
        if (id <= 0) return;
        if (RenderSystem.isOnRenderThread()) {
            GL11.glDeleteTextures(id);
        } else {
            RenderSystem.recordRenderCall(() -> GL11.glDeleteTextures(id));
        }
    }

    private static int createTexture() {
        ByteBuffer pixels = MemoryUtil.memAlloc(SIZE * SIZE * 4);
        try {
            fillPixels(pixels);
            pixels.flip();

            int id = GL11.glGenTextures();
            RenderSystem.bindTexture(id);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);

            GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);

            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, SIZE, SIZE, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            return id;
        } finally {
            MemoryUtil.memFree(pixels);
        }
    }

    public static void fillPixels(ByteBuffer pixels) {
        for (int y = 0; y < SIZE; y++) {
            float v = y / (float) SIZE;
            for (int x = 0; x < SIZE; x++) {
                float u = x / (float) SIZE;
                float r = periodicFbm3(u, v, 8, 101, 211, 307);
                float g = periodicFbm3(u, v, 8, 409, 521, 613);
                float b = periodicFbm3(u, v, 16, 701, 809, 907);
                float a = periodicNoise(u, v, 24, 1013) * periodicNoise(u, v, 48, 1103);
                pixels.put(toByte(r));
                pixels.put(toByte(g));
                pixels.put(toByte(b));
                pixels.put(toByte(a));
            }
        }
    }

    private static float periodicFbm3(float u, float v, int basePeriod, int s0, int s1, int s2) {
        float n0 = periodicNoise(u, v, basePeriod, s0);
        float n1 = periodicNoise(u, v, basePeriod * 2, s1);
        float n2 = periodicNoise(u, v, basePeriod * 4, s2);
        return n0 * 0.54f + n1 * 0.30f + n2 * 0.16f;
    }

    private static float periodicNoise(float u, float v, int period, int seed) {
        float px = u * period;
        float py = v * period;
        int ix0 = (int) Math.floor(px);
        int iy0 = (int) Math.floor(py);
        float fx = px - ix0;
        float fy = py - iy0;
        fx = fx * fx * (3.0f - 2.0f * fx);
        fy = fy * fy * (3.0f - 2.0f * fy);

        int x0 = Math.floorMod(ix0, period);
        int y0 = Math.floorMod(iy0, period);
        int x1 = (x0 + 1) % period;
        int y1 = (y0 + 1) % period;

        float a = hash21(x0, y0, seed);
        float b = hash21(x1, y0, seed);
        float c = hash21(x0, y1, seed);
        float d = hash21(x1, y1, seed);
        float ab = a + (b - a) * fx;
        float cd = c + (d - c) * fx;
        return ab + (cd - ab) * fy;
    }

    private static float hash21(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return (h & 0xFFFFFF) * (1.0f / 16777216.0f);
    }

    private static byte toByte(float v) {
        int i = Math.round(Math.max(0.0f, Math.min(1.0f, v)) * 255.0f);
        return (byte) i;
    }
}
