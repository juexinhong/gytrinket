package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.damage.OutgoingDamage;
import com.gytrinket.gytrinket.gytrinket;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** 玩家攻击专项先于直击派生效果，全局伤害在派生效果记录原始伤害后再计算。 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class IndirectDamageHandler {
    private IndirectDamageHandler() {}

    @SubscribeEvent
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        float amount = event.getAmount();
        float modified = OutgoingDamage.specialize(event.getSource(), amount);
        if (modified != amount) event.setAmount(modified);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onGlobalDamage(LivingIncomingDamageEvent event) {
        float amount = event.getAmount();
        float modified = OutgoingDamage.global(event.getEntity(), event.getSource(), amount);
        if (modified != amount) event.setAmount(modified);
    }
}
