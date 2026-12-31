package com.gytrinket.portableturret.client.effects;

import com.gytrinket.portableturret.TurretBullet;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

public final class TurretBulletRenderer extends EntityRenderer<TurretBullet> {

    public TurretBulletRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(TurretBullet bullet, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int light) {
        DroneBulletTrailManager.registerTrail(bullet, TrailType.TURRET_BULLET);
    }

    @Override
    public ResourceLocation getTextureLocation(TurretBullet bullet) {
        return ResourceLocation.withDefaultNamespace("textures/item/iron_nugget.png");
    }
}
