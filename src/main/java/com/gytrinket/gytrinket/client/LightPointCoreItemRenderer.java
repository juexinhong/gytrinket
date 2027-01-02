package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.client.model.LightPointCoreBlockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Vector3f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class LightPointCoreItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final float HAND_SCALE = 0.3F;
    private static LightPointCoreItemRenderer instance;

    private LightPointCoreItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(),
                Minecraft.getInstance().getEntityModels());
    }

    public static LightPointCoreItemRenderer getRenderer() {
        if (instance == null) {
            instance = new LightPointCoreItemRenderer();
        }
        return instance;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemTransforms.TransformType displayContext, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        if (displayContext == ItemTransforms.TransformType.GUI) {
            // 让最近的玻璃竖边避开金芯，并给上方留出护角的空间。
            poseStack.mulPose(Vector3f.XP.rotationDegrees(22.5F));
            poseStack.mulPose(Vector3f.YP.rotationDegrees(25.0F));
            poseStack.scale(0.65F, 0.65F, 0.65F);
        } else if (displayContext == ItemTransforms.TransformType.GROUND) {
            poseStack.translate(0.0F, 0.13F, 0.0F);
            poseStack.scale(0.5F, 0.5F, 0.5F);
        } else if (displayContext.firstPerson()) {
            // 上移并稍微远离镜头，露出底座。
            poseStack.translate(0.0F, 0.27F, -0.09F);
            poseStack.scale(HAND_SCALE, HAND_SCALE, HAND_SCALE);
        } else if (displayContext == ItemTransforms.TransformType.THIRD_PERSON_RIGHT_HAND
                || displayContext == ItemTransforms.TransformType.THIRD_PERSON_LEFT_HAND) {
            poseStack.scale(HAND_SCALE, HAND_SCALE, HAND_SCALE);
            poseStack.translate(0.0F, 0.55F, 0.0F);
        }
        poseStack.translate(-0.5F, -0.5F, -0.5F);

        Minecraft mc = Minecraft.getInstance();
        LightPointCoreBlockModel.renderItem(poseStack, bufferSource, packedLight, packedOverlay,
                mc.level, mc.getFrameTime());
        poseStack.popPose();

        // 手持与物品栏的批次可能延后提交，先写入底座与金芯的深度，再绘制透明舱。
        if (bufferSource instanceof MultiBufferSource.BufferSource batch) {
            batch.endBatch(Sheets.cutoutBlockSheet());
            batch.endBatch(Sheets.translucentCullBlockSheet());
        }
    }
}
