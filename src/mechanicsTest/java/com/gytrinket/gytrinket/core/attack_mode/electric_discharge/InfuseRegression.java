package com.gytrinket.gytrinket.core.attack_mode.electric_discharge;

public final class InfuseRegression {
    private InfuseRegression() {}

    public static void run() {
        if (InfuseManager.nominalCost(10, 0.5, 10) != 0
                || InfuseManager.nominalCost(100, 0.08, 0.1) != 8 || InfuseManager.nominalCost(0.1, 0.08, 0.1) != 0
                || InfuseManager.nominalCost(10, 2, 0.1) != 10 || InfuseManager.nominalCost(10, -1, 0.1) != 0
                || InfuseManager.nominalCost(10, Double.NaN, 0.1) != 0) {
            throw new AssertionError("Invalid Infuse shield cost");
        }
        for (int limit = 1; limit <= 20; limit++) {
            var clock = new InfuseManager.DischargeClock();
            for (int second = 0; second < 10; second++) {
                int count = 0;
                for (int i = 0; i < 20; i++) {
                    long tick = 12345 + second * 20L + i;
                    if (clock.tryFire(tick, limit)) count++;
                    if (clock.tryFire(tick, limit)) throw new AssertionError("Multiple discharges per tick");
                }
                if (count != limit) throw new AssertionError("Expected " + limit + " discharges, got " + count);
            }
        }
        var clock = new InfuseManager.DischargeClock();
        if (!clock.tryFire(0, 12) || clock.tryFire(1, 12) || !clock.tryFire(2, 12)
                || !clock.tryFire(4, 12) || !clock.tryFire(5, 12)
                || !clock.tryFire(1000, 12) || clock.tryFire(1001, 12)) {
            throw new AssertionError("Infuse must retain fractional intervals without banking idle time");
        }
    }
}
