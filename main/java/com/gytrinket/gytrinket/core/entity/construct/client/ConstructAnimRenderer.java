package com.gytrinket.gytrinket.core.entity.construct.client;

import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAnimationMath;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 构造体通用程序化动画渲染工具：
 * <ul>
 *   <li>死亡碎裂消散动画：自动将任意原生 {@link ModelPart} 模型按真实机械关节或空间聚类切分为 5~8 个结构碎块，
 *       每块绕自身质心独立炸裂、翻滚、受重力与阻力飘散并错峰淡出消失，同时同步驱动漫反射与自发光层断电熄灭；</li>
 *   <li>入场机械拉伸变形动画：驱动飞行构造体的非均匀底盘轴向拉伸 + 分块滑轨推出/铰链展开 + 棘爪锁止过冲与核心激活亮闪。</li>
 * </ul>
 * <p>
 * 仅在构造体处于入场（约 0.9s）或死亡（1.0s）动画窗口时触发，常态渲染零额外开销。
 */
public final class ConstructAnimRenderer {

    private static final int DEFAULT_SPATIAL_CHUNKS = 6;

    /**
     * 缓存每个模型根部件的静态分块蓝图（按 ModelPart 实例缓存，避免每帧重新聚类）。
     */
    private static final Map<ModelPart, FractureBlueprint> BLUEPRINT_CACHE = new IdentityHashMap<>();

    private ConstructAnimRenderer() {}

    /**
     * 描述模型按遍历顺序对应的每个立方体所属分块索引与模型基准几何尺寸。
     */
    private static final class FractureBlueprint {
        final int chunkCount;
        final int[] cubeChunkByVisitOrder;
        final float modelRadius;

        FractureBlueprint(int chunkCount, int[] cubeChunkByVisitOrder, float modelRadius) {
            this.chunkCount = chunkCount;
            this.cubeChunkByVisitOrder = cubeChunkByVisitOrder;
            this.modelRadius = Math.max(0.25F, modelRadius);
        }
    }

    /**
     * 单帧捕获的一个立方体实时模型空间姿态。
     */
    private record CapturedCube(
            Matrix4f pose,
            Matrix3f normal,
            ModelPart.Cube cube,
            int chunkId
    ) {}

    /**
     * 渲染飞行类构造体的入场机械拉伸变形动画（含底盘轴向拉伸 + 各结构分块滑轨展开与铰链翻开）。
     * 调用方需已将 {@code poseStack} 变换到与 {@code LivingEntityRenderer} 调用 {@code model.renderToBuffer}
     * 完全一致的模型空间（含 {@code getScale}、{@code setupRotations}、{@code scale(-1,-1,1)}、
     * {@code scale(...)}、{@code translate(0, -1.501, 0)}）。
     */
    public static void renderMechanicalSpawn(AbstractConstructEntity entity,
                                             ModelPart rootPart,
                                             ConstructAnimationMath.SpawnStyle style,
                                             ResourceLocation baseTexture,
                                             @Nullable ResourceLocation glowTexture,
                                             boolean glowUsesAdditiveEyes,
                                             float partialTick,
                                             PoseStack poseStack,
                                             MultiBufferSource bufferSource,
                                             int packedLight) {
        float progress = entity.getSpawnAnimProgress(partialTick);
        ConstructAnimationMath.ChassisSpawnPose chassis =
                ConstructAnimationMath.computeChassisSpawnPose(progress, style);
        if (chassis.alpha() <= 0.01F) {
            return;
        }

        FractureBlueprint bp = getOrBuildBlueprint(rootPart);
        List<CapturedCube> captured = captureCubes(rootPart, bp);
        if (captured.isEmpty()) {
            return;
        }

        int chunkCount = bp.chunkCount;
        float[] cx = new float[chunkCount];
        float[] cy = new float[chunkCount];
        float[] cz = new float[chunkCount];
        float[] weight = new float[chunkCount];
        Vector3f modelCenter = computeLiveCentroids(captured, cx, cy, cz, weight);

        float maxChunkDist = 0.001F;
        float[] chunkDist = new float[chunkCount];
        for (int k = 0; k < chunkCount; k++) {
            float dx = cx[k] - modelCenter.x();
            float dy = cy[k] - modelCenter.y();
            float dz = cz[k] - modelCenter.z();
            chunkDist[k] = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            if (chunkDist[k] > maxChunkDist) {
                maxChunkDist = chunkDist[k];
            }
        }

        // 预先构建刚体底盘变换矩阵（纯刚体平移与齿轮分度旋转，严禁任何缩放形变）
        PoseStack chassisStack = new PoseStack();
        chassisStack.last().pose().load(poseStack.last().pose());
        chassisStack.last().normal().load(poseStack.last().normal());
        chassisStack.translate(
                modelCenter.x() + chassis.offsetX(),
                modelCenter.y() + chassis.offsetY(),
                modelCenter.z() + chassis.offsetZ()
        );
        if (chassis.rotYRad() != 0.0F) chassisStack.mulPose(Vector3f.YP.rotation(chassis.rotYRad()));
        if (chassis.rotXRad() != 0.0F) chassisStack.mulPose(Vector3f.XP.rotation(chassis.rotXRad()));
        if (chassis.rotZRad() != 0.0F) chassisStack.mulPose(Vector3f.ZP.rotation(chassis.rotZRad()));
        chassisStack.translate(-modelCenter.x(), -modelCenter.y(), -modelCenter.z());

        // 为每个刚体分块构建两段正交滑轨位移 + 垂直卡槽咬合矩阵（严格 1:1 刚体，零缩放）
        Matrix4f[] chunkPoses = new Matrix4f[chunkCount];
        Matrix3f[] chunkNormals = new Matrix3f[chunkCount];
        PoseStack scratch = new PoseStack();
        for (int k = 0; k < chunkCount; k++) {
            float relX = cx[k] - modelCenter.x();
            float relY = cy[k] - modelCenter.y();
            float relZ = cz[k] - modelCenter.z();
            float normDist = chunkDist[k] / maxChunkDist;
            ConstructAnimationMath.SpawnChunkPose sp =
                    ConstructAnimationMath.computeSpawnChunkPose(progress, style, relX, relY, relZ, normDist, k);

            scratch.pushPose();
            scratch.last().pose().load(chassisStack.last().pose());
            scratch.last().normal().load(chassisStack.last().normal());
            scratch.translate(cx[k] + sp.offsetX(), cy[k] + sp.offsetY(), cz[k] + sp.offsetZ());
            if (sp.rotYRad() != 0.0F) scratch.mulPose(Vector3f.YP.rotation(sp.rotYRad()));
            if (sp.rotXRad() != 0.0F) scratch.mulPose(Vector3f.XP.rotation(sp.rotXRad()));
            if (sp.rotZRad() != 0.0F) scratch.mulPose(Vector3f.ZP.rotation(sp.rotZRad()));
            scratch.translate(-cx[k], -cy[k], -cz[k]);
            chunkPoses[k] = new Matrix4f(scratch.last().pose());
            chunkNormals[k] = new Matrix3f(scratch.last().normal());
            scratch.popPose();
        }

        int overlay = OverlayTexture.pack(
                OverlayTexture.u(chassis.whiteOverlay()),
                OverlayTexture.v(entity.hurtTime > 0)
        );
        int alphaInt = Mth.clamp(Math.round(chassis.alpha() * 255.0F), 0, 255);
        int baseColor = FastColor.ARGB32.color(alphaInt, 255, 255, 255);

        // 批次 1：主体漫反射层
        RenderType baseType = alphaInt < 252
                ? RenderType.entityTranslucent(baseTexture)
                : RenderType.entityCutoutNoCull(baseTexture);
        VertexConsumer baseConsumer = bufferSource.getBuffer(baseType);
        emitCapturedCubes(captured, chunkPoses, chunkNormals, scratch, baseConsumer, packedLight, overlay, baseColor, null);

        // 批次 2：自发光层（先完成主体批次再切换 RenderType，遵守 1.21 BufferSource 约束）
        if (glowTexture != null) {
            float glowStrength = Mth.clamp(chassis.alpha() * chassis.glowIntensity(), 0.0F, 1.0F);
            if (glowStrength > 0.01F) {
                int glowColor = packGlowColor(glowStrength, glowUsesAdditiveEyes);
                RenderType glowType = glowUsesAdditiveEyes
                        ? RenderType.eyes(glowTexture)
                        : RenderType.entityTranslucent(glowTexture);
                VertexConsumer glowConsumer = bufferSource.getBuffer(glowType);
                emitCapturedCubes(captured, chunkPoses, chunkNormals, scratch, glowConsumer, packedLight,
                        OverlayTexture.NO_OVERLAY, glowColor, null);
            }
        }
    }

