package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

/**
 * 轨迹类型，区分不同弹射物的拖尾表现。
 */
public enum TrailType {
    /** 无人机子弹 - 灵动高能亮黄光带，白炽弹头向暖金橙渐变 */
    DRONE_BULLET(0.042F, 1.0F, 0.92F, 0.22F, 0.92F),
    /** 爆破弹 - 略微饱满的高热金橙光带 */
    EXPLOSIVE(0.050F, 1.0F, 0.80F, 0.14F, 0.96F);

    /** 核心参考半宽（实际外光晕飘带半宽会在此基础上扩展） */
    public final float maxWidth;
    /** 颜色 RGB */
    public final float r, g, b;
    /** 透明度/辉光基准系数 */
    public final float alphaMult;

    TrailType(float maxWidth, float r, float g, float b, float alphaMult) {
        this.maxWidth = maxWidth;
        this.r = r;
        this.g = g;
        this.b = b;
        this.alphaMult = alphaMult;
    }
}
