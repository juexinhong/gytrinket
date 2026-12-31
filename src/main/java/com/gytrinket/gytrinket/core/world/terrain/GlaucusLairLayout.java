package com.gytrinket.gytrinket.core.world.terrain;

/**
 * 蓝龙巢穴（孤岛维度科幻大面积战场）纯数学尺寸与选址规则（零 Minecraft 依赖，供结构与回归测试共用）。
 */
public final class GlaucusLairLayout {

    /** 战场圆形战斗甲板半径（方块） */
    public static final int ARENA_RADIUS = 100;
    /** 含四向入口坡道的最大水平外延（108 格 <= 7 区块，严格满足原版 8 区块结构引用半径） */
    public static final int OUTER_EXTENT = 108;
    /** 距原点最小距离：城镇 1 位于 r<=200、中心高原崖线约 r<=292，留足安全间距 */
    public static final double MIN_DISTANCE_FROM_ORIGIN = 400.0D;

    private GlaucusLairLayout() {
    }

    public static boolean isValidSite(int centerX, int centerZ) {
        double distSq = (double) centerX * centerX + (double) centerZ * centerZ;
        return distSq >= MIN_DISTANCE_FROM_ORIGIN * MIN_DISTANCE_FROM_ORIGIN;
    }
}
