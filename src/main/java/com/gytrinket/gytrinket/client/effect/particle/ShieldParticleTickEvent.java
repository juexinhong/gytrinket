package com.gytrinket.gytrinket.client.effect.particle;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import com.gytrinket.gytrinket.core.ghost_fuselage.GhostFuselageClientData;
import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.gytrinket.gytrinket.client.attack_mode.charged_attack.ChargedSweepRenderer;
import com.gytrinket.gytrinket.client.explosion.SimulatedExplosionFXRenderer;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.client.LightningRenderManager;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public class ShieldParticleTickEvent {

    /** 开发用：冻结粒子年龄，便于在固定姿态下截图观察 */
    public static boolean freezeAging = false;

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleTickEvent::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleTickEvent::leaveEntity);
        MinecraftForge.EVENT_BUS.addListener(ShieldParticleTickEvent::unload);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (freezeAging || Minecraft.getInstance().isPaused()) {
            return;
        }
        ShieldParticleTimerManager.getInstance().tick();
        ShieldParticleRenderManager.getInstance().tick();
    }
    private static void leaveEntity(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity living) {
            ShieldParticleRenderManager.getInstance().forgetEntity(living.getId());
            GhostFuselageClientData.setStealthProgress(living.getId(), 0);
        }
    }

    private static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        ShieldParticleRenderManager.getInstance().clear();
        GhostFuselageClientData.clearAll();
        EnergyWaveVisualManager.clear();
        com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.clear();
        com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager.clear();
        com.gytrinket.gytrinket.client.effect.WorldEffectRender.clear();
        LightningRenderManager.clear();
        SimulatedExplosionFXRenderer.clear();
        ChargedSweepRenderer.clear();
    }
}
