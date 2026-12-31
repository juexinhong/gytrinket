// @package com.gytrinket.gytrinket.core.entity.boss.glaucus
// @class GlaucusSegmentEntityModel
// @entity com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossEntity
// @render-type cutout
// Made with Blockbench 5.1.4
// Exported for Minecraft version 1.17 or later with Mojang mappings
// Paste this class into your mod and generate all required imports


public class glaucus_segment<T extends GlaucusSegmentModel> extends EntityModel<T> {
	// This layer location should be baked with EntityRendererProvider.Context in the entity renderer and passed into this model's constructor
	public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(new ResourceLocation("modid", "glaucus_segment"), "main");
	private final ModelPart root;
	private final ModelPart segment;
	private final ModelPart inner_core;
	private final ModelPart prow_armor;
	private final ModelPart dorsal_carapace;
	private final ModelPart ventral_carapace;
	private final ModelPart wing_R;
	private final ModelPart wing_L;

	public glaucus_segment(ModelPart root) {
		this.root = root.getChild("root");
		this.segment = this.root.getChild("segment");
		this.inner_core = this.segment.getChild("inner_core");
		this.prow_armor = this.segment.getChild("prow_armor");
		this.dorsal_carapace = this.segment.getChild("dorsal_carapace");
		this.ventral_carapace = this.segment.getChild("ventral_carapace");
		this.wing_R = this.segment.getChild("wing_R");
		this.wing_L = this.segment.getChild("wing_L");
	}

	public static LayerDefinition createBodyLayer() {
		MeshDefinition meshdefinition = new MeshDefinition();
		PartDefinition partdefinition = meshdefinition.getRoot();

		PartDefinition root = partdefinition.addOrReplaceChild("root", CubeListBuilder.create(), PartPose.offset(0.0F, 14.0F, 0.0F));

		PartDefinition segment = root.addOrReplaceChild("segment", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));

