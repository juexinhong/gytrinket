package com.gytrinket.gytrinket.core.shield;

import com.gytrinket.shared.combat.RecoveryWindow;

public final class RecoveryRegression {
    public static void run() {
        // 覆盖四刻内的所有攻击排列，确保最后一刻不会改变其他三刻的倍率。
        for (int mask = 0; mask < 16; mask++) {
            for (double penalty : new double[]{0, 0.8, 1}) {
                checkWindow(mask, penalty, 0, true);
                checkWindow(mask, penalty, 0.15, true);
                checkWindow(mask, penalty, 0.20, false);
            }
        }
        var window = new RecoveryWindow();
        window.onAttack();
        window.onAttack();
        if (!window.beginTick(false)) throw new AssertionError("Fast attack counted as idle");
        window.advance(1, 0.8, true);
        for (float strength : new float[]{0.9F, 0.99F, Math.nextDown(1.0F)}) {
            if (!window.beginTick(strength < 1.0F)) throw new AssertionError("Cooldown ended early");
            window.advance(1, 0.8, true);
        }
        for (int i = 0; i < 4; i++) {
            if (window.beginTick(false)) throw new AssertionError("Attack state leaked into idle ticks");
            var result = window.advance(1.15, 0.8, true);
            if (i == 3) near(0.23, result.healthSeconds());
        }
    }

    private static void checkWindow(int mask, double penalty, double bonus, boolean healthEnabled) {
        var window = new RecoveryWindow();
        int busy = Integer.bitCount(mask);
        for (int i = 0; i < 4; i++) {
            boolean expected = (mask & (1 << i)) != 0;
            if (expected && i % 2 == 0) window.onAttack();
            boolean attacking = window.beginTick(expected && i % 2 == 1);
            if (attacking != expected) throw new AssertionError("Incorrect attack state");
            var result = window.advance(attacking ? 1 : 1 + bonus, penalty, healthEnabled);
            if (i != 3) {
                if (result != null) throw new AssertionError("Early recovery payout");
                continue;
            }
            double idleSeconds = (4 - busy) * (1 + bonus) / 20;
            double total = idleSeconds + busy * penalty / 20;
            near(total, result.shieldSeconds());
            near(healthEnabled ? total : idleSeconds, result.healthSeconds());
        }
    }

    private static void near(double expected, double actual) {
        if (Math.abs(expected - actual) > 1e-12) throw new AssertionError(expected + " != " + actual);
    }
}
