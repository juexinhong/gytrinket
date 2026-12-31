package com.gytrinket.portableturret.client.effects;

import com.gytrinket.portableturret.PortableTurretMod;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.io.IOException;

@EventBusSubscriber(modid = PortableTurretMod.MODID, value = Dist.CLIENT)
public final class CombatEffects {
    private static ShaderInstance bulletTrailShader;
    private static ShaderInstance explosionShader;

    private CombatEffects() {}

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(PortableTurretMod.MODID, "gytrinket_bullet_trail"),
                DefaultVertexFormat.POSITION_TEX_COLOR), shader -> bulletTrailShader = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(PortableTurretMod.MODID, "gytrinket_explosion_vol"),
                DefaultVertexFormat.POSITION_TEX), shader -> explosionShader = shader);
    }

    static ShaderInstance getBulletTrailShader() {
        return bulletTrailShader;
    }

    static ShaderInstance getExplosionShader() {
        return explosionShader;
    }

    @SubscribeEvent
    public static void renderTrails(RenderLevelStageEvent event) {
        DroneBulletTrailManager.onRenderLevelLast(event);
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            DroneBulletTrailManager.clear();
            SimulatedExplosionFXRenderer.clear();
            VolumetricDepthHelper.clear();
        }
    }
}
