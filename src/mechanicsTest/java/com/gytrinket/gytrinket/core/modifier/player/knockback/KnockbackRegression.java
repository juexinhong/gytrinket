package com.gytrinket.gytrinket.core.modifier.player.knockback;

import java.util.UUID;

public final class KnockbackRegression {
    public static void run() {
        UUID target = new UUID(0, 101);
        UUID other = new UUID(0, 102);
        Runnable hit = () -> KnockbackManager.withoutKnockback(target, () -> {
            expectCancellation(target, true);
            expectCancellation(other, false);
            KnockbackManager.withoutKnockback(other, () -> expectCancellation(other, true));
            expectCancellation(target, true);
        });

        // 同一目标的两批伤害各自结算，前后及两批之间的普通攻击照常击退。
        expectCancellation(target, false);
        hit.run();
        expectCancellation(target, false);
        hit.run();
        expectCancellation(target, false);

        // 无击退事件、异常退出都不应留下标记。
        KnockbackManager.withoutKnockback(target, () -> {});
        expectCancellation(target, false);
        try {
            KnockbackManager.withoutKnockback(target, () -> { throw new IllegalStateException(); });
            throw new AssertionError("hurt exception swallowed");
        } catch (IllegalStateException expected) {
            expectCancellation(target, false);
        }

        // 事件钩子的一次性标记独立于伤害窗口。
        KnockbackManager.markNoKnockback(target);
        hit.run();
        expectCancellation(target, true);
        expectCancellation(target, false);
    }

    private static void expectCancellation(UUID target, boolean expected) {
        if (KnockbackManager.shouldCancelKnockback(target) != expected) {
            throw new AssertionError("expected knockback cancellation=" + expected + " for " + target);
        }
    }
}
