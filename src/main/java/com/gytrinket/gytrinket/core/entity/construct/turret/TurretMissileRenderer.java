package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * 战争机器追踪导弹渲染器
 * <p>
 * 复用体积炽热能量拖尾（{@link DroneBulletTrailManager}）呈现清晰醒目的弧线导弹轨迹。
 */
public class TurretMissileRenderer extends EntityRenderer<TurretMissileEntity> {

    public TurretMissileRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(TurretMissileEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        DroneBulletTrailManager.registerTrail(entity, TrailType.TURRET_MISSILE);
    }

    @Override
    protected int getBlockLightLevel(TurretMissileEntity entity, BlockPos blockPos) {
        return 15;
    }

    @Override
    public ResourceLocation getTextureLocation(TurretMissileEntity entity) {
        return ResourceLocation.withDefaultNamespace("textures/entity/explosive_projectile.png");
    }
}