		PartDefinition inner_core = segment.addOrReplaceChild("inner_core", CubeListBuilder.create().texOffs(0, 0).addBox(-5.0F, -4.0F, -8.0F, 10.0F, 8.0F, 9.0F, new CubeDeformation(0.0F))
		.texOffs(56, 27).addBox(-4.0F, -3.0F, 1.0F, 8.0F, 6.0F, 1.0F, new CubeDeformation(0.0F))
		.texOffs(64, 41).addBox(-2.0F, -2.0F, 2.0F, 4.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
		.texOffs(84, 41).addBox(-5.0F, -2.0F, 2.0F, 2.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
		.texOffs(90, 41).addBox(3.0F, -2.0F, 2.0F, 2.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
		.texOffs(216, 41).addBox(-3.0F, -4.0F, 1.0F, 6.0F, 1.0F, 2.0F, new CubeDeformation(0.0F))
		.texOffs(232, 41).addBox(-3.0F, 3.0F, 1.0F, 6.0F, 1.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));

		PartDefinition prow_armor = segment.addOrReplaceChild("prow_armor", CubeListBuilder.create().texOffs(0, 17).addBox(-3.0F, -3.0F, -3.0F, 6.0F, 6.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(74, 41).addBox(-2.0F, -2.0F, -4.0F, 4.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
		.texOffs(20, 17).addBox(-7.0F, -3.0F, 1.0F, 2.0F, 6.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(32, 17).addBox(5.0F, -3.0F, 1.0F, 2.0F, 6.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(140, 35).addBox(-8.0F, -2.0F, 2.0F, 2.0F, 4.0F, 2.0F, new CubeDeformation(0.0F))
		.texOffs(148, 35).addBox(6.0F, -2.0F, 2.0F, 2.0F, 4.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, -9.0F));

		PartDefinition prow_cheek_dn_L_r1 = prow_armor.addOrReplaceChild("prow_cheek_dn_L_r1", CubeListBuilder.create().texOffs(72, 35).addBox(0.0F, 0.0F, 0.0F, 4.0F, 2.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, 2.0F, -2.0F, -0.2793F, -0.6981F, -0.2443F));

		PartDefinition prow_cheek_dn_R_r1 = prow_armor.addOrReplaceChild("prow_cheek_dn_R_r1", CubeListBuilder.create().texOffs(56, 35).addBox(-4.0F, 0.0F, 0.0F, 4.0F, 2.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, 2.0F, -2.0F, -0.2793F, 0.6981F, 0.2443F));

		PartDefinition prow_cheek_up_L_r1 = prow_armor.addOrReplaceChild("prow_cheek_up_L_r1", CubeListBuilder.create().texOffs(40, 35).addBox(0.0F, -2.0F, 0.0F, 4.0F, 2.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, -2.0F, -2.0F, 0.2793F, -0.6981F, 0.2443F));

		PartDefinition prow_cheek_up_R_r1 = prow_armor.addOrReplaceChild("prow_cheek_up_R_r1", CubeListBuilder.create().texOffs(24, 35).addBox(-4.0F, -2.0F, 0.0F, 4.0F, 2.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, -2.0F, -2.0F, 0.2793F, 0.6981F, -0.2443F));

		PartDefinition prow_cheek_mid_L_r1 = prow_armor.addOrReplaceChild("prow_cheek_mid_L_r1", CubeListBuilder.create().texOffs(38, 27).addBox(0.0F, -2.0F, 0.0F, 5.0F, 4.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.0F, 0.0F, -3.0F, 0.0F, -0.733F, 0.0F));

		PartDefinition prow_cheek_mid_R_r1 = prow_armor.addOrReplaceChild("prow_cheek_mid_R_r1", CubeListBuilder.create().texOffs(20, 27).addBox(-5.0F, -2.0F, 0.0F, 5.0F, 4.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.0F, 0.0F, -3.0F, 0.0F, 0.733F, 0.0F));

		PartDefinition prow_glacis_bot_r1 = prow_armor.addOrReplaceChild("prow_glacis_bot_r1", CubeListBuilder.create().texOffs(68, 17).addBox(-3.0F, 0.0F, 0.0F, 6.0F, 2.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 3.0F, -2.0F, -0.3142F, 0.0F, 0.0F));

		PartDefinition prow_glacis_top_r1 = prow_armor.addOrReplaceChild("prow_glacis_top_r1", CubeListBuilder.create().texOffs(44, 17).addBox(-3.0F, -2.0F, 0.0F, 6.0F, 2.0F, 6.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -3.0F, -2.0F, 0.3142F, 0.0F, 0.0F));

		PartDefinition dorsal_carapace = segment.addOrReplaceChild("dorsal_carapace", CubeListBuilder.create(), PartPose.offset(0.0F, -5.0F, -2.0F));

		PartDefinition dorsal_sh_trim_L_r1 = dorsal_carapace.addOrReplaceChild("dorsal_sh_trim_L_r1", CubeListBuilder.create().texOffs(92, 27).addBox(0.0F, -2.0F, 1.0F, 3.0F, 1.0F, 6.0F, new CubeDeformation(0.0F))
		.texOffs(182, 0).addBox(-1.0F, -1.0F, 0.0F, 4.0F, 3.0F, 8.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, -1.0F, -3.0F, 0.1222F, -0.2443F, 0.4189F));

		PartDefinition dorsal_sh_trim_R_r1 = dorsal_carapace.addOrReplaceChild("dorsal_sh_trim_R_r1", CubeListBuilder.create().texOffs(74, 27).addBox(-3.0F, -2.0F, 1.0F, 3.0F, 1.0F, 6.0F, new CubeDeformation(0.0F))
		.texOffs(158, 0).addBox(-3.0F, -1.0F, 0.0F, 4.0F, 3.0F, 8.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, -1.0F, -3.0F, 0.1222F, 0.2443F, -0.4189F));

		PartDefinition dorsal_rear_lip_r1 = dorsal_carapace.addOrReplaceChild("dorsal_rear_lip_r1", CubeListBuilder.create().texOffs(168, 41).addBox(-3.0F, -2.0F, 0.0F, 6.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 4.0F, 0.1745F, 0.0F, 0.0F));

		PartDefinition dorsal_crest_mid_r1 = dorsal_carapace.addOrReplaceChild("dorsal_crest_mid_r1", CubeListBuilder.create().texOffs(140, 17).addBox(-2.0F, -4.0F, 1.0F, 4.0F, 1.0F, 7.0F, new CubeDeformation(0.0F))
		.texOffs(38, 0).addBox(-4.0F, -3.0F, 0.0F, 8.0F, 3.0F, 9.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 1.0F, -4.0F, 0.1047F, 0.0F, 0.0F));

		PartDefinition ventral_carapace = segment.addOrReplaceChild("ventral_carapace", CubeListBuilder.create(), PartPose.offset(0.0F, 5.0F, -2.0F));

		PartDefinition ventral_shoulder_L_r1 = ventral_carapace.addOrReplaceChild("ventral_shoulder_L_r1", CubeListBuilder.create().texOffs(230, 0).addBox(-1.0F, -2.0F, 0.0F, 4.0F, 3.0F, 8.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, 1.0F, -3.0F, -0.1222F, -0.2443F, -0.4189F));

		PartDefinition ventral_shoulder_R_r1 = ventral_carapace.addOrReplaceChild("ventral_shoulder_R_r1", CubeListBuilder.create().texOffs(206, 0).addBox(-3.0F, -2.0F, 0.0F, 4.0F, 3.0F, 8.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, 1.0F, -3.0F, -0.1222F, 0.2443F, 0.4189F));

		PartDefinition ventral_rear_lip_r1 = ventral_carapace.addOrReplaceChild("ventral_rear_lip_r1", CubeListBuilder.create().texOffs(184, 41).addBox(-3.0F, 0.0F, 0.0F, 6.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 4.0F, -0.1745F, 0.0F, 0.0F));

		PartDefinition ventral_keel_spine_r1 = ventral_carapace.addOrReplaceChild("ventral_keel_spine_r1", CubeListBuilder.create().texOffs(162, 17).addBox(-2.0F, 3.0F, 1.0F, 4.0F, 1.0F, 7.0F, new CubeDeformation(0.0F))
		.texOffs(72, 0).addBox(-4.0F, 0.0F, 0.0F, 8.0F, 3.0F, 9.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -1.0F, -4.0F, -0.1047F, 0.0F, 0.0F));

		PartDefinition wing_R = segment.addOrReplaceChild("wing_R", CubeListBuilder.create().texOffs(92, 17).addBox(-9.0F, -2.0F, -3.0F, 8.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(156, 35).addBox(-9.0F, -4.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(178, 35).addBox(-9.0F, 2.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(184, 17).addBox(-16.0F, -2.0F, -3.0F, 7.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(96, 41).addBox(-15.0F, -3.0F, -2.0F, 6.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(114, 41).addBox(-15.0F, 2.0F, -2.0F, 6.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(88, 35).addBox(-20.0F, -2.0F, -3.0F, 4.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(200, 41).addBox(-22.0F, -1.0F, -3.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F))
		.texOffs(110, 27).addBox(-16.0F, -2.0F, 1.0F, 16.0F, 4.0F, 2.0F, new CubeDeformation(0.0F))
		.texOffs(106, 0).addBox(-8.0F, -3.0F, 3.0F, 8.0F, 6.0F, 5.0F, new CubeDeformation(0.0F))
		.texOffs(182, 27).addBox(-8.0F, -5.0F, 3.0F, 8.0F, 2.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(206, 27).addBox(-8.0F, 3.0F, 3.0F, 8.0F, 2.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(228, 17).addBox(-14.0F, -2.0F, 3.0F, 6.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(0, 41).addBox(-13.0F, -4.0F, 3.0F, 5.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(16, 41).addBox(-13.0F, 2.0F, 3.0F, 5.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(116, 35).addBox(-17.0F, -2.0F, 3.0F, 3.0F, 3.0F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-5.0F, 0.0F, -7.0F, 0.0F, 0.9425F, -0.1745F));

		PartDefinition wing_L = segment.addOrReplaceChild("wing_L", CubeListBuilder.create().texOffs(116, 17).addBox(1.0F, -2.0F, -3.0F, 8.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(200, 35).addBox(1.0F, -4.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(222, 35).addBox(1.0F, 2.0F, -2.0F, 8.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(206, 17).addBox(9.0F, -2.0F, -3.0F, 7.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(132, 41).addBox(9.0F, -3.0F, -2.0F, 6.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(150, 41).addBox(9.0F, 2.0F, -2.0F, 6.0F, 1.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(102, 35).addBox(16.0F, -2.0F, -3.0F, 4.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(208, 41).addBox(20.0F, -1.0F, -3.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F))
		.texOffs(146, 27).addBox(0.0F, -2.0F, 1.0F, 16.0F, 4.0F, 2.0F, new CubeDeformation(0.0F))
		.texOffs(132, 0).addBox(0.0F, -3.0F, 3.0F, 8.0F, 6.0F, 5.0F, new CubeDeformation(0.0F))
		.texOffs(230, 27).addBox(0.0F, -5.0F, 3.0F, 8.0F, 2.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(0, 35).addBox(0.0F, 3.0F, 3.0F, 8.0F, 2.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(0, 27).addBox(8.0F, -2.0F, 3.0F, 6.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
		.texOffs(32, 41).addBox(8.0F, -4.0F, 3.0F, 5.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(48, 41).addBox(8.0F, 2.0F, 3.0F, 5.0F, 2.0F, 3.0F, new CubeDeformation(0.0F))
		.texOffs(128, 35).addBox(14.0F, -2.0F, 3.0F, 3.0F, 3.0F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(5.0F, 0.0F, -7.0F, 0.0F, -0.9425F, 0.1745F));

		return LayerDefinition.create(meshdefinition, 256, 128);
	}

	@Override
	public void setupAnim(GlaucusSegmentModel entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {

	}

	@Override
	public void renderToBuffer(PoseStack poseStack, VertexConsumer vertexConsumer, int packedLight, int packedOverlay, float red, float green, float blue, float alpha) {
		root.render(poseStack, vertexConsumer, packedLight, packedOverlay, red, green, blue, alpha);
	}
}