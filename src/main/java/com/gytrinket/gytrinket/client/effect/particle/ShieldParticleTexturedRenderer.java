package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.InputStream;
import java.util.Optional;

public final class ShieldParticleTexturedRenderer {

    private ShieldParticleTexturedRenderer() {
    }

    /** style 2 的入口：直接用历史贴图棱柱渲染 */
    public static void renderStyle(PoseStack poseStack, net.minecraft.client.Camera camera, float partialTicks) {
        if (ShaderModCompat.isRenderingShadows()) {
            return;
        }
        renderVolumetric(poseStack, null, camera, partialTicks);
    }

    private static final ResourceLocation[] SHIELD_TEXTURES = {
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_1_1.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_1_2.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_1_3.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_1_4.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_1_5.png")
    };

    // ===== 体积渲染专用常量 =====
    private static final float THICKNESS_HALF = 0.06F;
    private static final float BRIGHTNESS = 8.0F / 15.0F;
    private static final int RAY_COUNT = 72;
    private static final int ALPHA_THRESHOLD = 10;

    // 轮廓数据（UV空间）
    private static float[] outlineUVs;
    private static float[] outlineDu;
    private static float[] outlineDv;
    private static float outlineCenterU, outlineCenterV;
    private static float centerDu, centerDv;
    private static int outlinePointCount = 0;
    private static boolean outlineInitialized = false;
    private static boolean outlineInitFailed = false;

    private static float packNormal(float n) {
        return n * 0.5F + 0.5F;
    }

