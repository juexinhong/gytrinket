package com.gytrinket.portableturret;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@EventBusSubscriber(modid = PortableTurretMod.MODID)
public final class TurretKillAttribution {
    static final ResourceKey<DamageType> EXECUTE_DAMAGE =
            ResourceKey.create(Registries.DAMAGE_TYPE, PortableTurretMod.id("execute_damage"));

    // Keep the injected method distinct when GyTrinket is installed alongside this mod.
    public interface KillCredit {
        void portableTurret$creditExecution(Player owner);
    }

    private TurretKillAttribution() {}

    public static DamageSource deathSource(LivingEntity victim, DamageSource original) {
        return ExecuteDamage.deathSource(victim, original, (source, target) -> {
            Player owner = DamageAttributionWindow.get(target, source);
            if (owner != null) {
                return owner;
            }
            return source.is(TurretBullet.TURRET_SHOT) && source.getEntity() instanceof PortableTurret turret
                    ? turret.getOwner()
                    : null;
        });
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        DamageSource source = event.getSource();
        if (!event.getEntity().level().isClientSide && source.is(EXECUTE_DAMAGE)
                && source.getEntity() instanceof Player owner) {
            ((KillCredit) event.getEntity()).portableTurret$creditExecution(owner);
        }
    }

    @SubscribeEvent
    public static void onTargetLeaveLevel(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity target) {
            SecondaryDamageMerger.removeTarget(target.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SecondaryDamageMerger.clearAll();
    }
}
