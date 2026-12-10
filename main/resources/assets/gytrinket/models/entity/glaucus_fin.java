// @package com.gytrinket.gytrinket.core.entity.boss.glaucus
// @class GlaucusFinEntityModel
// @entity com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossEntity
// @render-type cutout
// Made with Blockbench 5.1.4
// Exported for Minecraft version 1.17 or later with Mojang mappings
// Paste this class into your mod and generate all required imports


public class glaucus_fin<T extends GlaucusFinModel> extends EntityModel<T> {
	// This layer location should be baked with EntityRendererProvider.Context in the entity renderer and passed into this model's constructor
	public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(new ResourceLocation("modid", "glaucus_fin"), "main");
	private final ModelPart root;
	private final ModelPart fin_palm;
	private final ModelPart fin_core;
	private final ModelPart fin_rings;
	private final ModelPart ring_s0;
	private final ModelPart ring_s90;
	private final ModelPart ring_s180;
	private final ModelPart ring_s270;
	private final ModelPart ring_s45;
	private final ModelPart ring_s45_bevel;
	private final ModelPart ring_s315;
	private final ModelPart ring_s315_bevel;
	private final ModelPart ring_s135;
	private final ModelPart ring_s135_bevel;
	private final ModelPart ring_s225;
	private final ModelPart ring_s225_bevel;

	public glaucus_fin(ModelPart root) {
		this.root = root.getChild("root");
		this.fin_palm = this.root.getChild("fin_palm");
		this.fin_core = this.fin_palm.getChild("fin_core");
		this.fin_rings = this.fin_palm.getChild("fin_rings");
		this.ring_s0 = this.fin_rings.getChild("ring_s0");
		this.ring_s90 = this.fin_rings.getChild("ring_s90");
		this.ring_s180 = this.fin_rings.getChild("ring_s180");
		this.ring_s270 = this.fin_rings.getChild("ring_s270");
		this.ring_s45 = this.fin_rings.getChild("ring_s45");
		this.ring_s45_bevel = this.ring_s45.getChild("ring_s45_bevel");
		this.ring_s315 = this.fin_rings.getChild("ring_s315");
		this.ring_s315_bevel = this.ring_s315.getChild("ring_s315_bevel");
		this.ring_s135 = this.fin_rings.getChild("ring_s135");
		this.ring_s135_bevel = this.ring_s135.getChild("ring_s135_bevel");
		this.ring_s225 = this.fin_rings.getChild("ring_s225");
		this.ring_s225_bevel = this.ring_s225.getChild("ring_s225_bevel");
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
	public void setupAnim(GlaucusFinModel entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {

	}

	@Override
	public void renderToBuffer(PoseStack poseStack, VertexConsumer vertexConsumer, int packedLight, int packedOverlay, float red, float green, float blue, float alpha) {
		root.render(poseStack, vertexConsumer, packedLight, packedOverlay, red, green, blue, alpha);
	}
}