    /** 将 RGBA 浮点（0~1）打包为 ARGB int，用于 1.21 的 setColor(int) */
    private static int packColor(float r, float g, float b, float a) {
        return ((int) (a * 255) << 24) | ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    // ===== 体积渲染（3D棱柱体 + 宝石着色器） =====

    /**
     * 光影模式：使用保存的矩阵（Iris composite之前捕获的）渲染
     * 关键：AFTER_LEVEL时事件的PoseStack已被修改（变成投影矩阵），
     * 必须使用保存的PoseStack矩阵（摄像机旋转）来定位顶点
     */
    public static void renderWithSavedMatrices(PoseStack poseStack,
                                                net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                                net.minecraft.client.Camera camera,
                                                float partialTicks,
                                                org.joml.Matrix4f savedProjection,
                                                org.joml.Matrix4f savedModelView,
                                                org.joml.Matrix4f savedPoseStackMat) {
        if (savedProjection == null || savedModelView == null || savedPoseStackMat == null) return;

        // 保存当前Iris composite后的矩阵
        org.joml.Matrix4f irisProjection = new org.joml.Matrix4f(RenderSystem.getProjectionMatrix());

        // 恢复composite之前的正确矩阵
        RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        org.joml.Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        // 关键：将 modelViewStack 设为单位矩阵 I，让 ModelViewMat uniform = I
        // 旋转 R 通过 savedModelView 传入 renderVolumetricWithPoseMatrix，
        // 在那里构建 vertexMatrix = R × T(-camPos)，与非光影路径完全一致
        // 这样 shader 的 ModelViewMat = I（矩阵已经预乘到顶点上）
        modelViewStack.identity();
        RenderSystem.applyModelViewMatrix();

        // 传入 savedModelView(R) 作为顶点矩阵的旋转分量
        renderVolumetricWithPoseMatrix(savedModelView, bufferSource, camera, partialTicks);

        // 恢复Iris的矩阵
        modelViewStack.popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);

        // 恢复渲染状态
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /**
     * 使用指定的PoseStack矩阵渲染体积护盾（不依赖事件的PoseStack）
     */
    private static void renderVolumetricWithPoseMatrix(org.joml.Matrix4f poseStackMat,
                                                        net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                                        net.minecraft.client.Camera camera,
                                                        float partialTicks) {
        ShieldParticleRenderManager manager = ShieldParticleRenderManager.getInstance();
        if (manager.getParticles().isEmpty()) return;

        ShaderInstance glassShader = ModShaders.getShieldGlassLegacyShader();
        if (glassShader == null) return;

        ensureOutlineInitialized();
        if (outlinePointCount < 3) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();

        // 与非光影路径对齐：vertexMatrix = R(savedModelView) × T(-camPos)
        // ModelViewMat uniform = I（modelViewStack已设为identity）
        // shader计算：ProjMat × I × R × (vertex - camPos) = ProjMat × R × (vertex - camPos) ✓
        Matrix4f matrix = new Matrix4f(poseStackMat);
        matrix.translate((float) -cameraPos.x, (float) -cameraPos.y, (float) -cameraPos.z);

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);

        if (glassShader.getUniform("Brightness") != null) {
            glassShader.getUniform("Brightness").set(BRIGHTNESS);
        }
        // 破裂白热：0 = 常规宝石，1 = 刚碎开的白热瞬间。这套宝石一颗一次 draw call，
        // 所以白热是按颗设的（比水晶那套按分组更准）。
        com.mojang.blaze3d.shaders.Uniform uHeat = glassShader.getUniform("BreakHeat");

        RenderSystem.setShader(() -> glassShader);

        for (ShieldParticleData particle : manager.getParticles()) {
            int textureIndex = Math.min(particle.age - 1, SHIELD_TEXTURES.length - 1);
            if (textureIndex < 0) continue;

            // 破裂碎片锚在世界坐标上：主体跑远 / 卸载也照样把自己那颗画完
            Entity entity = mc.level.getEntity(particle.entityId);
            if (entity == null && !particle.anchored) continue;

            RenderSystem.setShaderTexture(0, SHIELD_TEXTURES[textureIndex]);

            ParticleGeo geo = computeGeometry(particle, entity, partialTicks);
            if (uHeat != null) {
                uHeat.set(geo.heat);
            }

            // 计算从粒子中心指向摄像机的方向（世界空间），用于面剔除
            float centerX = (geo.fcx + geo.bcx) * 0.5F;
            float centerY = (geo.fcy + geo.bcy) * 0.5F;
            float centerZ = (geo.fcz + geo.bcz) * 0.5F;
            float toCameraX = (float) (cameraPos.x - centerX);
            float toCameraY = (float) (cameraPos.y - centerY);
            float toCameraZ = (float) (cameraPos.z - centerZ);
            float toCameraLen = (float) Math.sqrt(toCameraX * toCameraX + toCameraY * toCameraY + toCameraZ * toCameraZ);
            if (toCameraLen > 0.001f) { toCameraX /= toCameraLen; toCameraY /= toCameraLen; toCameraZ /= toCameraLen; }

            BufferBuilder bufferBuilder = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            renderPrism(bufferBuilder, matrix, geo, toCameraX, toCameraY, toCameraZ);

            BufferUploader.drawWithShader(bufferBuilder.buildOrThrow());
        }
    }

    private static void renderVolumetric(PoseStack poseStack,
                                         net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                         net.minecraft.client.Camera camera,
                                         float partialTicks) {
        ShieldParticleRenderManager manager = ShieldParticleRenderManager.getInstance();
        if (manager.getParticles().isEmpty()) return;

        ShaderInstance glassShader = ModShaders.getShieldGlassLegacyShader();
        if (glassShader == null) {
            return;
        }

        ensureOutlineInitialized();
        if (outlinePointCount < 3) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();

        poseStack.pushPose();
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        Matrix4f matrix = poseStack.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);

        if (glassShader.getUniform("Brightness") != null) {
            glassShader.getUniform("Brightness").set(BRIGHTNESS);
        }
        // 破裂白热：0 = 常规宝石，1 = 刚碎开的白热瞬间。这套宝石一颗一次 draw call，
        // 所以白热是按颗设的（比水晶那套按分组更准）。
        com.mojang.blaze3d.shaders.Uniform uHeat = glassShader.getUniform("BreakHeat");

