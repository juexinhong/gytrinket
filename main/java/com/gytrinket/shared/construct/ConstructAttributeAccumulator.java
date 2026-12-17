package com.gytrinket.shared.construct;

/**
 * Pure stacking math shared by the three construct attribute appliers.
 * BASE adds, PERCENT bonuses pool additively and clamp at zero, INDEPENDENT_MULTIPLY multiplies.
 * Construct lookup, matching and attribute write-back stay in the version entry points.
 */
public final class ConstructAttributeAccumulator {
    public record Stats(
            double finalMaxHealth,
            double finalAttackDamage,
            double attackSpeedMultiplier,
            double weaponAttackSpeedMultiplier,
            double moveSpeedMultiplier,
            double orbitSpeedMultiplier,
            double rotationSpeedMultiplier,
            double sizeMultiplier
    ) {}

    private double healthBase;
    private double healthPercentBonus;
    private double healthIndependent = 1.0;
    private double damageBase;
    private double damagePercentBonus;
    private double damageIndependent = 1.0;
    private double attackSpeedPercentBonus;
    private double attackSpeedIndependent = 1.0;
    private double weaponAttackSpeedPercentBonus;
    private double weaponAttackSpeedIndependent = 1.0;
    private double moveSpeedPercentBonus;
    private double orbitSpeedPercentBonus;
    private double rotationSpeedPercentBonus;
    private double sizePercentBonus;
    private double sizeIndependent = 1.0;
    private double countBase;
    private double countPercentBonus;
    private double countIndependent = 1.0;
    private double buildSpeedPercentBonus;
    private double buildSpeedIndependent = 1.0;
    private double explosiveCountBase;

    /** Add one matched attribute value using the effect's supported stacking types. */
    public void add(ConstructAttributeTokens.Effect effect, ConstructAttributeTokens.ValueType type, double value) {
        if (effect == null || type == null) return;
        switch (effect) {
            case HEALTH -> {
                switch (type) {
                    case BASE -> healthBase += value;
                    case PERCENT -> healthPercentBonus += (value - 1.0);
                    case INDEPENDENT_MULTIPLY -> healthIndependent *= value;
                }
            }
            case DAMAGE -> {
                switch (type) {
                    case BASE -> damageBase += value;
                    case PERCENT -> damagePercentBonus += (value - 1.0);
                    case INDEPENDENT_MULTIPLY -> damageIndependent *= value;
                }
            }
            case ATTACK_SPEED -> {
                switch (type) {
                    case BASE -> {}
                    case PERCENT -> attackSpeedPercentBonus += (value - 1.0);
                    case INDEPENDENT_MULTIPLY -> attackSpeedIndependent *= value;
                }
            }
            case WEAPON_ATTACK_SPEED -> {
                switch (type) {
                    case BASE -> {}
                    case PERCENT -> weaponAttackSpeedPercentBonus += (value - 1.0);
                    case INDEPENDENT_MULTIPLY -> weaponAttackSpeedIndependent *= value;
                }
            }
            case MOVE_SPEED -> {
                if (type == ConstructAttributeTokens.ValueType.PERCENT) moveSpeedPercentBonus += (value - 1.0);
            }
            case ORBIT_SPEED -> {
                if (type == ConstructAttributeTokens.ValueType.PERCENT) orbitSpeedPercentBonus += (value - 1.0);
            }
            case ROTATION_SPEED -> {
                if (type == ConstructAttributeTokens.ValueType.PERCENT) rotationSpeedPercentBonus += (value - 1.0);
            }
            case SIZE -> {
                switch (type) {
                    case BASE -> {}
                    case PERCENT -> sizePercentBonus += (value - 1.0);
                    case INDEPENDENT_MULTIPLY -> sizeIndependent *= value;
                }
            }
            case MAX_COUNT -> {
                switch (type) {
                    case BASE -> countBase += value;
                    case PERCENT -> countPercentBonus += (value - 1.0);
                    case INDEPENDENT_MULTIPLY -> countIndependent *= value;
                }
            }
            case BUILD_SPEED -> {
                switch (type) {
                    case BASE -> {}
                    case PERCENT -> buildSpeedPercentBonus += (value - 1.0);
                    case INDEPENDENT_MULTIPLY -> buildSpeedIndependent *= value;
                }
            }
            case EXPLOSIVE_COUNT -> {
                if (type == ConstructAttributeTokens.ValueType.BASE) explosiveCountBase += value;
            }
        }
    }

    public Stats stats(double baseMaxHealth, double baseAttackDamage) {
        double healthPercent = Math.max(0.0, 1.0 + healthPercentBonus);
        double damagePercent = Math.max(0.0, 1.0 + damagePercentBonus);
        double attackSpeedPercent = Math.max(0.0, 1.0 + attackSpeedPercentBonus);
        double weaponAttackSpeedPercent = Math.max(0.0, 1.0 + weaponAttackSpeedPercentBonus);
        double moveSpeedPercent = Math.max(0.0, 1.0 + moveSpeedPercentBonus);
        double orbitSpeedPercent = Math.max(0.0, 1.0 + orbitSpeedPercentBonus);
        double rotationSpeedPercent = Math.max(0.0, 1.0 + rotationSpeedPercentBonus);
        double sizePercent = Math.max(0.0, 1.0 + sizePercentBonus);
        return new Stats(
                Math.max(0.0, (baseMaxHealth + healthBase) * healthPercent * healthIndependent),
                Math.max(0.0, (baseAttackDamage + damageBase) * damagePercent * damageIndependent),
                attackSpeedPercent * attackSpeedIndependent,
                weaponAttackSpeedPercent * weaponAttackSpeedIndependent,
                moveSpeedPercent,
                orbitSpeedPercent,
                rotationSpeedPercent,
                sizePercent * sizeIndependent
        );
    }

    public double maxCount(int baseCount) {
        double percent = Math.max(0.0, 1.0 + countPercentBonus);
        return Math.floor(Math.max(0.0, (baseCount + countBase) * percent * countIndependent));
    }

    public double buildSpeed() {
        return Math.max(0.0, 1.0 + buildSpeedPercentBonus) * buildSpeedIndependent;
    }

    public int explosiveCount(int baseCount) {
        return Math.max(1, (int) Math.floor(baseCount + explosiveCountBase));
    }
}
