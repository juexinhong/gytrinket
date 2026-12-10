package com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode;

import com.gytrinket.gytrinket.core.attack_mode.assault.AssaultManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 拦截机强袭模式
 * <p>
 * 对齐《新星漂移》(Nova Drift) 盟友拦截机强袭逻辑（oConstructAlly + siegeWeaponryBoost）：
 * <ul>
 *   <li>攻击或开始充能时激活强袭，按 60 FPS 三子步推进时间曲线</li>
 *   <li>攻速倍率 = {@code 1 + 1.9 * atan(frames * 0.004166)}（减少武器冷却并同步加速拦截机充能）</li>
 *   <li>持续受到按时间指数爬坡的自伤（MC 1/5 折算基础 0.24 HP/秒，每帧 ×1.006）</li>
 *   <li>目标丢失/切换或充能释放时立即重置（{@code siegeWeaponryReset}）</li>
 * </ul>
 */
public class InterceptorAssaultHandler implements InterceptorAttackModeHandler {

    public static final String NAME = "assault";

    private static final String SIEGE_ACTIVE_KEY = "InterceptorSiegeActive";
    private static final String SIEGE_FRAMES_KEY = "InterceptorSiegeFrames";
    private static final String SIEGE_BURN_RAMP_KEY = "InterceptorSiegeBurnRamp";
    private static final String SIEGE_SPEED_MULT_KEY = "InterceptorSiegeSpeedMult";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public void tick(WingmanConstructEntity wingman, Player owner) {
        LivingEntity target = wingman.getLastTrackedTarget();
        if (target == null || !target.isAlive()) {
            resetAssault(wingman);
            return;
        }
        if (isActive(wingman)) {
            tickSiege(wingman, owner);
        }
    }

    @Override
    public boolean onPreAttack(WingmanConstructEntity wingman, LivingEntity target, ItemStack weapon, Player owner) {
        return true;
    }

    @Override
    public void onPostAttack(WingmanConstructEntity wingman, LivingEntity target, ItemStack weapon, Player owner) {
        activate(wingman);
    }

    /**
     * 激活拦截机强袭状态（幂等；实际攻速爬坡与指数自伤由 tick 按时间推进）
     */
    public static void activate(WingmanConstructEntity wingman) {
        if (!isActive(wingman)) {
            wingman.getPersistentData().putBoolean(SIEGE_ACTIVE_KEY, true);
            wingman.getPersistentData().putInt(SIEGE_FRAMES_KEY, 0);
            wingman.getPersistentData().putDouble(SIEGE_BURN_RAMP_KEY, 1.0);
            wingman.getPersistentData().putDouble(SIEGE_SPEED_MULT_KEY, 1.0);
        }
    }

    public static boolean isActive(WingmanConstructEntity wingman) {
        return wingman.getPersistentData().getBoolean(SIEGE_ACTIVE_KEY);
    }

    /**
     * 获取拦截机当前强袭攻速倍率（未激活返回 1.0）
     */
    public static double getSpeedMultiplier(WingmanConstructEntity wingman) {
        if (!isActive(wingman)) {
            return 1.0;
        }
        double mult = wingman.getPersistentData().getDouble(SIEGE_SPEED_MULT_KEY);
        return mult >= 1.0 ? mult : 1.0;
    }

    /**
     * 推进 1 MC tick（= 3 帧 60 FPS）的拦截机强袭时间曲线与指数自伤
     */
    private static void tickSiege(WingmanConstructEntity wingman, Player owner) {
        int frames = wingman.getPersistentData().getInt(SIEGE_FRAMES_KEY);
        double burnRamp = wingman.getPersistentData().contains(SIEGE_BURN_RAMP_KEY)
                ? wingman.getPersistentData().getDouble(SIEGE_BURN_RAMP_KEY)
                : 1.0;

        var next = AssaultManager.stepSiegeTick(frames, burnRamp, AssaultManager.resolveParameters(owner));
        wingman.getPersistentData().putInt(SIEGE_FRAMES_KEY, next.elapsedFrames());
        wingman.getPersistentData().putDouble(SIEGE_BURN_RAMP_KEY, next.burnRamp());
        wingman.getPersistentData().putDouble(SIEGE_SPEED_MULT_KEY, next.speedMultiplier());

        float selfDamage = (float) next.selfDamage();
        if (selfDamage > 0.0F) {
            wingman.hurt(ModDamageTypes.getPlayerSelfDamageSource(wingman.getLevel()), selfDamage);
        }
    }

    @Override
    public int modifyCooldown(int baseCooldown, WingmanConstructEntity wingman, Player owner) {
        double speedMultiplier = getSpeedMultiplier(wingman);
        if (speedMultiplier <= 1.0) return baseCooldown;

        double modifiedCooldown = baseCooldown / speedMultiplier;
        return Math.max(2, (int) modifiedCooldown);
    }

    @Override
    public float modifyDamage(float baseDamage, WingmanConstructEntity wingman, Player owner) {
        return baseDamage;
    }

    @Override
    public void onTargetChanged(WingmanConstructEntity wingman, LivingEntity oldTarget, LivingEntity newTarget) {
        if (newTarget == null || (oldTarget != null && oldTarget != newTarget)) {
            resetAssault(wingman);
        }
    }

    @Override
    public void clearState(WingmanConstructEntity wingman) {
        resetAssault(wingman);
    }

    public static void resetAssault(WingmanConstructEntity wingman) {
        wingman.getPersistentData().remove(SIEGE_ACTIVE_KEY);
        wingman.getPersistentData().remove(SIEGE_FRAMES_KEY);
        wingman.getPersistentData().remove(SIEGE_BURN_RAMP_KEY);
        wingman.getPersistentData().remove(SIEGE_SPEED_MULT_KEY);
    }
}

