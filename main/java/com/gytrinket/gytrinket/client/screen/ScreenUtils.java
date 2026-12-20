package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.gytrinket.config.PlayModeManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

public final class ScreenUtils {
    private ScreenUtils() {}

    /** 配置界面同款流动基色/辅色（蓝青配色） */
    public static final int FLOW_BASE = 0xFF29E3FF;
    public static final int FLOW_SECONDARY = 0xFF3E8BFF;
    /** 默认流动目标色（青） */
    private static final int FLOW_CYAN = 0xFF3EE0C8;
    private static final float SQRT3_HALF = 0.8660254f;

    public static String fitText(Font font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        String ellipsis = "…";
        int prefixWidth = maxWidth - font.width(ellipsis);
        return prefixWidth < 0 ? "" : font.plainSubstrByWidth(text, prefixWidth) + ellipsis;
    }

    public static void drawFittedText(GuiCanvas graphics, Font font, String text, int x, int y, int width, int color) {
        graphics.drawString(font, fitText(font, text, width), x, y, color, false);
    }

    public static void drawFittedLabel(GuiCanvas graphics, Font font, Component label, int x, int y, int width, int color) {
        if (font.width(label) <= width) {
            graphics.drawString(font, label, x, y, color, false);
        } else {
            drawFittedText(graphics, font, label.getString(), x, y, width, color);
        }
    }

    public static void drawBorder(GuiCanvas guiGraphics, int x, int y, int width, int height, int color) {
        GuiBatch batch = new GuiBatch(guiGraphics);
        batch.border(x, y, width, height, color);
        batch.flush();
    }

    // ==================== 新星漂移风格矢量图元（1.19.2 GuiCanvas 实现） ====================

    /**
     * 绘制带右上/左下 45° 切角的渐变填充矩形。
     */
    public static void fillChamferRect(GuiCanvas g, int x, int y, int w, int h, int cut, int topColor, int bottomColor) {
        if (w <= 0 || h <= 0) return;
        int c = Math.max(0, Math.min(cut, Math.min(w / 2, h / 2)));
        if (c == 0) {
            g.fillGradient(x, y, x + w, y + h, topColor, bottomColor);
            return;
        }
        GuiBatch batch = new GuiBatch(g);
        if (h <= 2 * c) {
            for (int ry = 0; ry < h; ry++) {
                int left = x + Math.max(0, ry - (h - c));
                int right = x + w - Math.max(0, c - ry);
                if (right <= left) continue;
                batch.fill(left, y + ry, right, y + ry + 1, mix(topColor, bottomColor, (ry + 0.5f) / h));
            }
            batch.flush();
            return;
        }
        for (int ry = 0; ry < c; ry++) {
            int right = x + w - (c - ry);
            if (right > x) {
                batch.fill(x, y + ry, right, y + ry + 1, mix(topColor, bottomColor, (ry + 0.5f) / h));
            }
        }
        int midTop = mix(topColor, bottomColor, (float) c / h);
        int midBot = mix(topColor, bottomColor, (float) (h - c) / h);
        batch.fillGradient(x, y + c, x + w, y + h - c, midTop, midBot);
        for (int ry = h - c; ry < h; ry++) {
            int left = x + (ry - (h - c));
            if (left < x + w) {
                batch.fill(left, y + ry, x + w, y + ry + 1, mix(topColor, bottomColor, (ry + 0.5f) / h));
            }
        }
        batch.flush();
    }

    public static void fillChamferRect(GuiCanvas g, int x, int y, int w, int h, int cut, int color) {
        fillChamferRect(g, x, y, w, h, cut, color, color);
    }

    /**
     * 静态切角边框（右上/左下 45° 切角，沿用旧版像素切角样式，不绘制跨越切角的斜向连线）。
     */
    public static void drawChamferRectStatic(GuiCanvas g, int x, int y, int w, int h, int cut, int color) {
        GuiBatch batch = new GuiBatch(g);
        batch.chamfer(x, y, w, h, cut, color);
        batch.flush();
    }

