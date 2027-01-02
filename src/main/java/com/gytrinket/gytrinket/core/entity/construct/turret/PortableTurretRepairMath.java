package com.gytrinket.gytrinket.core.entity.construct.turret;

/**
 * 便携炮台包装与便携炮台的纯数值计算工具（不依赖 Minecraft 运行时注册表，便于无头回归测试）。
 */
public final class PortableTurretRepairMath {

    /** 便携炮台体型放大倍率（+50%） */
    public static final float PORTABLE_SCALE_MULTIPLIER = 1.5F;

    /** 熔炉每燃烧一刻固定恢复 0.1 生命值（每秒 2 点）。 */
    private static final float FURNACE_HEAL_PER_TICK = 0.1F;

    /** 判定满血的浮点容差 */
    public static final float FULL_HEALTH_EPSILON = 0.01F;

    private PortableTurretRepairMath() {}

    /** 永恒炮台损毁后每秒修复 1 点加当前最大生命的 0.5%。 */
    public static float eternalRepairStep(float health, float maxHealth) {
        return Math.min(maxHealth, health + 1.0F + maxHealth * 0.005F);
    }

    /**
     * 计算炮台最终缩放倍率：便携炮台在普通构造体大小倍率基础上额外放大 50%。
     */
    public static float computeEffectiveScale(double baseSizeMultiplier, boolean portable) {
        float base = (float) Math.max(0.05D, baseSizeMultiplier);
        return portable ? base * PORTABLE_SCALE_MULTIPLIER : base;
    }

    /**
     * 判断存储的炮台生命值是否处于受损状态（可被熔炉或工作台修复）。
     */
    public static boolean isDamaged(boolean hasStoredHealth, float storedHealth, float storedMaxHealth) {
        if (!hasStoredHealth || storedMaxHealth <= 0.0F) {
            return false;
        }
        return storedHealth < storedMaxHealth - FULL_HEALTH_EPSILON;
    }

    /**
     * 计算便携炮台部署时的初始生命值：
     * <ul>
     *   <li>全新制作或已修满时，按当前实时最大生命值满血部署；</li>
     *   <li>受损收回后再次部署时，保留记录生命值并安全钳制至 {@code [0.5, targetMaxHealth]}。</li>
     * </ul>
     */
    public static float computeDeployHealth(boolean hasStoredHealth,
                                            float storedHealth,
                                            float storedMaxHealth,
                                            float targetMaxHealth) {
        float safeTargetMax = Math.max(1.0F, targetMaxHealth);
        if (!isDamaged(hasStoredHealth, storedHealth, storedMaxHealth)) {
            return safeTargetMax;
        }
        float clamped = Math.min(safeTargetMax, storedHealth);
        return Math.max(0.5F, clamped);
    }

    /**
     * 计算熔炉连续燃烧 {@code ticks} 刻后的生命值（不超过 {@code maxHealth}）。
     */
    public static float computeFurnaceStepHealth(float currentHealth, float maxHealth, int ticks) {
        float safeMax = Math.max(1.0F, maxHealth);
        if (ticks <= 0) {
            return Math.min(safeMax, Math.max(0.0F, currentHealth));
        }
        float healed = Math.max(0.0F, currentHealth) + FURNACE_HEAL_PER_TICK * ticks;
        if (healed >= safeMax - FULL_HEALTH_EPSILON) {
            return safeMax;
        }
        return healed;
    }

    /**
     * 计算熔炉进度条刻度（映射到 {@code [0, totalCookTime]}）。
     */
    public static int computeFurnaceProgress(float currentHealth, float maxHealth, int totalCookTime) {
        if (maxHealth <= 0.0F || totalCookTime <= 0) {
            return 0;
        }
        float ratio = Math.max(0.0F, Math.min(1.0F, currentHealth / maxHealth));
        return Math.min(totalCookTime, Math.max(0, Math.round(ratio * totalCookTime)));
    }
}
