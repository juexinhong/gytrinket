package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.gytrinket.core.entity.construct.ConstructAnimationMath;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructAnimRenderer;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;

/**
 * 无人机构造体渲染器（标准 Minecraft 实体渲染，不依赖 GeckoLib）
 * <p>
 * 三种变体各有一套原生模型与贴图，渲染时按实体效果切换 {@link #model}：
 * 普通无人机（drone）/ 突击无人机（assaultdrone）/ 防御无人机（defense_drone）。
 * 发光层复用同一模型，换发光贴图再画一遍。
 */
public class DroneRenderer extends LivingEntityRenderer<DroneConstructEntity, EntityModel<DroneConstructEntity>> {
    private static final ResourceLocation DRONE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/drone1.png");
    private static final ResourceLocation DRONE_GLOW =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/drone2.png");
    private static final ResourceLocation ASSAULT_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/assaultdrone1.png");
    private static final ResourceLocation ASSAULT_GLOW =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/assaultdrone2.png");
    private static final ResourceLocation DEFENSE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/defense_drone1.png");
    private static final ResourceLocation DEFENSE_GLOW =
            ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/entity/defense_drone2.png");

    /** 普通 / 突击无人机可独立后坐的前置发射翼与散热环部件引用（主体核心 bone7 保持静止） */
    private record DroneRecoilParts(
            @javax.annotation.Nullable ModelPart frontLeft,
            @javax.annotation.Nullable ModelPart frontRight,
            @javax.annotation.Nullable ModelPart topRing,
            @javax.annotation.Nullable ModelPart bottomRing
    ) {
        static DroneRecoilParts bind(ModelPart root) {
            return new DroneRecoilParts(
                    root.hasChild("bone2") ? root.getChild("bone2") : null,
                    root.hasChild("bone6") ? root.getChild("bone6") : null,
                    root.hasChild("bone4") ? root.getChild("bone4") : null,
                    root.hasChild("bone5") ? root.getChild("bone5") : null
            );
        }

        void reset() {
            if (frontLeft != null) frontLeft.resetPose();
            if (frontRight != null) frontRight.resetPose();
            if (topRing != null) topRing.resetPose();
            if (bottomRing != null) bottomRing.resetPose();
        }

        void applyRecoil(float recoil) {
            if (recoil <= 0.001F) return;
            // bone7 预置 -135° 偏航，其局部 (+X, -Z) 方向精确对应开火反方向（正后方）
            float backKick = 1.9F * recoil;
            if (frontLeft != null) {
                frontLeft.x += backKick;
                frontLeft.z -= backKick;
            }
            if (frontRight != null) {
                frontRight.x += backKick;
                frontRight.z -= backKick;
            }
            // 上下装甲环轻微向外张开作机械泄压反馈
            float vent = 0.70F * recoil;
            if (topRing != null) topRing.y -= vent;
            if (bottomRing != null) bottomRing.y += vent;
        }
    }

    private final EntityModel<DroneConstructEntity> normalModel;
    private final EntityModel<DroneConstructEntity> assaultModel;
    private final EntityModel<DroneConstructEntity> defenseModel;
    private final ModelPart normalRoot;
    private final ModelPart assaultRoot;
    private final ModelPart defenseRoot;
    private final DroneRecoilParts normalRecoilParts;
    private final DroneRecoilParts assaultRecoilParts;

