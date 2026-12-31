package com.gytrinket.shared.combat;

/**
 * 同一次攻击的冷却、发射预算和伤害倍率。上限按攻击轮次计，不能把一轮中的多枚弹再算作攻速。
 * 冷却型武器沿用原来的向下取整；炮台用小数发射预算。只有超过物理射速上限的部分折算成伤害。
 */
public record ConstructFireRate(int cooldownTicks, double effectiveShotsPerTick, double overflowDamageMultiplier) {
    public static ConstructFireRate compute(double intervalSeconds, double speed, double capPerTick) {
        if (!(capPerTick > 0) || !Double.isFinite(capPerTick)) throw new IllegalArgumentException("capPerTick");
        double ticks = Math.max(1.0E-4D, intervalSeconds) * 20.0D;
        if (!(speed > 0) || !Double.isFinite(speed) || !Double.isFinite(ticks)) {
            return new ConstructFireRate(Integer.MAX_VALUE, 0, 1);
        }
        double raw = speed / ticks;
        int minimum = Math.max(1, (int) Math.ceil(1.0D / capPerTick));
        return new ConstructFireRate(Math.max(minimum, (int) (ticks / speed)),
                Math.min(raw, capPerTick), Math.max(1.0D, Math.min(raw / capPerTick, Float.MAX_VALUE)));
    }

    public float scaleDamage(double base) {
        return (float) Math.min(Float.MAX_VALUE, base * overflowDamageMultiplier);
    }
}
