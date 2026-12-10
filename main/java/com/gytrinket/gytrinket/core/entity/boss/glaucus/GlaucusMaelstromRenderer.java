package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/**
 * 蓝龙追踪漩涡（{@link GlaucusMaelstromEntity}）实体渲染器占位壳。
 * <p>
 * 实际视觉已完全由 {@link GlaucusVfxVolumetricRenderer} 通过自定义 3D 体积光线步进着色器
 * {@code gytrinket_glaucus_maelstrom_vol} 统一渲染（对齐《新星漂移》{@code sGlaucusMaelstrom + sRailBlastBlue}
 * 的立体旋臂、深空暗环、双层钴蓝约束环与电紫洋红奇点核，并支持 Vanilla 与 Iris 像素级深度遮挡）。
 */
public class GlaucusMaelstromRenderer extends EntityRenderer<GlaucusMaelstromEntity> {

    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    public GlaucusMaelstromRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    @Override
    public void render(GlaucusMaelstromEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // 由 GlaucusVfxVolumetricRenderer 在 RenderLevelStageEvent 阶段统一进行 3D 体积渲染
    }

    @Override
    public ResourceLocation getTextureLocation(GlaucusMaelstromEntity entity) {
        return WHITE_TEX;
    }
}