    /**
     * 渲染构造体死亡碎裂消散动画（整机裂开为 5~8 块实体碎块，绕各自质心翻滚飞散后淡出消失）。
     */
    public static void renderShatterDeath(AbstractConstructEntity entity,
                                          ModelPart rootPart,
                                          ResourceLocation baseTexture,
                                          @Nullable ResourceLocation glowTexture,
                                          boolean glowUsesAdditiveEyes,
                                          float partialTick,
                                          PoseStack poseStack,
                                          MultiBufferSource bufferSource,
                                          int packedLight) {
        float progress = entity.getDeathAnimProgress(partialTick);
        if (progress >= 1.0F) {
            return;
        }

        FractureBlueprint bp = getOrBuildBlueprint(rootPart);
        List<CapturedCube> captured = captureCubes(rootPart, bp);
        if (captured.isEmpty()) {
            return;
        }

        long seed = entity.getConstructAnimSeed();
        ConstructAnimationMath.DeathGlobalSample global =
                ConstructAnimationMath.computeDeathGlobal(progress, seed);

        int chunkCount = bp.chunkCount;
        float[] cx = new float[chunkCount];
        float[] cy = new float[chunkCount];
        float[] cz = new float[chunkCount];
        float[] weight = new float[chunkCount];
        Vector3f modelCenter = computeLiveCentroids(captured, cx, cy, cz, weight);

        boolean heavyGravity = entity.usesHeavyDeathGravity();
        float baseBurst = Math.max(0.58F, bp.modelRadius * (heavyGravity ? 1.22F : 1.50F));
        float gravity = heavyGravity ? 1.55F : 0.44F;

        Matrix4f[] chunkPoses = new Matrix4f[chunkCount];
        Matrix3f[] chunkNormals = new Matrix3f[chunkCount];
        int[] baseColors = new int[chunkCount];
        int[] glowColors = new int[chunkCount];
        boolean[] chunkVisible = new boolean[chunkCount];
        boolean anyBaseTranslucent = false;
        boolean anyGlowVisible = false;

        PoseStack scratch = new PoseStack();
        int hullByte = Mth.clamp(Math.round(global.hullBrightness() * 255.0F), 0, 255);

        for (int k = 0; k < chunkCount; k++) {
            if (weight[k] <= 0.0F) {
                chunkVisible[k] = false;
                continue;
            }

            long chunkSeed = mix64(seed ^ (k * 0x9E3779B97F4A7C15L));
            float r1 = hashUnitSigned(chunkSeed);
            float r2 = hashUnitSigned(chunkSeed >>> 16);
            float r3 = hashUnitSigned(chunkSeed >>> 32);
            float r4 = hashUnit01(chunkSeed >>> 48);

            // 向外飞散方向 = 从整体质心指向该碎块质心 + 轻微随机扰动
            float dx = (cx[k] - modelCenter.x()) + r1 * 0.24F * bp.modelRadius;
            float dy = (cy[k] - modelCenter.y()) + r2 * 0.22F * bp.modelRadius;
            float dz = (cz[k] - modelCenter.z()) + r3 * 0.24F * bp.modelRadius;
            float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1.0E-4F) {
                // 核心碎块若恰好位于质心，给一个确定性黄金螺旋外推方向
                float phi = k * 2.3999632F + r1 * 0.8F;
                dx = Mth.cos(phi);
                dy = -0.35F + r2 * 0.4F;
                dz = Mth.sin(phi);
                len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            }
            dx /= len;
            dy /= len;
            dz /= len;

            float speedMul = 0.82F + r4 * 0.48F;
            float upImpulse = (heavyGravity ? 0.34F : 0.20F) * (0.75F + hashUnit01(chunkSeed >>> 8) * 0.55F);
            float spinX = (1.8F + hashUnit01(chunkSeed >>> 20) * 2.6F) * (r1 >= 0.0F ? 1.0F : -1.0F);
            float spinY = (1.6F + hashUnit01(chunkSeed >>> 28) * 2.4F) * (r2 >= 0.0F ? 1.0F : -1.0F);
            float spinZ = (1.8F + hashUnit01(chunkSeed >>> 36) * 2.6F) * (r3 >= 0.0F ? 1.0F : -1.0F);
            float fadeDelay = hashUnit01(chunkSeed >>> 42) * 0.14F;

            ConstructAnimationMath.DeathChunkSample sample = ConstructAnimationMath.computeDeathChunk(
                    progress,
                    dx, dy, dz,
                    baseBurst * speedMul,
                    upImpulse,
                    gravity,
                    spinX, spinY, spinZ,
                    fadeDelay,
                    global.glowIntensity()
            );

            if (sample.alpha() <= 0.015F) {
                chunkVisible[k] = false;
                continue;
            }
            chunkVisible[k] = true;

            int alphaByte = Mth.clamp(Math.round(sample.alpha() * 255.0F), 0, 255);
            if (alphaByte < 252) {
                anyBaseTranslucent = true;
            }
            baseColors[k] = FastColor.ARGB32.color(alphaByte, hullByte, hullByte, hullByte);

            if (sample.glowAlpha() > 0.015F) {
                anyGlowVisible = true;
                glowColors[k] = packGlowColor(sample.glowAlpha(), glowUsesAdditiveEyes);
            } else {
                glowColors[k] = 0;
            }

            // 构造该碎块绕自身质心 (cx[k], cy[k], cz[k]) 的刚体爆炸 + 翻滚 + 收缩矩阵
            scratch.pushPose();
            scratch.last().pose().load(poseStack.last().pose());
            scratch.last().normal().load(poseStack.last().normal());
            scratch.translate(
                    cx[k] + sample.dispX() + global.shudderX(),
                    cy[k] + sample.dispY() + global.shudderY(),
                    cz[k] + sample.dispZ() + global.shudderZ()
            );
            scratch.mulPose(Vector3f.YP.rotation(sample.rotYRad()));
            scratch.mulPose(Vector3f.XP.rotation(sample.rotXRad()));
            scratch.mulPose(Vector3f.ZP.rotation(sample.rotZRad()));
            float s = sample.scale();
            scratch.scale(s, s, s);
            scratch.translate(-cx[k], -cy[k], -cz[k]);
            chunkPoses[k] = new Matrix4f(scratch.last().pose());
            chunkNormals[k] = new Matrix3f(scratch.last().normal());
            scratch.popPose();
        }