    public static void drawCornerBrackets(GuiCanvas g, int x, int y, int w, int h, int cut, int armLen, int color) {
        int len = Math.max(2, Math.min(armLen, Math.min(w / 3, h / 3)));
        g.fill(x, y, x + len, y + 1, color);
        g.fill(x, y, x + 1, y + len, color);
        g.fill(x + w - len, y + h - 1, x + w, y + h, color);
        g.fill(x + w - 1, y + h - len, x + w, y + h, color);
        if (cut > 0) {
            drawLine(g, x + w - cut - 0.2f, y + 0.2f, x + w - 0.2f, y + cut + 0.2f, 1.3f, color);
            drawLine(g, x + 0.2f, y + h - cut - 0.2f, x + cut + 0.2f, y + h - 0.2f, 1.3f, color);
        }
    }

    public static void drawSubtleGrid(GuiCanvas g, int x, int y, int w, int h, int step, int gridColor) {
        if ((gridColor >>> 24) == 0 || step <= 4) return;
        GuiBatch batch = new GuiBatch(g);
        for (int gx = x + step; gx < x + w - 2; gx += step) {
            batch.fill(gx, y + 2, gx + 1, y + h - 2, gridColor);
        }
        for (int gy = y + step; gy < y + h - 2; gy += step) {
            batch.fill(x + 2, gy, x + w - 2, gy + 1, gridColor);
        }
        batch.flush();
    }

    public static void drawSteppedHLine(GuiCanvas g, int x, int y, int w, int stepX, int stepDy, int primaryColor, int dimColor) {
        if (w <= 4) return;
        int sx = Math.max(4, Math.min(stepX, w - Math.abs(stepDy) - 6));
        int absDy = Math.abs(stepDy);
        g.fill(x, y, x + sx, y + 1, primaryColor);
        if (absDy > 0) {
            drawLine(g, x + sx, y + 0.5f, x + sx + absDy, y + stepDy + 0.5f, 1.0f, primaryColor);
        }
        int rx = x + sx + absDy;
        if (rx < x + w) {
            g.fill(rx, y + stepDy, x + w, y + stepDy + 1, dimColor);
        }
    }

    /**
     * 任意方向线段：1.19.2 用像素阶梯填充实现。
     */
    public static void drawLine(GuiCanvas g, float x1, float y1, float x2, float y2, float thickness, int color) {
        GuiBatch batch = new GuiBatch(g);
        emitLine(batch, x1, y1, x2, y2, thickness, color);
        batch.flush();
    }

