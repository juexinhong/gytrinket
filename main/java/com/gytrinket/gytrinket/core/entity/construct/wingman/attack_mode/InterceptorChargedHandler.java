package com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackManager;
import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackSweepHandler;
import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModDamageSources;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructEntity;
import com.gytrinket.gytrinket.core.attack_mode.GrudgeManager;
import com.gytrinket.gytrinket.core.modifier.player.attack.AttackSpeedManager;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * 拦截机充能攻击模式
 * <p>
 * 对齐《新星漂移》(Nova Drift) 盟友拦截机（oConstructAlly）充能逻辑（60 FPS 原生递推按 3 子步/MC tick）：
 * <ul>
 *   <li>充能开始时初始充能速率 {@code rate = 0.025 × rofMultiplier}（由拦截机与主人攻速倍率决定，不受武器固有攻速差异干扰）</li>
 *   <li>每 60 FPS 帧：{@code charge += rate; rate += (0.0015 - rate) / 50.0}</li>
 *   <li>积怨效果：充能期间自身或护盾移植受伤，按 {@code (damageLost * conversionRatio) / max(1.2, charge)} 累加至独立积怨充能池并缓慢衰减</li>
 *   <li>释放伤害 = 基础伤害 × {@code (1 + 1.15 × storedCharge)}，剑类武器触发充能横扫增强</li>
 * </ul>
 */
public class InterceptorChargedHandler implements InterceptorAttackModeHandler {

    public static final String NAME = "charged";

    /** 新星漂移盟友拦截机基础充能速率 (0.025 / 60fps 帧) */
    public static final double ND_ALLY_BASE_CHARGE_RATE = 0.025;
    /** 新星漂移盟友拦截机速率衰减下限 (0.0015 / 60fps 帧) */
    public static final double ND_ALLY_FLOOR_CHARGE_RATE = 0.0015;
    /** 新星漂移盟友拦截机速率指数衰减除数 (50.0) */
    public static final double ND_ALLY_RATE_DECAY_DIVISOR = 50.0;
    /** 新星漂移 shootSpecialCases3: 盟友拦截机充能伤害系数 (1 + 1.15 * storedCharge) */
    public static final double ND_ALLY_DAMAGE_MULT = 1.15;

    /** 固定充能时间（从Config读取，默认3秒 = 60tick） */
    public static int getChargeDurationTicks() {
        return Config.getInterceptorChargeDurationTicks();
    }
    /** 最大充能时间（近战等待接近，从Config读取，默认6秒 = 120tick） */
    public static int getMaxChargeDurationTicks() {
        return Config.getInterceptorMaxChargeDurationTicks();
    }

    private static final String CHARGING_KEY = "InterceptorCharging";
    private static final String CHARGE_PROGRESS_KEY = "InterceptorChargeProgress";
    /** 当前基础充能值（浮点） */
    private static final String CHARGE_VALUE_KEY = "InterceptorChargeValue";
    /** 当前每 60fps 帧充能速率（浮点） */
    private static final String CHARGE_RATE_KEY = "InterceptorChargeRate";
    /** 当前积怨额外充能值（浮点） */
    private static final String RANCOR_VALUE_KEY = "InterceptorRancorValue";
    /** 充能期间的强袭触发计数器 */
    private static final String CHARGE_ASSAULT_COUNTER_KEY = "InterceptorChargeAssaultCounter";

    /**
     * 计算拦截机初始每 60fps 帧充能速率（纯数学，便于单元测试）
     */
    public static double initialChargeRate(double rofMultiplier) {
        return ND_ALLY_BASE_CHARGE_RATE * Math.max(0.05, rofMultiplier);
    }

    /**
     * 推进 1 MC tick（= 3 帧 60 FPS）的盟友拦截机充能值与充能速率（无强袭倍率）
     *
     * @return {@code [nextChargeValue, nextChargeRate]}
     */
    public static double[] stepAllyChargeTick(double currentCharge, double currentRate) {
        return stepAllyChargeTick(currentCharge, currentRate, 1.0);
    }

    /**
     * 推进 1 MC tick（= 3 帧 60 FPS）的盟友拦截机充能值与充能速率（含强袭实时攻速倍率）
     *
     * @return {@code [nextChargeValue, nextChargeRate]}
     */
    public static double[] stepAllyChargeTick(double currentCharge, double currentRate, double siegeSpeedMultiplier) {
        double charge = Math.max(0.0, currentCharge);
        double rate = currentRate;
        double siegeMult = Math.max(1.0, siegeSpeedMultiplier);
        for (int i = 0; i < ChargedAttackManager.FRAMES60_PER_MC_TICK; i++) {
            charge += rate * siegeMult;
            rate += (ND_ALLY_FLOOR_CHARGE_RATE - rate) / ND_ALLY_RATE_DECAY_DIVISOR;
        }
        return new double[]{charge, rate};
    }

