package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.entity.construct.ConstructAnimationMath;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructAnimRenderer;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Vector3f;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 蓝龙（Glaucus）多体节渲染器。
 * <p>
 * 严格按 {@link RenderType} 分批次提交绘制（MC 1.21 的 {@code MultiBufferSource.BufferSource}
 * 每次切换到新的非固定 RenderType 时会立即结束前一个 {@code BufferBuilder}），因此同一时间只持有
 * 一个 {@link VertexConsumer}，整条蓝龙（头 + 28 体节 + 4 悬浮圆盘 + 30 悬浮晶刺，含自发光层）
 * 仅需 8 个绘制批次。在 Barrage 阶段自动呈现沿 28 节体节向尾推进的蓄能亮光波。
 */
public class GlaucusBossRenderer extends EntityRenderer<GlaucusBossEntity> {

    /** 蓝龙发光层光照等级（0..15）：使用带光照贴图的透明层确保原版与光影下均准确降至 12 级亮度。 */
    public static final int EMISSIVE_LIGHT_LEVEL = 12;
    public static final int EMISSIVE_PACKED_LIGHT = LightTexture.pack(EMISSIVE_LIGHT_LEVEL, EMISSIVE_LIGHT_LEVEL);

    private static final ResourceLocation HEAD_TEX =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_head.png");
    private static final ResourceLocation HEAD_EMIS =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_head_emissive.png");

    private static final ResourceLocation SEG_TEX =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_segment.png");
    private static final ResourceLocation SEG_EMIS =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_segment_emissive.png");

    private static final ResourceLocation FIN_TEX =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_fin.png");
    private static final ResourceLocation FIN_EMIS =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_fin_emissive.png");

    private static final ResourceLocation FINGER_TEX =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_finger.png");
    private static final ResourceLocation FINGER_EMIS =
            new ResourceLocation(gytrinket.MODID, "textures/entity/glaucus_finger_emissive.png");

    private final ModelPart headPart;
    private final ModelPart segmentPart;
    private final ModelPart finPart;
    private final ModelPart fingerPart;

    public GlaucusBossRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;

        GlaucusHeadEntityModel headModel = new GlaucusHeadEntityModel(
                context.bakeLayer(GlaucusHeadEntityModel.LAYER_LOCATION));
        GlaucusSegmentEntityModel segModel = new GlaucusSegmentEntityModel(
                context.bakeLayer(GlaucusSegmentEntityModel.LAYER_LOCATION));
        GlaucusFinEntityModel finModel = new GlaucusFinEntityModel(
                context.bakeLayer(GlaucusFinEntityModel.LAYER_LOCATION));
        GlaucusFingerEntityModel fingerModel = new GlaucusFingerEntityModel(
                context.bakeLayer(GlaucusFingerEntityModel.LAYER_LOCATION));

