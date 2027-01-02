package com.gytrinket.shared.combat;

/** 每刻判定一次攻击状态，四刻合并一次生命与护盾恢复。 */
public final class RecoveryWindow {
    private static final int INTERVAL = 4;
    private int ticks;
    private boolean attacked;
    private boolean attacking;
    private double healthSeconds;
    private double shieldSeconds;

    public void onAttack() {
        attacked = true;
    }

    /** 同刻出手多次只算一刻，即使冷却在本刻内已经结束也算攻击。 */
    public boolean isAttacking(boolean onCooldown) {
        return attacked || onCooldown;
    }

    public boolean beginTick(boolean onCooldown) {
        attacking = isAttacking(onCooldown);
        attacked = false;
        return attacking;
    }

    /** 含本刻实际恢复效率和攻击惩罚的等效恢复秒数。 */
    public record Recovery(double healthSeconds, double shieldSeconds) {}

    /** 效率可能在窗口中途开关，不能用结算那一刻的倍率覆盖前面三刻。 */
    public Recovery advance(double efficiency, double attackPenalty, boolean healthEnabled) {
        double seconds = Math.max(0.0, efficiency) * (attacking ? attackPenalty : 1.0) / 20.0;
        if (healthEnabled || efficiency > 1.0) healthSeconds += seconds;
        shieldSeconds += seconds;
        if (++ticks < INTERVAL) return null;
        Recovery result = new Recovery(healthSeconds, shieldSeconds);
        ticks = 0;
        healthSeconds = shieldSeconds = 0.0;
        return result;
    }
}
