package com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode;

import com.gytrinket.shared.combat.ConstructFireRate;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public interface InterceptorWeaponMode {
    void executeAttack(WingmanConstructEntity attacker, LivingEntity target, ItemStack weapon, Player owner);

    int calculateCooldown(WingmanConstructEntity attacker, ItemStack weapon, Player owner);

    double[] getIdealDistanceRange(WingmanConstructEntity attacker);

    boolean isWeapon(ItemStack stack);

    String getSerializedName();

    /** 旧扩展可以沿用独立执行和冷却接口。内置武器一次取样，点射的每段也走此处。 */
    default int attackWithCooldown(WingmanConstructEntity attacker, LivingEntity target, ItemStack weapon, Player owner) {
        executeAttack(attacker, target, weapon, owner);
        return calculateCooldown(attacker, weapon, owner);
    }

    interface RateLimited extends InterceptorWeaponMode {
        ConstructFireRate rate(WingmanConstructEntity attacker, ItemStack weapon, Player owner);

        void fire(WingmanConstructEntity attacker, LivingEntity target, ItemStack weapon, Player owner, double multiplier);

        @Override
        default int calculateCooldown(WingmanConstructEntity attacker, ItemStack weapon, Player owner) {
            return rate(attacker, weapon, owner).cooldownTicks();
        }

        @Override
        default int attackWithCooldown(WingmanConstructEntity attacker, LivingEntity target, ItemStack weapon, Player owner) {
            var rate = rate(attacker, weapon, owner);
            fire(attacker, target, weapon, owner, rate.overflowDamageMultiplier());
            return rate.cooldownTicks();
        }

        @Override
        default void executeAttack(WingmanConstructEntity attacker, LivingEntity target, ItemStack weapon, Player owner) {
            attackWithCooldown(attacker, target, weapon, owner);
        }

        /** 独立武器最快每两刻一次，强袭倍率在封顶前计入，不能在封顶后再次缩短冷却。 */
        default ConstructFireRate weaponRate(WingmanConstructEntity attacker, double interval, double speed) {
            return attacker.attackRate(interval, speed * attacker.getWeaponAttackSpeedMultiplier()
                    * InterceptorAssaultHandler.getSpeedMultiplier(attacker), 0.5D);
        }
    }
}

