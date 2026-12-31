package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

/**
 * 轨迹类型，区分不同弹射物的拖尾表现。
 */
public enum TrailType {
    /** 无人机子弹 - 灵动高能亮黄光带，白炽弹头向暖金橙渐变 */
    DRONE_BULLET(0.042F, 10, 1.0F, 0.92F, 0.22F, 0.92F),
    /** 炮台机炮共用无人机弹外观，命中点由服务端同步。 */
    TURRET_BULLET(DRONE_BULLET),
    /** 爆破弹 - 略微饱满的高热金橙光带 */
    EXPLOSIVE(0.050F, 10, 1.0F, 0.80F, 0.14F, 0.96F),
    /** 战争机器追踪导弹 - 纤细修长的纯能量尾迹（无火焰粒子），清晰勾勒慢起加速弧线 */
    TURRET_MISSILE(0.020F, 16, 1.0F, 0.80F, 0.24F, 0.90F),
    /** 蓝龙半追踪飞镖（oGlaucusProjectile）- 紫粉彗核/电青内矛/钴靛光晕（还原原版 sGlaucusProjectile） */
    GLAUCUS_BARRAGE_DART(0.057F, 16, 0.36F, 0.28F, 1.00F, 0.94F),
    /** 蓝龙蛇形火焰弹（oGlaucusSpit）- 薄荷青核/碧青蔚蓝尾焰（还原原版 sVenomStrikeBlue） */
    GLAUCUS_VENOM_SPIT(0.125F, 12, 0.12F, 0.90F, 0.96F, 0.88F);

    /** 核心参考半宽（实际外光晕飘带半宽会在此基础上扩展） */
    public final float maxWidth;
    /** 拖尾采样节点数（控制拖尾长度） */
    public final int trailLength;
    /** 颜色 RGB */
    public final float r, g, b;
    /** 透明度/辉光基准系数 */
    public final float alphaMult;

    TrailType(TrailType source) {
        this(source.maxWidth, source.trailLength, source.r, source.g, source.b, source.alphaMult);
    }

    TrailType(float maxWidth, int trailLength, float r, float g, float b, float alphaMult) {
        this.maxWidth = maxWidth;
        this.trailLength = Math.max(2, trailLength);
        this.r = r;
        this.g = g;
        this.b = b;
        this.alphaMult = alphaMult;
    }
}
