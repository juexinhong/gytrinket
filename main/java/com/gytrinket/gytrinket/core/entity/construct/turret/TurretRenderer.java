package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.entity.construct.ConstructAnimationMath;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructAnimRenderer;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructBuffers;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructMesh;
import com.gytrinket.shared.client.EmissiveModel;
import com.gytrinket.shared.client.ConstructDetail;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 炮台构造体渲染器（4 种形态实时切换 + 固定四足下盘 / 独立平面回转轴 / 独立耳轴俯仰 / 独立动态抛壳池）
 * <p>
 * 三级真实机械关节结构：
 * <ol>
 *   <li>{@code base_legs}：四足重装底座与下层齿圈，始终锁死在部署锚定朝向（{@code baseYaw}）永不转动；</li>
 *   <li>{@code turret_yaw}：上方水平回转转盘、机甲双叉臂摇架、4 组镀铬液压缸与八角耳轴鼓轮，绕水平转轴 360° 旋转追踪偏航；</li>
 *   <li>{@code turret_head}：炮台腹甲云台鞍座、反应堆核心与双轨炮管，绕双叉臂耳轴独立完成 {@code [-90°, +90°]} 全向俯仰与双管交替后坐；</li>
 *   <li>独立弹壳渲染池：每枚抛出的黄铜弹壳使用独立三维抛物线在世界相对空间中完整飞完，高速连射绝不互相打断消失。</li>
 * </ol>
 */
public class TurretRenderer extends LivingEntityRenderer<TurretConstructEntity, EntityModel<TurretConstructEntity>> {
    private static final ResourceLocation BASE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret1.png");
    private static final ResourceLocation BASE_GLOW =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret2.png");

    private static final ResourceLocation POINT_DEFENSE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret_point_defense1.png");
    private static final ResourceLocation POINT_DEFENSE_GLOW =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret_point_defense2.png");

    private static final ResourceLocation WAR_MACHINE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret_war_machine1.png");
    private static final ResourceLocation WAR_MACHINE_GLOW =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret_war_machine2.png");

    private static final ResourceLocation MAX_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret_max1.png");
    private static final ResourceLocation MAX_GLOW =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/turret_max2.png");

    /** 单个支腿部件及其斜向滑轨方向与级联行程系数 */
    private final org.joml.Quaternionf shellRotation = new org.joml.Quaternionf();

    private record LegSlidePart(ModelPart part, float dirX, float dirZ, float travelWeight, boolean dropsToGround) {}

