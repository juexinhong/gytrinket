package com.gytrinket.gytrinket.client.shield.type;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.client.shield.ShieldHudRenderer;
import com.gytrinket.gytrinket.client.world.IslandSky;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.ShieldDecalsPayload;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.util.*;

/** Batches the procedural geometry of every visible owner and transfer anchor by shield type. */
@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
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
    /** > 0 时表示当前正在使用 Iris 深度贴图在着色器中做精确遮挡测试 */
    private static int activeSceneDepth = -1;

    record Field(float x, float y, float z, float radius, float opacity, float intensity, float phase,
                 int seed, boolean distant) {}

    public static void update(ShieldDecalsPayload msg) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level.getEntity(msg.anchorId()) == null) return;
        AmplifierRenderer.updateCharge(msg);
        var sources = REMOTE.get(msg.anchorId());
        if (msg.visuals().isEmpty() && (sources == null || !sources.containsKey(msg.owner()))) return;
        if (sources == null) {
            sources = new HashMap<>();
            REMOTE.put(msg.anchorId(), sources);
        }
        var bucket = sources.computeIfAbsent(msg.owner(), ignored -> new Layers());
        var states = msg.visuals().stream().map(ShieldDecalsPayload.Visual::asItemState).toList();
        bucket.aura.update(states);
        bucket.siphon.update(states);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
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
        savedFrameValid = false;
        activeSceneDepth = -1;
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
            savedModelView = new Matrix4f(RenderSystem.getModelViewStack());
            savedPose = new Matrix4f(event.getPoseStack().last().pose());
            savedCamera = event.getCamera().getPosition();
            savedCamRight = new Vector3f(event.getCamera().getLeftVector()).negate();
            savedCamUp = new Vector3f(event.getCamera().getUpVector());
            savedPartial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            savedFrameValid = true;
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            if (!savedFrameValid || IslandSky.willPaintAfterLevel()) return;
            renderAllDeferred(Minecraft.getInstance());
        }
    }

    /** 孤岛维度 + 光影：在 IslandSky 补画天空之后补画三类护盾地面特效。 */
    public static void renderAfterSky() {
        if (!ShaderModCompat.isShaderPackInUse() || ShaderModCompat.isRenderingShadows()) return;
        if (!IslandSky.willPaintAfterLevel() || !savedFrameValid) return;
        renderAllDeferred(Minecraft.getInstance());
    }

    private static void renderAllDeferred(Minecraft mc) {
        if (mc.level == null || mc.player == null || savedProjection == null || savedModelView == null || savedPose == null) {
            return;
        }
        savedFrameValid = false;
        float pt = savedPartial;
        float time = (mc.level.getGameTime() % 48000L) + pt;

        Matrix4f irisProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        Matrix4f combinedPose = new Matrix4f(savedModelView).mul(savedPose);

        int irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
        if (irisDepth <= 0) irisDepth = ShaderModCompat.getIrisDepthTexture();
        activeSceneDepth = irisDepth;

        RenderTarget main = mc.getMainRenderTarget();
        main.bindWrite(false);
        RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        modelViewStack.pushMatrix();
        modelViewStack.identity();
        RenderSystem.applyModelViewMatrix();
        try {
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            if (activeSceneDepth > 0) {
                // AFTER_LEVEL 阶段主缓冲硬件深度不可依赖，改为在着色器中用 Iris SceneDepth 做精确遮挡
                RenderSystem.disableDepthTest();
            } else {
                RenderSystem.enableDepthTest();
            }
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            drawStyle(mc, Style.AURA, combinedPose, savedCamera, savedCamRight, savedCamUp, time, pt);
            drawStyle(mc, Style.SIPHON, combinedPose, savedCamera, savedCamRight, savedCamUp, time, pt);
            AmplifierRenderer.drawBoards(mc, combinedPose, savedCamera, time, pt);
        } finally {
            activeSceneDepth = -1;
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            modelViewStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);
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
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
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
            // 移除全屏 glCopyTexSubImage2D 折射拷贝 pass（原本被上方 94% 不透明涡流盘遮盖，却造成严重 GPU 同步停顿与全屏像素填充开销）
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
        shader.safeGetUniform("Time").set(time);
        shader.safeGetUniform("Mode").set(mode);
        shader.setSampler("NoiseTex", ShieldFieldNoiseTexture.getTextureId());
        applySceneDepth(shader);
        RenderSystem.setShader(() -> shader);
        blend(glow);
        upload(buffer);
    }

    private static void applySceneDepth(ShaderInstance shader) {
        if (activeSceneDepth > 0) {
            shader.setSampler("SceneDepth", activeSceneDepth);
            shader.safeGetUniform("UseSceneDepth").set(1.0f);
        } else {
            shader.safeGetUniform("UseSceneDepth").set(0.0f);
        }
    }

    private static void blend(boolean glow) {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                glow ? GlStateManager.SourceFactor.ONE : GlStateManager.SourceFactor.SRC_ALPHA,
                glow ? GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR : GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
    }

    private static void upload(BufferBuilder buffer) {
        MeshData mesh = buffer.build();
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
        RenderSystem.bindTexture(heatScene.getColorTextureId());
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, scene.width, scene.height);
        shader.setSampler("SceneColor", heatScene.getColorTextureId());
        shader.safeGetUniform("Time").set(time);
        applySceneDepth(shader);
        RenderSystem.setShader(() -> shader);
        blend(false);
        RenderSystem.colorMask(true, true, true, false);
        try {
            upload(buildFields(fields, pose, time, ShieldFieldMesh.Pass.HEAT, camRight, camUp));
        } finally {
            RenderSystem.colorMask(true, true, true, true);
        }
    }

    private static BufferBuilder buildFields(List<Field> fields, Matrix4f pose, float time,
                                             ShieldFieldMesh.Pass pass, Vector3f camRight, Vector3f camUp) {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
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
