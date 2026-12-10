package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrail;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/**
 * 蓝龙蛇形火焰弹（{@link GlaucusVenomSpitEntity}）渲染入口。
 * <p>
 * 主体体积由 {@link GlaucusVfxVolumetricRenderer} 统一绘制，此处负责向 {@link DroneBulletTrailManager} 注册拖尾。
 */
public class GlaucusVenomSpitRenderer extends EntityRenderer<GlaucusVenomSpitEntity> {

    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final DroneBulletTrail.DissipatingScale VENOM_SCALE =
            (entity, partialTicks) -> ((GlaucusVenomSpitEntity) entity).getRenderScale(partialTicks);

    public GlaucusVenomSpitRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    @Override
    public void render(GlaucusVenomSpitEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        DroneBulletTrailManager.registerTrail(entity, TrailType.GLAUCUS_VENOM_SPIT, VENOM_SCALE);
    }

    @Override
    public ResourceLocation getTextureLocation(GlaucusVenomSpitEntity entity) {
        return WHITE_TEX;
    }
}
