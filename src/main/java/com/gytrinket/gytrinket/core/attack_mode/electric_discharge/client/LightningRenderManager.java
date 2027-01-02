package com.gytrinket.gytrinket.core.attack_mode.electric_discharge.client;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.LightningRenderData;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * 闪电体积场渲染器（GL_MAX 统一等离子体场 + 单次屏幕合成）。
 * <p>
 * 渲染架构：
 * <ol>
 *   <li>将所有可见闪电段打包上传至 {@code GL_RGBA32F} 数据纹理，仅用一次批量绘制将全部闪电段渲染到离屏场缓冲；</li>
 *   <li>离屏场缓冲使用 {@code GL_MAX} 混合方程累积 4 通道等离子体场
 *       {@code (whiteCore, cyanCore, sqrt(innerCorona), sqrt(outerBloom))}。
 *       由于单调递减函数满足 {@code max(f(d1), f(d2)) == f(min(d1, d2))}，
 *       相邻线段在任意锐角拐点与多叉节点处自动形成精确 SDF 并集，彻底消除拐点透明度叠加导致的亮斑；</li>
 *   <li>在着色器内基于精确段中心深度对照 {@code SceneDepth} 完成方块/实体遮挡（原生与 Iris 光影统一路径）；</li>
 *   <li>最后通过单次全屏合成着色器将统一的等离子体场按物理空气电离色带预乘混合回主场景。</li>
 * </ol>
 */
public class LightningRenderManager {
    // 仅由渲染线程使用，每段写完 36 个顶点后即可覆盖这 8 个角。
    private static final Vector3d[] CORNERS = new Vector3d[8];
    static {
        for (int i = 0; i < CORNERS.length; i++) CORNERS[i] = new Vector3d();
    }

    private static final List<LightningBolt> lightningDataList = new ArrayList<>();
    private static final int DEFAULT_DURATION_TICKS = 6;
    private static final int INITIAL_SEG_CAPACITY = 256;

    // ===== 离屏场缓冲与段数据纹理 =====
    private static TextureTarget lightningTarget;
    private static int segDataTexId = -1;
    private static int segDataCapacity = 0;
    private static FloatBuffer segDataBuffer;

    // ===== 光影兼容：保存的矩阵状态 =====
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;
    private static Vec3 savedCameraPos = null;
    private static float savedPartialTick = 0.0f;

    public static void addLightning(List<ElectricDischargeManager.LightningSegment> segments) {
        addLightning(segments, DEFAULT_DURATION_TICKS, -1.0f);
    }

    /**
     * 添加闪电线段到渲染列表。
     * <p>
     * 默认持续时间（6 刻）随主干长度对数微增，使短闪电利落干脆、长闪电有充足延申与回击余辉；
     * 显式传入其他 duration 时直接遵循调用方设定。
     */
    public static void addLightning(List<ElectricDischargeManager.LightningSegment> segments, int duration, float maxWidth) {
        if (segments == null || segments.isEmpty()) return;
        long currentTime = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;

        double totalLength = 0.0;
        double mainLength = 0.0;
        boolean inMainChain = true;
        for (int i = 0; i < segments.size(); i++) {
            ElectricDischargeManager.LightningSegment segment = segments.get(i);
            double segLen = segment.start().distanceTo(segment.end());
            totalLength += segLen;
            if (i > 0 && inMainChain && segment.start().distanceToSqr(segments.get(i - 1).end()) > 1e-12) {
                inMainChain = false;
            }
            if (inMainChain) {
                mainLength += segLen;
            }
        }

        int totalDuration;
        if (duration == DEFAULT_DURATION_TICKS) {
            double scaled = DEFAULT_DURATION_TICKS + Math.min(6.0, 2.2 * Math.log1p(mainLength / 4.0));
            totalDuration = Math.max(7, (int) Math.floor(scaled));
        } else {
            totalDuration = Math.max(2, duration);
        }

        lightningDataList.add(new LightningBolt(
                new LightningRenderData(segments, currentTime, totalDuration, totalLength, maxWidth)));
    }

    public static void clear() {
        lightningDataList.clear();
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedPoseStackMatrix = null;
        savedCameraPos = null;

        TextureTarget oldTarget = lightningTarget;
        lightningTarget = null;
        int oldTex = segDataTexId;
        segDataTexId = -1;
        segDataCapacity = 0;
        segDataBuffer = null;

        if (oldTarget != null || oldTex > 0) {
            Runnable release = () -> {
                if (oldTarget != null) oldTarget.destroyBuffers();
                if (oldTex > 0) GL11.glDeleteTextures(oldTex);
            };
            if (RenderSystem.isOnRenderThread()) {
                release.run();
            } else {
                RenderSystem.recordRenderCall(release::run);
            }
        }
    }

