package com.gytrinket.gytrinket.core.entity.construct.swarm;

import com.gytrinket.gytrinket.core.entity.construct.ConstructAnimationMath;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructAnimRenderer;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructMesh;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.shared.client.ConstructDetail;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Vector3f;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;

/**
 * 蜂群构造体渲染器（标准 Minecraft 实体渲染，不依赖 GeckoLib）
 */
public class SwarmRenderer extends LivingEntityRenderer<SwarmConstructEntity, EntityModel<SwarmConstructEntity>> {
    private final ModelPart root;
    private final ConstructDetail<SwarmConstructEntity> detail;
    private static final ResourceLocation TEXTURE =
            new ResourceLocation("gytrinket", "textures/entity/swarm.png");

    public SwarmRenderer(EntityRendererProvider.Context context) {
        super(context, new SwarmEntityModel(context.bakeLayer(SwarmEntityModel.LAYER_LOCATION)), 0.0F);
        this.shadowRadius = 0.0F;
        root = ((SwarmEntityModel) model).getRootPart();
        detail = new SwarmDetail(model, root, context);
    }

    private static final class SwarmDetail extends ConstructDetail<SwarmConstructEntity> {
        private final ConstructMesh rigid;

        SwarmDetail(EntityModel<SwarmConstructEntity> full, ModelPart root, EntityRendererProvider.Context context) {
            super(full, root, null);
            rigid = ShaderModCompat.isShaderModLoaded() ? null : ConstructMesh.bake(
                    context.getResourceManager(), TEXTURE, root, this::includes, cube -> false, cube -> false);
        }

        @Override
        public void renderToBuffer(PoseStack pose, VertexConsumer buffer, int light, int overlay,
                                   float red, float green, float blue, float alpha) {
            if (rigid != null && alpha == 1.0F && buffer instanceof com.mojang.blaze3d.vertex.BufferBuilder) {
                rigid.render(pose.last(), buffer, 0, false, light, overlay, red, green, blue, alpha);
            } else {
                super.renderToBuffer(pose, buffer, light, overlay, red, green, blue, alpha);
            }
        }
    }

    @Override
    public void render(SwarmConstructEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float opacity = entity.getIdleOpacity(partialTicks);
        if (opacity <= 0.0F && !entity.isDeathAnimating()) return;
        this.model = detail.selectFormation(entity, entityRenderDispatcher.distanceToSqr(entity), 0.6F);
        if (entity.isDeathAnimating() || entity.isSpawnAnimating() || opacity < 1.0F) {
            poseStack.pushPose();
            float bodyYaw = Mth.rotLerp(partialTicks, entity.yBodyRotO, entity.yBodyRot);
            this.setupRotations(entity, poseStack, this.getBob(entity, partialTicks), bodyYaw, partialTicks);
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            this.scale(entity, poseStack, partialTicks);
            poseStack.translate(0.0F, -1.501F, 0.0F);

            if (entity.isDeathAnimating()) {
                ConstructAnimRenderer.renderShatterDeath(
                        entity, root, TEXTURE, null, false,
                        partialTicks, poseStack, bufferSource, packedLight);
            } else if (entity.isSpawnAnimating()) {
                ConstructAnimRenderer.renderMechanicalSpawn(
                        entity, root, ConstructAnimationMath.SpawnStyle.SWARM,
                        TEXTURE, null, false,
                        partialTicks, poseStack, bufferSource, packedLight);
            } else {
                ConstructAnimRenderer.renderArticulatedSpawnPass(model == detail ? detail.posedRoot() : root, TEXTURE, null, false,
                        opacity, 1.0F, 0.0F, entity.hurtTime > 0, poseStack, bufferSource, packedLight);
            }
            poseStack.popPose();
            return;
        }
        super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(SwarmConstructEntity entity) {
        return TEXTURE;
    }

    @Override
    protected void renderNameTag(SwarmConstructEntity entity, net.minecraft.network.chat.Component displayName,
                                 PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // 不渲染蜂群上方的名牌
    }

    @Override
    protected void setupRotations(SwarmConstructEntity entity, PoseStack poseStack, float ageInTicks,
                                  float rotationYaw, float partialTicks) {
        // 本版 LivingEntityRenderer 未自动应用 getScale，常规、淡隐及后坐路径共用一次缩放。
        float entityScale = entity.getScale();
        poseStack.scale(entityScale, entityScale, entityScale);
        poseStack.translate(0.0D, 0.1D, 0.0D);
        poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - rotationYaw));
        float pitch = net.minecraft.util.Mth.lerp(partialTicks, entity.getVisualPitchO(), entity.getVisualPitch());
        poseStack.mulPose(Vector3f.XP.rotationDegrees(-pitch));
    }

    @Override
    protected void scale(SwarmConstructEntity entity, PoseStack poseStack, float partialTickTime) {
        // 原 GeckoLib 渲染器 withScale(0.6)。
        poseStack.scale(0.6F, 0.6F, 0.6F);
    }

    @Override
    protected int getBlockLightLevel(SwarmConstructEntity entity, BlockPos pos) {
        return entity.getLevel().getBrightness(LightLayer.BLOCK, pos);
    }
}
