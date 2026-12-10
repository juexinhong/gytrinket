package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/**
 * 蓝龙半追踪飞镖（{@link GlaucusProjectileEntity}）渲染入口。
 * <p>
 * 弹体本身已由 {@link GlaucusVfxVolumetricRenderer} 通过自定义 3D 体积着色器
 * {@code gytrinket_glaucus_projectile_vol} 渲染（对齐《新星漂移》{@code sGlaucusProjectile}），
 * 此处仅负责向 {@link DroneBulletTrailManager} 注册对应色系的全视角能量光带。
 */
public class GlaucusProjectileRenderer extends EntityRenderer<GlaucusProjectileEntity> {

    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    public GlaucusProjectileRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    @Override
    public void render(GlaucusProjectileEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        DroneBulletTrailManager.registerTrail(entity, TrailType.GLAUCUS_BARRAGE_DART);
    }

    @Override
    public ResourceLocation getTextureLocation(GlaucusProjectileEntity entity) {
        return WHITE_TEX;
    }
}