        RenderSystem.setShader(() -> glassShader);

        for (ShieldParticleData particle : manager.getParticles()) {
            int textureIndex = Math.min(particle.age - 1, SHIELD_TEXTURES.length - 1);
            if (textureIndex < 0) continue;

            // 破裂碎片锚在世界坐标上：主体跑远 / 卸载也照样把自己那颗画完
            Entity entity = mc.level.getEntity(particle.entityId);
            if (entity == null && !particle.anchored) continue;

            RenderSystem.setShaderTexture(0, SHIELD_TEXTURES[textureIndex]);

            ParticleGeo geo = computeGeometry(particle, entity, partialTicks);
            if (uHeat != null) {
                uHeat.set(geo.heat);
            }

            // 计算从粒子中心指向摄像机的方向（世界空间），用于面剔除
            float centerX = (geo.fcx + geo.bcx) * 0.5F;
            float centerY = (geo.fcy + geo.bcy) * 0.5F;
            float centerZ = (geo.fcz + geo.bcz) * 0.5F;
            float toCameraX = (float) (cameraPos.x - centerX);
            float toCameraY = (float) (cameraPos.y - centerY);
            float toCameraZ = (float) (cameraPos.z - centerZ);
            float toCameraLen = (float) Math.sqrt(toCameraX * toCameraX + toCameraY * toCameraY + toCameraZ * toCameraZ);
            if (toCameraLen > 0.001f) { toCameraX /= toCameraLen; toCameraY /= toCameraLen; toCameraZ /= toCameraLen; }

            BufferBuilder bufferBuilder = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            renderPrism(bufferBuilder, matrix, geo, toCameraX, toCameraY, toCameraZ);

            BufferUploader.drawWithShader(bufferBuilder.buildOrThrow());
        }

