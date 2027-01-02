package com.gytrinket.gytrinket.client.world;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.core.world.IslandTeleporter;
import com.gytrinket.gytrinket.core.world.TownTemplatePlacer;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * 原版在不透明地形写完深度后绘制天空。Iris 在 LevelRenderer 返回前完成合成，
 * 因此光影下在 AFTER_LEVEL 最先补画天空，再由各特效按正常顺序绘制。
 */
@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class IslandSky {
    private static final ResourceLocation HORIZON = ResourceLocation.fromNamespaceAndPath(
            gytrinket.MODID, "textures/environment/island_horizon.png");
    public static final Vec3 FOG_COLOR = new Vec3(0.396, 0.411, 0.590);
    private static final int GL_LEQUAL = GL11.GL_LEQUAL;
    private static final boolean FORCE_SKY_WITH_SHADERS =
            !"false".equalsIgnoreCase(System.getProperty("gytrinket.forceSkyWithShaders"));
    private static VertexBuffer quad;
    private static boolean skyVisible;
    private static float skyTime;

    private IslandSky() {}

    public static void prepare(ClientLevel level, float partialTick, Camera camera, boolean isFoggy) {
        skyVisible = !isFoggy && camera.getFluidInCamera() == FogType.NONE;
        skyTime = (level.getGameTime() % 240000L) + partialTick;
    }

    private static boolean forceSkyWithShaders() {
        return FORCE_SKY_WITH_SHADERS
                && (ShaderModCompat.isShadersEnabled()
                    || Boolean.getBoolean("gytrinket.testForceSkyWithShaders"));
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            if (skyVisible && !forceSkyWithShaders() && !ShaderModCompat.isRenderingShadows()) {
                lightSilhouettes(event);
            }
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS
                || ShaderModCompat.isRenderingShadows()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !IslandTeleporter.ISLAND_DIMENSION.equals(level.dimension())) {
            skyVisible = false;
            return;
        }
        if (skyVisible && !forceSkyWithShaders()) {
            drawDeferred(event.getModelViewMatrix(), event.getProjectionMatrix(), true, -1, event);
        }
    }

    // 弹道、光束等只混合颜色，不写深度。天空晚于它们绘制时，无法从深度识别这些像素。
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void paintWithShaders(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL
                || !forceSkyWithShaders() || ShaderModCompat.isRenderingShadows()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !IslandTeleporter.ISLAND_DIMENSION.equals(level.dimension())) return;

        // 光影可以跳过 DimensionSpecialEffects.renderSky，需重新取相机状态。
        Camera camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        prepare(level, event.getPartialTick().getGameTimeDeltaPartialTick(false), camera,
                level.effects().isFoggyAt(Mth.floor(eye.x), Mth.floor(eye.z)));
        if (!skyVisible) return;

        // Iris 1.8 的 NoHand 缺少半透明地形。使用包含云、玻璃和水的完整深度，
        // 与主深度附件重合时先复制，避免同时读写同一纹理。
        var target = mc.getMainRenderTarget();
        int depth = ShaderModCompat.getIrisDepthTexture();
        if (depth <= 0 || depth == target.getDepthTextureId()) {
            depth = VolumetricDepthHelper.getSceneDepth(event, target);
        }
        if (depth <= 0) return;
        drawDeferred(event.getModelViewMatrix(), event.getProjectionMatrix(), false, depth, event);
    }

    private static void drawDeferred(Matrix4f modelView, Matrix4f projection, boolean depthTest, int depthTexture,
                                     RenderLevelStageEvent event) {
        ShaderInstance shader = ModShaders.getIslandSkyShader();
        if (shader == null) {
            return;
        }

        float m11 = projection.m11();
        int screenW = Minecraft.getInstance().getMainRenderTarget().width;
        int screenH = Minecraft.getInstance().getMainRenderTarget().height;
        float pixelAngle = 2.0F / (Math.max(1, screenH) * Math.max(0.0001F, m11));

        setUniform(shader, "SkyTime", skyTime);
        setUniform(shader, "PixelAngle", pixelAngle);
        setUniform(shader, "SkyDepthEnabled", depthTexture > 0 ? 1.0F : 0.0F);
        // JOML 按列索引。取世界→视图旋转的前三行，相机前方对应视图 -Z。
        setUniform(shader, "SkyCameraRight", modelView.m00(), modelView.m10(), modelView.m20());
        setUniform(shader, "SkyCameraUp", modelView.m01(), modelView.m11(), modelView.m21());
        setUniform(shader, "SkyCameraForward", -modelView.m02(), -modelView.m12(), -modelView.m22());
        setUniform(shader, "SkyTanHalfFov", 1.0F / Math.max(0.0001F, m11));
        setUniform(shader, "SkyAspect", m11 / Math.max(0.0001F, projection.m00()));
        // Iris 的 gbuffer 可能比主 framebuffer 小（启动后被启动器改窗口尺寸时）；
        // 此时深度纹理只有左/下部分被写入，压缩 UV 到写入区域，避免右上角漏出天空。
        float depthScaleX = 1.0F;
        float depthScaleY = 1.0F;
        int[] targetSize = depthTexture > 0 ? ShaderModCompat.getIrisRenderTargetSize() : null;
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
        RenderSystem.disableBlend();
        // 首次构建噪声表会重设深度测试和采样器，必须先于下列状态设置。
        VertexBuffer buffer = quadBuffer();
        buffer.bind();
        // 由材质管理器维护重载后的纹理，避免保留已失效的 GL 纹理编号。
        shader.setSampler("HorizonMap", Minecraft.getInstance().getTextureManager().getTexture(HORIZON).getId());
        IslandSkyNoise.bind(shader, buffer);
        shader.setSampler("SkyDepth", Math.max(depthTexture, 0));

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

        try {
            buffer.drawWithShader(modelView, projection, shader);
            lightCity(buffer, modelView, projection, depthTexture, depthScaleX, depthScaleY, false, event);
        } finally {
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
        Matrix4f view = event.getModelViewMatrix();
        Matrix4f projection = event.getProjectionMatrix();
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
            lightCity(buffer, view, projection, -1, 1.0F, 1.0F, true, event);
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
                                  int irisDepth, float scaleX, float scaleY, boolean silhouetteOnly,
                                  RenderLevelStageEvent event) {
        ShaderInstance light = ModShaders.getIslandLightShader();
        Minecraft mc = Minecraft.getInstance();
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 eye = cam.getPosition();
        if (light == null || mc.level == null || cam.getFluidInCamera() != FogType.NONE
                || eye.horizontalDistanceSqr() > 300 * 300) return;

        var translucent = silhouetteOnly ? mc.levelRenderer.getTranslucentTarget() : null;
        var target = translucent != null ? translucent : mc.getMainRenderTarget();
        int depth = irisDepth > 0 && irisDepth != target.getDepthTextureId() ? irisDepth
                : VolumetricDepthHelper.getSceneDepth(event, target);
        if (depth <= 0) return;
        float sky = mc.level.getBrightness(LightLayer.SKY, cam.getBlockPosition()) / 15.0F;
        setUniform(light, "Eye", (float) eye.x, (float) (eye.y - TownTemplatePlacer.LIFT), (float) eye.z);
        setUniform(light, "RightDir", view.m00(), view.m10(), view.m20());
        setUniform(light, "UpDir", view.m01(), view.m11(), view.m21());
        setUniform(light, "ForwardDir", -view.m02(), -view.m12(), -view.m22());
        setUniform(light, "DepthParams", projection.m22(), projection.m32(), sky);
        setUniform(light, "Frustum", 1.0F / projection.m00(), 1.0F / projection.m11(), silhouetteOnly ? -1 : (irisDepth > 0 ? 1 : 0));
        setUniform(light, "Viewport", scaleX / target.width, scaleY / target.height,
                mc.options.getEffectiveRenderDistance() * 16.0F);
        light.setSampler("TerrainDepth", depth);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        // 1.21 的 ShaderInstance 不再应用 JSON 中的 blend。晨光按透明度合成，
        // 光丝叠加到地形上，两个阶段都保留目标透明度。
        try {
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
            buffer.drawWithShader(view, projection, light);
            if (silhouetteOnly) return;
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE);
            IslandLightThreads.draw(view, projection, eye, depth, skyTime * 0.05F,
                    scaleX / target.width, scaleY / target.height, mc.options.getEffectiveRenderDistance() * 16.0F);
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
        if (quad == null || quad.isInvalid()) {
            if (quad != null) {
                quad.close();
            }
            quad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            quad.bind();
            quad.upload(buildQuad());
            VertexBuffer.unbind();
        }
        return quad;
    }

    private static MeshData buildQuad() {
        BufferBuilder buffer = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        buffer.addVertex(-1.0F, -1.0F, 0.0F);
        buffer.addVertex(1.0F, -1.0F, 0.0F);
        buffer.addVertex(1.0F, 1.0F, 0.0F);
        buffer.addVertex(-1.0F, 1.0F, 0.0F);
        return buffer.buildOrThrow();
    }
}
