package com.gytrinket.gytrinket.core.attack_mode.assault;

import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class AssaultDamageHandler {

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getSource().getDirectEntity() instanceof ServerPlayer player
                && "player".equals(event.getSource().getMsgId())) {
            if (!AssaultManager.hasAssault(player)) {
                return;
            }

            if (!AssaultManager.isActive(player)) {
                return;
            }

            LivingEntity target = event.getEntity();
            target.invulnerableTime = 0;
        }
    }
}
