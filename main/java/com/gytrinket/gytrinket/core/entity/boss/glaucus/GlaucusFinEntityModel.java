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
 * Glaucus_fin 的标准 Minecraft 实体模型（由模型源码自动生成）
 * <p>
 * 请勿手动修改此文件！模型源码：
 * resources/assets/gytrinket/models/entity/glaucus_fin.java
 * 重新构建后此文件会自动重新生成。
 */
public class GlaucusFinEntityModel extends EntityModel<GlaucusBossEntity> {

    public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(
            new ResourceLocation(com.gytrinket.gytrinket.gytrinket.MODID, "glaucus_fin"), "main");

    private final ModelPart root;

    public GlaucusFinEntityModel(ModelPart root) {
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
    
            PartDefinition fin_palm = root.addOrReplaceChild("fin_palm", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition fin_core = fin_palm.addOrReplaceChild("fin_core", CubeListBuilder.create().texOffs(0, 0).addBox(-5.0F, -1.0F, -5.0F, 10.0F, 2.0F, 10.0F, new CubeDeformation(0.0F))
            .texOffs(40, 0).addBox(-3.0F, -3.0F, -3.0F, 6.0F, 6.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(156, 22).addBox(-2.0F, -5.0F, -2.0F, 4.0F, 1.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(188, 22).addBox(-2.0F, 4.0F, -2.0F, 4.0F, 1.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition core_dome_b1_r1 = fin_core.addOrReplaceChild("core_dome_b1_r1", CubeListBuilder.create().texOffs(172, 22).addBox(-2.0F, 3.0F, -2.0F, 4.0F, 1.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(140, 22).addBox(-2.0F, -4.0F, -2.0F, 4.0F, 1.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(92, 0).addBox(-3.0F, -2.0F, -3.0F, 6.0F, 4.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition fin_rings = fin_palm.addOrReplaceChild("fin_rings", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition ring_s0 = fin_rings.addOrReplaceChild("ring_s0", CubeListBuilder.create().texOffs(30, 12).addBox(-6.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(64, 0).addBox(-7.0F, -3.0F, -3.0F, 1.0F, 6.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(212, 0).addBox(-8.0F, -2.0F, -3.0F, 1.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(116, 0).addBox(-10.0F, -2.0F, -3.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(0, 29).addBox(-11.0F, -1.0F, -1.0F, 1.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s0_out_dn_r1 = ring_s0.addOrReplaceChild("s0_out_dn_r1", CubeListBuilder.create().texOffs(146, 12).addBox(0.0F, 0.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition s0_out_up_r1 = ring_s0.addOrReplaceChild("s0_out_up_r1", CubeListBuilder.create().texOffs(130, 12).addBox(0.0F, -1.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, -2.0F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
            PartDefinition ring_s90 = fin_rings.addOrReplaceChild("ring_s90", CubeListBuilder.create().texOffs(232, 22).addBox(-2.0F, -2.0F, -6.0F, 4.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(80, 22).addBox(-3.0F, -3.0F, -7.0F, 6.0F, 6.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(204, 22).addBox(-3.0F, -2.0F, -8.0F, 6.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(108, 22).addBox(-3.0F, -2.0F, -10.0F, 6.0F, 4.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(76, 29).addBox(-1.0F, -1.0F, -11.0F, 2.0F, 2.0F, 1.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s90_out_dn_r1 = ring_s90.addOrReplaceChild("s90_out_dn_r1", CubeListBuilder.create().texOffs(28, 29).addBox(-3.0F, 0.0F, 0.0F, 6.0F, 1.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 2.0F, -10.0F, -0.3142F, 0.0F, 0.0F));
    
            PartDefinition s90_out_up_r1 = ring_s90.addOrReplaceChild("s90_out_up_r1", CubeListBuilder.create().texOffs(12, 29).addBox(-3.0F, -1.0F, 0.0F, 6.0F, 1.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -2.0F, -10.0F, 0.3142F, 0.0F, 0.0F));
    
            PartDefinition ring_s180 = fin_rings.addOrReplaceChild("ring_s180", CubeListBuilder.create().texOffs(40, 12).addBox(5.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(78, 0).addBox(6.0F, -3.0F, -3.0F, 1.0F, 6.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(226, 0).addBox(7.0F, -2.0F, -3.0F, 1.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(132, 0).addBox(8.0F, -2.0F, -3.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(6, 29).addBox(10.0F, -1.0F, -1.0F, 1.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s180_out_dn_r1 = ring_s180.addOrReplaceChild("s180_out_dn_r1", CubeListBuilder.create().texOffs(178, 12).addBox(-2.0F, 0.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(10.0F, 2.0F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
            PartDefinition s180_out_up_r1 = ring_s180.addOrReplaceChild("s180_out_up_r1", CubeListBuilder.create().texOffs(162, 12).addBox(-2.0F, -1.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(10.0F, -2.0F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition ring_s270 = fin_rings.addOrReplaceChild("ring_s270", CubeListBuilder.create().texOffs(242, 22).addBox(-2.0F, -2.0F, 5.0F, 4.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(94, 22).addBox(-3.0F, -3.0F, 6.0F, 6.0F, 6.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(218, 22).addBox(-3.0F, -2.0F, 7.0F, 6.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(124, 22).addBox(-3.0F, -2.0F, 8.0F, 6.0F, 4.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(82, 29).addBox(-1.0F, -1.0F, 10.0F, 2.0F, 2.0F, 1.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s270_out_dn_r1 = ring_s270.addOrReplaceChild("s270_out_dn_r1", CubeListBuilder.create().texOffs(60, 29).addBox(-3.0F, 0.0F, -2.0F, 6.0F, 1.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 2.0F, 10.0F, 0.3142F, 0.0F, 0.0F));
    
            PartDefinition s270_out_up_r1 = ring_s270.addOrReplaceChild("s270_out_up_r1", CubeListBuilder.create().texOffs(44, 29).addBox(-3.0F, -1.0F, -2.0F, 6.0F, 1.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -2.0F, 10.0F, -0.3142F, 0.0F, 0.0F));
    
            PartDefinition ring_s45 = fin_rings.addOrReplaceChild("ring_s45", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s45_out_mid_r1 = ring_s45.addOrReplaceChild("s45_out_mid_r1", CubeListBuilder.create().texOffs(148, 0).addBox(-10.0F, -2.0F, -3.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(60, 12).addBox(-8.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(240, 0).addBox(-7.0F, -3.0F, -2.0F, 1.0F, 6.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(50, 12).addBox(-6.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition ring_s45_bevel = ring_s45.addOrReplaceChild("ring_s45_bevel", CubeListBuilder.create(), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition s45_out_dn_r1 = ring_s45_bevel.addOrReplaceChild("s45_out_dn_r1", CubeListBuilder.create().texOffs(210, 12).addBox(0.0F, 0.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition s45_out_up_r1 = ring_s45_bevel.addOrReplaceChild("s45_out_up_r1", CubeListBuilder.create().texOffs(194, 12).addBox(0.0F, -1.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, -2.0F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
            PartDefinition ring_s315 = fin_rings.addOrReplaceChild("ring_s315", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s315_out_mid_r1 = ring_s315.addOrReplaceChild("s315_out_mid_r1", CubeListBuilder.create().texOffs(164, 0).addBox(-10.0F, -2.0F, -3.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(80, 12).addBox(-8.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(0, 12).addBox(-7.0F, -3.0F, -2.0F, 1.0F, 6.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(70, 12).addBox(-6.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition ring_s315_bevel = ring_s315.addOrReplaceChild("ring_s315_bevel", CubeListBuilder.create(), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition s315_out_dn_r1 = ring_s315_bevel.addOrReplaceChild("s315_out_dn_r1", CubeListBuilder.create().texOffs(0, 22).addBox(0.0F, 0.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition s315_out_up_r1 = ring_s315_bevel.addOrReplaceChild("s315_out_up_r1", CubeListBuilder.create().texOffs(226, 12).addBox(0.0F, -1.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, -2.0F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
            PartDefinition ring_s135 = fin_rings.addOrReplaceChild("ring_s135", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s135_out_mid_r1 = ring_s135.addOrReplaceChild("s135_out_mid_r1", CubeListBuilder.create().texOffs(180, 0).addBox(-10.0F, -2.0F, -3.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(100, 12).addBox(-8.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(10, 12).addBox(-7.0F, -3.0F, -2.0F, 1.0F, 6.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(90, 12).addBox(-6.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, -2.3562F, 0.0F));
    
            PartDefinition ring_s135_bevel = ring_s135.addOrReplaceChild("ring_s135_bevel", CubeListBuilder.create(), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, -2.3562F, 0.0F));
    
            PartDefinition s135_out_dn_r1 = ring_s135_bevel.addOrReplaceChild("s135_out_dn_r1", CubeListBuilder.create().texOffs(32, 22).addBox(0.0F, 0.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition s135_out_up_r1 = ring_s135_bevel.addOrReplaceChild("s135_out_up_r1", CubeListBuilder.create().texOffs(16, 22).addBox(0.0F, -1.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, -2.0F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
            PartDefinition ring_s225 = fin_rings.addOrReplaceChild("ring_s225", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition s225_out_mid_r1 = ring_s225.addOrReplaceChild("s225_out_mid_r1", CubeListBuilder.create().texOffs(196, 0).addBox(-10.0F, -2.0F, -3.0F, 2.0F, 4.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(120, 12).addBox(-8.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(20, 12).addBox(-7.0F, -3.0F, -2.0F, 1.0F, 6.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(110, 12).addBox(-6.0F, -2.0F, -2.0F, 1.0F, 4.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, 2.3562F, 0.0F));
    
            PartDefinition ring_s225_bevel = ring_s225.addOrReplaceChild("ring_s225_bevel", CubeListBuilder.create(), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, 2.3562F, 0.0F));
    
            PartDefinition s225_out_dn_r1 = ring_s225_bevel.addOrReplaceChild("s225_out_dn_r1", CubeListBuilder.create().texOffs(64, 22).addBox(0.0F, 0.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition s225_out_up_r1 = ring_s225_bevel.addOrReplaceChild("s225_out_up_r1", CubeListBuilder.create().texOffs(48, 22).addBox(0.0F, -1.0F, -3.0F, 2.0F, 1.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-10.0F, -2.0F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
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
