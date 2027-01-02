package com.gytrinket.gytrinket.client.world;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.core.world.IslandTeleporter;
import com.gytrinket.gytrinket.core.world.TownTemplatePlacer;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelLastEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 孤岛星海、日食和镜海。原版在实心方块之后绘制，光影开启时在最终合成后按场景深度补画。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class IslandSky {
    private static final ResourceLocation HORIZON = new ResourceLocation(
            gytrinket.MODID, "textures/environment/island_horizon.png");

    /** 与地形雾共享的颜色（线性空间，与 FogRenderer 使用同一组数值） */
    public static final Vec3 FOG_COLOR = new Vec3(0.396, 0.411, 0.590);

    private static final int GL_LEQUAL = 515;
    private static final Logger LOGGER = LoggerFactory.getLogger("IslandSky");

    private static VertexBuffer quad;

    /** 由 renderSky 设置，供 AFTER_CUTOUT_BLOCKS 的深度测试通道使用 */
    private static boolean skyVisible;
    private static float skyTime;
    private static boolean compatLogged;
    private static boolean depthLogged;
    private static int loggedRtW = -1;
    private static int loggedRtH = -1;
    private static boolean pipelineReloaded;

    /** ViewRot（相机视图旋转 R）上传缓冲，复用避免每帧分配 */
    private static final FloatBuffer VIEW_ROT_SRC = ByteBuffer.allocateDirect(9 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final FloatBuffer VIEW_DATA = ByteBuffer.allocateDirect(16 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final Matrix4f VIEW_ROT = new Matrix4f();

    static {
        VIEW_ROT.setIdentity();
    }

    private static final FloatBuffer PROJ_DATA = ByteBuffer.allocateDirect(16 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();

    private IslandSky() {
    }

    /**
     * 由 {@code IslandDimensionEffects.renderSky} 调用。
     * <p>
     * 无光影时只记录状态，真正的绘制推迟到地形写满深度缓冲之后；
     * 有光影时也不在这里画：Iris 的 composite 会覆盖掉，统一留到
     * RenderLevelLastEvent 的补画通道（见 {@link #onRenderLevelLast}）。
     */
    public static void prepare(ClientLevel level, float partialTick, Camera camera,
                               boolean isFoggy, Matrix4f projection) {
        skyVisible = !isFoggy && camera.getFluidInCamera() == FogType.NONE;
        skyTime = (level.getGameTime() % 240000L) + partialTick;
        if (!ShaderModCompat.isShadersEnabled()) {
            return;
        }
        if (!compatLogged) {
            compatLogged = true;
            LOGGER.info("[island-sky] shader pack active, deferring sky to RenderLevelLastEvent");
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            if (skyVisible && !ShaderModCompat.isShadersEnabled() && !ShaderModCompat.isRenderingShadows()) {
                lightSilhouettes(event);
            }
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            return;
        }
        // 光影下由 RenderLevelLastEvent 的补画通道负责（composite 之后 + 深度纹理 discard）
        if (ShaderModCompat.isShadersEnabled()) {
            return;
        }
        if (!skyVisible) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION)) {
            return;
        }
        drawDeferred(new Matrix4f(event.getPoseStack().last().pose()), event.getProjectionMatrix(), true, -1);
    }

    /**
     * 光影下的补画通道：RenderLevelLastEvent 时 Iris 已完成 final composite，用场景深度纹理
     * 做逐像素遮挡，在天空像素上重画孤岛天空。
     * <p>
     * 由 {@code ModClient} 以 HIGHEST priority 手动注册，保证在 RenderLevelLastEvent 的
     * 护盾粒子/能量波/闪电之前执行（否则天空会盖住天空像素里的粒子）。
     */
    public static void onRenderLevelLast(RenderLevelLastEvent event) {
        if (!ShaderModCompat.isShadersEnabled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION)) {
            return;
        }
        // 有些光影包会直接跳过 DimensionSpecialEffects.renderSky，prepare 可能没跑
        if (!skyVisible) {
            Camera camera = mc.gameRenderer.getMainCamera();
            Vec3 position = camera.getPosition();
            boolean foggy = level.effects().isFoggyAt(Mth.floor(position.x), Mth.floor(position.z));
            skyVisible = !foggy && camera.getFluidInCamera() == FogType.NONE;
        }
        if (!skyVisible) {
            return;
        }
        // Oculus/Iris 在启动阶段窗口尺寸变化后，pipeline 的 render target 可能仍是旧尺寸：
        // 彩色画面由 composite 拉伸填满，但深度纹理右/上侧没有写入（=1.0），
        // 全屏天空会在那里盖住方块（表现为右上角漏出星空/星云）。
        // 每次启动重建一次 pipeline，让 render target 跟随当前窗口尺寸。
        // 兜底开关：-Dgytrinket.disablePipelineReset=true。
        if (!pipelineReloaded && !Boolean.getBoolean("gytrinket.disablePipelineReset")) {
            pipelineReloaded = true;
            ShaderModCompat.reloadIrisPipeline();
            return; // 下一帧用重建后的 pipeline 再画
        }
        int depthTexture = ShaderModCompat.getIrisDepthTexture();
        if (depthTexture <= 0) {
            if (!depthLogged) {
                depthLogged = true;
                LOGGER.warn("[island-sky] Iris depth texture unavailable; skip shader sky");
            }
            return;
        }
        var target = Minecraft.getInstance().getMainRenderTarget();
        int mainW = target.width;
        int mainH = target.height;
        if (mainW != loggedRtW || mainH != loggedRtH) {
            loggedRtW = mainW;
            loggedRtH = mainH;
            logDepthTextureSize(depthTexture);
        }
        skyTime = (level.getGameTime() % 240000L) + event.getPartialTick();
        // Oculus 常把主深度附件直接作为 depthtex0。采样独立快照，避免反馈循环，
        // 后面的晨光也复用这份快照。缩放视口只能按变换后的 UV 判断遮挡。
        if (depthTexture == target.getDepthTextureId()) {
            depthTexture = VolumetricDepthHelper.copySceneDepth(target, target);
            if (depthTexture <= 0) return;
        }
        drawDeferred(computeViewRotation(), event.getProjectionMatrix(),
                ShaderModCompat.depthViewportScale() == 1.0F, depthTexture);
    }

    /** framebuffer / 深度纹理 / viewport 尺寸变化时打印一次，排查“右上角漏天空”类 UV 不一致。 */
    private static void logDepthTextureSize(int depthTexture) {
        Minecraft mc = Minecraft.getInstance();
        int rtW = mc.getMainRenderTarget().width;
        int rtH = mc.getMainRenderTarget().height;
        int texW = -1;
        int texH = -1;
        try {
            int previous = GlStateManager._getInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._bindTexture(depthTexture);
            texW = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            texH = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            GlStateManager._bindTexture(previous);
        } catch (Throwable ignored) {
            // 查询失败不影响绘制
        }
        int[] viewport = new int[4];
        try {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        } catch (Throwable ignored) {
            viewport = new int[]{0, 0, rtW, rtH};
        }
        int[] gbuffer = ShaderModCompat.getIrisRenderTargetSize();
        int[] cached = ShaderModCompat.getIrisCachedSize();
        LOGGER.info("[island-sky] mainRT {}x{}, depthTex {}x{}, gbuffer {}x{}, irisCached {}x{}, window {}x{}, viewport {}x{}@{},{}",
                rtW, rtH, texW, texH,
                gbuffer != null ? gbuffer[0] : -1, gbuffer != null ? gbuffer[1] : -1,
                cached != null ? cached[0] : -1, cached != null ? cached[1] : -1,
                mc.getWindow().getWidth(), mc.getWindow().getHeight(),
                viewport[2], viewport[3], viewport[0], viewport[1]);
    }

    /** 由世界视图旋转的逆矩阵转置，避免将事件的投影栈误用作视图。 */
    private static Matrix4f computeViewRotation() {
        Matrix3f inverseViewRotation = RenderSystem.getInverseViewRotationMatrix();
        inverseViewRotation.store(VIEW_ROT_SRC);
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                float value;
                if (col == 3 || row == 3) {
                    value = (col == row) ? 1.0F : 0.0F;
                } else {
                    value = VIEW_ROT_SRC.get(row * 3 + col);
                }
                VIEW_DATA.put(col * 4 + row, value);
            }
        }
        VIEW_ROT.load(VIEW_DATA);
        return VIEW_ROT;
    }

    private static void drawDeferred(Matrix4f modelView, Matrix4f projection, boolean depthTest, int depthTexture) {
        ShaderInstance shader = ModShaders.getIslandSkyShader();
        if (shader == null) {
            return;
        }

        // 1.19 的 Matrix4f.store 按列写入，天空和晨光复用同一对矩阵的分量。
        modelView.store(VIEW_DATA);
        projection.store(PROJ_DATA);
        float m11 = PROJ_DATA.get(5);
        int screenW = Minecraft.getInstance().getMainRenderTarget().width;
        int screenH = Minecraft.getInstance().getMainRenderTarget().height;
        float pixelAngle = 2.0F / (Math.max(1, screenH) * Math.max(0.0001F, m11));

        setUniform(shader, "SkyTime", skyTime);
        setUniform(shader, "PixelAngle", pixelAngle);
        setUniform(shader, "SkyDepthEnabled", depthTexture > 0 ? 1.0F : 0.0F);
        // 取世界→视图旋转的前三行，相机前方对应视图 -Z。
        setUniform(shader, "SkyCameraRight", VIEW_DATA.get(0), VIEW_DATA.get(4), VIEW_DATA.get(8));
        setUniform(shader, "SkyCameraUp", VIEW_DATA.get(1), VIEW_DATA.get(5), VIEW_DATA.get(9));
        setUniform(shader, "SkyCameraForward", -VIEW_DATA.get(2), -VIEW_DATA.get(6), -VIEW_DATA.get(10));
        setUniform(shader, "SkyTanHalfFov", 1.0F / Math.max(0.0001F, m11));
        setUniform(shader, "SkyAspect", m11 / Math.max(0.0001F, PROJ_DATA.get(0)));
        // Iris 的 gbuffer 可能比主 framebuffer 小（启动后被启动器改窗口尺寸时）；
        // 此时深度纹理只有左/下部分被写入，压缩 UV 到写入区域，避免右上角漏出天空。
        float depthScaleX = 1.0F;
        float depthScaleY = 1.0F;
        int[] targetSize = ShaderModCompat.getIrisRenderTargetSize();
        if (targetSize != null && targetSize[0] > 0 && targetSize[1] > 0 && screenW > 0 && screenH > 0) {
            depthScaleX = Math.min(1.0F, targetSize[0] / (float) screenW);
            depthScaleY = Math.min(1.0F, targetSize[1] / (float) screenH);
        }
        if (depthTexture > 0) {
            depthScaleX *= ShaderModCompat.depthViewportScale();
            depthScaleY *= ShaderModCompat.depthViewportScale();
        }
        setUniform(shader, "SkyDepthScaleX", depthScaleX);
        setUniform(shader, "SkyDepthScaleY", depthScaleY);
        setUniform(shader, "SkyFogColor", (float) FOG_COLOR.x,
                (float) FOG_COLOR.y, (float) FOG_COLOR.z);
        // 防止地形阶段遗留的区块裁剪截断噪声表或天空。
        RenderSystem.disableScissor();
        RenderSystem.disableCull();
        // 天空和噪声表在这里关闭混合，JSON 保持原版核心着色器的混合声明。
        // 1.19.2 的 BlendMode 仅在 opaque 切换时更新全局缓存。声明 ONE/ZERO 会让
        // 后续城市光照占用缓存，原版暗角的混合因子随即被覆盖，换存档也会黑屏。
        RenderSystem.disableBlend();
        // 首次构建噪声表会重设深度测试和采样器，必须先于下列状态设置。
        VertexBuffer buffer = quadBuffer();
        buffer.bind();
        // 由材质管理器维护重载后的纹理，避免保留已失效的 GL 纹理编号。
        shader.setSampler("HorizonMap", Minecraft.getInstance().getTextureManager().getTexture(HORIZON).getId());
        IslandSkyNoise.bind(shader, buffer);
        // 显式绑定 sampler：VertexBuffer 只自动绑定 Sampler0..11，
        // 自定义名字（SkyDepth）不 setSampler 的话会采样到未定义纹理单元。
        shader.setSampler("SkyDepth", depthTexture > 0 ? depthTexture : 0);
        if (depthTexture > 0) {
            RenderSystem.setShaderTexture(0, depthTexture);
        }

        // 非光影：深度缓冲此时已写满实体/镂空地形，LEQUAL 只在天空像素通过。
        // 光影补画：额外采样 SkyDepth 做 discard。
        RenderSystem.depthMask(false);
        if (depthTest) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL_LEQUAL);
        } else {
            RenderSystem.disableDepthTest();
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        // 光影 composite 之后 viewport 不一定是全屏；天空必须覆盖整个 framebuffer，
        // 否则残留的 viewport 会在右上角留下一块没被天空覆盖的旧画面。
        int[] previousViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, previousViewport);
        boolean viewportFixed = previousViewport[0] != 0 || previousViewport[1] != 0
                || previousViewport[2] != screenW || previousViewport[3] != screenH;
        if (viewportFixed) {
            RenderSystem.viewport(0, 0, screenW, screenH);
        }

        buffer.drawWithShader(modelView, projection, shader);
        lightCity(buffer, modelView, projection, depthTexture, depthScaleX, depthScaleY, false);
        VertexBuffer.unbind();

        if (viewportFixed) {
            RenderSystem.viewport(previousViewport[0], previousViewport[1],
                    previousViewport[2], previousViewport[3]);
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL_LEQUAL);
        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // 原版天空早于半透明方块绘制。云和屋脊都写完深度后，只补一遍朝向
    // 日冕的窄边。光影管线已有完整场景深度，直接在合成后的光照通道里完成。
    private static void lightSilhouettes(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !IslandTeleporter.ISLAND_DIMENSION.equals(mc.level.dimension())) return;
        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera.getFluidInCamera() != FogType.NONE || camera.getPosition().horizontalDistanceSqr() > 285 * 285) {
            return;
        }
        Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f projection = event.getProjectionMatrix();
        view.store(VIEW_DATA);
        projection.store(PROJ_DATA);
        VertexBuffer buffer = quadBuffer();
        if (buffer == null) return;
        var main = mc.getMainRenderTarget();
        var translucent = mc.levelRenderer.getTranslucentTarget();
        // 极佳画质的半透明层有独立的深度和透明度。保留现有覆盖率。
        if (translucent != null) translucent.bindWrite(false);
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(true, true, true, false);
        buffer.bind();
        try {
            lightCity(buffer, view, projection, -1, 1.0F, 1.0F, true);
        } finally {
            VertexBuffer.unbind();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL_LEQUAL);
            RenderSystem.enableCull();
            if (translucent != null) main.bindWrite(false);
        }
    }

    // 复用场景深度快照，避免采样当前绘制目标的深度附件。
    // Frustum.z 与 island_light.fsh 约定为 -1 轮廓、0 原版地形、1 光影合成。
    private static void lightCity(VertexBuffer buffer, Matrix4f view, Matrix4f projection,
                                  int irisDepth, float scaleX, float scaleY, boolean silhouetteOnly) {
        ShaderInstance light = ModShaders.getIslandLightShader();
        Minecraft mc = Minecraft.getInstance();
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 eye = cam.getPosition();
        if (light == null || mc.level == null || cam.getFluidInCamera() != FogType.NONE
                || eye.horizontalDistanceSqr() > 300 * 300) return;

        var translucent = silhouetteOnly ? mc.levelRenderer.getTranslucentTarget() : null;
        var target = translucent != null ? translucent : mc.getMainRenderTarget();
        int depth = irisDepth > 0 && irisDepth != target.getDepthTextureId() ? irisDepth
                : VolumetricDepthHelper.copySceneDepth(target, target);
        if (depth <= 0) return;
        float sky = mc.level.getBrightness(LightLayer.SKY, cam.getBlockPosition()) / 15.0F;
        setUniform(light, "Eye", (float) eye.x, (float) (eye.y - TownTemplatePlacer.LIFT), (float) eye.z);
        setUniform(light, "RightDir", VIEW_DATA.get(0), VIEW_DATA.get(4), VIEW_DATA.get(8));
        setUniform(light, "UpDir", VIEW_DATA.get(1), VIEW_DATA.get(5), VIEW_DATA.get(9));
        setUniform(light, "ForwardDir", -VIEW_DATA.get(2), -VIEW_DATA.get(6), -VIEW_DATA.get(10));
        setUniform(light, "DepthParams", PROJ_DATA.get(10), PROJ_DATA.get(14), sky);
        setUniform(light, "Frustum", 1.0F / PROJ_DATA.get(0), 1.0F / PROJ_DATA.get(5), silhouetteOnly ? -1 : (irisDepth > 0 ? 1 : 0));
        setUniform(light, "Viewport", scaleX / target.width, scaleY / target.height,
                mc.options.getEffectiveRenderDistance() * 16.0F);
        light.setSampler("TerrainDepth", depth);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            buffer.drawWithShader(view, projection, light);
            if (!silhouetteOnly) {
                IslandLightThreads.draw(view, projection, eye, depth, skyTime * 0.05F,
                        scaleX / target.width, scaleY / target.height, mc.options.getEffectiveRenderDistance() * 16.0F);
            }
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void setUniform(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(value);
        }
    }

    private static void setUniform(ShaderInstance shader, String name, float x, float y, float z) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(x, y, z);
        }
    }

    private static VertexBuffer quadBuffer() {
        if (quad == null) {
            quad = new VertexBuffer();
            quad.bind();
            quad.upload(buildQuad().end());
            VertexBuffer.unbind();
        }
        return quad;
    }

    private static BufferBuilder buildQuad() {
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        buffer.vertex(-1.0F, -1.0F, 0.0F).endVertex();
        buffer.vertex(1.0F, -1.0F, 0.0F).endVertex();
        buffer.vertex(1.0F, 1.0F, 0.0F).endVertex();
        buffer.vertex(-1.0F, 1.0F, 0.0F).endVertex();
        return buffer;
    }
}
