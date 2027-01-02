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
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelLastEvent;
import com.mojang.math.Matrix4f;
import org.lwjgl.opengl.GL13;
import org.lwjgl.system.MemoryStack;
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
    private static final List<LightningBolt> lightningDataList = new ArrayList<>();
    private static final int DEFAULT_DURATION_TICKS = 6;
    private static final int INITIAL_SEG_CAPACITY = 256;

    // ===== 离屏场缓冲与段数据纹理 =====
    private static TextureTarget lightningTarget;
    private static int segDataTexId = -1;
    private static int segDataCapacity = 0;
    private static FloatBuffer segDataBuffer;

    // ===== 光影兼容：保存的矩阵状态 =====
    private static Frame deferredFrame;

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
        deferredFrame = null;

        TextureTarget oldTarget = lightningTarget;
        lightningTarget = null;
        int oldTex = segDataTexId;
        segDataTexId = -1;
        segDataCapacity = 0;
        segDataBuffer = null;

        if (oldTarget != null || oldTex > 0) {
            Runnable release = () -> {
                if (oldTarget != null) oldTarget.destroyBuffers();
                if (oldTex > 0) GlStateManager._deleteTexture(oldTex);
            };
            if (RenderSystem.isOnRenderThread()) {
                release.run();
            } else {
                RenderSystem.recordRenderCall(release::run);
            }
        }
    }


    public static void onRenderLevelLast(RenderLevelStageEvent event) {

        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                || ShaderModCompat.isRenderingShadows()) return;
        deferredFrame = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || lightningDataList.isEmpty()) return;

        long time = mc.level.getGameTime();
        lightningDataList.removeIf(bolt -> bolt.data.isExpired(time));
        if (lightningDataList.isEmpty()) return;

        // 两个 Forge 版本都在事件 PoseStack 内提供相机旋转。顶点已减去相机位置。
        Frame frame = new Frame(event.getProjectionMatrix().copy(), event.getPoseStack().last().pose().copy(),
                event.getCamera().getPosition(), time + (double) event.getPartialTick());
        if (ShaderModCompat.isShaderPackInUse()) {
            deferredFrame = frame;
        } else {
            RenderTarget main = mc.getMainRenderTarget();
            renderFieldAndComposite(main, main.getDepthTextureId(), frame);
        }
    }

    public static void onRenderLevelLastEvent(RenderLevelLastEvent event) {
        renderDeferred();
    }

    private static void renderDeferred() {
        Frame frame = deferredFrame;
        deferredFrame = null;
        if (frame == null || !ShaderModCompat.isShaderPackInUse() || ShaderModCompat.isRenderingShadows()) return;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int depthTexture = ShaderModCompat.getIrisDepthTexture();
        renderFieldAndComposite(main, depthTexture > 0 ? depthTexture : main.getDepthTextureId(), frame);
    }

    private static final BufferBuilder BUFFER = new BufferBuilder(8192);

    private static final class Corner {
        double x, y, z;
    }

    // 与 BUFFER 同属渲染线程，每段写完 36 个顶点后即可覆盖这 8 个角。
    private static final Corner[] CORNERS = new Corner[8];
    static {
        for (int i = 0; i < CORNERS.length; i++) CORNERS[i] = new Corner();
    }

    private static void renderFieldAndComposite(RenderTarget scene, int sceneDepth, Frame frame) {
        ShaderInstance fieldShader = ModShaders.getLightningVolShader();
        ShaderInstance compositeShader = ModShaders.getLightningCompositeShader();
        if (fieldShader == null || compositeShader == null || scene.viewWidth <= 0 || scene.viewHeight <= 0) return;

        List<SegmentGpuData> segments = collectVisibleSegments(frame);
        if (segments.isEmpty()) return;

        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int texture0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        RenderSystem.activeTexture(GL13.GL_TEXTURE1);
        int texture1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);

        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int cullFace = GL11.glGetInteger(GL11.GL_CULL_FACE_MODE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        int blendRgb = GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_BLEND_EQUATION_RGB);
        int blendAlpha = GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_BLEND_EQUATION_ALPHA);
        int sourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int destRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int sourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int destAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            var viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            var colorMask = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);
            try {
                int width = scene.viewWidth;
                int height = scene.viewHeight;
                ensureOffscreenTarget(width, height);
                lightningTarget.bindWrite(true);

                RenderSystem.colorMask(true, true, true, true);
                GL30.glClearBufferfv(GL11.GL_COLOR, 0, stack.floats(0f, 0f, 0f, 0f));
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.enableCull();
                GL11.glCullFace(GL11.GL_FRONT);

                fieldShader.MODEL_VIEW_MATRIX.set(frame.view());
                fieldShader.PROJECTION_MATRIX.set(frame.projection());
                ShaderModCompat.bindSceneDepth(fieldShader, sceneDepth);
                setUniformSafe(fieldShader, "ViewportSize", (float) width, (float) height);
                setUniformSafe(fieldShader, "Time", (float) (frame.time() % 48000.0));

                int maxTextureSize = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
                for (int offset = 0; offset < segments.size(); offset += maxTextureSize) {
                    List<SegmentGpuData> batch = segments.subList(offset, Math.min(offset + maxTextureSize, segments.size()));
                    uploadSegmentData(batch, maxTextureSize);
                    fieldShader.setSampler("SegData", segDataTexId);
                    BUFFER.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
                    for (int i = 0; i < batch.size(); i++) {
                        appendSegmentBox(BUFFER, batch.get(i), i + 0.5f);
                    }
                    drawPass(fieldShader, BUFFER.end(), GL14.GL_MAX, GlStateManager.DestFactor.ONE);
                }

                scene.bindWrite(true);
                RenderSystem.disableCull();
                compositeShader.setSampler("LightningField", lightningTarget.getColorTextureId());
                BUFFER.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
                BUFFER.vertex(-1, -1, 0).uv(0, 0).endVertex();
                BUFFER.vertex( 1, -1, 0).uv(1, 0).endVertex();
                BUFFER.vertex( 1,  1, 0).uv(1, 1).endVertex();
                BUFFER.vertex(-1, -1, 0).uv(0, 0).endVertex();
                BUFFER.vertex( 1,  1, 0).uv(1, 1).endVertex();
                BUFFER.vertex(-1,  1, 0).uv(0, 1).endVertex();
                drawPass(compositeShader, BUFFER.end(), GL14.GL_FUNC_ADD, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            } finally {
                RenderSystem.colorMask(colorMask.get(0) != 0, colorMask.get(1) != 0,
                        colorMask.get(2) != 0, colorMask.get(3) != 0);
                GL11.glCullFace(cullFace);
                if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
                if (depthTest) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
                RenderSystem.depthMask(depthMask);
                org.lwjgl.opengl.GL20.glBlendEquationSeparate(blendRgb, blendAlpha);
                GlStateManager._blendFuncSeparate(sourceRgb, destRgb, sourceAlpha, destAlpha);
                if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();

                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
                RenderSystem.activeTexture(GL13.GL_TEXTURE0);
                RenderSystem.bindTexture(texture0);
                RenderSystem.activeTexture(GL13.GL_TEXTURE1);
                RenderSystem.bindTexture(texture1);
                RenderSystem.activeTexture(activeTexture);
            }
        }
    }

    private static void drawPass(ShaderInstance shader, BufferBuilder.RenderedBuffer buffer, int equation,
                                 GlStateManager.DestFactor destination) {
        try {
            shader.apply();
            // 旧版 ShaderInstance.apply() 会应用 JSON 的 BlendMode，因此在绑定之后设置实际混合。
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(equation);
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, destination,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            BufferUploader.draw(buffer);
        } finally {
            shader.clear();
        }
    }

    private record Frame(Matrix4f projection, Matrix4f view, Vec3 camera, double time) {}


    /**
     * 收集当前帧所有可见闪电段并计算生命周期动力学参数：
     * 梯级先导延申 -> 主通道完成瞬间的回击爆闪 -> 高频复击闪烁与冷却收细消散。
     */
    private static List<SegmentGpuData> collectVisibleSegments(Frame frame) {
        // 与体积场顶点着色器使用同一帧的矩阵，光影延迟合成时也不重新读取相机。
        Frustum frustum = new Frustum(frame.view(), frame.projection());
        Vec3 camPos = frame.camera();
        frustum.prepare(camPos.x, camPos.y, camPos.z);
        double currentTime = frame.time();
        List<SegmentGpuData> batch = new ArrayList<>(64);

        for (LightningBolt bolt : lightningDataList) {
            LightningRenderData data = bolt.data;
            List<LightningRenderData.Stroke> strokes = data.getStrokes();
            if (strokes.isEmpty() || !bolt.visible(frustum)) continue;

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
                Vec3 originRel = strokes.get(0).start().subtract(camPos);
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

    private static void uploadSegmentData(List<SegmentGpuData> batch, int maxTextureSize) {
        int count = batch.size();
        if (segDataTexId <= 0 || count > segDataCapacity) {
            int newCapacity = Math.max(INITIAL_SEG_CAPACITY, segDataCapacity);
            while (newCapacity < count) {
                newCapacity = Math.min(maxTextureSize, newCapacity * 2);
            }
            if (segDataTexId <= 0) {
                segDataTexId = GlStateManager._genTexture();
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

        Corner v000 = corner(CORNERS[0], center, uN, vN, wN);
        Corner v001 = corner(CORNERS[1], center, uN, vN, wP);
        Corner v010 = corner(CORNERS[2], center, uN, vP, wN);
        Corner v011 = corner(CORNERS[3], center, uN, vP, wP);
        Corner v100 = corner(CORNERS[4], center, uP, vN, wN);
        Corner v101 = corner(CORNERS[5], center, uP, vN, wP);
        Corner v110 = corner(CORNERS[6], center, uP, vP, wN);
        Corner v111 = corner(CORNERS[7], center, uP, vP, wP);

        // 全部 6 个面均为严格逆时针外朝向（配合 GL_FRONT 剔除仅绘制背面）
        quad(buffer, v001, v101, v111, v011, segIndexUv); // +axis
        quad(buffer, v100, v000, v010, v110, segIndexUv); // -axis
        quad(buffer, v101, v100, v110, v111, segIndexUv); // +right
        quad(buffer, v000, v001, v011, v010, segIndexUv); // -right
        quad(buffer, v011, v111, v110, v010, segIndexUv); // +up
        quad(buffer, v000, v100, v101, v001, segIndexUv); // -up
    }

    private static Corner corner(Corner out, Vec3 center, Vec3 u, Vec3 v, Vec3 w) {
        out.x = center.x + u.x + v.x + w.x;
        out.y = center.y + u.y + v.y + w.y;
        out.z = center.z + u.z + v.z + w.z;
        return out;
    }

    private static void quad(BufferBuilder buffer, Corner a, Corner b, Corner c, Corner d, float segIndexUv) {
        vertex(buffer, a, segIndexUv);
        vertex(buffer, b, segIndexUv);
        vertex(buffer, c, segIndexUv);
        vertex(buffer, a, segIndexUv);
        vertex(buffer, c, segIndexUv);
        vertex(buffer, d, segIndexUv);
    }

    private static void vertex(BufferBuilder buffer, Corner pos, float segIndexUv) {
        buffer.vertex(pos.x, pos.y, pos.z).uv(segIndexUv, 0.0f).endVertex();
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
