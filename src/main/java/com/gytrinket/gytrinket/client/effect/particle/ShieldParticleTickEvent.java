package com.gytrinket.gytrinket.client.effect.particle;

import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.bus.api.SubscribeEvent;

public class ShieldParticleTickEvent {

    /** 开发用：冻结粒子年龄，便于在固定姿态下截图观察 */
    public static boolean freezeAging = false;

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ShieldParticleTickEvent::onClientTick);
        NeoForge.EVENT_BUS.addListener(ShieldParticleTickEvent::leaveEntity);
        NeoForge.EVENT_BUS.addListener(ShieldParticleTickEvent::unload);
    }

    private static void leaveEntity(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof net.minecraft.world.entity.LivingEntity) {
            int id = event.getEntity().getId();
            ShieldParticleRenderManager.getInstance().forgetEntity(id);
            com.gytrinket.gytrinket.core.ghost_fuselage.GhostFuselageClientData.setStealthProgress(id, 0);
        }
    }

    private static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        ShieldParticleRenderEvent.clear();
        ShieldParticleRenderManager.getInstance().clear();
        com.gytrinket.gytrinket.core.ghost_fuselage.GhostFuselageClientData.clearAll();
        com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager.clear();
        com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.clear();
        com.gytrinket.gytrinket.client.effect.dronebeam.DroneBeamVisualManager.clear();
        com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper.clear();
        com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager.clear();
        com.gytrinket.gytrinket.core.attack_mode.electric_discharge.client.LightningRenderManager.clear();
        com.gytrinket.gytrinket.client.explosion.SimulatedExplosionFXRenderer.clear();
        com.gytrinket.gytrinket.client.attack_mode.charged_attack.ChargedSweepRenderer.clear();
        com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusVfxVolumetricRenderer.clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (freezeAging || net.minecraft.client.Minecraft.getInstance().isPaused()) {
            return;
        }
        ShieldParticleTimerManager.getInstance().tick();
        ShieldParticleRenderManager.getInstance().tick();
    }
}
