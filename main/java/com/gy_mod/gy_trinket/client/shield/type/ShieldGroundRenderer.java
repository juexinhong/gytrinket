package com.gy_mod.gy_trinket.client.shield.type;

import com.gy_mod.gy_trinket.client.compat.ShaderModCompat;
import com.gy_mod.gy_trinket.client.effect.VolumetricDepthHelper;
import com.gy_mod.gy_trinket.client.shader.ModShaders;
import com.gy_mod.gy_trinket.client.shield.ShieldHudRenderer;
import com.gy_mod.gy_trinket.gytrinket;
import com.gy_mod.gy_trinket.network.packet.ShieldDecalsMessage;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;

import java.util.*;

/** Batches the procedural geometry of every visible owner and transfer anchor by shield type. */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class ShieldGroundRenderer {
    static final double SURFACE_OFFSET = 0.036;

    interface Layer {
        double alpha(float partial);
        double size(float partial);
        int shade();
        default float intensity(float partial) { return 0.0f; }
        default float phase(float partial) { return 0.0f; }
    }

    private record Layers(AuraClientData aura, SiphonClientData siphon) {
        Layers() { this(new AuraClientData(), new SiphonClientData()); }

        boolean tickAndFinished() {
            aura.tick();
            siphon.tick();
            return aura.statesByItem.isEmpty() && siphon.statesByItem.isEmpty();
        }
    }

    enum Style {
        AURA, SIPHON;

        Collection<? extends Layer> layers(Layers bucket) {
            return switch (this) {
                case AURA -> bucket.aura.statesByItem.values();
                case SIPHON -> bucket.siphon.statesByItem.values();
            };
        }
    }

    private static final Layers LOCAL = new Layers(AuraClientData.LOCAL, SiphonClientData.LOCAL);
    private static final Map<Integer, Map<UUID, Layers>> REMOTE = new HashMap<>();
    private static TextureTarget heatScene;

    // 光影两阶段渲染缓存：在 AFTER_PARTICLES（Iris composite 前）捕获世界矩阵，在 AFTER_LEVEL 恢复并结合 SceneDepth 绘制
    private static Matrix4f savedProjection;
    private static Matrix4f savedModelView;
    private static Matrix4f savedPose;
    private static Vec3 savedCamera;
    private static Vector3f savedCamRight;
    private static Vector3f savedCamUp;
    private static float savedPartial;
    private static boolean savedFrameValid;
    /** > 0 时表示当前正在使用独立 Iris 深度贴图在 shield_field 中做软件遮挡测试（仅旧版分离深度管线） */
    private static int activeSceneDepth = -1;
    /** > 0 时表示当前供 shield_heat 做前景防穿帮采样的独立深度贴图（避免 FBO 反馈循环） */
    private static int activeHeatDepth = -1;
    /** shield_heat UseSceneDepth：0=关闭，0.5=仅前景防穿帮（配合硬件深度），1.0=软件深度测试+前景防穿帮 */
    private static float activeHeatDepthMode = 0.0f;
    private static float activeViewportWidth = 1.0f;
    private static float activeViewportHeight = 1.0f;
    private static float activeDepthScaleX = 1.0f;
    private static float activeDepthScaleY = 1.0f;

    record Field(float x, float y, float z, float radius, float opacity, float intensity, float phase,
                 int seed, boolean distant) {}

    public static void update(ShieldDecalsMessage msg) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level.getEntity(msg.anchorId()) == null) return;
        if (Minecraft.getInstance().player != null && msg.owner().equals(Minecraft.getInstance().player.getUUID())) return;
        AmplifierRenderer.updateCharge(msg);
        var sources = REMOTE.get(msg.anchorId());
        if (msg.visuals().isEmpty() && (sources == null || !sources.containsKey(msg.owner()))) return;
        if (sources == null) {
            sources = new HashMap<>();
            REMOTE.put(msg.anchorId(), sources);
        }
        var bucket = sources.computeIfAbsent(msg.owner(), ignored -> new Layers());
        var states = msg.visuals().stream().map(ShieldDecalsMessage.Visual::asItemState).toList();
        bucket.aura.update(states);
        bucket.siphon.update(states);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (Minecraft.getInstance().isPaused()) return;
        REMOTE.values().removeIf(sources -> {
            sources.values().removeIf(Layers::tickAndFinished);
            return sources.isEmpty();
        });
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) REMOTE.remove(event.getEntity().getId());
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        REMOTE.clear();
        ShieldFieldNoiseTexture.release();
        savedFrameValid = false;
        activeSceneDepth = -1;
        activeHeatDepth = -1;
        activeHeatDepthMode = 0.0f;
        ShieldHudRenderer.getInstance().reset();
        AuraClientData.reset();
        AmplifierClientData.reset();
        SiphonClientData.reset();
        if (heatScene != null) {
            TextureTarget oldScene = heatScene;
            heatScene = null;
            if (RenderSystem.isOnRenderThread()) oldScene.destroyBuffers();
            else RenderSystem.recordRenderCall(oldScene::destroyBuffers);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onShaderStage(RenderLevelStageEvent event) {
        if (!ShaderModCompat.isShaderPackInUse() || ShaderModCompat.isRenderingShadows()) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            // 在 Iris composite 之前保存正确的世界投影与相机矩阵
            savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
            savedModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
            savedPose = new Matrix4f(event.getPoseStack().last().pose());
            savedCamera = event.getCamera().getPosition();
            savedCamRight = new Vector3f(event.getCamera().getLeftVector()).negate();
            savedCamUp = new Vector3f(event.getCamera().getUpVector());
            savedPartial = event.getPartialTick();
            savedFrameValid = true;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void renderDeferred(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (!savedFrameValid || !ShaderModCompat.isShaderPackInUse() || ShaderModCompat.isRenderingShadows()) return;
        renderAllDeferred(Minecraft.getInstance());
    }

    private static void renderAllDeferred(Minecraft mc) {
        if (mc.level == null || mc.player == null || savedProjection == null || savedModelView == null || savedPose == null) {
            return;
        }
        savedFrameValid = false;
        // 没有护盾时无需切换渲染状态或复制缩放后的场景深度。
        if (REMOTE.isEmpty() && LOCAL.aura.statesByItem.isEmpty() && LOCAL.siphon.statesByItem.isEmpty()
                && !AmplifierRenderer.hasBoards()) return;
        float pt = savedPartial;
        float time = (mc.level.getGameTime() % 48000L) + pt;

        Matrix4f irisProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        Matrix4f combinedPose = new Matrix4f(savedModelView).mul(savedPose);

        RenderTarget main = mc.getMainRenderTarget();
        int mainW = Math.max(1, main.width);
        int mainH = Math.max(1, main.height);
        activeViewportWidth = mainW;
        activeViewportHeight = mainH;
        activeDepthScaleX = 1.0f;
        activeDepthScaleY = 1.0f;
        int[] gbufferSize = ShaderModCompat.getIrisRenderTargetSize();
        if (gbufferSize != null && gbufferSize[0] > 0 && gbufferSize[1] > 0) {
            activeDepthScaleX = Math.min(1.0f, gbufferSize[0] / (float) mainW);
            activeDepthScaleY = Math.min(1.0f, gbufferSize[1] / (float) mainH);
        }

        float scale = ShaderModCompat.depthViewportScale();
        activeDepthScaleX *= scale;
        activeDepthScaleY *= scale;
        int mainDepth = main.getDepthTextureId();
        int irisDepth = ShaderModCompat.getIrisDepthTexture();
        if (scale != 1.0F && (irisDepth <= 0 || irisDepth == mainDepth)) {
            // 主深度只覆盖缩放后的视口，改为采样光影提供的独立深度。
            irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
            if (irisDepth <= 0 || irisDepth == mainDepth) {
                irisDepth = VolumetricDepthHelper.copySceneDepth(main, main);
            }
        }
        boolean separateIrisDepth = irisDepth > 0 && irisDepth != mainDepth;
        if (separateIrisDepth) {
            // 旧版分离深度管线：主 FBO 深度不可靠，使用独立的 Iris 深度纹理做软件遮挡
            activeSceneDepth = irisDepth;
            activeHeatDepth = irisDepth;
            activeHeatDepthMode = 1.0f;
        } else {
            // Oculus 1.20.1 标准管线：主 FBO 深度附件本身就是场景深度，直接走硬件深度测试（无 FBO 反馈循环，无远距 Z 偏置穿墙）
            // 热浪/折射额外绑定独立的 depthtex1（noTranslucents）做前景防穿帮，同样零反馈循环
            activeSceneDepth = -1;
            int opaqueDepth = ShaderModCompat.getIrisDepthTextureNoTranslucents();
            if (opaqueDepth > 0 && opaqueDepth != mainDepth) {
                activeHeatDepth = opaqueDepth;
                activeHeatDepthMode = 0.5f;
            } else {
                activeHeatDepth = -1;
                activeHeatDepthMode = 0.0f;
            }
        }

        main.bindWrite(false);
        int[] previousViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, previousViewport);
        boolean viewportFixed = previousViewport[0] != 0 || previousViewport[1] != 0
                || previousViewport[2] != mainW || previousViewport[3] != mainH;
        if (viewportFixed) {
            RenderSystem.viewport(0, 0, mainW, mainH);
        }
        VertexSorting previousSorting = RenderSystem.getVertexSorting();
        RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        modelViewStack.pushPose();
        modelViewStack.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            RenderSystem.disableScissor();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            if (separateIrisDepth) {
                RenderSystem.disableDepthTest();
            } else {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
            }
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            drawStyle(mc, Style.AURA, combinedPose, savedCamera, savedCamRight, savedCamUp, time, pt);
            drawStyle(mc, Style.SIPHON, combinedPose, savedCamera, savedCamRight, savedCamUp, time, pt);
            AmplifierRenderer.drawBoards(mc, combinedPose, savedCamera, time, pt);
        } finally {
            activeSceneDepth = -1;
            activeHeatDepth = -1;
            activeHeatDepthMode = 0.0f;
            activeDepthScaleX = 1.0f;
            activeDepthScaleY = 1.0f;
            if (viewportFixed) {
                RenderSystem.viewport(previousViewport[0], previousViewport[1],
                        previousViewport[2], previousViewport[3]);
            }
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            modelViewStack.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(irisProjection, previousSorting);
        }
    }

    static void render(RenderLevelStageEvent event, Style style) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        // 光影模式下延后至 AFTER_LEVEL 统一绘制（避免 Iris 禁用未知核心着色器的 colorMask）
        if (ShaderModCompat.isShaderPackInUse()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        var local = style.layers(LOCAL);
        if ((local.isEmpty() && REMOTE.isEmpty()) || ShaderModCompat.isRenderingShadows()) return;
        float pt = event.getPartialTick();
        Vec3 camera = event.getCamera().getPosition();
        Vector3f camRight = new Vector3f(event.getCamera().getLeftVector()).negate();
        Vector3f camUp = new Vector3f(event.getCamera().getUpVector());
        Matrix4f pose = event.getPoseStack().last().pose();
        float time = (mc.level.getGameTime() % 48000L) + pt;
        List<Field> fields = gatherFields(mc, local, pt, camera, style);
        if (fields.isEmpty()) return;

        runWorldPass(event, () -> drawStyleFields(mc, style, fields, pose, camera, camRight, camUp, time, pt));
    }

    private static void drawStyle(Minecraft mc, Style style, Matrix4f pose, Vec3 camera,
                                  Vector3f camRight, Vector3f camUp, float time, float pt) {
        var local = style.layers(LOCAL);
        if (local.isEmpty() && REMOTE.isEmpty()) return;
        List<Field> fields = gatherFields(mc, local, pt, camera, style);
        if (fields.isEmpty()) return;
        drawStyleFields(mc, style, fields, pose, camera, camRight, camUp, time, pt);
    }

    private static void drawStyleFields(Minecraft mc, Style style, List<Field> fields, Matrix4f pose, Vec3 camera,
                                        Vector3f camRight, Vector3f camUp, float time, float pt) {
        if (style == Style.SIPHON) {
            renderSiphonRefraction(fields, pose, time);
            SiphonRenderer.draw(fields, pose, camera, camRight, camUp, time, mc.level.getGameTime(), pt);
            return;
        }

        // AURA: Heat shimmer -> Ground thermal glow -> Screen inner thermal waves -> Molten base -> Rising & flared flames -> Screen embers
        renderHeat(fields, pose, time, camRight, camUp);
        var surface = ModShaders.getShieldFieldShader();
        if (surface != null) {
            drawSurface(buildFields(fields, pose, time, ShieldFieldMesh.Pass.GLOW, camRight, camUp), surface, time, 8, true);
            drawSurface(buildFields(fields, pose, time, ShieldFieldMesh.Pass.WAVES, camRight, camUp), surface, time, 2, true);
            drawSurface(buildFields(fields, pose, time, ShieldFieldMesh.Pass.SURFACE, camRight, camUp), surface, time, 0, false);
            drawSurface(buildFields(fields, pose, time, ShieldFieldMesh.Pass.CURTAINS, camRight, camUp), surface, time, 1, false);
            drawSurface(buildFields(fields, pose, time, ShieldFieldMesh.Pass.EMBERS, camRight, camUp), surface, time, 2, true);
        }
    }

    static void runWorldPass(RenderLevelStageEvent event, Runnable draw) {
        RenderTarget particles = Minecraft.useShaderTransparency() ? event.getLevelRenderer().getParticlesTarget() : null;
        try {
            if (particles != null) Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            draw.run();
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            if (particles != null) particles.bindWrite(false);
        }
    }

    static void drawColors(BufferBuilder buffer, boolean glow) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        blend(glow);
        upload(buffer);
    }

    static void drawSurface(BufferBuilder buffer, ShaderInstance shader, float time, float mode) {
        drawSurface(buffer, shader, time, mode, false);
    }

    static void drawSurface(BufferBuilder buffer, ShaderInstance shader, float time, float mode, boolean glow) {
        // 1.20.1 ShaderInstance.apply() 会按 JSON 里的 blend 覆写 GL 混合状态；
        // Screen 混合 Pass 必须切到 shield_field_screen，避免被 alpha/opaque BlendMode 覆写导致黑底
        ShaderInstance screenShader = glow && shader == ModShaders.getShieldFieldShader()
                ? ModShaders.getShieldFieldScreenShader() : null;
        final ShaderInstance activeShader = screenShader != null ? screenShader : shader;
        activeShader.safeGetUniform("Time").set(time);
        activeShader.safeGetUniform("Mode").set(mode);
        activeShader.setSampler("NoiseTex", ShieldFieldNoiseTexture.getTextureId());
        applySceneDepth(activeShader);
        RenderSystem.setShader(() -> activeShader);
        // 显式设置混合，绕过 1.20.1 BlendMode.lastApplied 仅在 opaque 变化时刷新的缓存缺陷
        blend(glow);
        upload(buffer);
    }

    private static void applySceneDepth(ShaderInstance shader) {
        if (activeSceneDepth > 0) {
            shader.setSampler("SceneDepth", activeSceneDepth);
            shader.safeGetUniform("UseSceneDepth").set(1.0f);
            shader.safeGetUniform("ViewportSize").set(activeViewportWidth, activeViewportHeight);
            shader.safeGetUniform("DepthScale").set(activeDepthScaleX, activeDepthScaleY);
        } else {
            shader.setSampler("SceneDepth", 0);
            shader.safeGetUniform("UseSceneDepth").set(0.0f);
        }
    }

    private static void applyHeatDepth(ShaderInstance shader) {
        if (activeHeatDepth > 0 && activeHeatDepthMode > 0.0f) {
            shader.setSampler("SceneDepth", activeHeatDepth);
            shader.safeGetUniform("UseSceneDepth").set(activeHeatDepthMode);
            shader.safeGetUniform("DepthScale").set(activeDepthScaleX, activeDepthScaleY);
        } else {
            shader.setSampler("SceneDepth", 0);
            shader.safeGetUniform("UseSceneDepth").set(0.0f);
            shader.safeGetUniform("DepthScale").set(1.0f, 1.0f);
        }
    }

    private static void blend(boolean glow) {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                glow ? GlStateManager.SourceFactor.ONE : GlStateManager.SourceFactor.SRC_ALPHA,
                glow ? GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR : GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
    }

    static BufferBuilder begin(VertexFormat.Mode mode, VertexFormat format) {
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(mode, format);
        return buffer;
    }

    private static void upload(BufferBuilder buffer) {
        BufferBuilder.RenderedBuffer mesh = buffer.endOrDiscardIfEmpty();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    private static void renderHeat(List<Field> fields, Matrix4f pose, float time,
                                   Vector3f camRight, Vector3f camUp) {
        ShaderInstance shader = ModShaders.getShieldHeatShader();
        if (shader == null) return;
        RenderTarget scene = Minecraft.getInstance().getMainRenderTarget();
        if (heatScene == null || heatScene.width != scene.width || heatScene.height != scene.height) {
            if (heatScene != null) heatScene.destroyBuffers();
            heatScene = new TextureTarget(scene.width, scene.height, false, Minecraft.ON_OSX);
            heatScene.setFilterMode(GL11.GL_LINEAR);
        }
        scene.bindWrite(false);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        RenderSystem.bindTexture(heatScene.getColorTextureId());
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, scene.width, scene.height);
        shader.setSampler("SceneColor", heatScene.getColorTextureId());
        shader.safeGetUniform("Time").set(time);
        applyHeatDepth(shader);
        RenderSystem.setShader(() -> shader);
        blend(false);
        RenderSystem.colorMask(true, true, true, false);
        try {
            upload(buildFields(fields, pose, time, ShieldFieldMesh.Pass.HEAT, camRight, camUp));
        } finally {
            RenderSystem.colorMask(true, true, true, true);
        }
    }

    private static void renderSiphonRefraction(List<Field> fields, Matrix4f pose, float time) {
        ShaderInstance shader = ModShaders.getShieldHeatShader();
        if (shader == null) return;
        RenderTarget scene = Minecraft.getInstance().getMainRenderTarget();
        if (heatScene == null || heatScene.width != scene.width || heatScene.height != scene.height) {
            if (heatScene != null) heatScene.destroyBuffers();
            heatScene = new TextureTarget(scene.width, scene.height, false, Minecraft.ON_OSX);
            heatScene.setFilterMode(GL11.GL_LINEAR);
        }
        scene.bindWrite(false);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        RenderSystem.bindTexture(heatScene.getColorTextureId());
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, scene.width, scene.height);
        shader.setSampler("SceneColor", heatScene.getColorTextureId());
        shader.safeGetUniform("Time").set(time);
        applyHeatDepth(shader);
        RenderSystem.setShader(() -> shader);
        // 与 shield_heat.json 的 alpha 混合保持一致；虹吸折射分支输出 alpha=1.0，视觉上等价于直接覆盖
        blend(false);
        RenderSystem.colorMask(true, true, true, false);
        try {
            BufferBuilder buffer = begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            SiphonRibbonMesh.drawRefractionDisc(buffer, pose, fields);
            upload(buffer);
        } finally {
            RenderSystem.colorMask(true, true, true, true);
        }
    }

    private static BufferBuilder buildFields(List<Field> fields, Matrix4f pose, float time,
                                             ShieldFieldMesh.Pass pass, Vector3f camRight, Vector3f camUp) {
        BufferBuilder buffer = ShieldGroundRenderer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Field field : fields) {
            ShieldFieldMesh.draw(buffer, pose, pass, field.x(), field.y(), field.z(), field.radius(),
                    field.opacity(), time, field.seed(), field.distant(), camRight, camUp);
        }
        return buffer;
    }

    private static List<Field> gatherFields(Minecraft mc, Collection<? extends Layer> local, float pt, Vec3 camera, Style style) {
        List<Field> fields = new ArrayList<>();
        if (!local.isEmpty() && ShieldHudRenderer.getInstance().getCurrentShield() > 0) {
            int[] ids = SiphonClientData.getProtectedEntityIds();
            if (ids.length == 0) addFields(fields, local, mc.player, pt, camera);
            for (int id : ids) addFields(fields, local, mc.level.getEntity(id), pt, camera);
        }
        for (var entry : REMOTE.entrySet()) {
            Entity anchor = mc.level.getEntity(entry.getKey());
            for (Layers bucket : entry.getValue().values()) {
                addFields(fields, style.layers(bucket), anchor, pt, camera);
            }
        }
        return fields;
    }

    private static void addFields(List<Field> fields, Collection<? extends Layer> layers, Entity anchor,
                                  float pt, Vec3 camera) {
        if (anchor == null || layers.isEmpty()) return;
        float x = (float) (Mth.lerp(pt, anchor.xOld, anchor.getX()) - camera.x);
        float y = (float) (Mth.lerp(pt, anchor.yOld, anchor.getY()) + SURFACE_OFFSET - camera.y);
        float z = (float) (Mth.lerp(pt, anchor.zOld, anchor.getZ()) - camera.z);
        for (Layer layer : layers) {
            float alpha = (float) layer.alpha(pt);
            float r = (float) (layer.size(pt) * 0.5);
            if (alpha <= 0.003f || !(r > 0 && Float.isFinite(r))) continue;
            fields.add(new Field(x, y, z, r, alpha, layer.intensity(pt), layer.phase(pt), anchor.getId(),
                    x * x + y * y + z * z > 32 * 32));
        }
    }
}
