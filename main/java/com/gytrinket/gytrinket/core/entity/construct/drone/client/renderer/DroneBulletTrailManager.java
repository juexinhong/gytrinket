package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 无人机子弹 / 爆破弹拖尾管理器。
 * <p>
 * 维护所有活跃子弹的 {@link DroneBulletTrail}，单次合批渲染全部全视角光带，
 * 同时兼容原生管线与 Iris 光影（AFTER_PARTICLES 保存矩阵 → AFTER_LEVEL 采样场景深度合成）。
 */
public class DroneBulletTrailManager {
    private static final Map<Entity, DroneBulletTrail> trailMap = new IdentityHashMap<>();
    private static final ArrayList<DroneBulletTrail> visibleTrails = new ArrayList<>();
    private static final DroneBulletTrail.MeshScratch scratch = new DroneBulletTrail.MeshScratch();
    static final ConstructShotTrails shots = new ConstructShotTrails();
    private static final SwarmWaveBatch swarmWaves = new SwarmWaveBatch();

    // Iris 光影双阶段缓存
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Vec3 savedCameraPos = null;
    private static Vec3 savedCamRight = null;
    private static Vec3 savedCamUp = null;
    private static float savedPartialTicks = 0.0F;

    /**
     * 注册子弹的拖尾（由 DroneBulletRenderer 等渲染器调用）。
     */
    public static void registerTrail(Entity bullet) {
        registerTrail(bullet, TrailType.DRONE_BULLET);
    }

    public static void registerTrail(Entity bullet, TrailType trailType) {
        registerTrail(bullet, trailType, null);
    }

    public static void registerTrail(Entity bullet, TrailType trailType, DroneBulletTrail.DissipatingScale dissipatingScale) {
        if (bullet.isRemoved()) return;
        if (!trailMap.containsKey(bullet)) {
            trailMap.put(bullet, new DroneBulletTrail(bullet, trailType, dissipatingScale));
        }
    }

    public static void addSwarmWave(Vec3 origin, Vec3 direction, long gameTime) {
        swarmWaves.add(origin, direction, gameTime);
    }

    private static boolean hasVisibleGeometry() {
        return shots.hasVisible() || !visibleTrails.isEmpty() || swarmWaves.hasVisible();
    }

    public static void clear() {
        shots.clear();
        trailMap.clear();
        visibleTrails.clear();
        swarmWaves.clear();
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedCameraPos = null;
        savedCamRight = null;
        savedCamUp = null;
    }