    public DroneRenderer(EntityRendererProvider.Context context) {
        // 原 GeckoLib 渲染器没有阴影（EntityRenderer.shadowRadius 默认 0）
        super(context, new DroneEntityModel(context.bakeLayer(DroneEntityModel.LAYER_LOCATION)), 0.0F);
        DroneEntityModel normal = (DroneEntityModel) this.model;
        AssaultDroneEntityModel assault = new AssaultDroneEntityModel(
                context.bakeLayer(AssaultDroneEntityModel.LAYER_LOCATION));
        DefenseDroneEntityModel defense = new DefenseDroneEntityModel(
                context.bakeLayer(DefenseDroneEntityModel.LAYER_LOCATION));
        this.normalModel = normal;
        this.assaultModel = assault;
        this.defenseModel = defense;
        this.normalRoot = normal.getRootPart();
        this.assaultRoot = assault.getRootPart();
        this.defenseRoot = defense.getRootPart();
        this.normalRecoilParts = DroneRecoilParts.bind(this.normalRoot);
        this.assaultRecoilParts = DroneRecoilParts.bind(this.assaultRoot);

        // 发光层：同一模型 + 发光贴图
        this.addLayer(new RenderLayer<>(this) {
            @Override
            public void render(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
                               DroneConstructEntity entity, float limbSwing, float limbSwingAmount,
                               float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
                RenderType glowType;
                if (entity.isAssaultDrone()) {
                    glowType = RenderType.eyes(ASSAULT_GLOW);
                } else if (entity.isDefenseDrone()) {
                    glowType = RenderType.entityTranslucent(DEFENSE_GLOW);
                } else {
                    glowType = RenderType.eyes(DRONE_GLOW);
                }
                VertexConsumer glowBuffer = bufferSource.getBuffer(glowType);
                getParentModel().renderToBuffer(poseStack, glowBuffer, packedLight,
                        OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
            }
        });
    }

    @Override
    public void render(DroneConstructEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        this.model = pickModel(entity);
        this.normalRecoilParts.reset();
        this.assaultRecoilParts.reset();

        if (entity.isDeathAnimating() || entity.isSpawnAnimating()) {
            poseStack.pushPose();
            float entityScale = entity.getScale();
            poseStack.scale(entityScale, entityScale, entityScale);
            float bodyYaw = Mth.rotLerp(partialTicks, entity.yBodyRotO, entity.yBodyRot);
            this.setupRotations(entity, poseStack, this.getBob(entity, partialTicks), bodyYaw, partialTicks, entityScale);
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            this.scale(entity, poseStack, partialTicks);
            poseStack.translate(0.0F, -1.501F, 0.0F);

            ModelPart rootPart = pickRootPart(entity);
            ResourceLocation baseTex = getTextureLocation(entity);
            ResourceLocation glowTex = getGlowTextureLocation(entity);
            boolean additiveGlow = !entity.isDefenseDrone();

            if (entity.isDeathAnimating()) {
                ConstructAnimRenderer.renderShatterDeath(
                        entity, rootPart, baseTex, glowTex, additiveGlow,
                        partialTicks, poseStack, bufferSource, packedLight);
            } else {
                ConstructAnimationMath.SpawnStyle style = entity.isDefenseDrone()
                        ? ConstructAnimationMath.SpawnStyle.DEFENSE_DRONE
                        : ConstructAnimationMath.SpawnStyle.DRONE;
                ConstructAnimRenderer.renderMechanicalSpawn(
                        entity, rootPart, style, baseTex, glowTex, additiveGlow,
                        partialTicks, poseStack, bufferSource, packedLight);
            }
            poseStack.popPose();
            return;
        }

        // 局部部件开火后坐动画（整机保持静止，仅前置发射翼 / 外侧发射臂沿开火反方向后坐复位）
        float recoil = ConstructAnimationMath.computeAttackRecoilFactor(
                entity.getTicksSinceAttack(partialTicks),
                ConstructAnimationMath.DRONE_ATTACK_RECOIL_PEAK_TICKS,
                ConstructAnimationMath.DRONE_ATTACK_RECOIL_DURATION_TICKS);
        if (recoil > 0.001F) {
            if (entity.isDefenseDrone()) {
                poseStack.pushPose();
                float entityScale = entity.getScale();
                poseStack.scale(entityScale, entityScale, entityScale);
                float bodyYaw = Mth.rotLerp(partialTicks, entity.yBodyRotO, entity.yBodyRot);
                this.setupRotations(entity, poseStack, this.getBob(entity, partialTicks), bodyYaw, partialTicks, entityScale);
                poseStack.scale(-1.0F, -1.0F, 1.0F);
                this.scale(entity, poseStack, partialTicks);
                poseStack.translate(0.0F, -1.501F, 0.0F);
                ConstructAnimRenderer.renderSelectivePartRecoil(
                        entity, this.defenseRoot, DEFENSE_TEXTURE, DEFENSE_GLOW, false,
                        0.40F, 0.13F * recoil, poseStack, bufferSource, packedLight);
                poseStack.popPose();
                return;
            } else if (entity.isAssaultDrone()) {
                this.assaultRecoilParts.applyRecoil(recoil);
            } else {
                this.normalRecoilParts.applyRecoil(recoil);
            }
        }

        super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
    }

    private ModelPart pickRootPart(DroneConstructEntity entity) {
        if (entity.isAssaultDrone()) {
            return this.assaultRoot;
        }
        if (entity.isDefenseDrone()) {
            return this.defenseRoot;
        }
        return this.normalRoot;
    }

    private ResourceLocation getGlowTextureLocation(DroneConstructEntity entity) {
        if (entity.isAssaultDrone()) {
            return ASSAULT_GLOW;
        }
        if (entity.isDefenseDrone()) {
            return DEFENSE_GLOW;
        }
        return DRONE_GLOW;
    }

    private EntityModel<DroneConstructEntity> pickModel(DroneConstructEntity entity) {
        if (entity.isAssaultDrone()) {
            return this.assaultModel;
        }
        if (entity.isDefenseDrone()) {
            return this.defenseModel;
        }
        return this.normalModel;
    }

    @Override
    public ResourceLocation getTextureLocation(DroneConstructEntity entity) {
        if (entity.isAssaultDrone()) {
            return ASSAULT_TEXTURE;
        }
        if (entity.isDefenseDrone()) {
            return DEFENSE_TEXTURE;
        }
        return DRONE_TEXTURE;
    }

    @Override
    protected void renderNameTag(DroneConstructEntity entity, net.minecraft.network.chat.Component displayName,
                                 PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
                                 float partialTick) {
        // 不渲染无人机上方的名牌
    }

    @Override
    protected void setupRotations(DroneConstructEntity entity, PoseStack poseStack, float ageInTicks,
                                  float rotationYaw, float partialTicks, float scale) {
        // 位置偏移与原渲染器一致：防御无人机略低，其余抬高 0.3
        if (entity.isDefenseDrone()) {
            poseStack.translate(0.0D, -0.2D, 0.0D);
        } else {
            poseStack.translate(0.0D, 0.3D, 0.0D);
        }
        // 偏航：标准方向
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - rotationYaw));
        // 俯仰：绕机体横轴（在偏航之后应用，等价于绕世界 X 轴）
        float pitch = entity.xRotO + (entity.getXRot() - entity.xRotO) * partialTicks;
        poseStack.mulPose(Axis.XP.rotationDegrees(-pitch));
    }

    @Override
    protected void scale(DroneConstructEntity entity, PoseStack poseStack, float partialTickTime) {
        // 原 GeckoLib 渲染器 withScale(0.8)；防御无人机再额外缩 20%。
        // 注意：实体大小倍率由 AbstractConstructEntity#getScale 提供，
        // LivingEntityRenderer 会先按它缩放一次，这里不能重复乘。
        float scale = 0.8F;
        if (entity.isDefenseDrone()) {
            scale *= 0.8F;
        }
        poseStack.scale(scale, scale, scale);
    }

    @Override
    protected int getBlockLightLevel(DroneConstructEntity entity, BlockPos pos) {
        // 机体自发光：只看方块光照，避免黑夜里整机消失
        return entity.level().getBrightness(LightLayer.BLOCK, pos);
    }
}