        poseStack.popPose();

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static void ensureOutlineInitialized() {
        if (outlineInitialized || outlineInitFailed) return;

        try {
            ResourceManager rm = Minecraft.getInstance().getResourceManager();
            Optional<Resource> resourceOpt = rm.getResource(SHIELD_TEXTURES[0]);
            if (resourceOpt.isEmpty()) {
                outlineInitFailed = true;
                return;
            }

            Resource resource = resourceOpt.get();
            try (InputStream is = resource.open();
                 NativeImage image = NativeImage.read(is)) {

                int width = image.getWidth();
                int height = image.getHeight();

                float cx = 0, cy = 0;
                int count = 0;
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int pixel = image.getPixelRGBA(x, y);
                        int alpha = (pixel >> 24) & 0xFF;
                        if (alpha > ALPHA_THRESHOLD) {
                            cx += x;
                            cy += y;
                            count++;
                        }
                    }
                }

                if (count == 0) { outlineInitFailed = true; return; }

                cx /= count;
                cy /= count;

                float[][] rawOutline = new float[RAY_COUNT][2];
                int validRays = 0;
                double maxDist = Math.sqrt(width * width + height * height);

                for (int r = 0; r < RAY_COUNT; r++) {
                    double angle = 2.0 * Math.PI * r / RAY_COUNT;
                    double dxCos = Math.cos(angle);
                    double dySin = Math.sin(angle);

                    float lastU = (float) (cx / width);
                    float lastV = (float) (cy / height);
                    boolean foundBoundary = false;

                    for (double d = 0.5; d < maxDist; d += 0.5) {
                        int px = (int) (cx + dxCos * d);
                        int py = (int) (cy + dySin * d);

                        if (px < 0 || px >= width || py < 0 || py >= height) break;

                        int pixel = image.getPixelRGBA(px, py);
                        int alpha = (pixel >> 24) & 0xFF;
                        if (alpha > ALPHA_THRESHOLD) {
                            lastU = (float) px / width;
                            lastV = (float) py / height;
                            foundBoundary = true;
                        } else {
                            break;
                        }
                    }

                    if (foundBoundary) {
                        rawOutline[validRays][0] = lastU;
                        rawOutline[validRays][1] = lastV;
                        validRays++;
                    }
                }

                if (validRays < 3) { outlineInitFailed = true; return; }

                outlinePointCount = validRays;
                outlineUVs = new float[validRays * 2];
                outlineDu = new float[validRays];
                outlineDv = new float[validRays];

                for (int i = 0; i < validRays; i++) {
                    float u = rawOutline[i][0];
                    float v = rawOutline[i][1];
                    outlineUVs[i * 2] = u;
                    outlineUVs[i * 2 + 1] = v;
                    outlineDu[i] = 2 * u - 1;
                    outlineDv[i] = 1 - 2 * v;
                }

                outlineCenterU = (float) (cx / width);
                outlineCenterV = (float) (cy / height);
                centerDu = 2 * outlineCenterU - 1;
                centerDv = 1 - 2 * outlineCenterV;

                outlineInitialized = true;
            }
        } catch (Exception e) {
            outlineInitFailed = true;
        }
    }

    /**
     * 渲染3D棱柱粒子（仅添加顶点，begin由调用者完成）
     *
     * @param viewDirX 从粒子中心指向摄像机的方向向量（世界空间，归一化）
     * @param viewDirY
     * @param viewDirZ
     */
    private static void renderPrism(BufferBuilder buf, Matrix4f matrix, ParticleGeo geo,
                                     float viewDirX, float viewDirY, float viewDirZ) {
        int n = outlinePointCount;

        float alpha = geo.alpha;
        float nFx = packNormal(geo.dirX), nFy = packNormal(geo.dirY), nFz = packNormal(geo.dirZ);
        float nBx = packNormal(-geo.dirX), nBy = packNormal(-geo.dirY), nBz = packNormal(-geo.dirZ);

        // 方向向量 dot 视线方向：>0 表示正面朝向摄像机，<0 表示背面朝向摄像机
        float facingDot = geo.dirX * viewDirX + geo.dirY * viewDirY + geo.dirZ * viewDirZ;
        boolean renderFront = facingDot > 0;
        boolean renderBack = facingDot < 0;

        int frontColor = packColor(nFx, nFy, nFz, alpha);
        int backColor = packColor(nBx, nBy, nBz, alpha);

        float fcx = geo.fcx, fcy = geo.fcy, fcz = geo.fcz;

        // 仅渲染朝向摄像机的面，避免正反面重叠导致亮度累加过曝
        if (renderFront) {
            for (int i = 0; i < n; i++) {
                int next = (i + 1) % n;
                buf.addVertex(matrix, fcx, fcy, fcz).setUv(outlineCenterU, outlineCenterV).setColor(frontColor);

                float px0 = fcx + outlineDu[i] * geo.size * geo.rightX + outlineDv[i] * geo.size * geo.upX;
                float py0 = fcy + outlineDu[i] * geo.size * geo.rightY + outlineDv[i] * geo.size * geo.upY;
                float pz0 = fcz + outlineDu[i] * geo.size * geo.rightZ + outlineDv[i] * geo.size * geo.upZ;
                buf.addVertex(matrix, px0, py0, pz0).setUv(outlineUVs[i * 2], outlineUVs[i * 2 + 1]).setColor(frontColor);

                float px1 = fcx + outlineDu[next] * geo.size * geo.rightX + outlineDv[next] * geo.size * geo.upX;
                float py1 = fcy + outlineDu[next] * geo.size * geo.rightY + outlineDv[next] * geo.size * geo.upY;
                float pz1 = fcz + outlineDu[next] * geo.size * geo.rightZ + outlineDv[next] * geo.size * geo.upZ;
                buf.addVertex(matrix, px1, py1, pz1).setUv(outlineUVs[next * 2], outlineUVs[next * 2 + 1]).setColor(frontColor);
            }
        }

        float bcx = geo.bcx, bcy = geo.bcy, bcz = geo.bcz;

        if (renderBack) {
            for (int i = 0; i < n; i++) {
                int next = (i + 1) % n;
                buf.addVertex(matrix, bcx, bcy, bcz).setUv(outlineCenterU, outlineCenterV).setColor(backColor);

                float px1 = bcx + outlineDu[next] * geo.size * geo.rightX + outlineDv[next] * geo.size * geo.upX;
                float py1 = bcy + outlineDu[next] * geo.size * geo.rightY + outlineDv[next] * geo.size * geo.upY;
                float pz1 = bcz + outlineDu[next] * geo.size * geo.rightZ + outlineDv[next] * geo.size * geo.upZ;
                buf.addVertex(matrix, px1, py1, pz1).setUv(outlineUVs[next * 2], outlineUVs[next * 2 + 1]).setColor(backColor);

                float px0 = bcx + outlineDu[i] * geo.size * geo.rightX + outlineDv[i] * geo.size * geo.upX;
                float py0 = bcy + outlineDu[i] * geo.size * geo.rightY + outlineDv[i] * geo.size * geo.upY;
                float pz0 = bcz + outlineDu[i] * geo.size * geo.rightZ + outlineDv[i] * geo.size * geo.upZ;
                buf.addVertex(matrix, px0, py0, pz0).setUv(outlineUVs[i * 2], outlineUVs[i * 2 + 1]).setColor(backColor);
            }
        }

        // === 侧面：每条轮廓边一个四边形（两个三角形）===
        // 仅渲染朝向摄像机的侧面，避免侧面与正面/背面重叠
        for (int i = 0; i < n; i++) {
            int next = (i + 1) % n;

            // 计算此侧面的法线 = cross(edgeDir, dir)
            float edgeDu = outlineDu[next] - outlineDu[i];
            float edgeDv = outlineDv[next] - outlineDv[i];
            float eX = edgeDu * geo.rightX + edgeDv * geo.upX;
            float eY = edgeDu * geo.rightY + edgeDv * geo.upY;
            float eZ = edgeDu * geo.rightZ + edgeDv * geo.upZ;

            float sX = eY * geo.dirZ - eZ * geo.dirY;
            float sY = eZ * geo.dirX - eX * geo.dirZ;
            float sZ = eX * geo.dirY - eY * geo.dirX;
            float sLen = (float) Math.sqrt(sX * sX + sY * sY + sZ * sZ);
            if (sLen > 0.0001f) { sX /= sLen; sY /= sLen; sZ /= sLen; }

            // 确保法线朝外（从棱柱中心指向侧面中点方向）
            float midDu = (outlineDu[i] + outlineDu[next]) * 0.5F;
            float midDv = (outlineDv[i] + outlineDv[next]) * 0.5F;
            float oX = midDu * geo.rightX + midDv * geo.upX;
            float oY = midDu * geo.rightY + midDv * geo.upY;
            float oZ = midDu * geo.rightZ + midDv * geo.upZ;
            if (sX * oX + sY * oY + sZ * oZ < 0) { sX = -sX; sY = -sY; sZ = -sZ; }

            // 侧面剔除：仅渲染法线朝向摄像机的侧面
            float sideFacingDot = sX * viewDirX + sY * viewDirY + sZ * viewDirZ;
            if (sideFacingDot <= 0) continue;

            int sideColor = packColor(packNormal(sX), packNormal(sY), packNormal(sZ), alpha);

            // 正面顶点
            float fpx0 = fcx + outlineDu[i] * geo.size * geo.rightX + outlineDv[i] * geo.size * geo.upX;
            float fpy0 = fcy + outlineDu[i] * geo.size * geo.rightY + outlineDv[i] * geo.size * geo.upY;
            float fpz0 = fcz + outlineDu[i] * geo.size * geo.rightZ + outlineDv[i] * geo.size * geo.upZ;
            float fpx1 = fcx + outlineDu[next] * geo.size * geo.rightX + outlineDv[next] * geo.size * geo.upX;
            float fpy1 = fcy + outlineDu[next] * geo.size * geo.rightY + outlineDv[next] * geo.size * geo.upY;
            float fpz1 = fcz + outlineDu[next] * geo.size * geo.rightZ + outlineDv[next] * geo.size * geo.upZ;
            // 背面顶点
            float bpx0 = bcx + outlineDu[i] * geo.size * geo.rightX + outlineDv[i] * geo.size * geo.upX;
            float bpy0 = bcy + outlineDu[i] * geo.size * geo.rightY + outlineDv[i] * geo.size * geo.upY;
            float bpz0 = bcz + outlineDu[i] * geo.size * geo.rightZ + outlineDv[i] * geo.size * geo.upZ;
            float bpx1 = bcx + outlineDu[next] * geo.size * geo.rightX + outlineDv[next] * geo.size * geo.upX;
            float bpy1 = bcy + outlineDu[next] * geo.size * geo.rightY + outlineDv[next] * geo.size * geo.upY;
            float bpz1 = bcz + outlineDu[next] * geo.size * geo.rightZ + outlineDv[next] * geo.size * geo.upZ;

            float u0 = outlineUVs[i * 2], v0 = outlineUVs[i * 2 + 1];
            float u1 = outlineUVs[next * 2], v1 = outlineUVs[next * 2 + 1];

            // 三角形 1: front[i], front[next], back[i]
            buf.addVertex(matrix, fpx0, fpy0, fpz0).setUv(u0, v0).setColor(sideColor);
            buf.addVertex(matrix, fpx1, fpy1, fpz1).setUv(u1, v1).setColor(sideColor);
            buf.addVertex(matrix, bpx0, bpy0, bpz0).setUv(u0, v0).setColor(sideColor);
            // 三角形 2: front[next], back[next], back[i]
            buf.addVertex(matrix, fpx1, fpy1, fpz1).setUv(u1, v1).setColor(sideColor);
            buf.addVertex(matrix, bpx1, bpy1, bpz1).setUv(u1, v1).setColor(sideColor);
            buf.addVertex(matrix, bpx0, bpy0, bpz0).setUv(u0, v0).setColor(sideColor);
        }
    }

    /**
     * 粒子几何数据
     */
    private static class ParticleGeo {
        // 正面中心
        float fcx, fcy, fcz;
        // 背面中心
        float bcx, bcy, bcz;
        // 方向向量（正面法线）
        float dirX, dirY, dirZ;
        // 右向量和上向量（定义面平面）
        float rightX, rightY, rightZ;
        float upX, upY, upZ;
        // 粒子尺寸
        float size;
        // 透明度
        float alpha;
        // 破裂白热程度（0..1）：常规宝石恒为 0
        float heat;
    }

    /**
     * 计算粒子的3D棱柱几何
     * <p>
     * 位置、尺寸、透明度、自旋都走 {@link ShieldParticleRenderer} 里那套共用规则：
     * 常规受击粒子是"原地弹出 + 指数淡出"，破裂碎片是"顿住 → 炸开 → 翻滚缩小"。
     */
    private static ParticleGeo computeGeometry(ShieldParticleData particle, @Nullable Entity entity, float partialTicks) {
        ParticleGeo geo = new ParticleGeo();

        boolean breaking = particle.isBreak();
        float age = particle.age + partialTicks;

        if (breaking) {
            // 破裂碎片：基准取旧版满尺寸（0.16），再乘破裂的尺寸曲线
            geo.size = 0.16F * ShieldParticleRenderer.breakSizeMul(particle, partialTicks);
        } else {
            geo.size = calculateSize(particle.age);
        }
        // 出现/消散/让位/破裂的透明度与另外两套形象共用同一份包络：
        // 旧版的 calculateAlpha 在 age≈13 就归零，且不响应 yielding，
        // 连续受击时会让位淡出变成硬切。
        geo.alpha = ShieldParticleRenderer.particleAlpha(particle, partialTicks);
        geo.heat = ShieldParticleRenderer.breakHeat(particle, partialTicks);

        float[] center = ShieldParticleRenderer.CENTER.get();
        ShieldParticleRenderer.particleCenter(particle, entity, partialTicks, center);

        // 粒子相对球心的偏移（= 球心指向粒子），破裂碎片的锚点是球心，用它算方向同样成立
        float dx = (float) (particle.offsetX);
        float dy = (float) (particle.offsetY);
        float dz = (float) (particle.offsetZ);
        float r = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);

        // 外法线（球心 → 粒子）；破裂碎片先整体翻滚，棱柱才会翻面而不是一张薄片原地转
        float outX, outY, outZ;
        if (r > 0.0001f) {
            outX = dx / r;
            outY = dy / r;
            outZ = dz / r;
        } else {
            outX = 0.0f;
            outY = 1.0f;
            outZ = 0.0f;
        }
        if (breaking) {
            org.joml.Vector3f tumbled = new org.joml.Vector3f(outX, outY, outZ);
            ShieldParticleRenderer.tumbleDirection(particle, age, outX, outY, outZ, tumbled);
            outX = tumbled.x;
            outY = tumbled.y;
            outZ = tumbled.z;
        }

        // 粒子到球心方向（归一化，作为正面法线）
        float dirX = -outX;
        float dirY = -outY;
        float dirZ = -outZ;
        geo.dirX = dirX; geo.dirY = dirY; geo.dirZ = dirZ;

        var right = ShieldParticleRenderer.cellRight(particle, age, new org.joml.Vector3f());
        geo.rightX = right.x; geo.rightY = right.y; geo.rightZ = right.z;
        geo.upX = right.y * outZ - right.z * outY;
        geo.upY = right.z * outX - right.x * outZ;
        geo.upZ = right.x * outY - right.y * outX;

        if (breaking) {
            // 碎片的翻滚：在棱柱自己的面内把 right/up 转一个角度（和水晶形象同一个角）
            float ang = ShieldBreakAnim.spin(particle, age);
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            float rx = geo.rightX * ca + geo.upX * sa;
            float ry = geo.rightY * ca + geo.upY * sa;
            float rz = geo.rightZ * ca + geo.upZ * sa;
            float ux = geo.upX * ca - geo.rightX * sa;
            float uy = geo.upY * ca - geo.rightY * sa;
            float uz = geo.upZ * ca - geo.rightZ * sa;
            geo.rightX = rx; geo.rightY = ry; geo.rightZ = rz;
            geo.upX = ux; geo.upY = uy; geo.upZ = uz;
        }

        // 正面中心
        geo.fcx = center[0] + dirX * THICKNESS_HALF;
        geo.fcy = center[1] + dirY * THICKNESS_HALF;
        geo.fcz = center[2] + dirZ * THICKNESS_HALF;
        // 背面中心
        geo.bcx = center[0] - dirX * THICKNESS_HALF;
        geo.bcy = center[1] - dirY * THICKNESS_HALF;
        geo.bcz = center[2] - dirZ * THICKNESS_HALF;

        return geo;
    }

    private static float calculateAlpha(int age) {
        float alpha = 1.0F;
        if (age > 1) {
            alpha = 1.0F - (float) (age) * 0.08F;
        }
        return Math.max(0.0F, alpha);
    }

    private static float calculateSize(int age) {
        if (age <= 1) {
            return 0.034F;
        } else if (age <= 2) {
            return 0.065F;
        } else if (age <= 3) {
            return 0.096F;
        } else if (age <= 4) {
            return 0.128F;
        } else {
            return 0.16F;
        }
    }
}
