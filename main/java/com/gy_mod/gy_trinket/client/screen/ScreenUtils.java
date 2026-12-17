package com.gy_mod.gy_trinket.client.screen;

import com.gy_mod.gy_trinket.config.PlayModeManager;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;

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

    public static void drawFittedText(GuiGraphics graphics, Font font, String text, int x, int y, int width, int color) {
        graphics.drawString(font, fitText(font, text, width), x, y, color, false);
    }

    public static void drawFittedLabel(GuiGraphics graphics, Font font, Component label, int x, int y, int width, int color) {
        if (font.width(label) <= width) {
            graphics.drawString(font, label, x, y, color, false);
        } else {
            drawFittedText(graphics, font, label.getString(), x, y, width, color);
        }
    }

    public static void drawBorder(GuiGraphics guiGraphics, int x, int y, int width, int height, int color) {
        guiGraphics.fill(x, y, x + width, y + 1, color);
        guiGraphics.fill(x, y + height - 1, x + width, y + height, color);
        guiGraphics.fill(x, y, x + 1, y + height, color);
        guiGraphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    // ==================== 新星漂移风格矢量图元 ====================

    /**
     * 绘制带右上/左下 45° 切角的渐变填充矩形（彻底消除方角溢出切角边框的问题）。
     */
    public static void fillChamferRect(GuiGraphics g, int x, int y, int w, int h, int cut, int topColor, int bottomColor) {
        if (w <= 0 || h <= 0) return;
        int c = Math.max(0, Math.min(cut, Math.min(w / 2, h / 2)));
        if (c == 0) {
            g.fillGradient(x, y, x + w, y + h, topColor, bottomColor);
            return;
        }
        float t1 = (float) c / h;
        float t2 = (float) (h - c) / h;
        int c1 = mix(topColor, bottomColor, t1);
        int c2 = mix(topColor, bottomColor, t2);
        Matrix4f mat = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        // 顶部梯形（右上切角）
        quad(vc, mat, x, y, topColor, x, y + c, c1, x + w, y + c, c1, x + w - c, y, topColor);
        // 中部矩形
        if (h > 2 * c) {
            quad(vc, mat, x, y + c, c1, x, y + h - c, c2, x + w, y + h - c, c2, x + w, y + c, c1);
        }
        // 底部梯形（左下切角）
        quad(vc, mat, x, y + h - c, c2, x + c, y + h, bottomColor, x + w, y + h, bottomColor, x + w, y + h - c, c2);
        g.flush();
    }

    public static void fillChamferRect(GuiGraphics g, int x, int y, int w, int h, int cut, int color) {
        fillChamferRect(g, x, y, w, h, cut, color, color);
    }

    /**
     * 静态切角边框（右上/左下 45° 切角，沿用旧版像素切角样式，不绘制跨越切角的斜向连线）。
     */
    public static void drawChamferRectStatic(GuiGraphics g, int x, int y, int w, int h, int cut, int color) {
        if (w <= 1 || h <= 1) return;
        int c = Math.max(0, Math.min(cut, Math.min(w / 2, h / 2)));
        g.fill(x, y, x + w - c, y + 1, color);
        g.fill(x + c, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h - c, color);
        g.fill(x + w - 1, y + c, x + w, y + h, color);
        for (int i = 0; i < c; i++) {
            g.fill(x + w - c + i, y + i, x + w - c + i + 1, y + i + 1, color);
            g.fill(x + c - 1 - i, y + h - 1 - i, x + c - i, y + h - i, color);
        }
    }

    /**
     * 新星漂移风格四角 L 型高亮角标（左上、右下直角角标 + 切角斜边强调）。
     */
    public static void drawCornerBrackets(GuiGraphics g, int x, int y, int w, int h, int cut, int armLen, int color) {
        int len = Math.max(2, Math.min(armLen, Math.min(w / 3, h / 3)));
        // 左上角
        g.fill(x, y, x + len, y + 1, color);
        g.fill(x, y, x + 1, y + len, color);
        // 右下角
        g.fill(x + w - len, y + h - 1, x + w, y + h, color);
        g.fill(x + w - 1, y + h - len, x + w, y + h, color);
        // 切角亮边
        if (cut > 0) {
            drawLine(g, x + w - cut - 0.2f, y + 0.2f, x + w - 0.2f, y + cut + 0.2f, 1.3f, color);
            drawLine(g, x + 0.2f, y + h - cut - 0.2f, x + cut + 0.2f, y + h - 0.2f, 1.3f, color);
        }
    }

    /**
     * 面板内微弱几何网格底纹（极低透明度，营造新星漂移星图终端质感）。
     */
    public static void drawSubtleGrid(GuiGraphics g, int x, int y, int w, int h, int step, int gridColor) {
        if ((gridColor >>> 24) == 0 || step <= 4) return;
        for (int gx = x + step; gx < x + w - 2; gx += step) {
            g.fill(gx, y + 2, gx + 1, y + h - 2, gridColor);
        }
        for (int gy = y + step; gy < y + h - 2; gy += step) {
            g.fill(x + 2, gy, x + w - 2, gy + 1, gridColor);
        }
    }

    /**
     * 新星漂移风格折线分隔线：从左侧水平延伸，在 stepX 处 45° 折角上升/下降 stepDy 后继续延伸至右端。
     */
    public static void drawSteppedHLine(GuiGraphics g, int x, int y, int w, int stepX, int stepDy, int primaryColor, int dimColor) {
        if (w <= 4) return;
        int sx = Math.max(4, Math.min(stepX, w - Math.abs(stepDy) - 6));
        int absDy = Math.abs(stepDy);
        // 左段主亮线
        g.fill(x, y, x + sx, y + 1, primaryColor);
        // 45° 折线段
        if (absDy > 0) {
            drawLine(g, x + sx, y + 0.5f, x + sx + absDy, y + stepDy + 0.5f, 1.0f, primaryColor);
        }
        // 右段延展线
        int rx = x + sx + absDy;
        if (rx < x + w) {
            g.fill(rx, y + stepDy, x + w, y + stepDy + 1, dimColor);
        }
    }

    /**
     * 任意方向锐利矢量线段（基于 RenderType.gui() 四边形）。
     */
    public static void drawLine(GuiGraphics g, float x1, float y1, float x2, float y2, float thickness, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.001f) return;
        float nx = -dy / len * (thickness * 0.5f);
        float ny = dx / len * (thickness * 0.5f);
        Matrix4f mat = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        quad(vc, mat,
                x1 - nx, y1 - ny, color,
                x1 + nx, y1 + ny, color,
                x2 + nx, y2 + ny, color,
                x2 - nx, y2 - ny, color);
        g.flush();
    }

    /**
     * 尖顶正六边形填充（Pointy-top Hexagon）。
     */
    public static void fillHexagon(GuiGraphics g, float cx, float cy, float radius, int color) {
        float dx = radius * SQRT3_HALF;
        float hy = radius * 0.5f;
        Matrix4f mat = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        // 左半四边形：v0(顶) -> v5(左上) -> v4(左下) -> v3(底)
        quad(vc, mat,
                cx, cy - radius, color,
                cx - dx, cy - hy, color,
                cx - dx, cy + hy, color,
                cx, cy + radius, color);
        // 右半四边形：v0(顶) -> v3(底) -> v2(右下) -> v1(右上)
        quad(vc, mat,
                cx, cy - radius, color,
                cx, cy + radius, color,
                cx + dx, cy + hy, color,
                cx + dx, cy - hy, color);
        g.flush();
    }

    /**
     * 尖顶正六边形描边（6 条连续矢量边）。
     */
    public static void drawHexagonOutline(GuiGraphics g, float cx, float cy, float radius, float thickness, int color) {
        float dx = radius * SQRT3_HALF;
        float hy = radius * 0.5f;
        float[] xs = {cx, cx + dx, cx + dx, cx, cx - dx, cx - dx};
        float[] ys = {cy - radius, cy - hy, cy + hy, cy + radius, cy + hy, cy - hy};
        Matrix4f mat = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        float half = thickness * 0.5f;
        for (int i = 0; i < 6; i++) {
            int j = (i + 1) % 6;
            float x1 = xs[i], y1 = ys[i], x2 = xs[j], y2 = ys[j];
            float ddx = x2 - x1, ddy = y2 - y1;
            float len = (float) Math.hypot(ddx, ddy);
            if (len < 0.001f) continue;
            float nx = -ddy / len * half;
            float ny = ddx / len * half;
            quad(vc, mat,
                    x1 - nx, y1 - ny, color,
                    x1 + nx, y1 + ny, color,
                    x2 + nx, y2 + ny, color,
                    x2 - nx, y2 - ny, color);
        }
        g.flush();
    }

    /**
     * 新星漂移风格六边形构建池节点：空心暗底 + 锐利发光边；悬停时外圈双环亮白/主色光晕。
     */
    public static void drawHexSlot(GuiGraphics g, float cx, float cy, float radius,
                                   int fillColor, int accent, int secondary,
                                   boolean hovered, boolean affordable) {
        if (hovered) {
            // 外微光晕 + 较亮内底
            fillHexagon(g, cx, cy, radius + 2.2f, withAlpha(accent, affordable ? 42 : 24));
            fillHexagon(g, cx, cy, radius, affordable ? mix(fillColor, accent, 0.22f) : fillColor);
            int ringColor = affordable
                    ? mix(flowingColor(accent, secondary, System.currentTimeMillis(), 0.5f, 1.0f), 0xFFFFFFFF, 0.35f)
                    : withAlpha(0xFFFF5277, 210);
            drawHexagonOutline(g, cx, cy, radius, 1.25f, ringColor);
            drawHexagonOutline(g, cx, cy, radius + 2.2f, 0.85f, withAlpha(ringColor, 150));
        } else {
            fillHexagon(g, cx, cy, radius, fillColor);
            int border = affordable
                    ? withAlpha(accent, 175)
                    : withAlpha(accent, 68);
            drawHexagonOutline(g, cx, cy, radius, 1.0f, border);
            if (affordable) {
                drawHexagonOutline(g, cx, cy, radius - 1.6f, 0.6f, withAlpha(secondary, 48));
            }
        }
    }

    /** 点是否在尖顶正六边形内（用于六边形槽位精准命中判定） */
    public static boolean isPointInHex(double px, double py, float cx, float cy, float radius) {
        double ax = Math.abs(px - cx);
        double ay = Math.abs(py - cy);
        double dx = radius * SQRT3_HALF;
        if (ax > dx || ay > radius) return false;
        return ay <= radius - (ax / SQRT3_HALF) * 0.5;
    }

    /** 水平矢量箭头 `──▶` */
    public static void drawArrowRight(GuiGraphics g, float x1, float y, float x2, int color) {
        if (x2 <= x1 + 3) return;
        drawLine(g, x1, y, x2 - 2.5f, y, 1.0f, color);
        drawLine(g, x2 - 3.5f, y - 2.5f, x2, y, 1.0f, color);
        drawLine(g, x2 - 3.5f, y + 2.5f, x2, y, 1.0f, color);
    }

    /**
     * 首次运行模式选择卡片的几何线框六边形图腾（纯新星漂移矢量风）。
     */
    public static void drawModeEmblem(GuiGraphics g, int mode, float cx, float cy, float r, int color, boolean selected) {
        if (selected) {
            fillHexagon(g, cx, cy, r + 2.0f, withAlpha(color, 30));
        }
        fillHexagon(g, cx, cy, r, withAlpha(0xFF04070F, 210));
        drawHexagonOutline(g, cx, cy, r, selected ? 1.35f : 1.0f, selected ? color : withAlpha(color, 185));
        int inner = selected ? mix(color, 0xFFFFFFFF, 0.25f) : withAlpha(color, 175);
        float ir = r * 0.56f;
        switch (mode) {
            case PlayModeManager.MODE_BUILD_POOL -> {
                // 内六边棱柱 + 中心辐射三条线（随机构建棱镜）
                drawHexagonOutline(g, cx, cy, ir, 0.95f, inner);
                float dx = ir * SQRT3_HALF;
                float hy = ir * 0.5f;
                drawLine(g, cx, cy, cx, cy - ir, 0.85f, inner);
                drawLine(g, cx, cy, cx + dx, cy + hy, 0.85f, inner);
                drawLine(g, cx, cy, cx - dx, cy + hy, 0.85f, inner);
            }
            case PlayModeManager.MODE_CRAFTING_LIGHT -> {
                // 3x3 工作台矢量晶格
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
                // 工业重锻铁砧/核心轮廓
                drawLine(g, cx - ir * 1.1f, cy - ir * 0.55f, cx + ir * 1.1f, cy - ir * 0.55f, 1.15f, inner);
                drawLine(g, cx - ir * 0.85f, cy - ir * 0.1f, cx + ir * 0.85f, cy - ir * 0.1f, 1.0f, inner);
                drawLine(g, cx - ir * 1.1f, cy - ir * 0.55f, cx - ir * 0.85f, cy - ir * 0.1f, 1.0f, inner);
                drawLine(g, cx + ir * 1.1f, cy - ir * 0.55f, cx + ir * 0.85f, cy - ir * 0.1f, 1.0f, inner);
                drawLine(g, cx - ir * 0.45f, cy - ir * 0.1f, cx - ir * 0.55f, cy + ir * 0.65f, 1.0f, inner);
                drawLine(g, cx + ir * 0.45f, cy - ir * 0.1f, cx + ir * 0.55f, cy + ir * 0.65f, 1.0f, inner);
                drawLine(g, cx - ir * 0.95f, cy + ir * 0.65f, cx + ir * 0.95f, cy + ir * 0.65f, 1.15f, inner);
            }
            case PlayModeManager.MODE_BUILD_POOL_AND_CRAFTING -> {
                // 双轨交叉菱形/星轨
                drawLine(g, cx, cy - ir * 1.15f, cx + ir * 1.15f, cy, 0.95f, inner);
                drawLine(g, cx + ir * 1.15f, cy, cx, cy + ir * 1.15f, 0.95f, inner);
                drawLine(g, cx, cy + ir * 1.15f, cx - ir * 1.15f, cy, 0.95f, inner);
                drawLine(g, cx - ir * 1.15f, cy, cx, cy - ir * 1.15f, 0.95f, inner);
                drawHexagonOutline(g, cx, cy, ir * 0.48f, 0.95f, inner);
            }
            default -> drawHexagonOutline(g, cx, cy, ir, 0.95f, inner);
        }
    }

    private static void quad(VertexConsumer vc, Matrix4f mat,
                             float x0, float y0, int c0,
                             float x1, float y1, int c1,
                             float x2, float y2, int c2,
                             float x3, float y3, int c3) {
        vc.vertex(mat, x0, y0, 0).color(c0).endVertex();
        vc.vertex(mat, x1, y1, 0).color(c1).endVertex();
        vc.vertex(mat, x2, y2, 0).color(c2).endVertex();
        vc.vertex(mat, x3, y3, 0).color(c3).endVertex();
    }

    // ==================== 兼容与流动边框工具 ====================

    /**
     * 科幻切角边框：右上角与左下角削去 cut 像素，其余为直角。
     * 颜色沿整条周长连续流动（保留给需要流动高亮的元素使用）。
     */
    public static void drawChamferRect(GuiGraphics g, int x, int y, int w, int h, int cut, int color) {
        drawChamferRect(g, x, y, w, h, cut, color, FLOW_CYAN);
    }

    public static void drawChamferRect(GuiGraphics g, int x, int y, int w, int h, int cut, int color, int secondaryColor) {
        long time = System.currentTimeMillis();
        int tl = Math.max(1, w - cut);
        int rt = Math.max(1, h - cut);
        int br = Math.max(1, w - cut);
        int lt = Math.max(1, h - cut + 1);
        int total = tl + cut + rt + br + cut + lt;
        float acc = 0;
        acc = flowH(g, x, y, tl, color, secondaryColor, time, acc, total);
        for (int i = 0; i < cut; i++) {
            float s = (acc + 0.5f) / total;
            g.fill(x + w - cut + i, y + i, x + w - cut + i + 1, y + i + 1, flowingColor(color, secondaryColor, time, s, 2.0f));
            acc += 1;
        }
        acc = flowV(g, x + w - 1, y + cut, rt, color, secondaryColor, time, acc, total);
        acc = flowHRev(g, x + w - 1, y + h - 1, br, color, secondaryColor, time, acc, total);
        for (int i = 0; i < cut; i++) {
            float s = (acc + 0.5f) / total;
            g.fill(x + cut - 1 - i, y + h - 1 - i, x + cut - i, y + h - i, flowingColor(color, secondaryColor, time, s, 2.0f));
            acc += 1;
        }
        flowVRev(g, x, y + h - cut, lt, color, secondaryColor, time, acc, total);
    }

    /**
     * 统一色切角边框（随时间平滑色相循环，轻开销）。
     */
    public static void drawChamferRectUniform(GuiGraphics g, int x, int y, int w, int h, int cut, int baseColor) {
        drawChamferRectUniform(g, x, y, w, h, cut, baseColor, FLOW_CYAN);
    }

    public static void drawChamferRectUniform(GuiGraphics g, int x, int y, int w, int h, int cut, int baseColor, int secondaryColor) {
        int color = flowingColor(baseColor, secondaryColor, System.currentTimeMillis(), 0.5f, 2.0f);
        drawChamferRectStatic(g, x, y, w, h, cut, color);
    }

    /**
     * 周期性扩散高亮提示框：边框随时间向外扩大，透明度同步逐渐降低至消失。
     * 尺寸变化采用相邻两档边框按小数比例双帧混合，避免整数像素跳变造成的卡顿感。
     */
    public static void drawPulseHighlight(GuiGraphics g, int x, int y, int w, int h, int cut,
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
        if (lowAlpha > 1) {
            drawPulseRing(g, x - grow0, y - grow0, w + grow0 * 2, h + grow0 * 2,
                    cut, color, lowAlpha);
        }
        if (highAlpha > 1) {
            int grow1 = grow0 + 1;
            drawPulseRing(g, x - grow1, y - grow1, w + grow1 * 2, h + grow1 * 2,
                    cut, color, highAlpha);
        }
    }

    private static void drawPulseRing(GuiGraphics g, int x, int y, int w, int h, int cut,
                                      int color, int alpha) {
        int glowAlpha = alpha / 3;
        if (glowAlpha > 1) {
            drawChamferRectStatic(g, x - 1, y - 1, w + 2, h + 2, cut, withAlpha(color, glowAlpha));
        }
        drawChamferRectStatic(g, x, y, w, h, cut, withAlpha(color, alpha));
    }

    /**
     * 禁用物品遮罩：半透明暗红底 + 锐利 1px 绯红切角边 + 1px 细斜线，
     * 不再糊住物品本身图标。
     */
    public static void drawDisabledOverlay(GuiGraphics g, int x, int y, int size) {
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 200.0F);
        fillChamferRect(g, x + 1, y + 1, size - 2, size - 2, 2, 0x6020060C);
        drawChamferRectStatic(g, x, y, size, size, 2, 0xCCFF4D6D);
        drawLine(g, x + 3, y + size - 3, x + size - 3, y + 3, 1.1f, 0xEEFF4D6D);
        g.pose().popPose();
    }

    /** 水平流动线 */
    public static void flowingHLine(GuiGraphics g, int x, int y, int len, int color, long time) {
        flowingHLine(g, x, y, len, color, FLOW_CYAN, time);
    }

    public static void flowingHLine(GuiGraphics g, int x, int y, int len, int color, int secondaryColor, long time) {
        if (len <= 0) return;
        for (int i = 0; i < len; i++) {
            float sp = (i + 0.5f) / len;
            g.fill(x + i, y, x + i + 1, y + 1, flowingColor(color, secondaryColor, time, sp, 1.0f));
        }
    }

    private static float flowH(GuiGraphics g, int x, int y, int len, int color, int secondary, long time, float acc, float total) {
        for (int i = 0; i < len; i++) {
            float s = (acc + 0.5f) / total;
            g.fill(x + i, y, x + i + 1, y + 1, flowingColor(color, secondary, time, s, 2.0f));
            acc += 1;
        }
        return acc;
    }

    private static float flowV(GuiGraphics g, int x, int y, int len, int color, int secondary, long time, float acc, float total) {
        for (int i = 0; i < len; i++) {
            float s = (acc + 0.5f) / total;
            g.fill(x, y + i, x + 1, y + i + 1, flowingColor(color, secondary, time, s, 2.0f));
            acc += 1;
        }
        return acc;
    }

    private static float flowHRev(GuiGraphics g, int xRight, int y, int len, int color, int secondary, long time, float acc, float total) {
        for (int i = 0; i < len; i++) {
            float s = (acc + 0.5f) / total;
            g.fill(xRight - i, y, xRight - i + 1, y + 1, flowingColor(color, secondary, time, s, 2.0f));
            acc += 1;
        }
        return acc;
    }

    private static float flowVRev(GuiGraphics g, int x, int yBottom, int len, int color, int secondary, long time, float acc, float total) {
        for (int i = 0; i < len; i++) {
            float s = (acc + 0.5f) / total;
            g.fill(x, yBottom - i, x + 1, yBottom - i + 1, flowingColor(color, secondary, time, s, 2.0f));
            acc += 1;
        }
        return acc;
    }

    /** 两色线性插值，t 0~1 */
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