        int overlay = OverlayTexture.pack(
                OverlayTexture.u(global.whiteOverlay()),
                OverlayTexture.v(false)
        );

        // 批次 1：碎块主体漫反射层
        RenderType baseType = anyBaseTranslucent
                ? RenderType.entityTranslucent(baseTexture)
                : RenderType.entityCutoutNoCull(baseTexture);
        VertexConsumer baseConsumer = bufferSource.getBuffer(baseType);
        emitCapturedCubes(captured, chunkPoses, chunkNormals, scratch, baseConsumer, packedLight, overlay, 0, baseColors, chunkVisible);

        // 批次 2：碎块自发光层（随断电闪烁与熄灭同步贴附在对应碎块上）
        if (glowTexture != null && anyGlowVisible) {
            RenderType glowType = glowUsesAdditiveEyes
                    ? RenderType.eyes(glowTexture)
                    : RenderType.entityTranslucent(glowTexture);
            VertexConsumer glowConsumer = bufferSource.getBuffer(glowType);
            emitCapturedCubes(captured, chunkPoses, chunkNormals, scratch, glowConsumer, packedLight,
                    OverlayTexture.NO_OVERLAY, 0, glowColors, chunkVisible);
        }
    }

    /**
     * 单批次向指定 {@link VertexConsumer} 输出任意 {@link ModelPart} 的多块碎裂几何（供蓝龙等分批渲染实体复用，
     * 严格遵守 MC 1.21 同批次单 RenderType 提交约定）。
     *
     * @param rootPart      待碎裂的模型部件
     * @param progress      该部件自身归一化碎裂进度 {@code (0, 1)}
     * @param seed          该部件专属确定性随机种子
     * @param heavyGravity  是否使用较重下坠重力
     * @param emissivePass  {@code true} 绘制自发光层，{@code false} 绘制漫反射主体层
     * @param additiveGlow  发光层是否使用加法混合
     * @param poseStack     已定位到该部件局部空间的变换栈
     * @param consumer      调用方当前已开启的顶点消费者
     * @param packedLight   光照值
     */
    public static void emitModelPartShatterPass(ModelPart rootPart,
                                                float progress,
                                                long seed,
                                                boolean heavyGravity,
                                                boolean emissivePass,
                                                boolean additiveGlow,
                                                PoseStack poseStack,
                                                VertexConsumer consumer,
                                                int packedLight) {
        if (progress <= 0.0F || progress >= 1.0F) {
            return;
        }
        FractureBlueprint bp = getOrBuildBlueprint(rootPart);
        List<CapturedCube> captured = captureCubes(rootPart, bp);
        if (captured.isEmpty()) {
            return;
        }

        ConstructAnimationMath.DeathGlobalSample global =
                ConstructAnimationMath.computeDeathGlobal(progress, seed);
        if (emissivePass && global.glowIntensity() <= 0.015F) {
            return;
        }

        int chunkCount = bp.chunkCount;
        float[] cx = new float[chunkCount];
        float[] cy = new float[chunkCount];
        float[] cz = new float[chunkCount];
        float[] weight = new float[chunkCount];
        Vector3f modelCenter = computeLiveCentroids(captured, cx, cy, cz, weight);

        float baseBurst = Math.max(0.55F, bp.modelRadius * (heavyGravity ? 1.25F : 1.55F));
        float gravity = heavyGravity ? 1.45F : 0.48F;
        int hullByte = Mth.clamp(Math.round(global.hullBrightness() * 255.0F), 0, 255);

        Matrix4f[] chunkPoses = new Matrix4f[chunkCount];
        Matrix3f[] chunkNormals = new Matrix3f[chunkCount];
        int[] colors = new int[chunkCount];
        boolean[] chunkVisible = new boolean[chunkCount];
        PoseStack scratch = new PoseStack();

        for (int k = 0; k < chunkCount; k++) {
            if (weight[k] <= 0.0F) {
                chunkVisible[k] = false;
                continue;
            }
            long chunkSeed = mix64(seed ^ (k * 0x9E3779B97F4A7C15L));
            float r1 = hashUnitSigned(chunkSeed);
            float r2 = hashUnitSigned(chunkSeed >>> 16);
            float r3 = hashUnitSigned(chunkSeed >>> 32);
            float r4 = hashUnit01(chunkSeed >>> 48);

            float dx = (cx[k] - modelCenter.x()) + r1 * 0.28F * bp.modelRadius;
            float dy = (cy[k] - modelCenter.y()) + r2 * 0.24F * bp.modelRadius;
            float dz = (cz[k] - modelCenter.z()) + r3 * 0.28F * bp.modelRadius;
            float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1.0E-4F) {
                float phi = k * 2.3999632F + r1 * 0.8F;
                dx = Mth.cos(phi);
                dy = -0.35F + r2 * 0.4F;
                dz = Mth.sin(phi);
                len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            }
            dx /= len;
            dy /= len;
            dz /= len;

            float speedMul = 0.85F + r4 * 0.48F;
            float upImpulse = (heavyGravity ? 0.30F : 0.22F) * (0.75F + hashUnit01(chunkSeed >>> 8) * 0.55F);
            float spinX = (1.9F + hashUnit01(chunkSeed >>> 20) * 2.8F) * (r1 >= 0.0F ? 1.0F : -1.0F);
            float spinY = (1.7F + hashUnit01(chunkSeed >>> 28) * 2.5F) * (r2 >= 0.0F ? 1.0F : -1.0F);
            float spinZ = (1.9F + hashUnit01(chunkSeed >>> 36) * 2.8F) * (r3 >= 0.0F ? 1.0F : -1.0F);
            float fadeDelay = hashUnit01(chunkSeed >>> 42) * 0.12F;

            ConstructAnimationMath.DeathChunkSample sample = ConstructAnimationMath.computeDeathChunk(
                    progress,
                    dx, dy, dz,
                    baseBurst * speedMul,
                    upImpulse,
                    gravity,
                    spinX, spinY, spinZ,
                    fadeDelay,
                    global.glowIntensity()
            );

            float effAlpha = emissivePass ? sample.glowAlpha() : sample.alpha();
            if (effAlpha <= 0.015F) {
                chunkVisible[k] = false;
                continue;
            }
            chunkVisible[k] = true;
            if (emissivePass) {
                colors[k] = packGlowColor(effAlpha, additiveGlow);
            } else {
                int alphaByte = Mth.clamp(Math.round(effAlpha * 255.0F), 0, 255);
                colors[k] = FastColor.ARGB32.color(alphaByte, hullByte, hullByte, hullByte);
            }

            scratch.pushPose();
            scratch.last().pose().load(poseStack.last().pose());
            scratch.last().normal().load(poseStack.last().normal());
            scratch.translate(
                    cx[k] + sample.dispX() + global.shudderX(),
                    cy[k] + sample.dispY() + global.shudderY(),
                    cz[k] + sample.dispZ() + global.shudderZ()
            );
            scratch.mulPose(Vector3f.YP.rotation(sample.rotYRad()));
            scratch.mulPose(Vector3f.XP.rotation(sample.rotXRad()));
            scratch.mulPose(Vector3f.ZP.rotation(sample.rotZRad()));
            float s = sample.scale();
            scratch.scale(s, s, s);
            scratch.translate(-cx[k], -cy[k], -cz[k]);
            chunkPoses[k] = new Matrix4f(scratch.last().pose());
            chunkNormals[k] = new Matrix3f(scratch.last().normal());
            scratch.popPose();
        }

        int overlay = emissivePass
                ? OverlayTexture.NO_OVERLAY
                : OverlayTexture.pack(OverlayTexture.u(global.whiteOverlay()), OverlayTexture.v(false));
        emitCapturedCubes(captured, chunkPoses, chunkNormals, scratch, consumer, packedLight, overlay, 0, colors, chunkVisible);
    }

    /**
     * 对炮台等拥有独立机械关节动画的实体，直接按指定透明度与闪光渲染已经摆好关节姿态的根部件（供炮台入场复用）。
     */
    public static void renderArticulatedSpawnPass(ModelPart rootPart,
                                                  ResourceLocation baseTexture,
                                                  @Nullable ResourceLocation glowTexture,
                                                  boolean glowUsesAdditiveEyes,
                                                  float alpha,
                                                  float glowIntensity,
                                                  float whiteOverlay,
                                                  boolean hurtFlash,
                                                  PoseStack poseStack,
                                                  MultiBufferSource bufferSource,
                                                  int packedLight) {
        if (alpha <= 0.01F) {
            return;
        }
        int alphaByte = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        int baseColor = FastColor.ARGB32.color(alphaByte, 255, 255, 255);
        int overlay = OverlayTexture.pack(OverlayTexture.u(whiteOverlay), OverlayTexture.v(hurtFlash));

        RenderType baseType = alphaByte < 252
                ? RenderType.entityTranslucent(baseTexture)
                : RenderType.entityCutoutNoCull(baseTexture);
        VertexConsumer baseConsumer = bufferSource.getBuffer(baseType);
        renderPart(rootPart, poseStack, baseConsumer, packedLight, overlay, baseColor);

        if (glowTexture != null) {
            float glowStrength = Mth.clamp(alpha * glowIntensity, 0.0F, 1.0F);
            if (glowStrength > 0.01F) {
                int glowColor = packGlowColor(glowStrength, glowUsesAdditiveEyes);
                RenderType glowType = glowUsesAdditiveEyes
                        ? RenderType.eyes(glowTexture)
                        : RenderType.entityTranslucent(glowTexture);
                VertexConsumer glowConsumer = bufferSource.getBuffer(glowType);
                renderPart(rootPart, poseStack, glowConsumer, packedLight, OverlayTexture.NO_OVERLAY, glowColor);
            }
        }
    }

    /**
     * 局部部件开火后坐动画渲染（整机中心主体完全静止不动，仅左右外侧武器翼/发射臂沿开火反方向 {@code +Z} 刚体后坐复位）。
     * 适用于单根多立方体模型（如防御无人机、僚机），避免整体实体后移。
     *
     * @param lateralThreshold 模型空间横向阈值（质心距中轴 {@code |x - centerX| > lateralThreshold} 的外侧武器部件才后坐）
     * @param recoilBackBlocks 沿模型空间 {@code +Z}（后向）的刚体后坐位移（方块单位）
     */
    public static void renderSelectivePartRecoil(AbstractConstructEntity entity,
                                                 ModelPart rootPart,
                                                 ResourceLocation baseTexture,
                                                 @Nullable ResourceLocation glowTexture,
                                                 boolean glowUsesAdditiveEyes,
                                                 float lateralThreshold,
                                                 float recoilBackBlocks,
                                                 PoseStack poseStack,
                                                 MultiBufferSource bufferSource,
                                                 int packedLight) {
        renderSelectivePartRecoil(entity, rootPart, baseTexture, glowTexture, glowUsesAdditiveEyes,
                lateralThreshold, recoilBackBlocks, 1.0F, poseStack, bufferSource, packedLight);
    }

    public static void renderSelectivePartRecoil(AbstractConstructEntity entity,
                                                 ModelPart rootPart,
                                                 ResourceLocation baseTexture,
                                                 @Nullable ResourceLocation glowTexture,
                                                 boolean glowUsesAdditiveEyes,
                                                 float lateralThreshold,
                                                 float recoilBackBlocks, float opacity,
                                                 PoseStack poseStack,
                                                 MultiBufferSource bufferSource,
                                                 int packedLight) {
        FractureBlueprint bp = getOrBuildBlueprint(rootPart);
        List<CapturedCube> captured = captureCubes(rootPart, bp);
        if (captured.isEmpty()) {
            return;
        }

        // 计算整体中心 X（作为判断左右外侧武器部件的对称中轴）
        float sumX = 0.0F;
        float sumW = 0.0F;
        Vector3f tmp = new Vector3f();
        float[] cubeCenterX = new float[captured.size()];
        for (int i = 0; i < captured.size(); i++) {
            CapturedCube cc = captured.get(i);
            ModelPart.Cube c = cc.cube();
            tmp.set(
                    (c.minX + c.maxX) * 0.5F / 16.0F,
                    (c.minY + c.maxY) * 0.5F / 16.0F,
                    (c.minZ + c.maxZ) * 0.5F / 16.0F
            );
            transformPosition(cc.pose(), tmp);
            cubeCenterX[i] = tmp.x();
            float vol = Math.max(0.25F, (c.maxX - c.minX) * (c.maxY - c.minY) * (c.maxZ - c.minZ));
            float w = (float) Math.cbrt(vol);
            sumX += tmp.x() * w;
            sumW += w;
        }
        float centerX = sumW > 0.0F ? sumX / sumW : 0.0F;

        Matrix4f staticPose = new Matrix4f(poseStack.last().pose());
        Matrix3f staticNormal = new Matrix3f(poseStack.last().normal());

        PoseStack recoilStack = new PoseStack();
        recoilStack.last().pose().load(staticPose);
        recoilStack.last().normal().load(staticNormal);
        recoilStack.translate(0.0F, 0.0F, recoilBackBlocks);
        Matrix4f recoilPose = new Matrix4f(recoilStack.last().pose());
        Matrix3f recoilNormal = new Matrix3f(recoilStack.last().normal());

        int overlay = OverlayTexture.pack(OverlayTexture.u(0.0F), OverlayTexture.v(entity.hurtTime > 0));
        PoseStack scratch = new PoseStack();

        // 批次 1：主体漫反射
        VertexConsumer baseConsumer = bufferSource.getBuffer(opacity < 1.0F
                ? RenderType.entityTranslucent(baseTexture) : RenderType.entityCutoutNoCull(baseTexture));
        emitSelectiveRecoilCubes(captured, cubeCenterX, centerX, lateralThreshold,
                staticPose, staticNormal, recoilPose, recoilNormal, scratch, baseConsumer, packedLight, overlay,
                packGlowColor(opacity, false));

        // 批次 2：自发光层（与外侧武器部件同步后坐）
        if (glowTexture != null) {
            RenderType glowType = glowUsesAdditiveEyes
                    ? RenderType.eyes(glowTexture)
                    : RenderType.entityTranslucent(glowTexture);
            VertexConsumer glowConsumer = bufferSource.getBuffer(glowType);
            emitSelectiveRecoilCubes(captured, cubeCenterX, centerX, lateralThreshold,
                    staticPose, staticNormal, recoilPose, recoilNormal, scratch, glowConsumer, packedLight,
                    OverlayTexture.NO_OVERLAY, packGlowColor(opacity, glowUsesAdditiveEyes));
        }
    }

    private static void emitSelectiveRecoilCubes(List<CapturedCube> captured,
                                                 float[] cubeCenterX,
                                                 float centerX,
                                                 float lateralThreshold,
                                                 Matrix4f staticPose,
                                                 Matrix3f staticNormal,
                                                 Matrix4f recoilPose,
                                                 Matrix3f recoilNormal,
                                                 PoseStack scratch,
                                                 VertexConsumer consumer,
                                                 int packedLight,
                                                 int overlay, int color) {
        for (int i = 0; i < captured.size(); i++) {
            CapturedCube cc = captured.get(i);
            boolean moves = Math.abs(cubeCenterX[i] - centerX) > lateralThreshold;
            scratch.pushPose();
            scratch.last().pose().load(moves ? recoilPose : staticPose);
            scratch.last().pose().multiply(cc.pose());
            scratch.last().normal().load(moves ? recoilNormal : staticNormal);
            scratch.last().normal().mul(cc.normal());
            compileCube(cc.cube(), scratch, consumer, packedLight, overlay, color);
            scratch.popPose();
        }
    }

    // ===== 内部立方体捕获与自动结构分块聚类 =====

    private static int packGlowColor(float strength, boolean additiveEyes) {
        int v = Mth.clamp(Math.round(strength * 255.0F), 0, 255);
        if (additiveEyes) {
            // 加法混合（RenderType.eyes）同时衰减 RGB 与 Alpha，确保原版与光影下均平滑淡出至完全透明
            return FastColor.ARGB32.color(v, v, v, v);
        }
        return FastColor.ARGB32.color(v, 255, 255, 255);
    }

    private static void emitCapturedCubes(List<CapturedCube> captured,
                                          Matrix4f[] chunkPoses,
                                          Matrix3f[] chunkNormals,
                                          PoseStack scratch,
                                          VertexConsumer consumer,
                                          int packedLight,
                                          int overlay,
                                          int uniformColor,
                                          @Nullable int[] perChunkColors) {
        emitCapturedCubes(captured, chunkPoses, chunkNormals, scratch, consumer, packedLight, overlay,
                uniformColor, perChunkColors, null);
    }

    private static void emitCapturedCubes(List<CapturedCube> captured,
                                          Matrix4f[] chunkPoses,
                                          Matrix3f[] chunkNormals,
                                          PoseStack scratch,
                                          VertexConsumer consumer,
                                          int packedLight,
                                          int overlay,
                                          int uniformColor,
                                          @Nullable int[] perChunkColors,
                                          @Nullable boolean[] visibleFlags) {
        for (int i = 0; i < captured.size(); i++) {
            CapturedCube cc = captured.get(i);
            int k = cc.chunkId();
            if (visibleFlags != null && !visibleFlags[k]) {
                continue;
            }
            int color = perChunkColors != null ? perChunkColors[k] : uniformColor;
            if ((color >>> 24) == 0) {
                continue;
            }
            scratch.pushPose();
            scratch.last().pose().load(chunkPoses[k]);
            scratch.last().pose().multiply(cc.pose());
            scratch.last().normal().load(chunkNormals[k]);
            scratch.last().normal().mul(cc.normal());
            compileCube(cc.cube(), scratch, consumer, packedLight, overlay, color);
            scratch.popPose();
        }
    }

    private static List<CapturedCube> captureCubes(ModelPart rootPart, FractureBlueprint bp) {
        List<CapturedCube> list = new ArrayList<>(bp.cubeChunkByVisitOrder.length);
        PoseStack identity = new PoseStack();
        int[] visitCursor = {0};
        rootPart.visit(identity, (pose, path, cubeIndex, cube) -> {
            if (isExcludedPartPath(path)) {
                return;
            }
            int idx = visitCursor[0]++;
            int chunkId = idx < bp.cubeChunkByVisitOrder.length
                    ? bp.cubeChunkByVisitOrder[idx]
                    : (idx % bp.chunkCount);
            list.add(new CapturedCube(
                    new Matrix4f(pose.pose()),
                    new Matrix3f(pose.normal()),
                    cube,
                    chunkId
            ));
        });
        return list;
    }

    private static boolean isExcludedPartPath(String path) {
        return path.contains("shell_casing");
    }

    private static Vector3f computeLiveCentroids(List<CapturedCube> captured,
                                                 float[] cx, float[] cy, float[] cz, float[] weight) {
        float totalX = 0.0F;
        float totalY = 0.0F;
        float totalZ = 0.0F;
        float totalW = 0.0F;
        Vector3f tmp = new Vector3f();

        for (int i = 0; i < captured.size(); i++) {
            CapturedCube cc = captured.get(i);
            ModelPart.Cube c = cc.cube();
            float lx = (c.minX + c.maxX) * 0.5F / 16.0F;
            float ly = (c.minY + c.maxY) * 0.5F / 16.0F;
            float lz = (c.minZ + c.maxZ) * 0.5F / 16.0F;
            tmp.set(lx, ly, lz);
            transformPosition(cc.pose(), tmp);

            float vol = Math.max(0.25F, (c.maxX - c.minX) * (c.maxY - c.minY) * (c.maxZ - c.minZ));
            float w = (float) Math.cbrt(vol);
            int k = cc.chunkId();
            cx[k] += tmp.x() * w;
            cy[k] += tmp.y() * w;
            cz[k] += tmp.z() * w;
            weight[k] += w;

            totalX += tmp.x() * w;
            totalY += tmp.y() * w;
            totalZ += tmp.z() * w;
            totalW += w;
        }

        Vector3f center = totalW > 0.0F
                ? new Vector3f(totalX / totalW, totalY / totalW, totalZ / totalW)
                : new Vector3f();

        for (int k = 0; k < cx.length; k++) {
            if (weight[k] > 0.0F) {
                cx[k] /= weight[k];
                cy[k] /= weight[k];
                cz[k] /= weight[k];
            } else {
                cx[k] = center.x();
                cy[k] = center.y();
                cz[k] = center.z();
            }
        }
        return center;
    }

    private static FractureBlueprint getOrBuildBlueprint(ModelPart rootPart) {
        FractureBlueprint cached = BLUEPRINT_CACHE.get(rootPart);
        if (cached != null) {
            return cached;
        }
        FractureBlueprint built = buildBlueprint(rootPart);
        BLUEPRINT_CACHE.put(rootPart, built);
        return built;
    }

    /**
     * 为任意构造体模型生成 5~8 个结构完整、自然连贯的碎裂分块蓝图：
     * <ol>
     *   <li>若为炮台层级模型（含 {@code base_legs}/{@code turret_yaw}/{@code turret_head}），
     *       直接沿真实机械关节切分为 8 块（左右底座、转盘叉臂、反应堆核心、左右摇架、左右炮管）；</li>
     *   <li>若模型自身包含 4~7 个清晰子骨骼（如无人机 / 蜂群的翼臂与核心），优先保留骨骼结构分块；</li>
     *   <li>若大部分立方体集中在单一根骨骼下（如防御无人机 / 僚机），采用 6 块确定性空间 k-means 聚类，
     *       保证相邻方块整块抱团碎裂而不变成散碎像素雨。</li>
     * </ol>
     */
    private static FractureBlueprint buildBlueprint(ModelPart rootPart) {
        record RawCube(String path, float x, float y, float z, float weight) {}

        List<RawCube> raw = new ArrayList<>();
        PoseStack identity = new PoseStack();
        Vector3f tmp = new Vector3f();
        boolean[] isTurretHierarchy = {false};

        rootPart.visit(identity, (pose, path, cubeIndex, cube) -> {
            if (isExcludedPartPath(path)) {
                return;
            }
            if (path.contains("/base_legs") || path.contains("/turret_yaw")) {
                isTurretHierarchy[0] = true;
            }
            tmp.set(
                    (cube.minX + cube.maxX) * 0.5F / 16.0F,
                    (cube.minY + cube.maxY) * 0.5F / 16.0F,
                    (cube.minZ + cube.maxZ) * 0.5F / 16.0F
            );
            transformPosition(pose.pose(), tmp);
            float vol = Math.max(0.25F, (cube.maxX - cube.minX) * (cube.maxY - cube.minY) * (cube.maxZ - cube.minZ));
            raw.add(new RawCube(path, tmp.x(), tmp.y(), tmp.z(), (float) Math.cbrt(vol)));
        });

        int n = raw.size();
        if (n == 0) {
            return new FractureBlueprint(1, new int[0], 0.5F);
        }

        // 计算整体质心与包围半径
        float sumX = 0.0F, sumY = 0.0F, sumZ = 0.0F, sumW = 0.0F;
        for (RawCube rc : raw) {
            sumX += rc.x * rc.weight;
            sumY += rc.y * rc.weight;
            sumZ += rc.z * rc.weight;
            sumW += rc.weight;
        }
        float centerX = sumX / sumW;
        float centerY = sumY / sumW;
        float centerZ = sumZ / sumW;

        float maxRadius = 0.25F;
        for (RawCube rc : raw) {
            float d = Mth.sqrt(
                    (rc.x - centerX) * (rc.x - centerX)
                            + (rc.y - centerY) * (rc.y - centerY)
                            + (rc.z - centerZ) * (rc.z - centerZ)
            );
            if (d > maxRadius) {
                maxRadius = d;
            }
        }

        int[] assign = new int[n];
        int chunkCount;

        if (isTurretHierarchy[0]) {
            // 策略 1：炮台按真实机械关节拆分为 8 块大件
            for (int i = 0; i < n; i++) {
                RawCube rc = raw.get(i);
                String p = rc.path;
                if (p.contains("/barrel_left")) {
                    assign[i] = 0;
                } else if (p.contains("/barrel_right")) {
                    assign[i] = 1;
                } else if (p.contains("/cradle_left") || p.contains("/wm_wing_left") || p.contains("/wm_rear_left")
                        || p.contains("/pd_shield_left") || p.contains("/pd_wedge_left")) {
                    assign[i] = 2;
                } else if (p.contains("/cradle_right") || p.contains("/wm_wing_right") || p.contains("/wm_rear_right")
                        || p.contains("/pd_shield_right") || p.contains("/pd_wedge_right")) {
                    assign[i] = 3;
                } else if (p.contains("/core") || p.contains("/spine") || p.contains("/pd_crown")) {
                    assign[i] = 4;
                } else if (p.contains("/base_legs")) {
                    assign[i] = rc.x < centerX ? 5 : 6;
                } else {
                    // turret_yaw / gimbal_saddle
                    assign[i] = 7;
                }
            }
            chunkCount = compactAssignments(assign);
        } else {
            // 统计顶层子骨骼分组（排除纯旋转包装节点 cube_r*）
            Map<String, Integer> topGroups = new HashMap<>();
            int nonRootCubes = 0;
            for (RawCube rc : raw) {
                String top = extractTopBoneGroup(rc.path);
                if (!top.isEmpty()) {
                    nonRootCubes++;
                }
                topGroups.putIfAbsent(top, topGroups.size());
            }

            if (topGroups.size() >= 4 && topGroups.size() <= 8 && nonRootCubes >= n * 0.25F) {
                // 策略 2：自然多子骨骼模型（无人机 / 突击无人机 / 蜂群）按真实骨骼组件碎裂
                for (int i = 0; i < n; i++) {
                    assign[i] = topGroups.get(extractTopBoneGroup(raw.get(i).path));
                }
                chunkCount = compactAssignments(assign);
            } else {
                // 策略 3：单根多方块模型（防御无人机 / 僚机）按空间 6 分区 k-means 抱团碎裂
                int k = Math.min(DEFAULT_SPATIAL_CHUNKS, Math.max(1, n));
                float[][] seeds = buildOctahedralSeeds(k, centerX, centerY, centerZ, maxRadius * 0.52F);

                for (int iter = 0; iter < 6; iter++) {
                    for (int i = 0; i < n; i++) {
                        RawCube rc = raw.get(i);
                        int best = 0;
                        float bestDist = Float.MAX_VALUE;
                        for (int c = 0; c < k; c++) {
                            float dx = rc.x - seeds[c][0];
                            float dy = rc.y - seeds[c][1];
                            float dz = rc.z - seeds[c][2];
                            float d2 = dx * dx + dy * dy + dz * dz;
                            if (d2 < bestDist) {
                                bestDist = d2;
                                best = c;
                            }
                        }
                        assign[i] = best;
                    }
                    // 重算聚类质心
                    float[][] acc = new float[k][4];
                    for (int i = 0; i < n; i++) {
                        RawCube rc = raw.get(i);
                        int c = assign[i];
                        acc[c][0] += rc.x * rc.weight;
                        acc[c][1] += rc.y * rc.weight;
                        acc[c][2] += rc.z * rc.weight;
                        acc[c][3] += rc.weight;
                    }
                    for (int c = 0; c < k; c++) {
                        if (acc[c][3] > 0.0F) {
                            seeds[c][0] = acc[c][0] / acc[c][3];
                            seeds[c][1] = acc[c][1] / acc[c][3];
                            seeds[c][2] = acc[c][2] / acc[c][3];
                        }
                    }
                }
                chunkCount = compactAssignments(assign);
            }
        }

        return new FractureBlueprint(chunkCount, assign, maxRadius);
    }

    private static String extractTopBoneGroup(String path) {
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return "";
        }
        String trimmed = path.startsWith("/") ? path.substring(1) : path;
        int slash = trimmed.indexOf('/');
        String first = slash >= 0 ? trimmed.substring(0, slash) : trimmed;
        if (first.startsWith("cube_r")) {
            return "";
        }
        return first;
    }

    private static float[][] buildOctahedralSeeds(int k, float cx, float cy, float cz, float spread) {
        float[][] dirs = {
                {-1.0F, -0.15F, 0.25F},
                {1.0F, -0.15F, -0.25F},
                {0.0F, -1.0F, 0.0F},
                {0.0F, 0.85F, 0.35F},
                {0.25F, 0.15F, -1.0F},
                {-0.25F, 0.15F, 1.0F}
        };
        float[][] out = new float[k][3];
        for (int i = 0; i < k; i++) {
            float[] d = dirs[i % dirs.length];
            out[i][0] = cx + d[0] * spread;
            out[i][1] = cy + d[1] * spread;
            out[i][2] = cz + d[2] * spread;
        }
        return out;
    }

    private static int compactAssignments(int[] assign) {
        int maxId = 0;
        for (int v : assign) {
            if (v > maxId) maxId = v;
        }
        int[] remap = new int[maxId + 1];
        Arrays.fill(remap, -1);
        int next = 0;
        for (int i = 0; i < assign.length; i++) {
            int old = assign[i];
            if (remap[old] < 0) {
                remap[old] = next++;
            }
            assign[i] = remap[old];
        }
        return Math.max(1, next);
    }

    // ===== 确定性位混洗哈希 =====

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static float hashUnit01(long v) {
        return ((v & 0xFFFFL) / 65535.0F);
    }

    private static float hashUnitSigned(long v) {
        return hashUnit01(v) * 2.0F - 1.0F;
    }
    private static void compileCube(ModelPart.Cube cube, PoseStack stack, VertexConsumer consumer, int light, int overlay, int color) {
        cube.compile(stack.last(), consumer, light, overlay, FastColor.ARGB32.red(color) / 255.0F,
                FastColor.ARGB32.green(color) / 255.0F, FastColor.ARGB32.blue(color) / 255.0F,
                FastColor.ARGB32.alpha(color) / 255.0F);
    }
    private static void transformPosition(Matrix4f matrix, Vector3f point) {
        com.mojang.math.Vector4f vector = new com.mojang.math.Vector4f(point.x(), point.y(), point.z(), 1.0F);
        vector.transform(matrix);
        point.set(vector.x(), vector.y(), vector.z());
    }
    private static void renderPart(ModelPart part, PoseStack stack, VertexConsumer consumer, int light, int overlay, int color) {
        part.render(stack, consumer, light, overlay, FastColor.ARGB32.red(color) / 255.0F,
                FastColor.ARGB32.green(color) / 255.0F, FastColor.ARGB32.blue(color) / 255.0F,
                FastColor.ARGB32.alpha(color) / 255.0F);
    }
}
