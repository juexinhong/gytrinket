// @package com.gytrinket.gytrinket.core.entity.boss.glaucus
// @class GlaucusFingerEntityModel
// @entity com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossEntity
// @render-type cutout
// Made with Blockbench 5.1.4
// Exported for Minecraft version 1.17 or later with Mojang mappings
// Paste this class into your mod and generate all required imports


public class glaucus_finger<T extends GlaucusFingerModel> extends EntityModel<T> {
	// This layer location should be baked with EntityRendererProvider.Context in the entity renderer and passed into this model's constructor
	public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(new ResourceLocation("modid", "glaucus_finger"), "main");
	private final ModelPart root;
	private final ModelPart finger;

	public glaucus_finger(ModelPart root) {
		this.root = root.getChild("root");
		this.finger = this.root.getChild("finger");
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
	public void setupAnim(GlaucusFingerModel entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {

	}

	@Override
	public void renderToBuffer(PoseStack poseStack, VertexConsumer vertexConsumer, int packedLight, int packedOverlay, float red, float green, float blue, float alpha) {
		root.render(poseStack, vertexConsumer, packedLight, packedOverlay, red, green, blue, alpha);
	}
}