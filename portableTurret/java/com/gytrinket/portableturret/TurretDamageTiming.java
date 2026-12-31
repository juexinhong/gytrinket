package com.gytrinket.portableturret;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

@EventBusSubscriber(modid = PortableTurretMod.MODID)
public final class TurretDamageTiming {
    private TurretDamageTiming() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHit(LivingIncomingDamageEvent event) {
        double scale = SecondaryDamageMerger.constructMultiplier(event.getEntity(), event.getSource());
        if (scale == 1 || event.getEntity() instanceof Player) return;
        var source = event.getSource();
        var attribution = DamageAttributionWindow.find(event.getEntity(), source);
        var shot = (attribution != null ? attribution.original() : source).getDirectEntity();
        if (shot instanceof TurretBullet || shot instanceof TurretMissileEntity) {
            event.setAmount((float) Math.min(Float.MAX_VALUE, scale * event.getAmount()));
        }
    }
}
