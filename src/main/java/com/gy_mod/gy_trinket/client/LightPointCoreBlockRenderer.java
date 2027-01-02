package com.gy_mod.gy_trinket.client;

import com.gy_mod.gy_trinket.blocks.LightPointCoreBlockEntity;
import com.gy_mod.gy_trinket.client.model.LightPointCoreBlockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

public class LightPointCoreBlockRenderer implements BlockEntityRenderer<LightPointCoreBlockEntity> {
    public LightPointCoreBlockRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(LightPointCoreBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        LightPointCoreBlockModel.render(poseStack, bufferSource, packedLight, packedOverlay,
                blockEntity.getLevel(), partialTick);
    }
}
