package com.gytrinket.gytrinket.client.effect.particle;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public class ShieldParticleTickEvent {

    /** 开发用：冻结粒子年龄，便于在固定姿态下截图观察 */
    public static boolean freezeAging = false;

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleTickEvent::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleTickEvent::unloadEffects);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (freezeAging) {
            return;
        }
        ShieldParticleTimerManager.getInstance().tick();
        ShieldParticleRenderManager.getInstance().tick();
    }

    private static void unloadEffects(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager.clear();
        com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.clear();
        com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager.clear();
        com.gytrinket.gytrinket.client.effect.WorldEffectRender.clear();
    }
}