    /**
     * 渲染事件处理器：自动分发到原生 / Iris 光影渲染路径。
     */
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        if (lightningDataList.isEmpty() || ShaderModCompat.isRenderingShadows()) return;

        long currentTime = mc.level.getGameTime();
        lightningDataList.removeIf(bolt -> bolt.data.isExpired(currentTime));
        if (lightningDataList.isEmpty()) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        if (shaderActive) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
                savedCameraPos = event.getCamera().getPosition();
                savedPartialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                renderDeferredIris(mc);
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            renderVanilla(mc, event);
        }
    }

    private static void renderVanilla(Minecraft mc, RenderLevelStageEvent event) {
        RenderTarget main = mc.getMainRenderTarget();
        RenderTarget particles = Minecraft.useShaderTransparency() ? event.getLevelRenderer().getParticlesTarget() : null;
        int sceneDepthTex = main.getDepthTextureId();

        Vec3 camPos = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double currentTime = mc.level.getGameTime() + (double) partialTick;

        Matrix4f combinedMV = new Matrix4f(RenderSystem.getModelViewStack()).mul(event.getPoseStack().last().pose());
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());

        try {
            renderFieldAndComposite(mc, main, main, sceneDepthTex, projection, combinedMV, camPos, currentTime);
        } finally {
            if (particles != null) {
                particles.bindWrite(false);
            } else {
                main.bindWrite(false);
            }
        }
    }

    private static void renderDeferredIris(Minecraft mc) {
        if (savedProjectionMatrix == null || savedModelViewMatrix == null
                || savedPoseStackMatrix == null || savedCameraPos == null) {
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        int irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
        if (irisDepth <= 0) irisDepth = ShaderModCompat.getIrisDepthTexture();

        double currentTime = mc.level.getGameTime() + (double) savedPartialTick;
        Matrix4f combinedMV = new Matrix4f(savedModelViewMatrix).mul(savedPoseStackMatrix);

        try {
            renderFieldAndComposite(mc, main, main, irisDepth, savedProjectionMatrix, combinedMV, savedCameraPos, currentTime);
        } finally {
            main.bindWrite(false);
        }
    }

    /**
     * 核心双阶段渲染：
     * 1) GL_MAX 离屏场累积（单次批量绘制全部可见段）；
     * 2) 全屏预乘合成回场景目标。
     */
    private static void renderFieldAndComposite(Minecraft mc, RenderTarget sceneSizeRef, RenderTarget outputTarget,
                                                int sceneDepthTex, Matrix4f projection, Matrix4f combinedMV,
                                                Vec3 camPos, double currentTime) {
        ShaderInstance volShader = ModShaders.getLightningVolShader();
        ShaderInstance compShader = ModShaders.getLightningCompositeShader();
        if (volShader == null || compShader == null) return;

        // 与体积场顶点着色器使用相同的矩阵，Iris 延迟合成时也使用保存的视角。
        Matrix4f clip = new Matrix4f(projection).mul(combinedMV);
        List<SegmentGpuData> batch = collectVisibleSegments(camPos, currentTime, clip);
        if (batch.isEmpty()) return;

        int width = sceneSizeRef.width;
        int height = sceneSizeRef.height;
        if (width <= 0 || height <= 0) return;

        ensureOffscreenTarget(width, height);
        uploadSegmentData(batch);

        Matrix4f savedProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();

        try {
            // ===== Pass 1: GL_MAX 离屏等离子体场累积 =====
            lightningTarget.bindWrite(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.clearColor(0.0f, 0.0f, 0.0f, 0.0f);
            RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);

            RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            mvStack.mul(combinedMV);
            RenderSystem.applyModelViewMatrix();

            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            // 仅渲染包围盒背面：相机在盒内或盒外时，每条视线都精确穿过单层背面，避免双面冗余计算
            RenderSystem.enableCull();
            GL11.glCullFace(GL11.GL_FRONT);
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(GL14.GL_MAX);
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);

            volShader.setSampler("SegData", segDataTexId);
            ShaderModCompat.bindSceneDepth(volShader, sceneDepthTex);
            setUniformSafe(volShader, "ViewportSize", (float) width, (float) height);
            setUniformSafe(volShader, "Time", (float) (currentTime % 48000.0));

            BufferBuilder boxBuf = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            for (int i = 0; i < batch.size(); i++) {
                appendSegmentBox(boxBuf, batch.get(i), i + 0.5f);
            }
            MeshData boxMesh = boxBuf.build();
            if (boxMesh != null) {
                RenderSystem.setShader(() -> volShader);
                BufferUploader.drawWithShader(boxMesh);
            }

            // ===== Pass 2: 单次全屏合成回场景 =====
            outputTarget.bindWrite(true);
            GL11.glCullFace(GL11.GL_BACK);
            RenderSystem.disableCull();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);

            compShader.setSampler("LightningField", lightningTarget.getColorTextureId());
            BufferBuilder quadBuf = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            quadBuf.addVertex(-1.0f, -1.0f, 0.0f).setUv(0.0f, 0.0f);
            quadBuf.addVertex( 1.0f, -1.0f, 0.0f).setUv(1.0f, 0.0f);
            quadBuf.addVertex( 1.0f,  1.0f, 0.0f).setUv(1.0f, 1.0f);
            quadBuf.addVertex(-1.0f, -1.0f, 0.0f).setUv(0.0f, 0.0f);
            quadBuf.addVertex( 1.0f,  1.0f, 0.0f).setUv(1.0f, 1.0f);
            quadBuf.addVertex(-1.0f,  1.0f, 0.0f).setUv(0.0f, 1.0f);
            MeshData quadMesh = quadBuf.build();
            if (quadMesh != null) {
                RenderSystem.setShader(() -> compShader);
                BufferUploader.drawWithShader(quadMesh);
            }
        } finally {
            GL11.glCullFace(GL11.GL_BACK);
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(true, true, true, true);
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProj, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    /**
     * 收集当前帧所有可见闪电段并计算生命周期动力学参数：
     * 梯级先导延申 -> 主通道完成瞬间的回击爆闪 -> 高频复击闪烁与冷却收细消散。
     */
    private static List<SegmentGpuData> collectVisibleSegments(Vec3 camPos, double currentTime, Matrix4f clip) {
        List<SegmentGpuData> batch = new ArrayList<>(64);

        for (LightningBolt bolt : lightningDataList) {
            LightningRenderData data = bolt.data;
            List<LightningRenderData.Stroke> strokes = data.getStrokes();
            if (strokes.isEmpty() || !bolt.visible(clip, camPos)) continue;

            double age = currentTime - data.getStartTime();
            float extendTicks = data.getExtendDuration();
            float fadeTicks = data.getFadeDuration();
            float seed = data.getBoltSeed();
            float lengthScale = bolt.lengthScale;
            float maxRadius = bolt.maxRadius;
            float minRadius = bolt.minRadius;

            // 主通道延申完毕瞬间触发全局回击爆闪（Return Stroke Surge）
            float postExtend = (float) ((age - extendTicks) / Math.max(1.0f, fadeTicks));
            float globalReturnSurge = (postExtend >= -0.06f && postExtend < 0.34f)
                    ? (float) Math.exp(-Math.pow((postExtend - 0.03f) / 0.12f, 2.0))
                    : 0.0f;

            float restrikeCenter = 0.36f + seed * 0.18f;
            float microBuzz = 0.92f + 0.08f * (float) Math.sin(age * 5.2 + seed * 43.0);

            // 还原 Nova Drift dischargeHalo：释放瞬间在护盾原点激发短促电离光晕，随后迅速散去
            float flashWindow = Math.max(1.2f, extendTicks * 1.35f);
            if (age >= 0.0 && age < flashWindow) {
                Vec3 originRel = strokes.getFirst().start().subtract(camPos);
                double camDist = originRel.length();
                if (camDist > 0.25) {
                    float flashT = Mth.clamp((float) (age / flashWindow), 0.0f, 1.0f);
                    float camComfort = Mth.clamp((float) ((camDist - 0.55) / 1.35), 0.20f, 1.0f);
                    float flashAlpha = (1.0f - flashT) * (1.0f - flashT) * 0.88f * camComfort;
                    float sparkRad = maxRadius * Mth.lerp(flashT, 1.45f, 0.30f);
                    float haloGlow = Mth.clamp(Mth.lerp(flashT, maxRadius * 8.0f + 0.22f, maxRadius * 14.0f + 0.56f), 0.22f, 0.96f);
                    float eps = 0.002f;
                    batch.add(new SegmentGpuData(
                            (float) originRel.x - eps, (float) originRel.y, (float) originRel.z, sparkRad,
                            (float) originRel.x + eps, (float) originRel.y, (float) originRel.z, sparkRad,
                            flashAlpha, 1.0f - 0.35f * flashT, haloGlow, seed,
                            0.0f, 0.01f, 0.0f, 0.0f
                    ));
                }
            }

            for (LightningRenderData.Stroke stroke : strokes) {
                float startTime = extendTicks * stroke.startFraction();
                if (age <= startTime) continue;

                float endTime = extendTicks * stroke.endFraction();
                float travel = Mth.clamp((float) ((age - startTime) / Math.max(1e-5f, endTime - startTime)), 0.0f, 1.0f);

                int depth = stroke.branchDepth();
                float fadeRate = depth == 0 ? 1.0f : (depth == 1 ? 1.28f : 1.62f);
                float branchIntensity = depth == 0 ? 1.0f : (depth == 1 ? 0.76f : 0.54f);
                float surgeWeight = depth == 0 ? 1.0f : (depth == 1 ? 0.60f : 0.35f);

                // 回击后整体协同消散（仅保留 18% 沿程波滞），避免根部先消失而末端悬空漂浮
                float fadeStart = Mth.lerp(0.18f, (float) extendTicks, endTime);
                float localFade = Mth.clamp((float) ((age - fadeStart) / Math.max(1e-4f, fadeTicks)) * fadeRate, 0.0f, 1.0f);
                if (localFade >= 1.0f) continue;

                Vec3 tipWorld = travel >= 1.0f ? stroke.end() : stroke.start().lerp(stroke.end(), travel);
                Vec3 a = stroke.start().subtract(camPos);
                Vec3 b = tipWorld.subtract(camPos);
                if (a.distanceToSqr(b) < 1e-6) continue;

                // 高压复击脉动 + 细微电离颤动
                float restrike = (float) Math.exp(-Math.pow((localFade - restrikeCenter) / 0.07f, 2.0));
                float surge = globalReturnSurge * surgeWeight;
                float flicker = Mth.clamp((0.88f + 0.24f * restrike) * microBuzz + 0.26f * surge, 0.0f, 1.35f);

                // 通道半径：回击瞬间略微膨胀，随后随等离子体冷却逐步收细
                float widthAnim = (1.0f + 0.22f * surge) * Mth.lerp(localFade, 1.0f, 0.44f);
                float rStart = Mth.lerp(stroke.startWidthFactor(), minRadius, maxRadius) * widthAnim;
                float rEndFull = Mth.lerp(stroke.endWidthFactor(), minRadius, maxRadius) * widthAnim;
                float rEnd = Mth.lerp(travel, rStart, rEndFull);

                float alpha = Mth.clamp((float) Math.pow(1.0f - localFade, 1.05) * flicker * branchIntensity, 0.0f, 1.0f);
                float heat = travel < 0.99f
                        ? 1.0f
                        : Mth.clamp((float) Math.pow(1.0f - localFade, 1.30) + 0.40f * surge + 0.24f * restrike, 0.0f, 1.0f);

                float segMaxRad = Math.max(rStart, rEnd);
                // 丰盈的空气电离大气辉光半径：随通道粗细与闪电尺度协调扩张
                float glowRange = Mth.clamp(segMaxRad * 9.2f + 0.14f * lengthScale, 0.18f, 0.95f);
                float fracEnd = Mth.lerp(travel, stroke.startFraction(), stroke.endFraction());

                batch.add(new SegmentGpuData(
                        (float) a.x, (float) a.y, (float) a.z, rStart,
                        (float) b.x, (float) b.y, (float) b.z, rEnd,
                        alpha, heat, glowRange, seed,
                        stroke.startFraction(), fracEnd, localFade, (float) depth
                ));
            }
        }

        return batch;
    }

    private static void ensureOffscreenTarget(int width, int height) {
        if (lightningTarget == null || lightningTarget.width != width || lightningTarget.height != height) {
            if (lightningTarget != null) {
                lightningTarget.destroyBuffers();
            }
            lightningTarget = new TextureTarget(width, height, false, Minecraft.ON_OSX);
            lightningTarget.setFilterMode(GL11.GL_LINEAR);
        }
    }

    private static void uploadSegmentData(List<SegmentGpuData> batch) {
        int count = batch.size();
        if (segDataTexId <= 0 || count > segDataCapacity) {
            int newCapacity = Math.max(INITIAL_SEG_CAPACITY, segDataCapacity == 0 ? INITIAL_SEG_CAPACITY : segDataCapacity);
            while (newCapacity < count) {
                newCapacity *= 2;
            }
            if (segDataTexId <= 0) {
                segDataTexId = GL11.glGenTextures();
            }
            segDataCapacity = newCapacity;
            segDataBuffer = ByteBuffer.allocateDirect(segDataCapacity * 16 * Float.BYTES)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer();

            RenderSystem.bindTexture(segDataTexId);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, 4, segDataCapacity, 0,
                    GL11.GL_RGBA, GL11.GL_FLOAT, (FloatBuffer) null);
        }

        segDataBuffer.clear();
        for (SegmentGpuData seg : batch) {
            segDataBuffer.put(seg.ax).put(seg.ay).put(seg.az).put(seg.rStart);
            segDataBuffer.put(seg.bx).put(seg.by).put(seg.bz).put(seg.rEnd);
            segDataBuffer.put(seg.alpha).put(seg.heat).put(seg.glowRange).put(seg.seed);
            segDataBuffer.put(seg.fracA).put(seg.fracB).put(seg.coolFade).put(seg.branchDepth);
        }
        segDataBuffer.flip();

        RenderSystem.bindTexture(segDataTexId);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 4, count,
                GL11.GL_RGBA, GL11.GL_FLOAT, segDataBuffer);
    }

    /**
     * 为单个闪电段追加右手外法线（CCW）有向包围盒（12 个三角形），UV0.x 编码段索引。
     */
    private static void appendSegmentBox(BufferBuilder buffer, SegmentGpuData seg, float segIndexUv) {
        Vec3 a = new Vec3(seg.ax, seg.ay, seg.az);
        Vec3 b = new Vec3(seg.bx, seg.by, seg.bz);
        Vec3 ab = b.subtract(a);
        float len = (float) ab.length();
        if (len < 1e-4f) return;

        Vec3 axis = ab.scale(1.0 / len);
        Vec3 refUp = Math.abs(axis.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        // 严格右手正交基：right × up == +axis
        Vec3 right = refUp.cross(axis).normalize();
        Vec3 up = axis.cross(right).normalize();

        float maxRad = Math.max(seg.rStart, seg.rEnd);
        float boxRad = LightningBolt.boxRadius(maxRad, seg.glowRange, len);
        float halfLen = len * 0.5f + boxRad + 0.04f;
        Vec3 center = a.add(b).scale(0.5);

        Vec3 uP = right.scale(boxRad), uN = right.scale(-boxRad);
        Vec3 vP = up.scale(boxRad), vN = up.scale(-boxRad);
        Vec3 wP = axis.scale(halfLen), wN = axis.scale(-halfLen);

        Vector3d v000 = corner(CORNERS[0], center, uN, vN, wN);
        Vector3d v001 = corner(CORNERS[1], center, uN, vN, wP);
        Vector3d v010 = corner(CORNERS[2], center, uN, vP, wN);
        Vector3d v011 = corner(CORNERS[3], center, uN, vP, wP);
        Vector3d v100 = corner(CORNERS[4], center, uP, vN, wN);
        Vector3d v101 = corner(CORNERS[5], center, uP, vN, wP);
        Vector3d v110 = corner(CORNERS[6], center, uP, vP, wN);
        Vector3d v111 = corner(CORNERS[7], center, uP, vP, wP);

        // 全部 6 个面均为严格逆时针外朝向（配合 GL_FRONT 剔除仅绘制背面）
        quad(buffer, v001, v101, v111, v011, segIndexUv); // +axis
        quad(buffer, v100, v000, v010, v110, segIndexUv); // -axis
        quad(buffer, v101, v100, v110, v111, segIndexUv); // +right
        quad(buffer, v000, v001, v011, v010, segIndexUv); // -right
        quad(buffer, v011, v111, v110, v010, segIndexUv); // +up
        quad(buffer, v000, v100, v101, v001, segIndexUv); // -up
    }

    private static Vector3d corner(Vector3d out, Vec3 center, Vec3 u, Vec3 v, Vec3 w) {
        return out.set(center.x + u.x + v.x + w.x, center.y + u.y + v.y + w.y, center.z + u.z + v.z + w.z);
    }

    private static void quad(BufferBuilder buffer, Vector3d a, Vector3d b, Vector3d c, Vector3d d, float segIndexUv) {
        vertex(buffer, a, segIndexUv);
        vertex(buffer, b, segIndexUv);
        vertex(buffer, c, segIndexUv);
        vertex(buffer, a, segIndexUv);
        vertex(buffer, c, segIndexUv);
        vertex(buffer, d, segIndexUv);
    }

    private static void vertex(BufferBuilder buffer, Vector3d pos, float segIndexUv) {
        buffer.addVertex((float) pos.x, (float) pos.y, (float) pos.z).setUv(segIndexUv, 0.0f);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(value);
        }
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(v0, v1);
        }
    }

    private record SegmentGpuData(
            float ax, float ay, float az, float rStart,
            float bx, float by, float bz, float rEnd,
            float alpha, float heat, float glowRange, float seed,
            float fracA, float fracB, float coolFade, float branchDepth
    ) {}
}
