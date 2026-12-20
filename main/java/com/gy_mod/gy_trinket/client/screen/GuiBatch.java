package com.gy_mod.gy_trinket.client.screen;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

/**
 * 按原顺序写入连续的 GUI 色块。文字、物品、裁剪或矩阵切换前必须结束当前批次。
 * 与 1.20.1 GuiGraphics.fill 使用相同的顶点顺序，避免每个像素都 flush。
 */
final class GuiBatch {
    private final GuiGraphics graphics;
    private final Matrix4f pose;
    private final VertexConsumer vertices;

    GuiBatch(GuiGraphics graphics) {
        this.graphics = graphics;
        this.pose = graphics.pose().last().pose();
        this.vertices = graphics.bufferSource().getBuffer(RenderType.gui());
    }

    void flush() {
        graphics.flush();
    }

    void fill(int x1, int y1, int x2, int y2, int color) {
        int right = Math.max(x1, x2), left = Math.min(x1, x2);
        int bottom = Math.max(y1, y2), top = Math.min(y1, y2);
        vertices.vertex(pose, right, bottom, 0).color(color).endVertex();
        vertices.vertex(pose, right, top, 0).color(color).endVertex();
        vertices.vertex(pose, left, top, 0).color(color).endVertex();
        vertices.vertex(pose, left, bottom, 0).color(color).endVertex();
    }

    void border(int x, int y, int width, int height, int color) {
        fill(x, y, x + width, y + 1, color);
        fill(x, y + height - 1, x + width, y + height, color);
        fill(x, y, x + 1, y + height, color);
        fill(x + width - 1, y, x + width, y + height, color);
    }

    void chamfer(int x, int y, int w, int h, int cut, int color) {
        if (w <= 1 || h <= 1) return;
        int c = Math.max(0, Math.min(cut, Math.min(w / 2, h / 2)));
        fill(x, y, x + w - c, y + 1, color);
        fill(x + c, y + h - 1, x + w, y + h, color);
        fill(x, y, x + 1, y + h - c, color);
        fill(x + w - 1, y + c, x + w, y + h, color);
        for (int i = 0; i < c; i++) {
            fill(x + w - c + i, y + i, x + w - c + i + 1, y + i + 1, color);
            fill(x + c - 1 - i, y + h - 1 - i, x + c - i, y + h - i, color);
        }
    }

    void flowingChamfer(int x, int y, int w, int h, int cut, int color, int secondary) {
        long time = System.currentTimeMillis();
        int horizontal = Math.max(1, w - cut);
        int right = Math.max(1, h - cut);
        // 左边包含收尾的重叠像素，半透明边框也要保留原有混合次数。
        int left = Math.max(1, h - cut + 1);
        int total = horizontal * 2 + cut * 2 + right + left;
        int offset = edge(x, y, 1, 0, horizontal, 0, total, color, secondary, time);
        offset = edge(x + w - cut, y, 1, 1, cut, offset, total, color, secondary, time);
        offset = edge(x + w - 1, y + cut, 0, 1, right, offset, total, color, secondary, time);
        offset = edge(x + w - 1, y + h - 1, -1, 0, horizontal, offset, total, color, secondary, time);
        offset = edge(x + cut - 1, y + h - 1, -1, -1, cut, offset, total, color, secondary, time);
        edge(x, y + h - cut, 0, -1, left, offset, total, color, secondary, time);
    }

    private int edge(int x, int y, int dx, int dy, int length, int offset, int total,
                     int color, int secondary, long time) {
        for (int i = 0; i < length; i++, x += dx, y += dy, offset++) {
            float phase = (offset + 0.5f) / total;
            fill(x, y, x + 1, y + 1, ScreenUtils.flowingColor(color, secondary, time, phase, 2.0f));
        }
        return offset;
    }

    void flowingBar(int x, int y, int width, int height, int color, int secondary, long time) {
        for (int i = 0; i < width; i++) {
            float phase = (i + 0.5f) / width;
            fill(x + i, y, x + i + 1, y + height, ScreenUtils.flowingColor(color, secondary, time, phase, 1.0f));
        }
    }
}
