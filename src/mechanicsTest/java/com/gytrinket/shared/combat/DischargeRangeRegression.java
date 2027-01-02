package com.gytrinket.shared.combat;

import java.util.Random;

public final class DischargeRangeRegression {
    private DischargeRangeRegression() {}

    public static void run() {
        // 首个不超过 30 的步长仍然计入射程。刚超过阈值时会多走一步。
        double threshold = 30.0 / (124.0 * (0.775 + 0.00675 * 60.0));
        equal(0.60, DischargeRange.length(60, threshold, 0, false));
        equal(0.60 * 1.001 * 1.85, DischargeRange.length(60, threshold * 1.001, 0, false));
        equal(0, DischargeRange.length(60, 0, 0.5, false));

        // 6 倍半径时第 20 步仍大于阈值，用等比数列独立校验步数、双弧取整顺序和各弧的随机数。
        for (boolean infused : new boolean[]{false, true}) {
            var random = new Random(123L);
            var expected = new Random(123L);
            for (int i = 0; i < 128; i++) {
                var range = DischargeRange.roll(60, 6, infused, random);
                boolean paired = !infused && expected.nextInt(3) == 0;
                equal(series(expected.nextDouble(), paired), range.main());
                equal(paired ? series(expected.nextDouble(), true) : 0, range.side());
            }
        }
    }

    private static double series(double roll, boolean paired) {
        long steps = Math.round((8.0 + 12.0 * roll) * (paired ? 0.6 : 1.0));
        return 124.0 * 1.18 * 6.0 * (1.0 - Math.pow(0.85, steps)) / 0.15 / 50.0;
    }

    private static void equal(double expected, double actual) {
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 1e-8) {
            throw new AssertionError(expected + " != " + actual);
        }
    }
}
