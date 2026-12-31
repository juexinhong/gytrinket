package com.gytrinket.gytrinket.core.shield;

import com.gytrinket.shared.combat.RecoveryWindow;

public final class RecoveryRegression {
    public static void run() {
        var window = new RecoveryWindow();
        window.onAttack();
        checkWindow(window, 4, 0, 0.49F, 0.5F, Math.nextDown(1.0F));
        checkWindow(window, 0, 1, 1, 1, 1);
        // 极快攻击在同刻回满，重复攻击也只占这一刻。
        window.onAttack();
        window.onAttack();
        checkWindow(window, 1, 1, 1, 1, 1);
        checkWindow(window, 2, 1, 1, 0, 0.9F);
        checkWindow(window, 1, 0.99F, 1, 1, 1);
        for (int ticks = 0; ticks <= 4; ticks++) {
            for (double multiplier : new double[]{0, 0.8, 1}) {
                double expected = 0.2 - ticks * (1 - multiplier) / 20.0;
                if (Math.abs(RecoveryWindow.fractionOfSecond(ticks, multiplier) - expected) > 1e-12) {
                    throw new AssertionError("Incorrect per-tick recovery penalty");
                }
            }
        }
    }

    private static void checkWindow(RecoveryWindow window, int expected, float... samples) {
        for (int i = 0; i < samples.length; i++) {
            if (window.advance(samples[i]) != (i == samples.length - 1 ? expected : -1)) {
                throw new AssertionError("Attack penalty did not follow the cooldown");
            }
        }
    }
}
