package com.gytrinket.gytrinket.core.damage_last;

import com.gytrinket.gytrinket.core.damage.AdaptiveArmorManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;

/** 普通生命伤害在原版护甲结算后应用装甲减伤。新增层由实际扣血事件结算。 */
public class AdaptiveArmorLastDamageHandler implements LastDamageHandler {
    private static final int PRIORITY = 98;
    private final AdaptiveArmorManager armorManager;

    public AdaptiveArmorLastDamageHandler() {
        this.armorManager = AdaptiveArmorManager.getInstance();
    }

    @Override
    public void handle(LastDamageContext context) {
        if (!(context.getEntity() instanceof Player player)) {
            return;
        }

        DamageSource source = context.getSource();
        if (!isStandaloneHealthDamage(source) || source.is(ModDamageTypes.PLAYER_SELF_DAMAGE)) {
            return;
        }

        context.setCurrentDamage(armorManager.reduceDamage(player, context.getCurrentDamage()));
    }

    static boolean isStandaloneHealthDamage(DamageSource source) {
        return !source.is(ModDamageTypes.FINAL_DAMAGE)
                && !source.is(ModDamageTypes.EXECUTE_DAMAGE)
                && !source.is(ModDamageTypes.SHIELD_SELF_DAMAGE)
                && !source.is(ModDamageTypes.PROTOCOL_SHIELD_SELF_DAMAGE)
                && !source.is(ModDamageTypes.PROTOCOL_PLAYER_SELF_DAMAGE);
    }

    @Override
    public int getPriority() {
        return PRIORITY;
    }
}