    /** 4 种炮台模型共享的部件引用缓存，避免每帧字符串查找；变体特有侧翼部件按 hasChild 安全绑定 */
    private record VariantParts(
            ConstructDetail<TurretConstructEntity> detail,
            @Nullable TurretMesh[] meshes,
            @Nullable ConstructMesh shellMesh,
            ModelPart bone,
            EmissiveModel glow,
            ModelPart baseLegs,
            List<LegSlidePart> legSlideParts,
            ModelPart turretYaw,
            ModelPart turretHead,
            @Nullable ModelPart core,
            @Nullable ModelPart spine,
            @Nullable ModelPart crown,
            List<ModelPart> leftWings,
            List<ModelPart> rightWings,
            ModelPart barrelLeft,
            ModelPart barrelRight,
            ModelPart shellCasing
    ) {
        private static final String[] LEFT_WING_NAMES = {
                "cradle_left", "wm_wing_left", "wm_rear_left", "pd_shield_left", "pd_wedge_left"
        };
        private static final String[] RIGHT_WING_NAMES = {
                "cradle_right", "wm_wing_right", "wm_rear_right", "pd_shield_right", "pd_wedge_right"
        };

        static VariantParts bind(EntityModel<TurretConstructEntity> model, ModelPart rootBone,
                                 EntityRendererProvider.Context context, ResourceLocation texture, ResourceLocation glow) {
            ModelPart baseLegs = rootBone.getChild("base_legs");
            ModelPart turretYaw = rootBone.getChild("turret_yaw");
            ModelPart head = turretYaw.getChild("turret_head");
            ModelPart shell = rootBone.getChild("shell_casing");

            List<LegSlidePart> legs = new ArrayList<>();
            bindLegQuad(baseLegs, legs, "br", 1.0F, 1.0F);
            bindLegQuad(baseLegs, legs, "bl", -1.0F, 1.0F);
            bindLegQuad(baseLegs, legs, "fr", 1.0F, -1.0F);
            bindLegQuad(baseLegs, legs, "fl", -1.0F, -1.0F);

            List<ModelPart> left = new ArrayList<>();
            for (String name : LEFT_WING_NAMES) {
                if (head.hasChild(name)) {
                    left.add(head.getChild(name));
                }
            }
            List<ModelPart> right = new ArrayList<>();
            for (String name : RIGHT_WING_NAMES) {
                if (head.hasChild(name)) {
                    right.add(head.getChild(name));
                }
            }
            EmissiveModel emission = EmissiveModel.bake(context.getResourceManager(), glow, rootBone);
            var detail = new ConstructDetail<>(model, rootBone, emission);
            var meshes = TurretMesh.bake(context.getResourceManager(), texture, rootBone, detail, emission);
            var shellMesh = meshes == null ? null : ConstructMesh.bake(context.getResourceManager(), texture,
                    shell, cube -> true, cube -> false, cube -> false);
            return new VariantParts(
                    detail, meshes, shellMesh,
                    rootBone,
                    emission,
                    baseLegs,
                    List.copyOf(legs),
                    turretYaw,
                    head,
                    head.hasChild("core") ? head.getChild("core") : null,
                    head.hasChild("spine") ? head.getChild("spine") : null,
                    head.hasChild("pd_crown") ? head.getChild("pd_crown") : null,
                    List.copyOf(left),
                    List.copyOf(right),
                    head.getChild("barrel_left"),
                    head.getChild("barrel_right"),
                    shell
            );
        }

        private static void bindLegQuad(ModelPart baseLegs, List<LegSlidePart> out,
                                        String prefix, float dirX, float dirZ) {
            addLegIfPresent(baseLegs, out, "leg_" + prefix + "_claw_r1", dirX, dirZ, 1.00F, true);
            addLegIfPresent(baseLegs, out, "leg_" + prefix + "_foot_r1", dirX, dirZ, 0.92F, true);
            addLegIfPresent(baseLegs, out, "leg_" + prefix + "_knee_trim_r1", dirX, dirZ, 0.62F, false);
            addLegIfPresent(baseLegs, out, "leg_" + prefix + "_knee_armor_r1", dirX, dirZ, 0.62F, false);
            addLegIfPresent(baseLegs, out, "leg_" + prefix + "_strut_r1", dirX, dirZ, 0.34F, false);
        }

        private static void addLegIfPresent(ModelPart baseLegs, List<LegSlidePart> out,
                                            String name, float dirX, float dirZ,
                                            float travelWeight, boolean dropsToGround) {
            if (baseLegs.hasChild(name)) {
                out.add(new LegSlidePart(baseLegs.getChild(name), dirX, dirZ, travelWeight, dropsToGround));
            }
        }
    }

    private final VariantParts baseParts;
    private final VariantParts pointDefenseParts;
    private final VariantParts warMachineParts;
    private final VariantParts maxParts;