    /**
     * 全局渲染事件：合批渲染所有活跃拖尾，并处理分离与 Iris 兼容。
     */
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        if ((trailMap.isEmpty() && shots.isEmpty() && swarmWaves.isEmpty()) || ShaderModCompat.isRenderingShadows()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        boolean fabulous = !shaderActive && mc.levelRenderer.getCloudsTarget() != null;

        if (shaderActive) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                float partialTicks = event.getPartialTick().getGameTimeDeltaPartialTick(false);
                updateTrails(partialTicks, event.getFrustum());
                if (!hasVisibleGeometry()) return;

                Camera camera = event.getCamera();
                Vector3f left = camera.getLeftVector();
                Vector3f up = camera.getUpVector();
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedCameraPos = camera.getPosition();
                savedCamRight = new Vec3(-left.x(), -left.y(), -left.z()).normalize();
                savedCamUp = new Vec3(up.x(), up.y(), up.z()).normalize();
                savedPartialTicks = partialTicks;
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL && hasVisibleGeometry()) {
                renderBatchedIris(mc);
            }
        } else if (fabulous) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
                updateTrails(event.getPartialTick().getGameTimeDeltaPartialTick(false), event.getFrustum());
                if (hasVisibleGeometry()) {
                    VolumetricDepthHelper.getSceneDepth(event, mc.getMainRenderTarget());
                }
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL && hasVisibleGeometry()) {
                float partialTicks = event.getPartialTick().getGameTimeDeltaPartialTick(false);

                Camera camera = event.getCamera();
                Vector3f left = camera.getLeftVector();
                Vector3f up = camera.getUpVector();
                Vec3 cameraPos = camera.getPosition();
                Vec3 camRight = new Vec3(-left.x(), -left.y(), -left.z()).normalize();
                Vec3 camUp = new Vec3(up.x(), up.y(), up.z()).normalize();
                renderBatchedFabulous(mc, event, cameraPos, camRight, camUp, partialTicks);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            float partialTicks = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            updateTrails(partialTicks, event.getFrustum());
            if (!hasVisibleGeometry()) return;

            Camera camera = event.getCamera();
            Vector3f left = camera.getLeftVector();
            Vector3f up = camera.getUpVector();
            Vec3 cameraPos = camera.getPosition();
            Vec3 camRight = new Vec3(-left.x(), -left.y(), -left.z()).normalize();
            Vec3 camUp = new Vec3(up.x(), up.y(), up.z()).normalize();
            renderBatchedVanilla(mc, cameraPos, camRight, camUp, partialTicks);
        }
    }

    private static void updateTrails(float partialTicks, Frustum frustum) {
        Minecraft mc = Minecraft.getInstance();
        long time = mc.level.getGameTime();
        swarmWaves.prepare(time, partialTicks, frustum);
        shots.prepare(time, partialTicks, frustum, mc.gameRenderer.getMainCamera().getPosition());
        visibleTrails.clear();
        if (trailMap.isEmpty()) return;
        long now = System.nanoTime() / 1_000_000L;
        // 只在本帧确有集中移除时构建。候选共享，实际射线、体节及归属逐条判断。
        MultipartHitScan.PathCandidates impacts = null;
        boolean dense = trailMap.size() >= 96;
        Iterator<DroneBulletTrail> it = trailMap.values().iterator();
        while (it.hasNext()) {
            DroneBulletTrail trail = it.next();
            if (dense && impacts == null && trail.needsImpactScan()) {
                impacts = new MultipartHitScan.PathCandidates(mc.level);
            }
            trail.updateFrame(partialTicks, now, impacts);

            if (trail.shouldBeRemoved()) {
                it.remove();
            } else if (trail.isVisible(frustum)) {
                visibleTrails.add(trail);
            }
        }
    }

    private static MeshData buildMesh(Vec3 cameraPos, Vec3 camRight, Vec3 camUp, float partialTicks) {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (DroneBulletTrail trail : visibleTrails) {
            trail.appendVertices(buffer, cameraPos, camRight, camUp, partialTicks, scratch, visibleTrails.size() >= 96);
        }
        shots.appendVertices(buffer, cameraPos, camRight, camUp, scratch);
        swarmWaves.appendVertices(buffer, cameraPos, camRight, camUp, scratch);
        return buffer.build();
    }

    private static void renderBatchedVanilla(Minecraft mc, Vec3 cameraPos, Vec3 camRight, Vec3 camUp, float partialTicks) {
        ShaderInstance shader = ModShaders.getBulletTrailShader();
        if (shader == null) return;

        MeshData mesh = buildMesh(cameraPos, camRight, camUp, partialTicks);
        if (mesh == null) return;

        RenderTarget main = mc.getMainRenderTarget();
        setUniformSafe(shader, "ViewportSize", (float) main.width, (float) main.height);
        ShaderModCompat.bindSceneDepth(shader, -1);

        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        try {
            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void renderBatchedFabulous(Minecraft mc, RenderLevelStageEvent event,
                                              Vec3 cameraPos, Vec3 camRight, Vec3 camUp, float partialTicks) {
        ShaderInstance shader = ModShaders.getBulletTrailShader();
        if (shader == null) return;

        MeshData mesh = buildMesh(cameraPos, camRight, camUp, partialTicks);
        if (mesh == null) return;

        RenderTarget main = mc.getMainRenderTarget();
        int sceneDepth = VolumetricDepthHelper.getCapturedDepthTexture(main);

        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            mvStack.mul(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();

            setUniformSafe(shader, "ViewportSize", (float) main.width, (float) main.height);
            ShaderModCompat.bindSceneDepth(shader, sceneDepth);
            if (sceneDepth > 0) RenderSystem.disableDepthTest();
            else RenderSystem.enableDepthTest();

            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(prevProj, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void renderBatchedIris(Minecraft mc) {
        if (savedProjectionMatrix == null || savedModelViewMatrix == null
                || savedCameraPos == null || savedCamRight == null || savedCamUp == null) {
            return;
        }
        ShaderInstance shader = ModShaders.getBulletTrailShader();
        if (shader == null) return;

        MeshData mesh = buildMesh(savedCameraPos, savedCamRight, savedCamUp, savedPartialTicks);
        if (mesh == null) return;

        RenderTarget main = mc.getMainRenderTarget();
        int irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
        if (irisDepth <= 0) irisDepth = ShaderModCompat.getIrisDepthTexture();

        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();

        try {
            RenderSystem.setProjectionMatrix(savedProjectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            mvStack.mul(savedModelViewMatrix);
            RenderSystem.applyModelViewMatrix();

            setUniformSafe(shader, "ViewportSize", (float) main.width, (float) main.height);
            ShaderModCompat.bindSceneDepth(shader, irisDepth);
            if (irisDepth > 0) RenderSystem.disableDepthTest();
            else RenderSystem.enableDepthTest();

            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(prevProj, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(v0, v1);
        }
    }
}
