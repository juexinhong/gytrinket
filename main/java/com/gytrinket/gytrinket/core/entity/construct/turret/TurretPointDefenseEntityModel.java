package com.gytrinket.gytrinket.core.entity.construct.turret;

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
 * Turret_point_defense 的标准 Minecraft 实体模型（由模型源码自动生成）
 * <p>
 * 请勿手动修改此文件！模型源码：
 * resources/assets/gytrinket/models/entity/turret_point_defense.java
 * 重新构建后此文件会自动重新生成。
 */
public class TurretPointDefenseEntityModel extends EntityModel<TurretConstructEntity> {

    public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(
            new ResourceLocation(com.gytrinket.gytrinket.gytrinket.MODID, "turret_point_defense"), "main");

    private final ModelPart bone;

    public TurretPointDefenseEntityModel(ModelPart root) {
        // 渲染类型由模型源码的 @render-type 决定
        super(RenderType::entityCutoutNoCull);
        this.bone = root.getChild("bone");
    }

    /** 根部件（渲染器可改写其 xRot/位置/缩放来做程序化动画） */
    public ModelPart getRootPart() {
        return this.bone;
    }

    public static LayerDefinition createBodyLayer() {
            MeshDefinition meshdefinition = new MeshDefinition();
            PartDefinition partdefinition = meshdefinition.getRoot();
    
            PartDefinition bone = partdefinition.addOrReplaceChild("bone", CubeListBuilder.create(), PartPose.offset(0.0F, 24.0F, 0.0F));
    
            PartDefinition base_legs = bone.addOrReplaceChild("base_legs", CubeListBuilder.create().texOffs(0, 176).addBox(-4.2F, -2.8F, -4.2F, 8.4F, 1.7F, 8.4F, new CubeDeformation(0.0F))
            .texOffs(60, 176).addBox(-3.7F, -3.8F, -3.7F, 7.4F, 1.2F, 7.4F, new CubeDeformation(0.0F))
            .texOffs(80, 176).addBox(-0.9F, -3.75F, -4.15F, 1.8F, 1.1F, 0.7F, new CubeDeformation(0.0F))
            .texOffs(80, 176).addBox(-0.9F, -3.75F, 3.45F, 1.8F, 1.1F, 0.7F, new CubeDeformation(0.0F))
            .texOffs(80, 176).addBox(-4.15F, -3.75F, -0.9F, 0.7F, 1.1F, 1.8F, new CubeDeformation(0.0F))
            .texOffs(80, 176).addBox(3.45F, -3.75F, -0.9F, 0.7F, 1.1F, 1.8F, new CubeDeformation(0.0F))
            .texOffs(46, 187).addBox(-3.2F, -4.35F, -3.2F, 6.4F, 0.6F, 6.4F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition slew_energy_ring_diag_r1 = base_legs.addOrReplaceChild("slew_energy_ring_diag_r1", CubeListBuilder.create().texOffs(46, 187).addBox(-3.02F, -0.23F, -3.02F, 6.04F, 0.46F, 6.04F, new CubeDeformation(0.0F))
            .texOffs(0, 176).addBox(-3.45F, 0.37F, -3.45F, 6.9F, 0.96F, 6.9F, new CubeDeformation(0.0F))
            .texOffs(60, 176).addBox(-3.9F, 1.45F, -3.9F, 7.8F, 1.3F, 7.8F, new CubeDeformation(-0.04F))
            .texOffs(46, 187).addBox(-2.2F, 2.55F, -2.2F, 4.4F, 1.2F, 4.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -4.05F, 0.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition leg_br_claw_r1 = base_legs.addOrReplaceChild("leg_br_claw_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.9F, -0.5F, -0.9F, 1.8F, 1.0F, 1.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(7.7F, -0.5F, 6.3F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition leg_br_foot_r1 = base_legs.addOrReplaceChild("leg_br_foot_r1", CubeListBuilder.create().texOffs(16, 187).addBox(-1.5F, -0.85F, -1.5F, 3.0F, 1.7F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(6.7F, -0.85F, 5.1F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition leg_br_knee_trim_r1 = base_legs.addOrReplaceChild("leg_br_knee_trim_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.55F, -0.4F, -0.55F, 1.1F, 0.8F, 1.1F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.75F, -2.65F, 3.5F, 0.0F, -0.733F, 0.3142F));
    
            PartDefinition leg_br_knee_armor_r1 = base_legs.addOrReplaceChild("leg_br_knee_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-1.3F, -0.55F, -0.95F, 2.6F, 1.1F, 1.9F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.8F, -2.4F, 3.45F, 0.0F, -0.733F, 0.3142F));
    
            PartDefinition leg_br_strut_r1 = base_legs.addOrReplaceChild("leg_br_strut_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-0.4F, -0.7F, -1.0F, 4.0F, 1.5F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.0F, -2.0F, 3.2F, 0.0F, -0.733F, 0.2793F));
    
            PartDefinition leg_bl_claw_r1 = base_legs.addOrReplaceChild("leg_bl_claw_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.9F, -0.5F, -0.9F, 1.8F, 1.0F, 1.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-7.7F, -0.5F, 6.3F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition leg_bl_foot_r1 = base_legs.addOrReplaceChild("leg_bl_foot_r1", CubeListBuilder.create().texOffs(16, 187).addBox(-1.5F, -0.85F, -1.5F, 3.0F, 1.7F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-6.7F, -0.85F, 5.1F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition leg_bl_knee_trim_r1 = base_legs.addOrReplaceChild("leg_bl_knee_trim_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.55F, -0.4F, -0.55F, 1.1F, 0.8F, 1.1F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.75F, -2.65F, 3.5F, 0.0F, 0.733F, -0.3142F));
    
            PartDefinition leg_bl_knee_armor_r1 = base_legs.addOrReplaceChild("leg_bl_knee_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-1.3F, -0.55F, -0.95F, 2.6F, 1.1F, 1.9F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.8F, -2.4F, 3.45F, 0.0F, 0.733F, -0.3142F));
    
            PartDefinition leg_bl_strut_r1 = base_legs.addOrReplaceChild("leg_bl_strut_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-3.6F, -0.7F, -1.0F, 4.0F, 1.5F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.0F, -2.0F, 3.2F, 0.0F, 0.733F, -0.2793F));
    
            PartDefinition leg_fr_claw_r1 = base_legs.addOrReplaceChild("leg_fr_claw_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.9F, -0.5F, -0.9F, 1.8F, 1.0F, 1.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(7.7F, -0.5F, -6.3F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition leg_fr_foot_r1 = base_legs.addOrReplaceChild("leg_fr_foot_r1", CubeListBuilder.create().texOffs(16, 187).addBox(-1.5F, -0.85F, -1.5F, 3.0F, 1.7F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(6.7F, -0.85F, -5.1F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition leg_fr_knee_trim_r1 = base_legs.addOrReplaceChild("leg_fr_knee_trim_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.55F, -0.4F, -0.55F, 1.1F, 0.8F, 1.1F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.75F, -2.65F, -3.5F, 0.0F, 0.733F, 0.3142F));
    
            PartDefinition leg_fr_knee_armor_r1 = base_legs.addOrReplaceChild("leg_fr_knee_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-1.3F, -0.55F, -0.95F, 2.6F, 1.1F, 1.9F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.8F, -2.4F, -3.45F, 0.0F, 0.733F, 0.3142F));
    
            PartDefinition leg_fr_strut_r1 = base_legs.addOrReplaceChild("leg_fr_strut_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-0.4F, -0.7F, -1.0F, 4.0F, 1.5F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.0F, -2.0F, -3.2F, 0.0F, 0.733F, 0.2793F));
    
            PartDefinition leg_fl_claw_r1 = base_legs.addOrReplaceChild("leg_fl_claw_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.9F, -0.5F, -0.9F, 1.8F, 1.0F, 1.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-7.7F, -0.5F, -6.3F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition leg_fl_foot_r1 = base_legs.addOrReplaceChild("leg_fl_foot_r1", CubeListBuilder.create().texOffs(16, 187).addBox(-1.5F, -0.85F, -1.5F, 3.0F, 1.7F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-6.7F, -0.85F, -5.1F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition leg_fl_knee_trim_r1 = base_legs.addOrReplaceChild("leg_fl_knee_trim_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.55F, -0.4F, -0.55F, 1.1F, 0.8F, 1.1F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.75F, -2.65F, -3.5F, 0.0F, -0.733F, -0.3142F));
    
            PartDefinition leg_fl_knee_armor_r1 = base_legs.addOrReplaceChild("leg_fl_knee_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-1.3F, -0.55F, -0.95F, 2.6F, 1.1F, 1.9F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.8F, -2.4F, -3.45F, 0.0F, -0.733F, -0.3142F));
    
            PartDefinition leg_fl_strut_r1 = base_legs.addOrReplaceChild("leg_fl_strut_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-3.6F, -0.7F, -1.0F, 4.0F, 1.5F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.0F, -2.0F, -3.2F, 0.0F, -0.733F, -0.2793F));
    
            PartDefinition turret_yaw = bone.addOrReplaceChild("turret_yaw", CubeListBuilder.create().texOffs(0, 176).addBox(-3.6F, -0.9F, -3.2F, 7.2F, 0.9F, 6.4F, new CubeDeformation(0.0F))
            .texOffs(60, 176).addBox(-1.5F, -2.5F, -1.5F, 3.0F, 1.8F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(46, 187).addBox(-0.9F, -2.2F, -1.7F, 1.8F, 1.2F, 3.4F, new CubeDeformation(0.0F))
            .texOffs(60, 176).addBox(-5.1F, -6.2F, -1.5F, 1.4F, 3.5F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(60, 176).addBox(3.7F, -6.2F, -1.5F, 1.4F, 3.5F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(80, 176).addBox(-5.5F, -6.8F, -1.4F, 1.8F, 2.8F, 2.8F, new CubeDeformation(0.0F))
            .texOffs(46, 187).addBox(-6.4F, -6.0F, -0.6F, 0.6F, 1.2F, 1.2F, new CubeDeformation(0.0F))
            .texOffs(80, 176).addBox(3.7F, -6.8F, -1.4F, 1.8F, 2.8F, 2.8F, new CubeDeformation(0.0F))
            .texOffs(46, 187).addBox(5.8F, -6.0F, -0.6F, 0.6F, 1.2F, 1.2F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, -4.2F, 0.0F));
    
            PartDefinition trunnion_R_cap_armor_r1 = turret_yaw.addOrReplaceChild("trunnion_R_cap_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-0.35F, -1.0F, -1.0F, 0.7F, 2.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(0, 176).addBox(-1.85F, -1.3F, -1.3F, 1.6F, 2.6F, 2.6F, new CubeDeformation(-0.03F))
            .texOffs(34, 176).addBox(-11.65F, -1.0F, -1.0F, 0.7F, 2.0F, 2.0F, new CubeDeformation(0.0F))
            .texOffs(0, 176).addBox(-11.05F, -1.3F, -1.3F, 1.6F, 2.6F, 2.6F, new CubeDeformation(-0.03F)), PartPose.offsetAndRotation(5.65F, -5.4F, 0.0F, -0.7854F, 0.0F, 0.0F));
    
            PartDefinition hydro_BR_rod_r1 = turret_yaw.addOrReplaceChild("hydro_BR_rod_r1", CubeListBuilder.create().texOffs(118, 176).addBox(-0.3F, -1.3F, -0.4F, 0.6F, 2.6F, 0.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, -3.9F, 1.9F, 0.384F, 0.0F, 0.1396F));
    
            PartDefinition hydro_BR_cyl_r1 = turret_yaw.addOrReplaceChild("hydro_BR_cyl_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.6F, -1.3F, -0.6F, 1.2F, 2.6F, 1.2F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.9F, -1.7F, 2.3F, 0.384F, 0.0F, 0.2094F));
    
            PartDefinition hydro_FR_rod_r1 = turret_yaw.addOrReplaceChild("hydro_FR_rod_r1", CubeListBuilder.create().texOffs(118, 176).addBox(-0.3F, -1.3F, -0.4F, 0.6F, 2.6F, 0.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(4.0F, -3.9F, -1.9F, -0.384F, 0.0F, 0.1396F));
    
            PartDefinition hydro_FR_cyl_r1 = turret_yaw.addOrReplaceChild("hydro_FR_cyl_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.6F, -1.3F, -0.6F, 1.2F, 2.6F, 1.2F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.9F, -1.7F, -2.3F, -0.384F, 0.0F, 0.2094F));
    
            PartDefinition yoke_R_crimson_plate_r1 = turret_yaw.addOrReplaceChild("yoke_R_crimson_plate_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.45F, -1.0F, -1.1F, 0.9F, 2.0F, 2.2F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(5.55F, -3.0F, 0.0F, 0.0F, 0.0F, 0.1745F));
    
            PartDefinition yoke_R_outer_armor_r1 = turret_yaw.addOrReplaceChild("yoke_R_outer_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-0.55F, -1.9F, -1.8F, 1.1F, 3.8F, 3.6F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(5.25F, -3.1F, 0.0F, 0.0F, 0.0F, 0.1745F));
    
            PartDefinition yoke_R_lower_truss_r1 = turret_yaw.addOrReplaceChild("yoke_R_lower_truss_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-0.9F, -1.6F, -1.7F, 1.8F, 3.1F, 3.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.6F, -1.8F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition hydro_BL_rod_r1 = turret_yaw.addOrReplaceChild("hydro_BL_rod_r1", CubeListBuilder.create().texOffs(118, 176).addBox(-0.3F, -1.3F, -0.4F, 0.6F, 2.6F, 0.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, -3.9F, 1.9F, 0.384F, 0.0F, -0.1396F));
    
            PartDefinition hydro_BL_cyl_r1 = turret_yaw.addOrReplaceChild("hydro_BL_cyl_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.6F, -1.3F, -0.6F, 1.2F, 2.6F, 1.2F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.9F, -1.7F, 2.3F, 0.384F, 0.0F, -0.2094F));
    
            PartDefinition hydro_FL_rod_r1 = turret_yaw.addOrReplaceChild("hydro_FL_rod_r1", CubeListBuilder.create().texOffs(118, 176).addBox(-0.3F, -1.3F, -0.4F, 0.6F, 2.6F, 0.8F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-4.0F, -3.9F, -1.9F, -0.384F, 0.0F, -0.1396F));
    
            PartDefinition hydro_FL_cyl_r1 = turret_yaw.addOrReplaceChild("hydro_FL_cyl_r1", CubeListBuilder.create().texOffs(60, 176).addBox(-0.6F, -1.3F, -0.6F, 1.2F, 2.6F, 1.2F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.9F, -1.7F, -2.3F, -0.384F, 0.0F, -0.2094F));
    
            PartDefinition yoke_L_crimson_plate_r1 = turret_yaw.addOrReplaceChild("yoke_L_crimson_plate_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.45F, -1.0F, -1.1F, 0.9F, 2.0F, 2.2F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-5.55F, -3.0F, 0.0F, 0.0F, 0.0F, -0.1745F));
    
            PartDefinition yoke_L_outer_armor_r1 = turret_yaw.addOrReplaceChild("yoke_L_outer_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-0.55F, -1.9F, -1.8F, 1.1F, 3.8F, 3.6F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-5.25F, -3.1F, 0.0F, 0.0F, 0.0F, -0.1745F));
    
            PartDefinition yoke_L_lower_truss_r1 = turret_yaw.addOrReplaceChild("yoke_L_lower_truss_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-0.9F, -1.6F, -1.7F, 1.8F, 3.1F, 3.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.6F, -1.8F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
            PartDefinition center_conduit_R_r1 = turret_yaw.addOrReplaceChild("center_conduit_R_r1", CubeListBuilder.create().texOffs(118, 176).addBox(-1.3F, -0.5F, -0.5F, 2.6F, 1.0F, 1.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(2.5F, -1.3F, 0.0F, 0.0F, 0.0F, -0.3142F));
    
            PartDefinition center_conduit_L_r1 = turret_yaw.addOrReplaceChild("center_conduit_L_r1", CubeListBuilder.create().texOffs(118, 176).addBox(-1.3F, -0.5F, -0.5F, 2.6F, 1.0F, 1.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-2.5F, -1.3F, 0.0F, 0.0F, 0.0F, 0.3142F));
    
            PartDefinition slew_glacis_B_r1 = turret_yaw.addOrReplaceChild("slew_glacis_B_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-2.6F, -0.65F, -0.7F, 5.2F, 1.3F, 1.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -0.15F, 3.4F, -0.384F, 0.0F, 0.0F));
    
            PartDefinition slew_glacis_F_r1 = turret_yaw.addOrReplaceChild("slew_glacis_F_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-2.6F, -0.65F, -0.7F, 5.2F, 1.3F, 1.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -0.15F, -3.4F, 0.384F, 0.0F, 0.0F));
    
            PartDefinition turret_head = turret_yaw.addOrReplaceChild("turret_head", CubeListBuilder.create(), PartPose.offset(0.0F, -5.4F, 0.0F));
    
            PartDefinition gimbal_saddle = turret_head.addOrReplaceChild("gimbal_saddle", CubeListBuilder.create().texOffs(80, 176).addBox(-3.5F, -1.1F, -1.1F, 1.0F, 2.2F, 2.2F, new CubeDeformation(0.0F))
            .texOffs(80, 176).addBox(2.5F, -1.1F, -1.1F, 1.0F, 2.2F, 2.2F, new CubeDeformation(0.0F))
            .texOffs(0, 176).addBox(-2.6F, -1.5F, -2.2F, 5.2F, 1.9F, 4.4F, new CubeDeformation(0.0F))
            .texOffs(46, 187).addBox(-1.2F, 0.3F, -0.9F, 2.4F, 0.9F, 1.8F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            PartDefinition saddle_clamp_R_r1 = gimbal_saddle.addOrReplaceChild("saddle_clamp_R_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.5F, -0.65F, -1.7F, 1.0F, 1.3F, 3.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(2.7F, -1.05F, 0.0F, 0.0F, 0.0F, 0.2443F));
    
            PartDefinition saddle_clamp_L_r1 = gimbal_saddle.addOrReplaceChild("saddle_clamp_L_r1", CubeListBuilder.create().texOffs(104, 176).addBox(-0.5F, -0.65F, -1.7F, 1.0F, 1.3F, 3.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-2.7F, -1.05F, 0.0F, 0.0F, 0.0F, -0.2443F));
    
            PartDefinition saddle_tail_armor_r1 = gimbal_saddle.addOrReplaceChild("saddle_tail_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-2.2F, -0.8F, -0.7F, 4.4F, 1.6F, 1.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -0.4F, 2.4F, -0.4538F, 0.0F, 0.0F));
    
            PartDefinition saddle_chin_armor_r1 = gimbal_saddle.addOrReplaceChild("saddle_chin_armor_r1", CubeListBuilder.create().texOffs(34, 176).addBox(-2.2F, -0.8F, -0.7F, 4.4F, 1.6F, 1.4F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -0.4F, -2.4F, 0.4538F, 0.0F, 0.0F));
    
            PartDefinition saddle_pitch_axle_r1 = gimbal_saddle.addOrReplaceChild("saddle_pitch_axle_r1", CubeListBuilder.create().texOffs(118, 176).addBox(-4.0F, -0.75F, -0.75F, 8.0F, 1.5F, 1.5F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, -0.7854F, 0.0F, 0.0F));
    
            PartDefinition core = turret_head.addOrReplaceChild("core", CubeListBuilder.create().texOffs(24, 12).addBox(-3.0F, -2.0F, -3.0F, 6.0F, 4.0F, 6.0F, new CubeDeformation(-0.05F))
            .texOffs(0, 24).addBox(-5.0F, 2.0F, -4.0F, 10.0F, 1.0F, 8.0F, new CubeDeformation(0.0F))
            .texOffs(52, 50).addBox(-4.0F, -3.0F, -3.0F, 8.0F, 1.0F, 6.0F, new CubeDeformation(0.0F))
            .texOffs(28, 50).addBox(-6.0F, -2.0F, -2.0F, 2.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(40, 50).addBox(4.0F, -2.0F, -2.0F, 2.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(50, 65).addBox(-3.0F, -2.0F, -5.0F, 6.0F, 4.0F, 1.0F, new CubeDeformation(0.0F))
            .texOffs(72, 58).addBox(-2.0F, -2.0F, 4.0F, 4.0F, 4.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, -4.0F, 0.0F));
    
            PartDefinition core_claw_r_r1 = core.addOrReplaceChild("core_claw_r_r1", CubeListBuilder.create().texOffs(24, 71).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.0F, -2.0F, 0.0F, 0.0F, 0.0F, 0.384F));
    
            PartDefinition core_claw_l_r1 = core.addOrReplaceChild("core_claw_l_r1", CubeListBuilder.create().texOffs(16, 71).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.0F, -2.0F, 0.0F, 0.0F, 0.0F, -0.384F));
    
            PartDefinition core_claw_b_r1 = core.addOrReplaceChild("core_claw_b_r1", CubeListBuilder.create().texOffs(8, 71).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -2.0F, 3.0F, 0.384F, 0.0F, 0.0F));
    
            PartDefinition core_claw_f_r1 = core.addOrReplaceChild("core_claw_f_r1", CubeListBuilder.create().texOffs(0, 71).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -2.0F, -3.0F, -0.384F, 0.0F, 0.0F));
    
            PartDefinition core_crystal_top_r1 = core.addOrReplaceChild("core_crystal_top_r1", CubeListBuilder.create().texOffs(56, 58).addBox(-2.0F, -1.0F, -2.0F, 4.0F, 1.0F, 4.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -3.0F, 0.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition core_tail_fin_R_r1 = core.addOrReplaceChild("core_tail_fin_R_r1", CubeListBuilder.create().texOffs(116, 58).addBox(0.0F, -3.0F, -1.0F, 1.0F, 3.0F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(2.0F, -2.0F, 4.0F, 0.4887F, -0.1745F, 0.2793F));
    
            PartDefinition core_tail_fin_L_r1 = core.addOrReplaceChild("core_tail_fin_L_r1", CubeListBuilder.create().texOffs(108, 58).addBox(-1.0F, -3.0F, -1.0F, 1.0F, 3.0F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-2.0F, -2.0F, 4.0F, 0.4887F, 0.1745F, -0.2793F));
    
            PartDefinition core_crimson_R_r1 = core.addOrReplaceChild("core_crimson_R_r1", CubeListBuilder.create().texOffs(72, 65).addBox(-1.0F, -2.0F, 0.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(3.0F, 0.0F, 4.0F, 0.0F, -0.3142F, 0.0F));
    
            PartDefinition core_crimson_L_r1 = core.addOrReplaceChild("core_crimson_L_r1", CubeListBuilder.create().texOffs(64, 65).addBox(-1.0F, -2.0F, 0.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(-3.0F, 0.0F, 4.0F, 0.0F, 0.3142F, 0.0F));
    
            PartDefinition core_rear_hood_r1 = core.addOrReplaceChild("core_rear_hood_r1", CubeListBuilder.create().texOffs(16, 65).addBox(-3.0F, -1.0F, 0.0F, 6.0F, 2.0F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -2.0F, 3.0F, 0.3491F, 0.0F, 0.0F));
    
            PartDefinition core_diag_br_r1 = core.addOrReplaceChild("core_diag_br_r1", CubeListBuilder.create().texOffs(30, 58).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 4.0F, 3.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(4.0F, 0.0F, 3.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition core_diag_bl_r1 = core.addOrReplaceChild("core_diag_bl_r1", CubeListBuilder.create().texOffs(20, 58).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 4.0F, 3.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(-4.0F, 0.0F, 3.0F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition core_diag_fr_r1 = core.addOrReplaceChild("core_diag_fr_r1", CubeListBuilder.create().texOffs(10, 58).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 4.0F, 3.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(4.0F, 0.0F, -3.0F, 0.0F, 0.7854F, 0.0F));
    
            PartDefinition core_diag_fl_r1 = core.addOrReplaceChild("core_diag_fl_r1", CubeListBuilder.create().texOffs(0, 58).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 4.0F, 3.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(-4.0F, 0.0F, -3.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition spine = turret_head.addOrReplaceChild("spine", CubeListBuilder.create().texOffs(100, 33).addBox(1.0F, -2.0F, -2.0F, 1.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(100, 33).addBox(1.0F, 1.0F, -2.0F, 1.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(0, 76).addBox(-1.0F, -1.0F, -2.0F, 2.0F, 2.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(14, 75).addBox(-2.0F, -2.0F, -2.0F, 1.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(14, 75).addBox(-2.0F, 1.0F, -2.0F, 1.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(1, 34).addBox(-1.0F, 1.0F, -4.0F, 2.0F, 1.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, -3.0F, -8.0F));
    
            PartDefinition spine_spearhead_r1 = spine.addOrReplaceChild("spine_spearhead_r1", CubeListBuilder.create().texOffs(80, 65).addBox(-1.0F, -1.0F, -1.0F, 2.0F, 2.0F, 2.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(0.0F, -0.5F, -6.0F, 0.0F, -0.7854F, 0.0F));
    
            PartDefinition cradle_left = turret_head.addOrReplaceChild("cradle_left", CubeListBuilder.create(), PartPose.offset(-6.0F, -3.0F, -2.0F));
    
            PartDefinition cradle_outer_arc_L_r1 = cradle_left.addOrReplaceChild("cradle_outer_arc_L_r1", CubeListBuilder.create().texOffs(96, 50).addBox(-1.0F, -1.0F, -2.0F, 1.0F, 2.0F, 5.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.0F, -1.0F, 1.0F, 0.0F, 0.1745F, -0.3142F));
    
            PartDefinition cradle_wing_b_L_r1 = cradle_left.addOrReplaceChild("cradle_wing_b_L_r1", CubeListBuilder.create().texOffs(64, 42).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 3.0F, 5.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-2.0F, 0.0F, 1.0F, 0.0F, 0.2094F, -0.2443F));
    
            PartDefinition cradle_wing_f_L_r1 = cradle_left.addOrReplaceChild("cradle_wing_f_L_r1", CubeListBuilder.create().texOffs(36, 42).addBox(-2.0F, -2.0F, -1.0F, 2.0F, 3.0F, 5.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(1.0F, 0.0F, -3.0F, 0.0F, -0.4538F, -0.2094F));
    
            PartDefinition cradle_right = turret_head.addOrReplaceChild("cradle_right", CubeListBuilder.create(), PartPose.offset(6.0F, -3.0F, -2.0F));
    
            PartDefinition cradle_outer_arc_R_r1 = cradle_right.addOrReplaceChild("cradle_outer_arc_R_r1", CubeListBuilder.create().texOffs(108, 50).addBox(0.0F, -1.0F, -2.0F, 1.0F, 2.0F, 5.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.0F, -1.0F, 1.0F, 0.0F, -0.1745F, 0.3142F));
    
            PartDefinition cradle_wing_b_R_r1 = cradle_right.addOrReplaceChild("cradle_wing_b_R_r1", CubeListBuilder.create().texOffs(78, 42).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 3.0F, 5.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(2.0F, 0.0F, 1.0F, 0.0F, -0.2094F, 0.2443F));
    
            PartDefinition cradle_wing_f_R_r1 = cradle_right.addOrReplaceChild("cradle_wing_f_R_r1", CubeListBuilder.create().texOffs(50, 42).addBox(0.0F, -2.0F, -1.0F, 2.0F, 3.0F, 5.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-1.0F, 0.0F, -3.0F, 0.0F, 0.4538F, 0.2094F));
    
            PartDefinition barrel_left = turret_head.addOrReplaceChild("barrel_left", CubeListBuilder.create().texOffs(84, 12).addBox(1.0F, -2.0F, 2.0F, 1.0F, 3.0F, 7.0F, new CubeDeformation(-0.04F))
            .texOffs(48, 12).addBox(-1.0F, -2.0F, -5.0F, 2.0F, 3.0F, 7.0F, new CubeDeformation(0.0F))
            .texOffs(0, 65).addBox(0.0F, -2.0F, -8.0F, 1.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(0, 0).addBox(1.0F, -2.0F, -9.0F, 2.0F, 1.0F, 11.0F, new CubeDeformation(0.0F))
            .texOffs(52, 0).addBox(1.0F, 0.0F, -9.0F, 2.0F, 1.0F, 11.0F, new CubeDeformation(0.0F))
            .texOffs(1, 83).addBox(1.0F, -1.0F, -9.0F, 1.0F, 1.0F, 11.0F, new CubeDeformation(0.0F))
            .texOffs(92, 42).addBox(-2.0F, -3.0F, 5.0F, 3.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(84, 58).addBox(-3.0F, -1.0F, -3.0F, 1.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(0, 42).addBox(-1.0F, -4.0F, -3.0F, 2.0F, 1.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offset(-5.0F, -3.0F, -14.0F));
    
            PartDefinition ejection_port_L_r1 = barrel_left.addOrReplaceChild("ejection_port_L_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-0.8F, -0.8F, -1.5F, 1.6F, 1.6F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-2.0F, -2.4F, 5.0F, 0.0F, 0.0F, -0.2443F));
    
            PartDefinition muzzle_blade_lower_L_r1 = barrel_left.addOrReplaceChild("muzzle_blade_lower_L_r1", CubeListBuilder.create().texOffs(60, 33).addBox(0.0F, -1.0F, -6.0F, 3.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.0F, 1.0F, -4.0F, 0.0F, -0.5934F, 0.2443F));
    
            PartDefinition muzzle_blade_upper_L_r1 = barrel_left.addOrReplaceChild("muzzle_blade_upper_L_r1", CubeListBuilder.create().texOffs(20, 33).addBox(0.0F, -1.0F, -6.0F, 3.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-3.0F, -2.0F, -4.0F, 0.0F, -0.5934F, -0.2443F));
    
            PartDefinition shroud_lower_L_r1 = barrel_left.addOrReplaceChild("shroud_lower_L_r1", CubeListBuilder.create().texOffs(80, 24).addBox(-2.0F, -1.0F, -4.0F, 4.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-2.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.2443F));
    
            PartDefinition shroud_upper_L_r1 = barrel_left.addOrReplaceChild("shroud_upper_L_r1", CubeListBuilder.create().texOffs(36, 24).addBox(-2.0F, -1.0F, -4.0F, 4.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(-2.0F, -2.0F, 0.0F, 0.0F, 0.0F, -0.2443F));
    
            PartDefinition shoulder_flare_L_r1 = barrel_left.addOrReplaceChild("shoulder_flare_L_r1", CubeListBuilder.create().texOffs(0, 50).addBox(-2.0F, -2.0F, -2.0F, 3.0F, 4.0F, 4.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(-2.0F, -1.0F, 3.0F, 0.0F, 0.4189F, 0.0F));
    
            PartDefinition barrel_right = turret_head.addOrReplaceChild("barrel_right", CubeListBuilder.create().texOffs(100, 12).addBox(-2.0F, -2.0F, 2.0F, 1.0F, 3.0F, 7.0F, new CubeDeformation(-0.04F))
            .texOffs(66, 12).addBox(-1.0F, -2.0F, -5.0F, 2.0F, 3.0F, 7.0F, new CubeDeformation(0.0F))
            .texOffs(8, 65).addBox(-1.0F, -2.0F, -8.0F, 1.0F, 3.0F, 3.0F, new CubeDeformation(0.0F))
            .texOffs(26, 0).addBox(-3.0F, -2.0F, -9.0F, 2.0F, 1.0F, 11.0F, new CubeDeformation(0.0F))
            .texOffs(78, 0).addBox(-3.0F, 0.0F, -9.0F, 2.0F, 1.0F, 11.0F, new CubeDeformation(0.0F))
            .texOffs(1, 83).addBox(-2.0F, -1.0F, -9.0F, 1.0F, 1.0F, 11.0F, new CubeDeformation(0.0F))
            .texOffs(106, 42).addBox(-1.0F, -3.0F, 5.0F, 3.0F, 4.0F, 4.0F, new CubeDeformation(0.0F))
            .texOffs(96, 58).addBox(2.0F, -1.0F, -3.0F, 1.0F, 1.0F, 5.0F, new CubeDeformation(0.0F))
            .texOffs(18, 42).addBox(-1.0F, -4.0F, -3.0F, 2.0F, 1.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offset(5.0F, -3.0F, -14.0F));
    
            PartDefinition ejection_port_R_r1 = barrel_right.addOrReplaceChild("ejection_port_R_r1", CubeListBuilder.create().texOffs(0, 176).addBox(-0.8F, -0.8F, -1.5F, 1.6F, 1.6F, 3.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(2.0F, -2.4F, 5.0F, 0.0F, 0.0F, 0.2443F));
    
            PartDefinition muzzle_blade_lower_R_r1 = barrel_right.addOrReplaceChild("muzzle_blade_lower_R_r1", CubeListBuilder.create().texOffs(80, 33).addBox(-3.0F, -1.0F, -6.0F, 3.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.0F, 1.0F, -4.0F, 0.0F, 0.5934F, -0.2443F));
    
            PartDefinition muzzle_blade_upper_R_r1 = barrel_right.addOrReplaceChild("muzzle_blade_upper_R_r1", CubeListBuilder.create().texOffs(40, 33).addBox(-3.0F, -1.0F, -6.0F, 3.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(3.0F, -2.0F, -4.0F, 0.0F, 0.5934F, 0.2443F));
    
            PartDefinition shroud_lower_R_r1 = barrel_right.addOrReplaceChild("shroud_lower_R_r1", CubeListBuilder.create().texOffs(102, 24).addBox(-2.0F, -1.0F, -4.0F, 4.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(2.0F, 1.0F, 0.0F, 0.0F, 0.0F, -0.2443F));
    
            PartDefinition shroud_upper_R_r1 = barrel_right.addOrReplaceChild("shroud_upper_R_r1", CubeListBuilder.create().texOffs(58, 24).addBox(-2.0F, -1.0F, -4.0F, 4.0F, 2.0F, 7.0F, new CubeDeformation(0.0F)), PartPose.offsetAndRotation(2.0F, -2.0F, 0.0F, 0.0F, 0.0F, 0.2443F));
    
            PartDefinition shoulder_flare_R_r1 = barrel_right.addOrReplaceChild("shoulder_flare_R_r1", CubeListBuilder.create().texOffs(14, 50).addBox(-1.0F, -2.0F, -2.0F, 3.0F, 4.0F, 4.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(2.0F, -1.0F, 3.0F, 0.0F, -0.4189F, 0.0F));
    
            PartDefinition pd_shield_left = turret_head.addOrReplaceChild("pd_shield_left", CubeListBuilder.create(), PartPose.offset(-6.0F, -3.0F, 4.0F));
    
            PartDefinition pd_anchor_leg_L_r1 = pd_shield_left.addOrReplaceChild("pd_anchor_leg_L_r1", CubeListBuilder.create().texOffs(20, 139).addBox(-2.0F, -1.0F, -1.0F, 3.0F, 2.0F, 2.0F, new CubeDeformation(0.02F)), PartPose.offsetAndRotation(0.0F, 4.0F, 2.0F, 0.0F, 0.5934F, -0.2793F));
    
            PartDefinition pd_rim_strut_b_L_r1 = pd_shield_left.addOrReplaceChild("pd_rim_strut_b_L_r1", CubeListBuilder.create().texOffs(11, 139).addBox(-1.0F, -1.0F, -1.0F, 2.0F, 1.0F, 2.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(-1.0F, 0.0F, 3.0F, 0.0F, 0.6981F, -0.1047F));
    
            PartDefinition pd_rim_tail_L_r1 = pd_shield_left.addOrReplaceChild("pd_rim_tail_L_r1", CubeListBuilder.create().texOffs(0, 139).addBox(-2.0F, -2.0F, 0.0F, 4.0F, 3.0F, 1.0F, new CubeDeformation(-0.02F)), PartPose.offsetAndRotation(1.0F, 0.0F, 5.0F, 0.0F, 0.4538F, -0.0698F));
    
            PartDefinition pd_rim_rear_L_r1 = pd_shield_left.addOrReplaceChild("pd_rim_rear_L_r1", CubeListBuilder.create().texOffs(112, 128).addBox(-1.0F, -2.0F, -2.0F, 1.0F, 3.0F, 5.0F, new CubeDeformation(0.02F)), PartPose.offsetAndRotation(-2.0F, 0.0F, 2.0F, 0.0F, 0.7679F, -0.1745F));
    
            PartDefinition pd_rim_strut_f_L_r1 = pd_shield_left.addOrReplaceChild("pd_rim_strut_f_L_r1", CubeListBuilder.create().texOffs(105, 128).addBox(-1.0F, -1.0F, 0.0F, 2.0F, 1.0F, 1.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(-4.0F, 0.0F, -3.0F, 0.0F, 0.1745F, -0.1745F));
    
            PartDefinition pd_rim_mid_L_r1 = pd_shield_left.addOrReplaceChild("pd_rim_mid_L_r1", CubeListBuilder.create().texOffs(92, 128).addBox(-1.0F, -2.0F, -2.0F, 1.0F, 3.0F, 5.0F, new CubeDeformation(0.02F)), PartPose.offsetAndRotation(-5.0F, 0.0F, -3.0F, 0.0F, 0.2094F, -0.2094F));
    
            PartDefinition pd_tail_claw_L_r1 = pd_shield_left.addOrReplaceChild("pd_tail_claw_L_r1", CubeListBuilder.create().texOffs(81, 128).addBox(-2.0F, -2.0F, -1.0F, 3.0F, 4.0F, 2.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(3.0F, -1.0F, 4.0F, 0.0F, 0.4189F, 0.0F));
    
            PartDefinition pd_rear_arc_L_r1 = pd_shield_left.addOrReplaceChild("pd_rear_arc_L_r1", CubeListBuilder.create().texOffs(64, 128).addBox(-2.0F, -3.0F, -2.0F, 4.0F, 5.0F, 4.0F, new CubeDeformation(0.03F)), PartPose.offsetAndRotation(0.0F, 0.0F, 3.0F, 0.0F, 0.8378F, -0.1047F));
    
            PartDefinition pd_rear_flank_L_r1 = pd_shield_left.addOrReplaceChild("pd_rear_flank_L_r1", CubeListBuilder.create().texOffs(47, 128).addBox(-2.0F, -3.0F, -2.0F, 4.0F, 5.0F, 4.0F, new CubeDeformation(0.05F)), PartPose.offsetAndRotation(-2.0F, 0.0F, 1.0F, 0.0F, 0.6632F, -0.1396F));
    
            PartDefinition pd_mid_arc_L_r1 = pd_shield_left.addOrReplaceChild("pd_mid_arc_L_r1", CubeListBuilder.create().texOffs(30, 128).addBox(-2.0F, -3.0F, -2.0F, 3.0F, 5.0F, 5.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(-3.0F, 0.0F, -3.0F, 0.0F, 0.1745F, -0.1745F));
    
            PartDefinition pd_shoulder_cap_L_r1 = pd_shield_left.addOrReplaceChild("pd_shoulder_cap_L_r1", CubeListBuilder.create().texOffs(15, 128).addBox(-2.0F, -1.0F, -2.0F, 3.0F, 1.0F, 4.0F, new CubeDeformation(0.03F)), PartPose.offsetAndRotation(-2.0F, -3.0F, -6.0F, 0.0F, -0.4538F, -0.2443F));
    
            PartDefinition pd_shoulder_guard_L_r1 = pd_shield_left.addOrReplaceChild("pd_shoulder_guard_L_r1", CubeListBuilder.create().texOffs(0, 128).addBox(-2.0F, -3.0F, -2.0F, 3.0F, 5.0F, 4.0F, new CubeDeformation(0.05F)), PartPose.offsetAndRotation(-2.0F, 0.0F, -7.0F, 0.0F, -0.4538F, -0.1396F));
    
            PartDefinition pd_shield_right = turret_head.addOrReplaceChild("pd_shield_right", CubeListBuilder.create(), PartPose.offset(6.0F, -3.0F, 4.0F));
    
            PartDefinition pd_anchor_leg_R_r1 = pd_shield_right.addOrReplaceChild("pd_anchor_leg_R_r1", CubeListBuilder.create().texOffs(53, 150).addBox(-1.0F, -1.0F, -1.0F, 3.0F, 2.0F, 2.0F, new CubeDeformation(0.02F)), PartPose.offsetAndRotation(0.0F, 4.0F, 2.0F, 0.0F, -0.5934F, 0.2793F));
    
            PartDefinition pd_rim_strut_b_R_r1 = pd_shield_right.addOrReplaceChild("pd_rim_strut_b_R_r1", CubeListBuilder.create().texOffs(44, 150).addBox(-1.0F, -1.0F, -1.0F, 2.0F, 1.0F, 2.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(1.0F, 0.0F, 3.0F, 0.0F, -0.6981F, 0.1047F));
    
            PartDefinition pd_rim_tail_R_r1 = pd_shield_right.addOrReplaceChild("pd_rim_tail_R_r1", CubeListBuilder.create().texOffs(33, 150).addBox(-2.0F, -2.0F, 0.0F, 4.0F, 3.0F, 1.0F, new CubeDeformation(-0.02F)), PartPose.offsetAndRotation(-1.0F, 0.0F, 5.0F, 0.0F, -0.4538F, 0.0698F));
    
            PartDefinition pd_rim_rear_R_r1 = pd_shield_right.addOrReplaceChild("pd_rim_rear_R_r1", CubeListBuilder.create().texOffs(20, 150).addBox(0.0F, -2.0F, -2.0F, 1.0F, 3.0F, 5.0F, new CubeDeformation(0.02F)), PartPose.offsetAndRotation(2.0F, 0.0F, 2.0F, 0.0F, -0.7679F, 0.1745F));
    
            PartDefinition pd_rim_strut_f_R_r1 = pd_shield_right.addOrReplaceChild("pd_rim_strut_f_R_r1", CubeListBuilder.create().texOffs(13, 150).addBox(-1.0F, -1.0F, 0.0F, 2.0F, 1.0F, 1.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(4.0F, 0.0F, -3.0F, 0.0F, -0.1745F, 0.1745F));
    
            PartDefinition pd_rim_mid_R_r1 = pd_shield_right.addOrReplaceChild("pd_rim_mid_R_r1", CubeListBuilder.create().texOffs(0, 150).addBox(0.0F, -2.0F, -2.0F, 1.0F, 3.0F, 5.0F, new CubeDeformation(0.02F)), PartPose.offsetAndRotation(5.0F, 0.0F, -3.0F, 0.0F, -0.2094F, 0.2094F));
    
            PartDefinition pd_tail_claw_R_r1 = pd_shield_right.addOrReplaceChild("pd_tail_claw_R_r1", CubeListBuilder.create().texOffs(112, 139).addBox(-1.0F, -2.0F, -1.0F, 3.0F, 4.0F, 2.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(-3.0F, -1.0F, 4.0F, 0.0F, -0.4189F, 0.0F));
    
            PartDefinition pd_rear_arc_R_r1 = pd_shield_right.addOrReplaceChild("pd_rear_arc_R_r1", CubeListBuilder.create().texOffs(95, 139).addBox(-2.0F, -3.0F, -2.0F, 4.0F, 5.0F, 4.0F, new CubeDeformation(0.03F)), PartPose.offsetAndRotation(0.0F, 0.0F, 3.0F, 0.0F, -0.8378F, 0.1047F));
    
            PartDefinition pd_rear_flank_R_r1 = pd_shield_right.addOrReplaceChild("pd_rear_flank_R_r1", CubeListBuilder.create().texOffs(78, 139).addBox(-2.0F, -3.0F, -2.0F, 4.0F, 5.0F, 4.0F, new CubeDeformation(0.05F)), PartPose.offsetAndRotation(2.0F, 0.0F, 1.0F, 0.0F, -0.6632F, 0.1396F));
    
            PartDefinition pd_mid_arc_R_r1 = pd_shield_right.addOrReplaceChild("pd_mid_arc_R_r1", CubeListBuilder.create().texOffs(61, 139).addBox(-1.0F, -3.0F, -2.0F, 3.0F, 5.0F, 5.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(3.0F, 0.0F, -3.0F, 0.0F, -0.1745F, 0.1745F));
    
            PartDefinition pd_shoulder_cap_R_r1 = pd_shield_right.addOrReplaceChild("pd_shoulder_cap_R_r1", CubeListBuilder.create().texOffs(46, 139).addBox(-1.0F, -1.0F, -2.0F, 3.0F, 1.0F, 4.0F, new CubeDeformation(0.03F)), PartPose.offsetAndRotation(2.0F, -3.0F, -6.0F, 0.0F, 0.4538F, 0.2443F));
    
            PartDefinition pd_shoulder_guard_R_r1 = pd_shield_right.addOrReplaceChild("pd_shoulder_guard_R_r1", CubeListBuilder.create().texOffs(31, 139).addBox(-1.0F, -3.0F, -2.0F, 3.0F, 5.0F, 4.0F, new CubeDeformation(0.05F)), PartPose.offsetAndRotation(2.0F, 0.0F, -7.0F, 0.0F, 0.4538F, 0.1396F));
    
            PartDefinition pd_wedge_left = turret_head.addOrReplaceChild("pd_wedge_left", CubeListBuilder.create(), PartPose.offset(-8.0F, -3.0F, -9.0F));
    
            PartDefinition pd_wedge_bevel_b_L_r1 = pd_wedge_left.addOrReplaceChild("pd_wedge_bevel_b_L_r1", CubeListBuilder.create().texOffs(86, 150).addBox(-1.0F, -2.0F, 0.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(-0.05F)), PartPose.offsetAndRotation(-1.0F, 0.0F, 3.0F, 0.0F, -0.4538F, -0.1396F));
    
            PartDefinition pd_wedge_bevel_f_L_r1 = pd_wedge_left.addOrReplaceChild("pd_wedge_bevel_f_L_r1", CubeListBuilder.create().texOffs(77, 150).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(0.0F, 0.0F, -1.0F, 0.0F, 0.5585F, -0.1396F));
    
            PartDefinition pd_wedge_core_L_r1 = pd_wedge_left.addOrReplaceChild("pd_wedge_core_L_r1", CubeListBuilder.create().texOffs(64, 150).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 3.0F, 4.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(-1.0F, 0.0F, 1.0F, 0.0F, 0.1047F, -0.1396F));
    
            PartDefinition pd_wedge_right = turret_head.addOrReplaceChild("pd_wedge_right", CubeListBuilder.create(), PartPose.offset(8.0F, -3.0F, -9.0F));
    
            PartDefinition pd_wedge_bevel_b_R_r1 = pd_wedge_right.addOrReplaceChild("pd_wedge_bevel_b_R_r1", CubeListBuilder.create().texOffs(117, 150).addBox(-1.0F, -2.0F, 0.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(-0.05F)), PartPose.offsetAndRotation(1.0F, 0.0F, 3.0F, 0.0F, 0.4538F, 0.1396F));
    
            PartDefinition pd_wedge_bevel_f_R_r1 = pd_wedge_right.addOrReplaceChild("pd_wedge_bevel_f_R_r1", CubeListBuilder.create().texOffs(108, 150).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(-0.04F)), PartPose.offsetAndRotation(0.0F, 0.0F, -1.0F, 0.0F, -0.5585F, 0.1396F));
    
            PartDefinition pd_wedge_core_R_r1 = pd_wedge_right.addOrReplaceChild("pd_wedge_core_R_r1", CubeListBuilder.create().texOffs(95, 150).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 3.0F, 4.0F, new CubeDeformation(0.04F)), PartPose.offsetAndRotation(1.0F, 0.0F, 1.0F, 0.0F, -0.1047F, 0.1396F));
    
            PartDefinition pd_crown = turret_head.addOrReplaceChild("pd_crown", CubeListBuilder.create(), PartPose.offset(0.0F, -6.0F, 0.0F));
    
            PartDefinition pd_crown_R_r1 = pd_crown.addOrReplaceChild("pd_crown_R_r1", CubeListBuilder.create().texOffs(13, 159).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 2.0F, 4.0F, new CubeDeformation(0.03F)), PartPose.offsetAndRotation(4.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.4887F));
    
            PartDefinition pd_crown_L_r1 = pd_crown.addOrReplaceChild("pd_crown_L_r1", CubeListBuilder.create().texOffs(0, 159).addBox(-1.0F, -2.0F, -2.0F, 2.0F, 2.0F, 4.0F, new CubeDeformation(0.03F)), PartPose.offsetAndRotation(-4.0F, 0.0F, 0.0F, 0.0F, 0.0F, -0.4887F));
    
            PartDefinition shell_casing = bone.addOrReplaceChild("shell_casing", CubeListBuilder.create().texOffs(32, 187).addBox(-0.6F, -0.5F, -1.3F, 1.2F, 1.0F, 2.6F, new CubeDeformation(0.0F)), PartPose.offset(0.0F, 0.0F, 0.0F));
    
            return LayerDefinition.create(meshdefinition, 128, 256);
        }

    @Override
    public void setupAnim(TurretConstructEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        // 纯几何模型：姿态动画由渲染器按实体状态直接改写 ModelPart 完成
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer vertexConsumer, int packedLight, int packedOverlay, float red, float green, float blue, float alpha) {
        bone.render(poseStack, vertexConsumer, packedLight, packedOverlay, red, green, blue, alpha);
    }
}
