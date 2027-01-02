package com.gytrinket.shared.display;

import java.awt.Color;

/** 超越模块共用的色相环。按连续时间推进，和游戏刻、渲染帧率无关。 */
public final class SuperModulePalette {
    private SuperModulePalette() {}

    public static int argb(long elapsedNanos, int hueOffset) {
        // 原作每秒 60 步，每步色相减 2，满圈为 256。取小数部分后再转 float，避免长期运行损失精度。
        double turns = (hueOffset - elapsedNanos * (120.0 / 1_000_000_000.0)) / 256.0;
        return Color.HSBtoRGB((float) (turns - Math.floor(turns)), 110.0F / 255.0F, 1.0F);
    }
}
