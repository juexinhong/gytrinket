package com.gytrinket.shared.combat;

/**
 * 幽灵机身按实际三维位移判定高速。连续两刻越界才翻转，回落到阈值的 96% 以下才退出。
 * 单次击退、传送或台阶不留下长尾。完全停步立即恢复，不等待第二刻。
 */
public final class GhostMovement {
    private static final double NOISE_SQUARED = 0.005 * 0.005;
    private static final double EXIT_RATIO = 0.96;

    private boolean fast;
    private boolean pending;

    public static boolean stationary(double speedSquared) {
        return !(speedSquared > NOISE_SQUARED) || !Double.isFinite(speedSquared);
    }

    public boolean update(double speedSquared, double threshold) {
        if (stationary(speedSquared)) {
            reset();
        } else {
            double limit = Double.isFinite(threshold) ? Math.max(0, threshold) : 0.275;
            if (fast) limit *= EXIT_RATIO;
            boolean next = speedSquared >= limit * limit;
            if (next == fast) {
                pending = false;
            } else if (pending) {
                fast = next;
                pending = false;
            } else {
                pending = true;
            }
        }
        return fast;
    }

    public void reset() {
        fast = false;
        pending = false;
    }
}