        this.headPart = headModel.getRootPart().getChild("head");
        this.segmentPart = segModel.getRootPart().getChild("segment");
        this.finPart = finModel.getRootPart().getChild("fin_palm");
        this.fingerPart = fingerModel.getRootPart().getChild("finger");
    }

    @Override
    public void render(GlaucusBossEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        if (!entity.isChainInitialized()) {
            return;
        }

        double refX = Mth.lerp(partialTick, entity.xOld, entity.getX());
        double refY = Mth.lerp(partialTick, entity.yOld, entity.getY());
        double refZ = Mth.lerp(partialTick, entity.zOld, entity.getZ());

        int overlay = OverlayTexture.pack(OverlayTexture.u(0.0F),
                OverlayTexture.v(entity.hurtTime > 0 || entity.deathTime > 0));
        float chargeGlow = entity.getChargeGlowRatio(partialTick);
        float discSpin = entity.getFinDiscSpin(partialTick);
        GlaucusKinematics.FinPosture forePosture = entity.getFinPosture(false, partialTick);
        GlaucusKinematics.FinPosture hindPosture = entity.getFinPosture(true, partialTick);
        GlaucusKinematics.NodePose[] segments = entity.getSegments();

        if (entity.deathTime > 0) {
            renderDeathSequence(entity, partialTick, refX, refY, refZ,
                    forePosture, hindPosture, discSpin, segments, packedLight, poseStack, bufferSource);
            return;
        }

        // 批次 1 & 2：头部漫反射 -> 头部自发光（12 级亮度）
        renderHeadPass(entity, partialTick, refX, refY, refZ,
                bufferSource.getBuffer(RenderType.entityCutoutNoCull(HEAD_TEX)), packedLight, overlay, poseStack);
        renderHeadPass(entity, partialTick, refX, refY, refZ,
                bufferSource.getBuffer(RenderType.entityTranslucent(HEAD_EMIS, false)), EMISSIVE_PACKED_LIGHT, OverlayTexture.NO_OVERLAY, poseStack);

        // 批次 3：全部 28 节身体漫反射
        renderSegmentsPass(entity, segments, partialTick, refX, refY, refZ, false, chargeGlow,
                bufferSource.getBuffer(RenderType.entityCutoutNoCull(SEG_TEX)), packedLight, overlay, poseStack);
        // 批次 4：全部 28 节身体自发光（12 级亮度）
        renderSegmentsPass(entity, segments, partialTick, refX, refY, refZ, true, chargeGlow,
                bufferSource.getBuffer(RenderType.entityTranslucent(SEG_EMIS, false)), EMISSIVE_PACKED_LIGHT, OverlayTexture.NO_OVERLAY, poseStack);

        // 批次 5：全部 4 个无柄悬浮鳍圆盘漫反射
        renderFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin, false,
                bufferSource.getBuffer(RenderType.entityCutoutNoCull(FIN_TEX)), packedLight, overlay, poseStack);
        // 批次 6：全部 4 个无柄悬浮鳍圆盘自发光（12 级亮度）
        renderFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin, false,
                bufferSource.getBuffer(RenderType.entityTranslucent(FIN_EMIS, false)), EMISSIVE_PACKED_LIGHT, OverlayTexture.NO_OVERLAY, poseStack);

        // 批次 7：全部 30 根悬浮晶刺漫反射
        renderFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin, true,
                bufferSource.getBuffer(RenderType.entityCutoutNoCull(FINGER_TEX)), packedLight, overlay, poseStack);
        // 批次 8：全部 30 根悬浮晶刺自发光（12 级亮度）
        renderFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin, true,
                bufferSource.getBuffer(RenderType.entityTranslucent(FINGER_EMIS, false)), EMISSIVE_PACKED_LIGHT, OverlayTexture.NO_OVERLAY, poseStack);
        // 喷口亮光与 Barrage 体节蓄力球由 GlaucusVfxVolumetricRenderer 渲染。
    }

    private void renderHeadPass(GlaucusBossEntity entity, float partialTick,
                                double refX, double refY, double refZ,
                                VertexConsumer consumer, int light, int overlay, PoseStack poseStack) {
        GlaucusKinematics.NodePose head = entity.getHeadPose();
        Vec3 pos = head.lerpPos(partialTick);
        float headScale = entity.getHeadRenderScale(partialTick);

        poseStack.pushPose();
        poseStack.translate(pos.x - refX, pos.y - refY, pos.z - refZ);
        poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - head.lerpYaw(partialTick)));
        poseStack.mulPose(Vector3f.XP.rotationDegrees(-head.lerpPitch(partialTick)));
        poseStack.mulPose(Vector3f.ZP.rotationDegrees(head.lerpRoll(partialTick)));
        poseStack.scale(-headScale, -headScale, headScale);
        renderPart(this.headPart, poseStack, consumer, light, overlay, 0xFFFFFFFF);
        poseStack.popPose();
    }

    private void renderSegmentsPass(GlaucusBossEntity entity, GlaucusKinematics.NodePose[] segments, float partialTick,
                                    double refX, double refY, double refZ,
                                    boolean emissive, float chargeGlow,
                                    VertexConsumer consumer, int light, int overlay, PoseStack poseStack) {
        for (int i = 0; i < GlaucusKinematics.SEGMENT_COUNT; i++) {
            GlaucusKinematics.NodePose seg = segments[i];
            Vec3 pos = seg.lerpPos(partialTick);
            float segCharge = entity.getSegmentChargeGlow(i, partialTick);
            float totalScale = GlaucusKinematics.segmentRelScale(i) * GlaucusKinematics.WORLD_SCALE
                    * (1.0F + segCharge * 0.05F);
            int color = emissive ? computeSegmentEmissiveColor(segCharge, chargeGlow) : 0xFFFFFFFF;

            poseStack.pushPose();
            poseStack.translate(pos.x - refX, pos.y - refY, pos.z - refZ);
            poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - seg.lerpYaw(partialTick)));
            poseStack.mulPose(Vector3f.XP.rotationDegrees(-seg.lerpPitch(partialTick)));
            poseStack.mulPose(Vector3f.ZP.rotationDegrees(seg.lerpRoll(partialTick)));
            poseStack.scale(-totalScale, -totalScale, totalScale);
            renderPart(this.segmentPart, poseStack, consumer, light, overlay, color);
            poseStack.popPose();
        }
    }

    private void renderFinsPass(GlaucusKinematics.NodePose[] segments, float partialTick,
                                double refX, double refY, double refZ,
                                GlaucusKinematics.FinPosture forePosture, GlaucusKinematics.FinPosture hindPosture,
                                float spin, boolean fingers,
                                VertexConsumer consumer, int light, int overlay, PoseStack poseStack) {
        renderFinPair(GlaucusFinLayout.FORE, segments[GlaucusFinLayout.FORE.segment()], partialTick,
                refX, refY, refZ, forePosture, spin, fingers, consumer, light, overlay, poseStack);
        renderFinPair(GlaucusFinLayout.HIND, segments[GlaucusFinLayout.HIND.segment()], partialTick,
                refX, refY, refZ, hindPosture, spin, fingers, consumer, light, overlay, poseStack);
    }

    private void renderFinPair(GlaucusFinLayout fin, GlaucusKinematics.NodePose host, float partialTick,
                               double refX, double refY, double refZ,
                               GlaucusKinematics.FinPosture posture, float spin, boolean fingers,
                               VertexConsumer consumer, int light, int overlay, PoseStack poseStack) {
        Vec3 pos = host.lerpPos(partialTick);
        float unit = GlaucusFinLayout.UNIT;
        float sweep = fin.sweepAt(posture);
        float arch = fin.archAt(posture);
        poseStack.pushPose();
        poseStack.translate(pos.x - refX, pos.y - refY, pos.z - refZ);
        poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - host.lerpYaw(partialTick)));
        poseStack.mulPose(Vector3f.XP.rotationDegrees(-host.lerpPitch(partialTick)));
        poseStack.mulPose(Vector3f.ZP.rotationDegrees(host.lerpRoll(partialTick)));

        for (int side = 1; side >= -1; side -= 2) {
            poseStack.pushPose();
            poseStack.translate(side * fin.attachXBlocks(), fin.attachY() * unit, fin.attachZBlocks());
            poseStack.mulPose(Vector3f.YP.rotationDegrees(-side * sweep));
            poseStack.mulPose(Vector3f.ZP.rotationDegrees(-side * arch));
            poseStack.translate(side * GlaucusFinLayout.DISC_OFFSET * fin.scale() * unit, 0.0F, 0.0F);
            if (fingers) {
                renderFinFingers(fin, side, posture, consumer, light, overlay, poseStack);
            } else {
                float scale = fin.scale() * GlaucusKinematics.WORLD_SCALE;
                poseStack.mulPose(Vector3f.YP.rotationDegrees(side * spin));
                poseStack.scale(-scale, -scale, scale);
                renderPart(this.finPart, poseStack, consumer, light, overlay, 0xFFFFFFFF);
            }
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    private void renderFinFingers(GlaucusFinLayout fin, int side, GlaucusKinematics.FinPosture posture,
                                  VertexConsumer consumer, int light, int overlay, PoseStack poseStack) {
        float[] fingerScales = fin.fingerScales();
        float mountRadius = fin.fingerMountRadius();
        for (int i = 0; i < fingerScales.length; i++) {
            float angle = fin.fingerAngleAt(posture, i);
            float rad = angle * Mth.DEG_TO_RAD;
            float y = ((i & 1) == 0 ? 0.7F : -0.7F) * GlaucusFinLayout.UNIT;
            float scale = fingerScales[i] * GlaucusKinematics.WORLD_SCALE;

            poseStack.pushPose();
            poseStack.translate(side * Mth.cos(rad) * mountRadius, y, Mth.sin(rad) * mountRadius);
            poseStack.mulPose(Vector3f.YP.rotationDegrees(side > 0 ? -angle : 180.0F + angle));
            poseStack.mulPose(Vector3f.ZP.rotationDegrees(-fin.fingerCamber(i)));
            poseStack.translate(0.0F, -0.5F * scale / 16.0F, -0.5F * scale / 16.0F);
            poseStack.scale(-scale, -scale, scale);
            renderPart(this.fingerPart, poseStack, consumer, light, overlay, 0xFFFFFFFF);
            poseStack.popPose();
        }
    }

    private static int computeSegmentEmissiveColor(float segCharge, float chargeGlow) {
        float boost = Math.max(segCharge, chargeGlow * 0.35F);
        float alpha = Mth.clamp(0.76F + boost * 0.24F, 0.0F, 1.0F);
        int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
        return (a << 24) | 0x00FFFFFF;
    }

    // ===== 蓝龙逐节碎裂死亡渲染（从头向尾每隔 0.3 秒逐节碎裂消散） =====

    private void renderDeathSequence(GlaucusBossEntity entity, float partialTick,
                                     double refX, double refY, double refZ,
                                     GlaucusKinematics.FinPosture forePosture,
                                     GlaucusKinematics.FinPosture hindPosture,
                                     float discSpin,
                                     GlaucusKinematics.NodePose[] segments,
                                     int packedLight,
                                     PoseStack poseStack,
                                     MultiBufferSource bufferSource) {
        float deathAgeTicks = (entity.deathTime - 1.0F) + partialTick;
        long baseSeed = entity.getUUID().getLeastSignificantBits() ^ (entity.getId() * 0x9E3779B97F4A7C15L);

        // 批次 1 & 2：头部（节点 0）
        float headP = GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, 0);
        if (headP < 1.0F) {
            RenderType headDiffType = headP > 0.0F
                    ? RenderType.entityTranslucent(HEAD_TEX)
                    : RenderType.entityCutoutNoCull(HEAD_TEX);
            renderDeathHeadPass(entity, partialTick, refX, refY, refZ, headP, baseSeed, false,
                    bufferSource.getBuffer(headDiffType), packedLight, poseStack);
            renderDeathHeadPass(entity, partialTick, refX, refY, refZ, headP, baseSeed, true,
                    bufferSource.getBuffer(RenderType.entityTranslucent(HEAD_EMIS, false)), EMISSIVE_PACKED_LIGHT, poseStack);
        }

        // 批次 3a：尚未轮到碎裂的完整体节（cutout）
        boolean hasIntactSeg = false;
        boolean hasShatteringSeg = false;
        for (int i = 0; i < GlaucusKinematics.SEGMENT_COUNT; i++) {
            float p = GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, i + 1);
            if (p <= 0.0F) hasIntactSeg = true;
            else if (p < 1.0F) hasShatteringSeg = true;
        }
        if (hasIntactSeg) {
            renderDeathSegmentsPass(segments, partialTick, refX, refY, refZ, deathAgeTicks, baseSeed,
                    false, false, bufferSource.getBuffer(RenderType.entityCutoutNoCull(SEG_TEX)), packedLight, poseStack);
        }
        // 批次 3b：正在碎裂飞散中的体节（translucent 支持平滑透明淡出）
        if (hasShatteringSeg) {
            renderDeathSegmentsPass(segments, partialTick, refX, refY, refZ, deathAgeTicks, baseSeed,
                    false, true, bufferSource.getBuffer(RenderType.entityTranslucent(SEG_TEX)), packedLight, poseStack);
        }
        // 批次 4：体节自发光（完整节含预裂警示亮光 + 碎裂节断电熄灭）
        if (hasIntactSeg || hasShatteringSeg) {
            VertexConsumer segEmis = bufferSource.getBuffer(RenderType.entityTranslucent(SEG_EMIS, false));
            if (hasIntactSeg) {
                renderDeathSegmentsPass(segments, partialTick, refX, refY, refZ, deathAgeTicks, baseSeed,
                        true, false, segEmis, EMISSIVE_PACKED_LIGHT, poseStack);
            }
            if (hasShatteringSeg) {
                renderDeathSegmentsPass(segments, partialTick, refX, refY, refZ, deathAgeTicks, baseSeed,
                        true, true, segEmis, EMISSIVE_PACKED_LIGHT, poseStack);
            }
        }

        // 批次 5 & 6：前后悬浮鳍盘（随宿主节同步碎裂）
        float foreP = GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, 1 + GlaucusFinLayout.FORE.segment());
        float hindP = GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, 1 + GlaucusFinLayout.HIND.segment());
        boolean finIntact = foreP <= 0.0F || hindP <= 0.0F;
        boolean finShattering = (foreP > 0.0F && foreP < 1.0F) || (hindP > 0.0F && hindP < 1.0F);
        if (finIntact) {
            renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                    deathAgeTicks, baseSeed, false, false, false,
                    bufferSource.getBuffer(RenderType.entityCutoutNoCull(FIN_TEX)), packedLight, poseStack);
        }
        if (finShattering) {
            renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                    deathAgeTicks, baseSeed, false, false, true,
                    bufferSource.getBuffer(RenderType.entityTranslucent(FIN_TEX)), packedLight, poseStack);
        }
        if (finIntact || finShattering) {
            VertexConsumer finEmis = bufferSource.getBuffer(RenderType.entityTranslucent(FIN_EMIS, false));
            if (finIntact) {
                renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                        deathAgeTicks, baseSeed, false, true, false, finEmis, EMISSIVE_PACKED_LIGHT, poseStack);
            }
            if (finShattering) {
                renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                        deathAgeTicks, baseSeed, false, true, true, finEmis, EMISSIVE_PACKED_LIGHT, poseStack);
            }
        }

        // 批次 7 & 8：全部 30 根悬浮晶刺（随宿主节同步向四周翻滚飞散并淡出）
        if (finIntact) {
            renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                    deathAgeTicks, baseSeed, true, false, false,
                    bufferSource.getBuffer(RenderType.entityCutoutNoCull(FINGER_TEX)), packedLight, poseStack);
        }
        if (finShattering) {
            renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                    deathAgeTicks, baseSeed, true, false, true,
                    bufferSource.getBuffer(RenderType.entityTranslucent(FINGER_TEX)), packedLight, poseStack);
        }
        if (finIntact || finShattering) {
            VertexConsumer fingerEmis = bufferSource.getBuffer(RenderType.entityTranslucent(FINGER_EMIS, false));
            if (finIntact) {
                renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                        deathAgeTicks, baseSeed, true, true, false, fingerEmis, EMISSIVE_PACKED_LIGHT, poseStack);
            }
            if (finShattering) {
                renderDeathFinsPass(segments, partialTick, refX, refY, refZ, forePosture, hindPosture, discSpin,
                        deathAgeTicks, baseSeed, true, true, true, fingerEmis, EMISSIVE_PACKED_LIGHT, poseStack);
            }
        }
    }

    private void renderDeathHeadPass(GlaucusBossEntity entity, float partialTick,
                                     double refX, double refY, double refZ,
                                     float headProgress, long seed, boolean emissive,
                                     VertexConsumer consumer, int light, PoseStack poseStack) {
        GlaucusKinematics.NodePose head = entity.getHeadPose();
        Vec3 pos = head.lerpPos(partialTick);
        float headScale = GlaucusKinematics.HEAD_SCALE * GlaucusKinematics.WORLD_SCALE;

        poseStack.pushPose();
        poseStack.translate(pos.x - refX, pos.y - refY, pos.z - refZ);
        poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - head.lerpYaw(partialTick)));
        poseStack.mulPose(Vector3f.XP.rotationDegrees(-head.lerpPitch(partialTick)));
        poseStack.mulPose(Vector3f.ZP.rotationDegrees(head.lerpRoll(partialTick)));
        poseStack.scale(-headScale, -headScale, headScale);
        if (headProgress <= 0.0F) {
            renderPart(this.headPart, poseStack, consumer, light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
        } else {
            ConstructAnimRenderer.emitModelPartShatterPass(
                    this.headPart, headProgress, seed, false, emissive, false, poseStack, consumer, light);
        }
        poseStack.popPose();
    }

    private void renderDeathSegmentsPass(GlaucusKinematics.NodePose[] segments, float partialTick,
                                         double refX, double refY, double refZ,
                                         float deathAgeTicks, long baseSeed,
                                         boolean emissive, boolean shatteringOnly,
                                         VertexConsumer consumer, int light, PoseStack poseStack) {
        for (int i = 0; i < GlaucusKinematics.SEGMENT_COUNT; i++) {
            int nodeIndex = i + 1;
            float p = GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, nodeIndex);
            if (p >= 1.0F) {
                continue;
            }
            boolean isShattering = p > 0.0F;
            if (isShattering != shatteringOnly) {
                continue;
            }

            GlaucusKinematics.NodePose seg = segments[i];
            Vec3 pos = seg.lerpPos(partialTick);
            float totalScale = GlaucusKinematics.segmentRelScale(i) * GlaucusKinematics.WORLD_SCALE;

            poseStack.pushPose();
            poseStack.translate(pos.x - refX, pos.y - refY, pos.z - refZ);
            if (!isShattering) {
                float preCrack = GlaucusKinematics.computeDeathNodePreCrackGlow(deathAgeTicks, nodeIndex);
                if (preCrack > 0.01F) {
                    float shake = 0.055F * preCrack * totalScale;
                    poseStack.translate(
                            Mth.sin(deathAgeTicks * 4.2F + i) * shake,
                            Mth.cos(deathAgeTicks * 5.1F + i * 1.7F) * shake,
                            Mth.sin(deathAgeTicks * 3.8F + i * 2.3F) * shake
                    );
                }
                poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - seg.lerpYaw(partialTick)));
                poseStack.mulPose(Vector3f.XP.rotationDegrees(-seg.lerpPitch(partialTick)));
                poseStack.mulPose(Vector3f.ZP.rotationDegrees(seg.lerpRoll(partialTick)));
                poseStack.scale(-totalScale, -totalScale, totalScale);

                int overlay = emissive
                        ? OverlayTexture.NO_OVERLAY
                        : OverlayTexture.pack(OverlayTexture.u(preCrack * 0.65F), OverlayTexture.v(false));
                int color = emissive ? computeSegmentEmissiveColor(preCrack, preCrack) : 0xFFFFFFFF;
                renderPart(this.segmentPart, poseStack, consumer, light, overlay, color);
            } else {
                poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - seg.lerpYaw(partialTick)));
                poseStack.mulPose(Vector3f.XP.rotationDegrees(-seg.lerpPitch(partialTick)));
                poseStack.mulPose(Vector3f.ZP.rotationDegrees(seg.lerpRoll(partialTick)));
                poseStack.scale(-totalScale, -totalScale, totalScale);
                long segSeed = baseSeed ^ (nodeIndex * 0x517CC1B727220A95L);
                ConstructAnimRenderer.emitModelPartShatterPass(
                        this.segmentPart, p, segSeed, false, emissive, false, poseStack, consumer, light);
            }
            poseStack.popPose();
        }
    }

    private void renderDeathFinsPass(GlaucusKinematics.NodePose[] segments, float partialTick,
                                     double refX, double refY, double refZ,
                                     GlaucusKinematics.FinPosture forePosture,
                                     GlaucusKinematics.FinPosture hindPosture,
                                     float spin, float deathAgeTicks, long baseSeed,
                                     boolean fingers, boolean emissive, boolean shatteringOnly,
                                     VertexConsumer consumer, int light, PoseStack poseStack) {
        renderDeathFinPair(GlaucusFinLayout.FORE, segments[GlaucusFinLayout.FORE.segment()],
                partialTick, refX, refY, refZ, forePosture, spin, deathAgeTicks, baseSeed,
                fingers, emissive, shatteringOnly, consumer, light, poseStack);
        renderDeathFinPair(GlaucusFinLayout.HIND, segments[GlaucusFinLayout.HIND.segment()],
                partialTick, refX, refY, refZ, hindPosture, spin, deathAgeTicks, baseSeed,
                fingers, emissive, shatteringOnly, consumer, light, poseStack);
    }

    private void renderDeathFinPair(GlaucusFinLayout fin, GlaucusKinematics.NodePose host, float partialTick,
                                    double refX, double refY, double refZ,
                                    GlaucusKinematics.FinPosture posture, float spin,
                                    float deathAgeTicks, long baseSeed,
                                    boolean fingers, boolean emissive, boolean shatteringOnly,
                                    VertexConsumer consumer, int light, PoseStack poseStack) {
        int nodeIndex = 1 + fin.segment();
        float p = GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, nodeIndex);
        if (p >= 1.0F) {
            return;
        }
        boolean isShattering = p > 0.0F;
        if (isShattering != shatteringOnly) {
            return;
        }

        Vec3 pos = host.lerpPos(partialTick);
        float unit = GlaucusFinLayout.UNIT;
        float sweep = fin.sweepAt(posture);
        float arch = fin.archAt(posture);
        float preCrack = isShattering ? 0.0F : GlaucusKinematics.computeDeathNodePreCrackGlow(deathAgeTicks, nodeIndex);
        int intactOverlay = emissive
                ? OverlayTexture.NO_OVERLAY
                : OverlayTexture.pack(OverlayTexture.u(preCrack * 0.65F), OverlayTexture.v(false));

        poseStack.pushPose();
        poseStack.translate(pos.x - refX, pos.y - refY, pos.z - refZ);
        poseStack.mulPose(Vector3f.YP.rotationDegrees(180.0F - host.lerpYaw(partialTick)));
        poseStack.mulPose(Vector3f.XP.rotationDegrees(-host.lerpPitch(partialTick)));
        poseStack.mulPose(Vector3f.ZP.rotationDegrees(host.lerpRoll(partialTick)));

        for (int side = 1; side >= -1; side -= 2) {
            poseStack.pushPose();
            poseStack.translate(side * fin.attachXBlocks(), fin.attachY() * unit, fin.attachZBlocks());
            poseStack.mulPose(Vector3f.YP.rotationDegrees(-side * sweep));
            poseStack.mulPose(Vector3f.ZP.rotationDegrees(-side * arch));
            poseStack.translate(side * GlaucusFinLayout.DISC_OFFSET * fin.scale() * unit, 0.0F, 0.0F);
            long finSeed = baseSeed ^ (nodeIndex * 31L + (side > 0 ? 17L : 53L));
            if (fingers) {
                if (!isShattering) {
                    renderFinFingers(fin, side, posture, consumer, light, intactOverlay, poseStack);
                } else {
                    renderDeathFinFingers(fin, side, posture, p, finSeed, emissive, consumer, light, poseStack);
                }
            } else {
                float scale = fin.scale() * GlaucusKinematics.WORLD_SCALE;
                poseStack.mulPose(Vector3f.YP.rotationDegrees(side * spin));
                poseStack.scale(-scale, -scale, scale);
                if (!isShattering) {
                    renderPart(this.finPart, poseStack, consumer, light, intactOverlay, 0xFFFFFFFF);
                } else {
                    ConstructAnimRenderer.emitModelPartShatterPass(
                            this.finPart, p, finSeed, false, emissive, false, poseStack, consumer, light);
                }
            }
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    private void renderDeathFinFingers(GlaucusFinLayout fin, int side, GlaucusKinematics.FinPosture posture,
                                       float progress, long finSeed, boolean emissive,
                                       VertexConsumer consumer, int light, PoseStack poseStack) {
        ConstructAnimationMath.DeathGlobalSample global =
                ConstructAnimationMath.computeDeathGlobal(progress, finSeed);
        if (emissive && global.glowIntensity() <= 0.015F) {
            return;
        }
        float[] fingerScales = fin.fingerScales();
        float mountRadius = fin.fingerMountRadius();
        int hullByte = Mth.clamp(Math.round(global.hullBrightness() * 255.0F), 0, 255);
        int overlay = emissive
                ? OverlayTexture.NO_OVERLAY
                : OverlayTexture.pack(OverlayTexture.u(global.whiteOverlay()), OverlayTexture.v(false));

        for (int i = 0; i < fingerScales.length; i++) {
            float angle = fin.fingerAngleAt(posture, i);
            float rad = angle * Mth.DEG_TO_RAD;
            float dirX = side * Mth.cos(rad);
            float dirZ = Mth.sin(rad);
            float dirY = ((i & 1) == 0 ? -0.22F : 0.22F);
            float delay = ((i * 7 + (side > 0 ? 1 : 4)) % 10) * 0.012F;

            ConstructAnimationMath.DeathChunkSample sample = ConstructAnimationMath.computeDeathChunk(
                    progress,
                    dirX, dirY, dirZ,
                    2.6F * fin.scale(),
                    0.35F,
                    0.45F,
                    (2.2F + (i % 3) * 0.7F) * side,
                    1.8F * ((i & 1) == 0 ? 1.0F : -1.0F),
                    2.4F * side,
                    delay,
                    global.glowIntensity()
            );
            float effAlpha = emissive ? sample.glowAlpha() : sample.alpha();
            if (effAlpha <= 0.015F) {
                continue;
            }
            int alphaByte = Mth.clamp(Math.round(effAlpha * 255.0F), 0, 255);
            int color = emissive
                    ? FastColor.ARGB32.color(alphaByte, 255, 255, 255)
                    : FastColor.ARGB32.color(alphaByte, hullByte, hullByte, hullByte);

            float y = ((i & 1) == 0 ? 0.7F : -0.7F) * GlaucusFinLayout.UNIT;
            float scale = fingerScales[i] * GlaucusKinematics.WORLD_SCALE * sample.scale();

            poseStack.pushPose();
            // 鳍刺外飞位移（注意此处在实体世界朝向空间，+Y 为向上，故反转模型空间重力 Y 符号）
            poseStack.translate(
                    dirX * mountRadius + sample.dispX(),
                    y - sample.dispY(),
                    dirZ * mountRadius + sample.dispZ()
            );
            poseStack.mulPose(Vector3f.YP.rotationDegrees(side > 0 ? -angle : 180.0F + angle));
            poseStack.mulPose(Vector3f.ZP.rotationDegrees(-fin.fingerCamber(i)));
            poseStack.mulPose(Vector3f.YP.rotation(sample.rotYRad()));
            poseStack.mulPose(Vector3f.XP.rotation(sample.rotXRad()));
            poseStack.mulPose(Vector3f.ZP.rotation(sample.rotZRad()));
            poseStack.translate(0.0F, -0.5F * scale / 16.0F, -0.5F * scale / 16.0F);
            poseStack.scale(-scale, -scale, scale);
            renderPart(this.fingerPart, poseStack, consumer, light, overlay, color);
            poseStack.popPose();
        }
    }

    @Override
    public ResourceLocation getTextureLocation(GlaucusBossEntity entity) {
        return HEAD_TEX;
    }

    private static void renderPart(ModelPart part, PoseStack poseStack, VertexConsumer consumer, int light, int overlay, int color) {
        part.render(poseStack, consumer, light, overlay, FastColor.ARGB32.red(color) / 255.0F,
                FastColor.ARGB32.green(color) / 255.0F, FastColor.ARGB32.blue(color) / 255.0F,
                FastColor.ARGB32.alpha(color) / 255.0F);
    }

}
