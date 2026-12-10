package com.gytrinket.portableturret;

import com.gytrinket.portableturret.client.effects.TurretBulletRenderer;
import com.gytrinket.portableturret.client.effects.TurretMissileRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

@EventBusSubscriber(modid = PortableTurretMod.MODID, value = Dist.CLIENT)
public final class PortableTurretClient {
    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(PortableTurretMod.TURRET.get(), TurretRenderer::new);
        event.registerEntityRenderer(PortableTurretMod.BULLET.get(), TurretBulletRenderer::new);
        event.registerEntityRenderer(PortableTurretMod.MISSILE.get(), TurretMissileRenderer::new);
    }

    @SubscribeEvent
    public static void registerLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(TurretEntityModel.LAYER_LOCATION, TurretEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretWarMachineEntityModel.LAYER_LOCATION, TurretWarMachineEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretPointDefenseEntityModel.LAYER_LOCATION, TurretPointDefenseEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretMaxEntityModel.LAYER_LOCATION, TurretMaxEntityModel::createBodyLayer);
    }

    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            ProjectileScalePayload.removeClientScale(event.getEntity().getId());
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ProjectileScalePayload.clearClientScales();
    }
}