    public TurretRenderer(EntityRendererProvider.Context context) {
        super(context, new TurretEntityModel(context.bakeLayer(TurretEntityModel.LAYER_LOCATION)), 0.35F);
        TurretEntityModel baseModel = (TurretEntityModel) this.model;
        TurretPointDefenseEntityModel pdModel = new TurretPointDefenseEntityModel(
                context.bakeLayer(TurretPointDefenseEntityModel.LAYER_LOCATION));
        TurretWarMachineEntityModel wmModel = new TurretWarMachineEntityModel(
                context.bakeLayer(TurretWarMachineEntityModel.LAYER_LOCATION));
        TurretMaxEntityModel maxModel = new TurretMaxEntityModel(
                context.bakeLayer(TurretMaxEntityModel.LAYER_LOCATION));

        this.baseParts = VariantParts.bind(baseModel, baseModel.getRootPart(), context, BASE_TEXTURE, BASE_GLOW);
        this.pointDefenseParts = VariantParts.bind(pdModel, pdModel.getRootPart(), context, POINT_DEFENSE_TEXTURE, POINT_DEFENSE_GLOW);
        this.warMachineParts = VariantParts.bind(wmModel, wmModel.getRootPart(), context, WAR_MACHINE_TEXTURE, WAR_MACHINE_GLOW);
        this.maxParts = VariantParts.bind(maxModel, maxModel.getRootPart(), context, MAX_TEXTURE, MAX_GLOW);

        this.addLayer(new RenderLayer<>(this) {
            @Override
            public void render(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
                               TurretConstructEntity entity, float limbSwing, float limbSwingAmount,
                               float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
                if (TurretRenderer.this.model instanceof TurretMesh mesh) {
                    mesh.draw(poseStack, bufferSource.getBuffer(mesh.lights), true, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
                } else {
                    EmissiveModel glow = pickVariantParts(entity).glow();
                    VertexConsumer glowBuffer = bufferSource.getBuffer(RenderType.eyes(glow.texture()));
                    glow.posedRoot().render(poseStack, glowBuffer, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
                }
            }
        });
    }

    @Override
    protected float getShadowRadius(TurretConstructEntity entity) {
        float base = super.getShadowRadius(entity);
        if (entity.isDeathAnimating()) {
            return base * (1.0F - entity.getDeathAnimProgress(0.0F));
        }
        if (entity.isSpawnAnimating()) {
            return base * entity.getSpawnAnimProgress(0.0F);
        }
        return base;
    }

    @Override
    public void render(TurretConstructEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        VariantParts parts = pickVariantParts(entity);
        if (entity.isDeathAnimating() || entity.isSpawnAnimating()) {
            applySplitTurretAnimation(parts, entity, partialTicks, false);
            poseStack.pushPose();
            float entityScale = entity.getScale();
            poseStack.scale(entityScale, entityScale, entityScale);
            float bodyYaw = Mth.rotLerp(partialTicks, entity.yBodyRotO, entity.yBodyRot);
            this.setupRotations(entity, poseStack, this.getBob(entity, partialTicks), bodyYaw, partialTicks, entityScale);
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            this.scale(entity, poseStack, partialTicks);
            poseStack.translate(0.0F, -1.501F, 0.0F);

            if (entity.isDeathAnimating()) {
                ConstructAnimRenderer.renderShatterDeath(
                        entity, parts.bone(), getTextureLocation(entity), parts.glow(), true,
                        partialTicks, poseStack, bufferSource, packedLight);
            } else {
                ConstructAnimationMath.TurretSpawnPose sp =
                        ConstructAnimationMath.computeTurretSpawnPose(entity.getSpawnAnimProgress(partialTicks));
                applyTurretMechanicalSpawnPose(parts, sp);
                ConstructAnimRenderer.renderArticulatedSpawnPass(
                        parts.bone(), getTextureLocation(entity), parts.glow(), true,
                        sp.alpha(), sp.glowIntensity(), sp.whiteOverlay(), entity.hurtTime > 0,
                        poseStack, bufferSource, packedLight);
            }
            poseStack.popPose();
            renderEjectedShells(parts, entity, partialTicks, poseStack, bufferSource, packedLight);
            return;
        }

        double distance = entityRenderDispatcher.distanceToSqr(entity);
        this.model = parts.detail().selectTurret(entity, distance);
        if (!entity.isInvisible() && ConstructBuffers.isWorldBuffer(bufferSource)) {
            if (parts.meshes() != null
                    && distance > 16.0 * entity.getScale() * entity.getScale()) {
                this.model = parts.meshes()[model == parts.detail() ? 1 : 0];
            }
            if (ConstructDetail.isCrowded() || model instanceof TurretMesh && ConstructDetail.isGrouped()) {
                RenderType lights = model instanceof TurretMesh mesh ? mesh.lights : RenderType.eyes(parts.glow().texture());
                bufferSource = ConstructBuffers.forEntity(bufferSource, getTextureLocation(entity), lights);
            }
        }
        applySplitTurretAnimation(parts, entity, partialTicks, model instanceof TurretMesh);
        super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
        renderEjectedShells(parts, entity, partialTicks, poseStack, bufferSource, packedLight);
    }

    private VariantParts pickVariantParts(TurretConstructEntity entity) {
        boolean wm = entity.hasWarMachine();
        boolean pd = entity.hasPointDefense();
        if (wm && pd) {
            return this.maxParts;
        }
        if (wm) {
            return this.warMachineParts;
        }
        if (pd) {
            return this.pointDefenseParts;
        }
        return this.baseParts;
    }

    /**
     * 驱动三级机械关节姿态：
     * <ul>
     *   <li>{@code base_legs}：完全不动（锚定在 {@code baseYaw}）；</li>
     *   <li>{@code turret_yaw}：绕平面回转轴旋转相对偏航角 {@code (interpYaw - baseYaw)}；</li>
     *   <li>{@code turret_head}：绕双叉臂耳轴独立全向俯仰 {@code [-90°, +90°]} 并叠加瞬时后坐震感；</li>
     *   <li>{@code barrel_right / barrel_left}：与实际出弹侧一一对应独立液压后坐。</li>
     * </ul>
     */
    private static void applySplitTurretAnimation(VariantParts parts, TurretConstructEntity entity,
                                                  float partialTick, boolean baked) {
        parts.bone().resetPose();
        // 关节网格已包含这些部件的静止姿态。入场、死亡和原模型路径始终完整复位。
        if (!baked) {
            parts.baseLegs().resetPose();
            for (LegSlidePart leg : parts.legSlideParts()) leg.part().resetPose();
            if (parts.core() != null) parts.core().resetPose();
            if (parts.spine() != null) parts.spine().resetPose();
            if (parts.crown() != null) parts.crown().resetPose();
            for (ModelPart part : parts.leftWings()) part.resetPose();
            for (ModelPart part : parts.rightWings()) part.resetPose();
        }
        parts.turretYaw().resetPose();
        parts.turretHead().resetPose();
        parts.barrelLeft().resetPose();
        parts.barrelRight().resetPose();
        parts.shellCasing().resetPose();
        // 主体与自发光层渲染期间隐藏模板弹壳，由 renderEjectedShells 独立绘制全部飞行中弹壳
        parts.shellCasing().visible = false;

        // 1. 平面回转轴偏航：仅旋转 turret_yaw（上方转盘 + 双叉臂 + 液压缸 + 炮台），四条机械支腿纹丝不动
        float interpYaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        float deltaYawDeg = Mth.wrapDegrees(interpYaw - entity.getBaseYaw());
        parts.turretYaw().yRot = deltaYawDeg * Mth.DEG_TO_RAD;

        // 2. 炮台主体独立俯仰 + 开火瞬时后坐震感
        float aimPitchDeg = TurretConstructEntity.clampPitch(entity.getInterpolatedAimPitch(partialTick));
        // 经 LivingEntityRenderer 的 scale(-1,-1,1) + rotY(180-baseYaw) 后：
        // ModelPart +X 对应实体左侧（barrel_right），-X 对应实体右侧（barrel_left）
        float sinceEntityLeft = entity.getTicksSinceLeftShot(partialTick);
        float sinceEntityRight = entity.getTicksSinceRightShot(partialTick);
        float kickModelPosX = TurretAnimationPose.computeHeadKickFactor(sinceEntityLeft);
        float kickModelNegX = TurretAnimationPose.computeHeadKickFactor(sinceEntityRight);
        float maxKick = Math.max(kickModelPosX, kickModelNegX);

        parts.turretHead().z += TurretAnimationPose.HEAD_MAX_KICK_Z * maxKick;
        parts.turretHead().xRot = (aimPitchDeg - TurretAnimationPose.HEAD_MAX_KICK_PITCH_DEG * maxKick) * Mth.DEG_TO_RAD;
        parts.turretHead().yRot = ((kickModelPosX - kickModelNegX) * TurretAnimationPose.HEAD_MAX_KICK_YAW_DEG) * Mth.DEG_TO_RAD;

        // 3. 左右双轨炮管独立液压后坐（战争机器增幅炮轨挂在对应炮管子级自动同步后坐）
        parts.barrelRight().z += TurretAnimationPose.computeBarrelRecoilZ(sinceEntityLeft);
        parts.barrelLeft().z += TurretAnimationPose.computeBarrelRecoilZ(sinceEntityRight);
    }

    /**
     * 在常规三级机械关节姿态之上叠加炮台入场的四阶段纯刚体机械传动展开（全程零缩放变形）：
     * 四足支腿沿斜向导轨刚体滑出并垂直压紧地面 -> 中央转盘垂直升起并 45° 分度旋锁 ->
     * 核心/前脊与两侧摇架/导弹翼/护盾先后两段滑轨咬合 -> 双轨炮管先横向卡上滑轨再错峰直线前推死锁。
     */
    private static void applyTurretMechanicalSpawnPose(VariantParts parts,
                                                       ConstructAnimationMath.TurretSpawnPose sp) {
        for (LegSlidePart leg : parts.legSlideParts()) {
            float slide = sp.legRetractDiagPx() * leg.travelWeight();
            leg.part().x -= leg.dirX() * slide;
            leg.part().z -= leg.dirZ() * slide;
            if (leg.dropsToGround()) {
                leg.part().y += sp.legDropOffsetY();
            }
        }

        parts.turretYaw().y += sp.yawOffsetY();
        parts.turretYaw().yRot += sp.yawRotOffsetRad();

        parts.turretHead().xRot += sp.headPitchOffsetRad();

        for (ModelPart part : parts.leftWings()) {
            part.x += sp.wingRetractX();
            part.z += sp.wingLatchZ();
            part.zRot += sp.wingFoldRotRad();
        }
        for (ModelPart part : parts.rightWings()) {
            part.x -= sp.wingRetractX();
            part.z += sp.wingLatchZ();
            part.zRot -= sp.wingFoldRotRad();
        }

        if (parts.core() != null) {
            parts.core().y += sp.coreOffsetY();
        }
        if (parts.crown() != null) {
            parts.crown().y += sp.coreOffsetY();
        }

        if (parts.spine() != null) {
            parts.spine().z += sp.spineOffsetZ();
        }

        // 双轨炮管：先横向卡入导轨（左 +X / 右 -X 为向内收拢），再沿纵轨向前推出锁死
        parts.barrelLeft().x += sp.barrelTrackOffsetX();
        parts.barrelLeft().z += sp.leftBarrelOffsetZ();
        parts.barrelRight().x -= sp.barrelTrackOffsetX();
        parts.barrelRight().z += sp.rightBarrelOffsetZ();
    }

    /**
     * 在世界相对空间中独立渲染每一枚飞行中的抛洒黄铜弹壳：
     * 高频连射时各枚弹壳互不干扰、沿自身随机向身后抛物线完整飞完。
     */
    private void renderEjectedShells(VariantParts parts,
                                     TurretConstructEntity entity,
                                     float partialTick,
                                     PoseStack poseStack,
                                     MultiBufferSource bufferSource,
                                     int packedLight) {
        List<TurretAnimationPose.EjectedShell> shells = entity.getClientEjectedShells();
        if (shells.isEmpty()) {
            return;
        }
        ModelPart shellPart = parts.shellCasing();
        // 仅普通世界的已烘焙炮台复用壳体网格。特殊渲染保留原版模型。
        ConstructMesh shellMesh = model instanceof TurretMesh && !entity.isDeathAnimating()
                && !entity.isSpawnAnimating() ? parts.shellMesh() : null;
        if (shellMesh == null) {
            shellPart.resetPose();
            shellPart.visible = true;
        }

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(getTextureLocation(entity)));
        float nowTick = entity.tickCount + partialTick;
        // 大群远景只稀疏绘制抛出的弹壳。用出生刻固定选择，避免抛射途中闪烁。
        // 刚抛出的两刻保留，分散各炮台的取样相位，不影响子弹和左右炮管的动作。
        boolean distant = (model == parts.detail() || (parts.meshes() != null && model == parts.meshes()[1]))
                && shells.size() >= 12
                && !entity.isDeathAnimating() && !entity.isSpawnAnimating();
        int stride = ConstructDetail.isCrowded() ? 3 : 2;
        float keepTicks = stride == 3 ? 2.0F : 4.0F;
        // 一组弹壳共享一层矩阵栈。逐枚还原父矩阵，保留独立的抛物线、旋转与末段缩放。
        var parent = poseStack.last();
        poseStack.pushPose();
        try {
            var pose = poseStack.last();
            for (int i = 0; i < shells.size(); i++) {
                var shell = shells.get(i);
                if (distant && nowTick - shell.spawnTick() >= keepTicks
                        && ((int) shell.spawnTick() + entity.getId()) % stride != 0) continue;
                TurretAnimationPose.SampledShell sampled = TurretAnimationPose.sampleShell(shell, nowTick);
                if (!sampled.visible() || sampled.scale() <= 0.01F) {
                    continue;
                }
                pose.pose().set(parent.pose());
                pose.normal().set(parent.normal());
                poseStack.translate(sampled.offsetX(), sampled.offsetY(), sampled.offsetZ());
                poseStack.mulPose(shellRotation.rotationYXZ(sampled.rotY(), sampled.rotX(), sampled.rotZ()));
                float s = sampled.scale();
                poseStack.scale(-s, -s, s);
                if (shellMesh != null) {
                    shellMesh.render(pose, consumer, 0, false, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
                } else {
                    shellPart.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
                }
            }
        } finally {
            poseStack.popPose();
            shellPart.visible = false;
        }
    }

    @Override
    public ResourceLocation getTextureLocation(TurretConstructEntity entity) {
        boolean wm = entity.hasWarMachine();
        boolean pd = entity.hasPointDefense();
        if (wm && pd) {
            return MAX_TEXTURE;
        }
        if (wm) {
            return WAR_MACHINE_TEXTURE;
        }
        if (pd) {
            return POINT_DEFENSE_TEXTURE;
        }
        return BASE_TEXTURE;
    }


    @Override
    protected void scale(TurretConstructEntity entity, PoseStack poseStack, float partialTickTime) {
        // 实体大小倍率（含便携炮台 +50% 放大）已由 LivingEntityRenderer 通过 entity.getScale() 自动应用，渲染比例维持 0.9F 不变
        poseStack.scale((float) TurretAimMath.MODEL_RENDER_SCALE,
                (float) TurretAimMath.MODEL_RENDER_SCALE,
                (float) TurretAimMath.MODEL_RENDER_SCALE);
    }

    @Override
    protected void setupRotations(TurretConstructEntity entity, PoseStack poseStack, float ageInTicks,
                                  float rotationYaw, float partialTick, float scale) {
        // 仅对齐固定四足底座的锚定偏航角 baseYaw，使 4 条机械支腿始终固定不转；
        // 实际水平索敌转向交由 turret_yaw 平面回转轴完成，俯仰交由 turret_head 耳轴完成
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - entity.getBaseYaw()));
    }

    @Override
    protected void renderNameTag(TurretConstructEntity entity, Component displayName, PoseStack poseStack,
                                 MultiBufferSource bufferSource, int packedLight, float partialTick) {
        // 构造体不渲染头顶名牌
    }

    @Override
    protected int getBlockLightLevel(TurretConstructEntity entity, BlockPos pos) {
        return entity.level().getBrightness(LightLayer.BLOCK, pos);
    }
}
