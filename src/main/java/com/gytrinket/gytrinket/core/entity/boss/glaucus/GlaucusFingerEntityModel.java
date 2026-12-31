package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/**
 * Glaucus_finger 的标准 Minecraft 实体模型（由模型源码自动生成）
 * <p>
 * 请勿手动修改此文件！模型源码：
 * resources/assets/gytrinket/models/entity/glaucus_finger.java
 * 重新构建后此文件会自动重新生成。
 */
public class GlaucusFingerEntityModel extends EntityModel<GlaucusBossEntity> {

    public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(
            new ResourceLocation(com.gytrinket.gytrinket.gytrinket.MODID, "glaucus_finger"), "main");

    private final ModelPart root;

    public GlaucusFingerEntityModel(ModelPart root) {
        // 渲染类型由模型源码的 @render-type 决定
        super(RenderType::entityCutoutNoCull);
        this.root = root.getChild("root");
    }

    /** 根部件（渲染器可改写其 xRot/位置/缩放来做程序化动画） */
    public ModelPart getRootPart() {
        return this.root;
    }

    public static LayerDefinition createBodyLayer() {
            MeshDefinition meshdefinition = new MeshDefinition();
            PartDefinition partdefinition = meshdefinition.getRoot();
    
            PartDefinition root = partdefinition.addOrReplaceChild("root", CubeListBuilder.create(), PartPose.offset(0.0F, 14.0F, 0.0F));
    
            PartDefinition finger = root.addOrReplaceChild("finger", CubeListBuilder.create().texOffs(44, 0).addBox(-4.0F, -2.0F, -1.0F, 4.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(0, 0).addBox(-11.0F, -2.0F, -2.0F, 7.0F, 3.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(58, 0).addBox(-11.0F, -3.0F, -1.0F, 7.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(78, 0).addBox(-11.0F, 1.0F, -1.0F, 7.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(24, 0).addBox(-18.0F, -2.0F, -1.0F, 7.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(18, 8).addBox(-18.0F, -3.0F, 0.0F, 7.0F, 1.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(34, 8).addBox(-18.0F, 1.0F, 0.0F, 7.0F, 1.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(98, 0).addBox(-24.0F, -1.0F, -1.0F, 6.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(50, 8).addBox(-23.0F, -2.0F, 0.0F, 5.0F, 1.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(62, 8).addBox(-23.0F, 0.0F, 0.0F, 5.0F, 1.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(0, 8).addBox(-32.0F, -1.0F, 0.0F, 8.0F, 1.0F, 1.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            return LayerDefinition.create(meshdefinition, 128, 128);
        }

    @Override
    public void setupAnim(GlaucusBossEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        // 纯几何模型：姿态动画由渲染器按实体状态直接改写 ModelPart 完成
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer vertexConsumer, int packedLight, int packedOverlay, float red, float green, float blue, float alpha) {
        root.render(poseStack, vertexConsumer, packedLight, packedOverlay, red, green, blue, alpha);
    }
}