    /**
     * 盟友拦截机充能伤害倍率：1 + 1.15 * storedCharge
     */
    public static double computeAllyDamageMultiplier(double storedCharge) {
        return 1.0 + Math.max(0.0, storedCharge) * ND_ALLY_DAMAGE_MULT;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public void tick(WingmanConstructEntity wingman, Player owner) {
        if (!isCharging(wingman)) return;

        LivingEntity target = wingman.getLastTrackedTarget();
        if (target == null || !target.isAlive()) {
            cancelCharge(wingman);
            return;
        }

        // 递增充能进度
        int progress = getChargeProgress(wingman) + 1;
        setChargeProgress(wingman, progress);

        // 对齐新星漂移盟友拦截机充能：3 子步推进充能值与衰减速率（实时乘入强袭攻速倍率）
        double chargeValue = getChargeValue(wingman);
        double chargeRate = getChargeRate(wingman, owner);
        double siegeMult = InterceptorAssaultHandler.getSpeedMultiplier(wingman);
        double[] next = stepAllyChargeTick(chargeValue, chargeRate, siegeMult);
        chargeValue = next[0];
        setChargeValue(wingman, chargeValue);
        setChargeRate(wingman, next[1]);

        // 更新拦截机积怨额外充能池
        updateGrudgeRancor(wingman, owner, chargeValue);

        // 充能期间触发强袭（按武器攻击速度频率叠加强袭层数）
        InterceptorAttackModeManager.onChargedTick(wingman, target, owner);

        // 充能完成检查
        if (progress >= getChargeDurationTicks()) {
            // 近战模式：如果目标不在攻击范围内，继续充能等待接近（最多6秒）
            if (isMeleeMode(wingman)) {
                double dist = wingman.distanceTo(target);
                double reach = getMeleeReach(wingman);
                if (dist > reach && progress < getMaxChargeDurationTicks()) {
                    // 目标超出范围，继续充能（不释放）
                } else if (progress >= getMaxChargeDurationTicks()) {
                    // 超过6秒，放弃充能
                    cancelCharge(wingman);
                } else {
                    // 目标在范围内，释放充能攻击
                    releaseChargedAttack(wingman, target, owner);
                }
            } else {
                // 弓箭模式：充能完成直接释放
                releaseChargedAttack(wingman, target, owner);
            }
        }
    }

    @Override
    public boolean onPreAttack(WingmanConstructEntity wingman, LivingEntity target, ItemStack weapon, Player owner) {
        if (isCharging(wingman)) {
            return false;
        }
        startCharge(wingman, owner);
        return false;
    }

    @Override
    public void onPostAttack(WingmanConstructEntity wingman, LivingEntity target, ItemStack weapon, Player owner) {
        // 充能攻击不经过此路径
    }

    @Override
    public int modifyCooldown(int baseCooldown, WingmanConstructEntity wingman, Player owner) {
        if (isCharging(wingman)) {
            return 0;
        }
        return baseCooldown;
    }

    @Override
    public float modifyDamage(float baseDamage, WingmanConstructEntity wingman, Player owner) {
        return baseDamage;
    }

    @Override
    public void onTargetChanged(WingmanConstructEntity wingman, LivingEntity oldTarget, LivingEntity newTarget) {
        if (isCharging(wingman)) {
            if (newTarget == null || !newTarget.isAlive()) {
                cancelCharge(wingman);
            }
        }
    }

    @Override
    public void clearState(WingmanConstructEntity wingman) {
        cancelCharge(wingman);
    }

    // ===== 充能状态管理 =====

    public static boolean isCharging(WingmanConstructEntity wingman) {
        return wingman.getPersistentData().getBoolean(CHARGING_KEY);
    }

    private void startCharge(WingmanConstructEntity wingman, Player owner) {
        wingman.getPersistentData().putBoolean(CHARGING_KEY, true);
        wingman.getPersistentData().putInt(CHARGE_PROGRESS_KEY, 0);
        wingman.getPersistentData().putDouble(CHARGE_VALUE_KEY, 0.0);
        wingman.getPersistentData().putDouble(CHARGE_RATE_KEY, computeInitialChargeRate(wingman, owner));
        wingman.getPersistentData().putDouble(RANCOR_VALUE_KEY, 0.0);
        wingman.getPersistentData().putInt(CHARGE_ASSAULT_COUNTER_KEY, 0);
        wingman.setWeaponAttackCooldown(0);

        if (InterceptorAttackModeManager.hasModule(wingman, InterceptorAssaultHandler.NAME)) {
            InterceptorAssaultHandler.activate(wingman);
        }

        // 初始化积怨追踪数据
        Player resolvedOwner = owner;
        if (resolvedOwner == null && wingman.getOwner() instanceof Player p) {
            resolvedOwner = p;
        }
        if (resolvedOwner != null) {
            initGrudgeTracking(wingman, resolvedOwner);
        }
    }

    private int getChargeProgress(WingmanConstructEntity wingman) {
        return wingman.getPersistentData().getInt(CHARGE_PROGRESS_KEY);
    }

    private void setChargeProgress(WingmanConstructEntity wingman, int progress) {
        wingman.getPersistentData().putInt(CHARGE_PROGRESS_KEY, progress);
    }

    private double getChargeValue(WingmanConstructEntity wingman) {
        return wingman.getPersistentData().getDouble(CHARGE_VALUE_KEY);
    }

    private void setChargeValue(WingmanConstructEntity wingman, double value) {
        wingman.getPersistentData().putDouble(CHARGE_VALUE_KEY, value);
    }

    private double getChargeRate(WingmanConstructEntity wingman, Player owner) {
        if (!wingman.getPersistentData().contains(CHARGE_RATE_KEY)) {
            double init = computeInitialChargeRate(wingman, owner);
            setChargeRate(wingman, init);
            return init;
        }
        return wingman.getPersistentData().getDouble(CHARGE_RATE_KEY);
    }

    private void setChargeRate(WingmanConstructEntity wingman, double rate) {
        wingman.getPersistentData().putDouble(CHARGE_RATE_KEY, rate);
    }

    private double getRancorValue(WingmanConstructEntity wingman) {
        return wingman.getPersistentData().getDouble(RANCOR_VALUE_KEY);
    }

    private void setRancorValue(WingmanConstructEntity wingman, double value) {
        wingman.getPersistentData().putDouble(RANCOR_VALUE_KEY, value);
    }

    // ===== 充能计算 =====

    /**
     * 计算拦截机的初始充能速率：0.025 × 射速修正倍率 × 全局配置倍率
     * 射速修正倍率 = 主人模组攻速倍率 × 构造体攻速倍率 × 武器攻速倍率（未加成基准为 1.0）
     */
    private double computeInitialChargeRate(WingmanConstructEntity wingman, Player owner) {
        double rofMultiplier = wingman.getAttackSpeedMultiplier() * wingman.getWeaponAttackSpeedMultiplier()
                * Config.getChargedAttackSpeedScaleFactor();
        Player resolvedOwner = owner;
        if (resolvedOwner == null && wingman.getOwner() instanceof Player p) {
            resolvedOwner = p;
        }
        if (resolvedOwner != null) {
            rofMultiplier *= AttackSpeedManager.getInterceptorAttackSpeedMultiplier(resolvedOwner.getUUID());
        }
        return initialChargeRate(rofMultiplier);
    }

    // ===== 积怨效果 =====

    /** 拦截机上一次记录的生命值（用于检测受伤） */
    private static final String PREV_HEALTH_KEY = "InterceptorPrevHealth";
    /** 拦截机上一次记录的护盾移植护盾值（用于检测护盾挡伤） */
    private static final String PREV_SHIELD_KEY = "InterceptorPrevShield";

    /**
     * 更新拦截机的积怨充能池（对齐新星漂移 Rancor 直接充能池 + 缓慢衰减）
     * <ul>
     *   <li>拦截机自身受伤或护盾移植挡伤 → 按 {@code (damageLost * conversionRatio) / max(1.2, baseCharge)} 累加</li>
     *   <li>每 tick 按 3 子步衰减</li>
     * </ul>
     */
    private void updateGrudgeRancor(WingmanConstructEntity wingman, Player owner, double currentBaseCharge) {
        if (owner == null || !GrudgeManager.hasGrudge(owner)) {
            return;
        }

        UUID ownerUUID = owner.getUUID();
        double prevHealth = wingman.getPersistentData().getDouble(PREV_HEALTH_KEY);
        double prevShield = wingman.getPersistentData().getDouble(PREV_SHIELD_KEY);

        double currentHealth = wingman.getHealth();
        double currentShield = 0.0;

        // 检查拦截机是否被护盾移植保护
        if (ShieldTransferManager.isEntityProtectedByShield(wingman)) {
            currentShield = ShieldManager.getCurrentShield(ownerUUID);
        }

        double healthLost = Math.max(0.0, prevHealth - currentHealth);
        double shieldLost = Math.max(0.0, prevShield - currentShield);
        double totalLost = healthLost + shieldLost;

        double rancor = getRancorValue(wingman);
        var values = totalLost > 0.0 || rancor > 0.0
                ? DefsQueries.mechanicValues(owner.getServer(), ownerUUID, "grudge_items") : null;
        if (totalLost > 0.0) {
            double conversionRatio = values.get("conversion_ratio",
                    com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                            "grudge_items", "conversion_ratio", GrudgeManager.DEFAULT_CONVERSION_RATIO));
            rancor += GrudgeManager.computeRancorGain(totalLost, conversionRatio, currentBaseCharge);
        }

        if (rancor > 0.0) {
            double fadeBase = values.get("fade_base",
                    com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                            "grudge_items", "fade_base", GrudgeManager.DEFAULT_FADE_BASE_PER_TICK));
            double fadePercent = values.get("fade_percent",
                    com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                            "grudge_items", "fade_percent", GrudgeManager.DEFAULT_FADE_PERCENT_PER_TICK));
            rancor = GrudgeManager.stepRancorDecayTick(rancor, fadePercent, fadeBase);
        }

        setRancorValue(wingman, rancor);
        wingman.getPersistentData().putDouble(PREV_HEALTH_KEY, currentHealth);
        wingman.getPersistentData().putDouble(PREV_SHIELD_KEY, currentShield);
    }

    /** 初始化积怨追踪数据（充能开始时调用） */
    private void initGrudgeTracking(WingmanConstructEntity wingman, Player owner) {
        wingman.getPersistentData().putDouble(PREV_HEALTH_KEY, wingman.getHealth());
        double shield = 0;
        if (ShieldTransferManager.isEntityProtectedByShield(wingman)) {
            shield = ShieldManager.getCurrentShield(owner.getUUID());
        }
        wingman.getPersistentData().putDouble(PREV_SHIELD_KEY, shield);
    }

    // ===== 释放充能攻击 =====

    /**
     * 释放充能攻击
     * <p>
     * 对齐新星漂移盟友拦截机伤害倍率：伤害 = 基础伤害 × (1 + 1.15 × storedCharge)。
     * 剑类武器触发充能横扫增强。
     */
    private void releaseChargedAttack(WingmanConstructEntity wingman, LivingEntity target, Player owner) {
        ItemStack weapon = wingman.getInterceptorWeapon();
        if (weapon.isEmpty()) {
            weapon = owner.getMainHandItem();
        }

        double storedCharge = getChargeValue(wingman) + getRancorValue(wingman);
        if (storedCharge <= 0) {
            storedCharge = 0.01; // 保底充能值
        }

        // 盟友拦截机充能伤害倍率：1 + 1.15 * storedCharge
        float damageBonus = (float) (computeAllyDamageMultiplier(storedCharge) - 1.0);

        // 充能速度已含射速和强袭。释放时只结算蓄力倍率，不重复使用普通武器的溢出倍率。
        var mode = InterceptorAttackModeManager.getCurrentWeaponMode(wingman);
        if (mode instanceof InterceptorWeaponMode.RateLimited timed) {
            timed.fire(wingman, target, weapon, owner, 1.0D + damageBonus);
        } else {
            // 临时提升攻击伤害属性
            var attackDamageAttr = wingman.getAttribute(Attributes.ATTACK_DAMAGE);
            net.minecraft.resources.ResourceLocation chargedModifierId =
                    new net.minecraft.resources.ResourceLocation("gytrinket", "interceptor_charged_attack");
            java.util.UUID chargedModifierUuid =
                    java.util.UUID.nameUUIDFromBytes(chargedModifierId.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (attackDamageAttr != null) {
                attackDamageAttr.removeModifier(chargedModifierUuid);
                attackDamageAttr.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    chargedModifierUuid,
                    chargedModifierId.toString(),
                    damageBonus,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL
                ));
            }

            try {
                if (mode != null) mode.executeAttack(wingman, target, weapon, owner);
            } finally {
                if (attackDamageAttr != null) attackDamageAttr.removeModifier(chargedModifierUuid);
            }
        }

        // 剑类武器触发充能横扫增强
        if (ChargedAttackSweepHandler.isSwordItem(weapon)) {
            executeChargedSweep(wingman, target, weapon, owner, storedCharge);
        }

        // 清除充能状态
        cancelCharge(wingman);

        // 通知管理器：充能释放后，可能触发点射和强袭
        InterceptorAttackModeManager.onChargedRelease(wingman, target, owner);

        // 设置充能后的冷却
        wingman.setWeaponAttackCooldown(getChargeDurationTicks());
    }

    /**
     * 执行充能横扫攻击（剑类武器）
     * <p>
     * 与玩家充能横扫逻辑一致：
     * - 横扫伤害根据充能值提升（每点+10%，最高100%加成）
     * - 横扫范围根据充能值扩大（每点+20%，对齐新星漂移爆破增幅）
     */
    private void executeChargedSweep(WingmanConstructEntity wingman, LivingEntity target,
                                      ItemStack weapon, Player owner, double chargeValue) {
        float baseDamage = (float) wingman.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float sweepDamageMultiplier = ChargedAttackSweepHandler.getSweepDamageMultiplier(chargeValue);
        float rangeMultiplier = ChargedAttackSweepHandler.getSweepRangeMultiplier(chargeValue);
        float sweepDamage = baseDamage * 0.15F * sweepDamageMultiplier;

        // 扇形范围搜索
        double baseRange = Config.getInterceptorChargedSweepBaseRange();
        double expandedRange = baseRange * rangeMultiplier;
        net.minecraft.world.phys.AABB searchBox = target.getBoundingBox().inflate(expandedRange);
        net.minecraft.world.phys.Vec3 wingmanPos = wingman.position();
        net.minecraft.world.phys.Vec3 lookVec = wingman.getLookAngle();

        // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段；
        // 每个父实体只结算一次（命中箱取离僚机最近的那个）
        for (MultipartHitScan.Hit hit : MultipartHitScan.collectInRegion(
                wingman.getLevel(), searchBox, wingmanPos,
                entity -> entity != wingman && entity != target && entity instanceof LivingEntity living
                        && !wingman.isAlliedTo(living)
                        && wingman.canAttackType(entity.getType()),
                box -> box.getCenter().subtract(wingmanPos).dot(lookVec) > 0,
                false)) {
            LivingEntity entity = hit.target();

            // 移除无敌时间
            entity.invulnerableTime = 0;
            // 命中体节时由体节自身结算，保留各模组的体节倍率
            hit.hitbox().hurt(ModDamageSources.mobAttackWithGuardAggro(wingman, entity), sweepDamage);

            // 击退
            float yaw = wingman.getYRot() * ((float) Math.PI / 180F);
            entity.knockback(0.4F, -net.minecraft.util.Mth.sin(yaw), net.minecraft.util.Mth.cos(yaw));
        }
    }

    // ===== 辅助方法 =====

    /** 判断当前是否为近战模式 */
    private boolean isMeleeMode(WingmanConstructEntity wingman) {
        InterceptorWeaponMode weaponMode = InterceptorAttackModeManager.getCurrentWeaponMode(wingman);
        return weaponMode != null && "melee".equals(weaponMode.getSerializedName());
    }

    /** 获取近战reach距离 */
    private double getMeleeReach(WingmanConstructEntity wingman) {
        InterceptorWeaponMode weaponMode = InterceptorAttackModeManager.getCurrentWeaponMode(wingman);
        if (weaponMode instanceof MeleeWeaponMode meleeMode) {
            return meleeMode.getReachDistance(wingman);
        }
        return 3.0;
    }

    private void cancelCharge(WingmanConstructEntity wingman) {
        wingman.getPersistentData().remove(CHARGING_KEY);
        wingman.getPersistentData().remove(CHARGE_PROGRESS_KEY);
        wingman.getPersistentData().remove(CHARGE_VALUE_KEY);
        wingman.getPersistentData().remove(CHARGE_RATE_KEY);
        wingman.getPersistentData().remove(RANCOR_VALUE_KEY);
        wingman.getPersistentData().remove(CHARGE_ASSAULT_COUNTER_KEY);
        wingman.getPersistentData().remove(PREV_HEALTH_KEY);
        wingman.getPersistentData().remove(PREV_SHIELD_KEY);
    }

    /**
     * 获取强袭触发计数器并递增
     */
    public static int getAndIncrementAssaultCounter(WingmanConstructEntity wingman) {
        int counter = wingman.getPersistentData().getInt(CHARGE_ASSAULT_COUNTER_KEY);
        wingman.getPersistentData().putInt(CHARGE_ASSAULT_COUNTER_KEY, counter + 1);
        return counter;
    }
}

