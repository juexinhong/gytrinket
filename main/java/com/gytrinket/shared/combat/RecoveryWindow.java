package com.gytrinket.shared.combat;

/** 逐刻记录自然恢复的攻击惩罚，每四刻一次性结算生命和护盾。 */
public final class RecoveryWindow {
    private static final int INTERVAL = 4;
    private int ticks;
    private int penalized;
    private boolean attacked;

    /** 即使攻速很高，出手当刻已回满攻击强度，也应计入一次。 */
    public void onAttack() {
        attacked = true;
    }

    /** 返回本轮应惩罚的刻数，尚未到结算刻时返回 -1。同刻多次攻击只计一刻。 */
    public int advance(float attackStrength) {
        if (attacked || attackStrength < 1.0F) penalized++;
        attacked = false;
        if (++ticks < INTERVAL) return -1;
        int result = penalized;
        ticks = penalized = 0;
        return result;
    }

    /** 将每秒恢复率折成这一轮的恢复比例。完全冷却后的刻数按原速计算。 */
    public static double fractionOfSecond(int penalizedTicks, double multiplier) {
        return ((INTERVAL - penalizedTicks) + penalizedTicks * multiplier) / 20.0;
    }
}
