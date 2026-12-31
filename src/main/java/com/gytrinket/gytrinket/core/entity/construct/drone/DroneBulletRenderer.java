package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * 无人机子弹渲染器 - 仅渲染轨迹，不渲染模型
 */
public class DroneBulletRenderer extends EntityRenderer<DroneBullet> {

    public DroneBulletRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    // 自发光拖尾不使用方块光和天空光，避免逐弹查询光照引擎。
    @Override
    protected int getBlockLightLevel(DroneBullet entity, BlockPos pos) {
        return 15;
    }

    @Override
    protected int getSkyLightLevel(DroneBullet entity, BlockPos pos) {
        return 15;
    }

    @Override
    public void render(DroneBullet entity, float entityYaw, float partialTicks, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        DroneBulletTrailManager.registerTrail(entity, entity.getOwner() instanceof TurretConstructEntity
                ? TrailType.TURRET_BULLET : TrailType.DRONE_BULLET);
    }

    @Override
    public ResourceLocation getTextureLocation(DroneBullet entity) {
        return ResourceLocation.withDefaultNamespace("textures/entity/drone_bullet.png");
    }
}