    private static void emitLine(GuiBatch batch, float x1, float y1, float x2, float y2, float thickness, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.001f) return;
        int size = Math.max(1, Math.round(thickness));
        int steps = Math.max(1, (int) Math.ceil(len * 1.5f));
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            int px = Math.round(x1 + dx * t - size * 0.5f);
            int py = Math.round(y1 + dy * t - size * 0.5f);
            batch.fill(px, py, px + size, py + size, color);
        }
    }

    /**
     * 尖顶正六边形填充（逐行扫描）。
     */
    public static void fillHexagon(GuiCanvas g, float cx, float cy, float radius, int color) {
        float dx = radius * SQRT3_HALF;
        int yStart = (int) Math.floor(cy - radius);
        int yEnd = (int) Math.ceil(cy + radius);
        GuiBatch batch = new GuiBatch(g);
        for (int py = yStart; py < yEnd; py++) {
            float yMid = py + 0.5f;
            float dy = Math.abs(yMid - cy);
            if (dy > radius) continue;
            float halfWidth;
            if (dy <= radius * 0.5f) {
                halfWidth = dx;
            } else {
                halfWidth = dx * (radius - dy) / (radius * 0.5f);
            }
            int left = (int) Math.ceil(cx - halfWidth - 0.5f);
            int right = (int) Math.floor(cx + halfWidth + 0.5f);
            if (right > left) {
                batch.fill(left, py, right, py + 1, color);
            }
        }
        batch.flush();
    }

    public static void drawHexagonOutline(GuiCanvas g, float cx, float cy, float radius, float thickness, int color) {
        float dx = radius * SQRT3_HALF;
        float hy = radius * 0.5f;
        GuiBatch batch = new GuiBatch(g);
        emitLine(batch, cx, cy - radius, cx + dx, cy - hy, thickness, color);
        emitLine(batch, cx + dx, cy - hy, cx + dx, cy + hy, thickness, color);
        emitLine(batch, cx + dx, cy + hy, cx, cy + radius, thickness, color);
        emitLine(batch, cx, cy + radius, cx - dx, cy + hy, thickness, color);
        emitLine(batch, cx - dx, cy + hy, cx - dx, cy - hy, thickness, color);
        emitLine(batch, cx - dx, cy - hy, cx, cy - radius, thickness, color);
        batch.flush();
    }

    public static void drawHexSlot(GuiCanvas g, float cx, float cy, float radius,
                                   int fillColor, int accent, int secondary,
                                   boolean hovered, boolean affordable) {
        if (hovered) {
            fillHexagon(g, cx, cy, radius + 2.2f, withAlpha(accent, affordable ? 42 : 24));
            fillHexagon(g, cx, cy, radius, affordable ? mix(fillColor, accent, 0.22f) : fillColor);
            int ringColor = affordable
                    ? mix(flowingColor(accent, secondary, System.currentTimeMillis(), 0.5f, 1.0f), 0xFFFFFFFF, 0.35f)
                    : withAlpha(0xFFFF5277, 210);
            drawHexagonOutline(g, cx, cy, radius, 1.25f, ringColor);
            drawHexagonOutline(g, cx, cy, radius + 2.2f, 0.85f, withAlpha(ringColor, 150));
        } else {
            fillHexagon(g, cx, cy, radius, fillColor);
            int border = affordable ? withAlpha(accent, 175) : withAlpha(accent, 68);
            drawHexagonOutline(g, cx, cy, radius, 1.0f, border);
            if (affordable) {
                drawHexagonOutline(g, cx, cy, radius - 1.6f, 0.6f, withAlpha(secondary, 48));
            }
        }
    }

    public static boolean isPointInHex(double px, double py, float cx, float cy, float radius) {
        double ax = Math.abs(px - cx);
        double ay = Math.abs(py - cy);
        double dx = radius * SQRT3_HALF;
        if (ax > dx || ay > radius) return false;
        return ay <= radius - (ax / SQRT3_HALF) * 0.5;
    }

    public static void drawArrowRight(GuiCanvas g, float x1, float y, float x2, int color) {
        if (x2 <= x1 + 3) return;
        GuiBatch batch = new GuiBatch(g);
        emitLine(batch, x1, y, x2 - 2.5f, y, 1.0f, color);
        emitLine(batch, x2 - 3.5f, y - 2.5f, x2, y, 1.0f, color);
        emitLine(batch, x2 - 3.5f, y + 2.5f, x2, y, 1.0f, color);
        batch.flush();
    }

    public static void drawModeEmblem(GuiCanvas g, int mode, float cx, float cy, float r, int color, boolean selected) {
        if (selected) {
            fillHexagon(g, cx, cy, r + 2.0f, withAlpha(color, 30));
        }
        fillHexagon(g, cx, cy, r, withAlpha(0xFF04070F, 210));
        drawHexagonOutline(g, cx, cy, r, selected ? 1.35f : 1.0f, selected ? color : withAlpha(color, 185));
        int inner = selected ? mix(color, 0xFFFFFFFF, 0.25f) : withAlpha(color, 175);
        float ir = r * 0.56f;
        switch (mode) {
            case PlayModeManager.MODE_BUILD_POOL -> {
                drawHexagonOutline(g, cx, cy, ir, 0.95f, inner);
                float dx = ir * SQRT3_HALF;
                float hy = ir * 0.5f;
                drawLine(g, cx, cy, cx, cy - ir, 0.85f, inner);
                drawLine(g, cx, cy, cx + dx, cy + hy, 0.85f, inner);
                drawLine(g, cx, cy, cx - dx, cy + hy, 0.85f, inner);
            }
            case PlayModeManager.MODE_CRAFTING_LIGHT -> {
                float s = ir * 1.15f;
                float x0 = cx - s, y0 = cy - s;
                float step = (2 * s) / 3f;
                for (int i = 0; i <= 3; i++) {
                    float o = i * step;
                    drawLine(g, x0 + o, y0, x0 + o, y0 + 2 * s, 0.85f, inner);
                    drawLine(g, x0, y0 + o, x0 + 2 * s, y0 + o, 0.85f, inner);
                }
            }
            case PlayModeManager.MODE_CRAFTING_HEAVY -> {
                drawLine(g, cx - ir * 1.1f, cy - ir * 0.55f, cx + ir * 1.1f, cy - ir * 0.55f, 1.15f, inner);
                drawLine(g, cx - ir * 0.85f, cy - ir * 0.1f, cx + ir * 0.85f, cy - ir * 0.1f, 1.0f, inner);
                drawLine(g, cx - ir * 1.1f, cy - ir * 0.55f, cx - ir * 0.85f, cy - ir * 0.1f, 1.0f, inner);
                drawLine(g, cx + ir * 1.1f, cy - ir * 0.55f, cx + ir * 0.85f, cy - ir * 0.1f, 1.0f, inner);
                drawLine(g, cx - ir * 0.45f, cy - ir * 0.1f, cx - ir * 0.55f, cy + ir * 0.65f, 1.0f, inner);
                drawLine(g, cx + ir * 0.45f, cy - ir * 0.1f, cx + ir * 0.55f, cy + ir * 0.65f, 1.0f, inner);
                drawLine(g, cx - ir * 0.95f, cy + ir * 0.65f, cx + ir * 0.95f, cy + ir * 0.65f, 1.15f, inner);
            }
            case PlayModeManager.MODE_BUILD_POOL_AND_CRAFTING -> {
                drawLine(g, cx, cy - ir * 1.15f, cx + ir * 1.15f, cy, 0.95f, inner);
                drawLine(g, cx + ir * 1.15f, cy, cx, cy + ir * 1.15f, 0.95f, inner);
                drawLine(g, cx, cy + ir * 1.15f, cx - ir * 1.15f, cy, 0.95f, inner);
                drawLine(g, cx - ir * 1.15f, cy, cx, cy - ir * 1.15f, 0.95f, inner);
                drawHexagonOutline(g, cx, cy, ir * 0.48f, 0.95f, inner);
            }
            default -> drawHexagonOutline(g, cx, cy, ir, 0.95f, inner);
        }
    }

    // ==================== 兼容与流动边框工具 ====================

    public static void drawChamferRect(GuiCanvas g, int x, int y, int w, int h, int cut, int color) {
        drawChamferRect(g, x, y, w, h, cut, color, FLOW_CYAN);
    }

    public static void drawChamferRect(GuiCanvas g, int x, int y, int w, int h, int cut, int color, int secondaryColor) {
        GuiBatch batch = new GuiBatch(g);
        batch.flowingChamfer(x, y, w, h, cut, color, secondaryColor);
        batch.flush();
    }

    public static void drawChamferRectUniform(GuiCanvas g, int x, int y, int w, int h, int cut, int baseColor) {
        drawChamferRectUniform(g, x, y, w, h, cut, baseColor, FLOW_CYAN);
    }

    public static void drawChamferRectUniform(GuiCanvas g, int x, int y, int w, int h, int cut, int baseColor, int secondaryColor) {
        int color = flowingColor(baseColor, secondaryColor, System.currentTimeMillis(), 0.5f, 2.0f);
        drawChamferRectStatic(g, x, y, w, h, cut, color);
    }

    public static void drawPulseHighlight(GuiCanvas g, int x, int y, int w, int h, int cut,
                                          int color, long timeMillis, long periodMillis, int maxGrow) {
        if (periodMillis <= 0 || maxGrow <= 0) return;
        float phase = (timeMillis % periodMillis) / (float) periodMillis;
        float growF = maxGrow * phase;
        int grow0 = (int) Math.floor(growF);
        float frac = growF - grow0;
        float fade = 1.0f - phase;
        int alpha = Math.round(210.0f * fade * fade);
        if (alpha <= 2) return;
        int lowAlpha = Math.round(alpha * (1.0f - frac));
        int highAlpha = Math.round(alpha * frac);
        GuiBatch batch = new GuiBatch(g);
        if (lowAlpha > 1) {
            drawPulseRing(batch, x - grow0, y - grow0, w + grow0 * 2, h + grow0 * 2,
                    cut, color, lowAlpha);
        }
        if (highAlpha > 1) {
            int grow1 = grow0 + 1;
            drawPulseRing(batch, x - grow1, y - grow1, w + grow1 * 2, h + grow1 * 2,
                    cut, color, highAlpha);
        }
        batch.flush();
    }

    private static void drawPulseRing(GuiBatch batch, int x, int y, int w, int h, int cut,
                                      int color, int alpha) {
        int glowAlpha = alpha / 3;
        if (glowAlpha > 1) {
            batch.chamfer(x - 1, y - 1, w + 2, h + 2, cut, withAlpha(color, glowAlpha));
        }
        batch.chamfer(x, y, w, h, cut, withAlpha(color, alpha));
    }

    public static void drawDisabledOverlay(GuiCanvas g, int x, int y, int size) {
        RenderSystem.disableDepthTest();
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 400.0F);
        fillChamferRect(g, x + 1, y + 1, size - 2, size - 2, 2, 0x6020060C);
        drawChamferRectStatic(g, x, y, size, size, 2, 0xCCFF4D6D);
        drawLine(g, x + 3, y + size - 3, x + size - 3, y + 3, 1.1f, 0xEEFF4D6D);
        g.pose().popPose();
        RenderSystem.enableDepthTest();
    }

    public static void flowingHLine(GuiCanvas g, int x, int y, int len, int color, long time) {
        flowingHLine(g, x, y, len, color, FLOW_CYAN, time);
    }

    public static void flowingHLine(GuiCanvas g, int x, int y, int len, int color, int secondaryColor, long time) {
        if (len <= 0) return;
        GuiBatch batch = new GuiBatch(g);
        batch.flowingBar(x, y, len, 1, color, secondaryColor, time);
        batch.flush();
    }

    public static int mix(int c1, int c2, float t) {
        t = Math.max(0.0f, Math.min(1.0f, t));
        int a = (int) ((c1 >>> 24) + ((c2 >>> 24) - (c1 >>> 24)) * t);
        int r = (int) (((c1 >> 16) & 0xFF) + (((c2 >> 16) & 0xFF) - ((c1 >> 16) & 0xFF)) * t);
        int g = (int) (((c1 >> 8) & 0xFF) + (((c2 >> 8) & 0xFF) - ((c1 >> 8) & 0xFF)) * t);
        int b = (int) ((c1 & 0xFF) + ((c2 & 0xFF) - (c1 & 0xFF)) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int flowingColor(int baseColor) {
        return flowingColor(baseColor, FLOW_CYAN, System.currentTimeMillis(), 0.5f, 2.0f);
    }

    public static int flowingColor(int baseColor, long timeMillis, float spacePhase) {
        return flowingColor(baseColor, FLOW_CYAN, timeMillis, spacePhase, 2.0f);
    }

    public static int flowingColor(int baseColor, long timeMillis, float spacePhase, float frequency) {
        return flowingColor(baseColor, FLOW_CYAN, timeMillis, spacePhase, frequency);
    }

    public static int flowingColor(int baseColor, int secondaryColor, long timeMillis, float spacePhase, float frequency) {
        int alpha = baseColor >>> 24;
        double t = timeMillis / 4000.0;
        float wave = (float) Math.sin(2 * Math.PI * (t - frequency * spacePhase));
        float k = (wave + 1) / 2f;
        float kb = k * k;
        int rgb = mix(baseColor & 0x00FFFFFF, secondaryColor & 0x00FFFFFF, kb);
        rgb = mix(rgb, 0xFFFFFF, 0.20f * kb);
        rgb = mix(rgb, 0x080D18, 0.14f * (1 - kb));
        return (alpha << 24) | (rgb & 0x00FFFFFF);
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    public static int lighten(int color, float amount) {
        int a = color >>> 24;
        int r = (int) Math.min(255, ((color >> 16) & 0xFF) + (255 - ((color >> 16) & 0xFF)) * amount);
        int g = (int) Math.min(255, ((color >> 8) & 0xFF) + (255 - ((color >> 8) & 0xFF)) * amount);
        int b = (int) Math.min(255, (color & 0xFF) + (255 - (color & 0xFF)) * amount);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int darken(int color, float amount) {
        int a = color >>> 24;
        int r = (int) (((color >> 16) & 0xFF) * (1.0f - amount));
        int g = (int) (((color >> 8) & 0xFF) * (1.0f - amount));
        int b = (int) ((color & 0xFF) * (1.0f - amount));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static String formatValue(double value) {
        if (value == (long) value) return String.valueOf((long) value);
        return String.format("%.2f", value);
    }
}
