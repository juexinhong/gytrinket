package com.gytrinket.shared.combat;

/** 专项伤害的底数和组乘数。全局乘数在受击目标确定后单独应用。 */
public record DamageModifiers(double meleeBase, double meleeMultiplier,
                              double rangedBase, double rangedMultiplier, double globalMultiplier) {
    public static final DamageModifiers NONE = new DamageModifiers(0, 1, 0, 1, 1);

    public float melee(float amount) {
        return asDamage((amount + meleeBase) * meleeMultiplier, amount);
    }

    public double ranged(double amount) {
        double result = (amount + rangedBase) * rangedMultiplier;
        return Double.isFinite(result) ? Math.max(0, result) : amount;
    }

    public static float asDamage(double result, float fallback) {
        return Double.isFinite(result) && result <= Float.MAX_VALUE ? (float) Math.max(0, result) : fallback;
    }
}
