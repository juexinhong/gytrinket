package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackDamageHandler;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.InfuseManager;
import com.gytrinket.gytrinket.core.damage.OutgoingDamage;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

/** 玩家攻击专项先于直击派生效果，全局伤害在派生效果记录原始伤害后再计算。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public final class IndirectDamageHandler {
    private IndirectDamageHandler() {}

    // 一次写回原伤害事件。后续模组仍能按原伤害源识别近战或弹射物，并增幅整次命中。
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingHurt(LivingHurtEvent event) {
        float amount = event.getAmount();
        // 保持 Forge 的充能 → 武器专项 → 灌注顺序，避免充能再放大固定加值。
        float charged = ChargedAttackDamageHandler.apply(event.getSource(), amount);
        float modified = OutgoingDamage.specialize(event.getEntity(), event.getSource(), charged);
        if (modified != amount) event.setAmount(modified);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onGlobalDamage(LivingHurtEvent event) {
        float amount = event.getAmount();
        float modified = OutgoingDamage.global(event.getEntity(), event.getSource(), amount);
        if (modified > 0) InfuseManager.onHit(event.getEntity(), event.getSource());
        if (modified != amount) event.setAmount(modified);
    }
}
