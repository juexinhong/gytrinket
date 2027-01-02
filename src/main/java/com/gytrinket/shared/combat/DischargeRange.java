package com.gytrinket.shared.combat;

import java.util.random.RandomGenerator;

/** 一次放电的主弧和副翼射程（格）。每条弧的累计步长交给三维分形生成器一次。 */
public record DischargeRange(double main, double side) {
    // 与无人机移动一致，每刻 3 个原作帧，1 单位/帧对应 0.06 格/刻。
    private static final double BLOCKS_PER_UNIT = 0.06 / 3.0;
    private static final double FIRST_STEP = 310.0 * 0.4;
    private static final double DECAY = 0.85;
    private static final double LAST_STEP = 30.0;

    /** 灌注弹固定单弧。普通双弧分别抽取步数，均在取整前乘 0.6，首步不缩短。 */
    public static DischargeRange roll(double intervalFrames, double radius, boolean infused, RandomGenerator random) {
        boolean paired = !infused && random.nextInt(3) == 0;
        double main = length(intervalFrames, radius, random.nextDouble(), paired);
        double side = paired ? length(intervalFrames, radius, random.nextDouble(), true) : 0.0;
        return new DischargeRange(main, side);
    }

    /** intervalFrames 为 60 FPS 下的攻击间隔。走完首个不超过 30 单位的步长再停止。 */
    public static double length(double intervalFrames, double radius, double roll, boolean paired) {
        double step = FIRST_STEP * (0.775 + 0.00675 * intervalFrames) * radius;
        if (!(step > 0) || !Double.isFinite(step)) return 0.0;
        double steps = 8.0 + 0.2 * intervalFrames * Math.max(0.0, Math.min(1.0, roll));
        int count = (int) Math.round(paired ? steps * 0.6 : steps);
        double total = 0.0;
        for (int i = 0; i < count; i++) {
            total += step;
            if (step <= LAST_STEP) break;
            step *= DECAY;
        }
        return total * BLOCKS_PER_UNIT;
    }
}
