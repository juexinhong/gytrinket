// @package com.gytrinket.gytrinket.core.entity.boss.glaucus
// @class GlaucusHeadEntityModel
// @entity com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossEntity
// @render-type cutout
// Made with Blockbench 5.1.4
// Exported for Minecraft version 1.17 or later with Mojang mappings
// Paste this class into your mod and generate all required imports


public class glaucus_head<T extends GlaucusHeadModel> extends EntityModel<T> {
	// This layer location should be baked with EntityRendererProvider.Context in the entity renderer and passed into this model's constructor
	public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(new ResourceLocation("modid", "glaucus_head"), "main");
	private final ModelPart root;
	private final ModelPart head;
	private final ModelPart head_core;
	private final ModelPart head_eye;
	private final ModelPart head_carapace;
	private final ModelPart cheek_R;
	private final ModelPart cheek_L;

	public glaucus_head(ModelPart root) {
		this.root = root.getChild("root");
		this.head = this.root.getChild("head");
		this.head_core = this.head.getChild("head_core");
		this.head_eye = this.head.getChild("head_eye");
		this.head_carapace = this.head.getChild("head_carapace");
		this.cheek_R = this.head.getChild("cheek_R");
		this.cheek_L = this.head.getChild("cheek_L");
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
	public void setupAnim(GlaucusHeadModel entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {

	}

	@Override
	public void renderToBuffer(PoseStack poseStack, VertexConsumer vertexConsumer, int packedLight, int packedOverlay, float red, float green, float blue, float alpha) {
		root.render(poseStack, vertexConsumer, packedLight, packedOverlay, red, green, blue, alpha);
	}
}