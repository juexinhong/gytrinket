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
 * Glaucus_head 的标准 Minecraft 实体模型（由模型源码自动生成）
 * <p>
 * 请勿手动修改此文件！模型源码：
 * resources/assets/gytrinket/models/entity/glaucus_head.java
 * 重新构建后此文件会自动重新生成。
 */
public class GlaucusHeadEntityModel extends EntityModel<GlaucusBossEntity> {

    public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(
            new ResourceLocation(com.gytrinket.gytrinket.gytrinket.MODID, "glaucus_head"), "main");

    private final ModelPart root;

    public GlaucusHeadEntityModel(ModelPart root) {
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
    
            PartDefinition head = root.addOrReplaceChild("head", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition head_core = head.addOrReplaceChild("head_core", CubeListBuilder.create().texOffs(0, 0).addBox(-4.0F, -3.0F, -6.0F, 8.0F, 6.0F, 7.0F, new CubeDeformation(0.0F))
            .texOffs(148, 30).addBox(-3.0F, -2.0F, 1.0F, 6.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(112, 35).addBox(-2.0F, -1.0F, 2.0F, 4.0F, 2.0F, 1.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition head_eye = head.addOrReplaceChild("head_eye", CubeListBuilder.create().texOffs(194, 13).addBox(-4.0F, -3.0F, 2.0F, 8.0F, 6.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(96, 35).addBox(-3.0F, -4.0F, 1.0F, 6.0F, 1.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(150, 0).addBox(-3.0F, -3.0F, -3.0F, 6.0F, 6.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(132, 30).addBox(-2.0F, -4.0F, -3.0F, 4.0F, 1.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, -10.0F));
    
            PartDefinition cube_r1 = head_eye.addOrReplaceChild("cube_r1", CubeListBuilder.create().texOffs(127, 36).addBox(-3.0F, -4.0F, -1.0F, 4.0F, 4.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(1.5F, 2.0F, -3.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition eye_bezel_side_L_r1 = head_eye.addOrReplaceChild("eye_bezel_side_L_r1", CubeListBuilder.create().texOffs(38, 13).addBox(-1.0F, -2.0F, 0.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, 0.0F, -3.0F, 0.0F, -0.2443F, 0.0F));
    
            PartDefinition eye_bezel_side_R_r1 = head_eye.addOrReplaceChild("eye_bezel_side_R_r1", CubeListBuilder.create().texOffs(22, 13).addBox(-1.0F, -2.0F, 0.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, 0.0F, -3.0F, 0.0F, 0.2443F, 0.0F));
    
            PartDefinition eye_bezel_bot_r1 = head_eye.addOrReplaceChild("eye_bezel_bot_r1", CubeListBuilder.create().texOffs(0, 23).addBox(-3.0F, 0.0F, 0.0F, 6.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 3.0F, -3.0F, -0.1745F, 0.0F, 0.0F));
    
            PartDefinition head_carapace = head.addOrReplaceChild("head_carapace", CubeListBuilder.create(), PartPose.offset(0.0F, -4.0F, -2.0F));
    
            PartDefinition head_sh_dn_L_r1 = head_carapace.addOrReplaceChild("head_sh_dn_L_r1", CubeListBuilder.create().texOffs(0, 13).addBox(-1.0F, -2.0F, 0.0F, 4.0F, 3.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, 9.0F, -4.0F, -0.1396F, -0.2793F, -0.4189F));
    
            PartDefinition head_sh_dn_R_r1 = head_carapace.addOrReplaceChild("head_sh_dn_R_r1", CubeListBuilder.create().texOffs(216, 0).addBox(-3.0F, -2.0F, 0.0F, 4.0F, 3.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, 9.0F, -4.0F, -0.1396F, 0.2793F, 0.4189F));
    
            PartDefinition head_ventral_keel_r1 = head_carapace.addOrReplaceChild("head_ventral_keel_r1", CubeListBuilder.create().texOffs(172, 13).addBox(-2.0F, 3.0F, 1.0F, 4.0F, 1.0F, 7.0F, new CubeDeformation(0.0F))
            .texOffs(64, 0).addBox(-4.0F, 0.0F, 0.0F, 8.0F, 3.0F, 9.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 7.0F, -5.0F, -0.1396F, 0.0F, 0.0F));
    
            PartDefinition head_sh_trim_L_r1 = head_carapace.addOrReplaceChild("head_sh_trim_L_r1", CubeListBuilder.create().texOffs(112, 23).addBox(0.0F, -2.0F, 1.0F, 3.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(194, 0).addBox(-1.0F, -1.0F, 0.0F, 4.0F, 3.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, -1.0F, -4.0F, 0.1396F, -0.2793F, 0.4189F));
    
            PartDefinition head_sh_trim_R_r1 = head_carapace.addOrReplaceChild("head_sh_trim_R_r1", CubeListBuilder.create().texOffs(96, 23).addBox(-3.0F, -2.0F, 1.0F, 3.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(172, 0).addBox(-3.0F, -1.0F, 0.0F, 4.0F, 3.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, -1.0F, -4.0F, 0.1396F, 0.2793F, -0.4189F));
    
            PartDefinition head_dorsal_lip_r1 = head_carapace.addOrReplaceChild("head_dorsal_lip_r1", CubeListBuilder.create().texOffs(0, 35).addBox(-3.0F, -2.0F, 0.0F, 6.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 3.0F, 0.1745F, 0.0F, 0.0F));
    
            PartDefinition head_dorsal_crest_r1 = head_carapace.addOrReplaceChild("head_dorsal_crest_r1", CubeListBuilder.create().texOffs(150, 13).addBox(-2.0F, -4.0F, 1.0F, 4.0F, 1.0F, 7.0F, new CubeDeformation(0.0F))
            .texOffs(30, 0).addBox(-4.0F, -3.0F, 0.0F, 8.0F, 3.0F, 9.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 1.0F, -5.0F, 0.1396F, 0.0F, 0.0F));
    
            PartDefinition cheek_R = head.addOrReplaceChild("cheek_R", CubeListBuilder.create().texOffs(54, 13).addBox(-9.0F, -2.0F, -3.0F, 8.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(192, 23).addBox(-9.0F, -4.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(214, 23).addBox(-9.0F, 2.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(78, 13).addBox(-17.0F, -2.0F, -3.0F, 8.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(162, 30).addBox(-16.0F, -3.0F, -2.0F, 7.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(182, 30).addBox(-16.0F, 2.0F, -2.0F, 7.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(128, 23).addBox(-21.0F, -2.0F, -3.0F, 4.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(80, 35).addBox(-23.0F, -1.0F, -3.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(24, 23).addBox(-17.0F, -2.0F, 1.0F, 16.0F, 4.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(98, 0).addBox(-9.0F, -3.0F, 3.0F, 8.0F, 6.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(0, 30).addBox(-9.0F, -4.0F, 3.0F, 7.0F, 1.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(22, 30).addBox(-9.0F, 3.0F, 3.0F, 7.0F, 1.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(214, 13).addBox(-15.0F, -2.0F, 3.0F, 6.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(16, 35).addBox(-14.0F, -3.0F, 3.0F, 5.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(32, 35).addBox(-14.0F, 2.0F, 3.0F, 5.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(168, 23).addBox(-18.0F, -2.0F, 3.0F, 3.0F, 3.0F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, 0.0F, -10.0F, 0.0F, 0.8727F, -0.1571F));
    
            PartDefinition cheek_L = head.addOrReplaceChild("cheek_L", CubeListBuilder.create().texOffs(102, 13).addBox(1.0F, -2.0F, -3.0F, 8.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(44, 30).addBox(1.0F, -4.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(66, 30).addBox(1.0F, 2.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(126, 13).addBox(9.0F, -2.0F, -3.0F, 8.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(202, 30).addBox(9.0F, -3.0F, -2.0F, 7.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(222, 30).addBox(9.0F, 2.0F, -2.0F, 7.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(142, 23).addBox(17.0F, -2.0F, -3.0F, 4.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(88, 35).addBox(21.0F, -1.0F, -3.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(60, 23).addBox(1.0F, -2.0F, 1.0F, 16.0F, 4.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(124, 0).addBox(1.0F, -3.0F, 3.0F, 8.0F, 6.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(88, 30).addBox(2.0F, -4.0F, 3.0F, 7.0F, 1.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(110, 30).addBox(2.0F, 3.0F, 3.0F, 7.0F, 1.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(234, 13).addBox(9.0F, -2.0F, 3.0F, 6.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(48, 35).addBox(9.0F, -3.0F, 3.0F, 5.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(64, 35).addBox(9.0F, 2.0F, 3.0F, 5.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(180, 23).addBox(15.0F, -2.0F, 3.0F, 3.0F, 3.0F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, 0.0F, -10.0F, 0.0F, -0.8727F, 0.1571F));
    
            return LayerDefinition.create(meshdefinition, 256, 128);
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
