package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.client.effect.WorldEffectRender;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.network.packet.ConstructShotMessage;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;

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
    private static final ConstructShotTrails shots = new ConstructShotTrails();
    private static final SwarmWaveBatch swarmWaves = new SwarmWaveBatch();

    private static final BufferBuilder BUFFER = new BufferBuilder(8192);

    /**
     * 注册子弹的拖尾（由 DroneBulletRenderer 调用）。
     */
    public static void registerTrail(Entity bullet) {
        registerTrail(bullet, TrailType.DRONE_BULLET);
    }

    public static void registerTrail(Entity bullet, TrailType trailType) {
        registerTrail(bullet, trailType, null);
    }

    public static void registerTrail(Entity bullet, TrailType trailType, DroneBulletTrail.DissipatingScale scale) {
        if (bullet.isRemoved()) return;
        if (!trailMap.containsKey(bullet)) {
            trailMap.put(bullet, new DroneBulletTrail(bullet, trailType, scale));
        }
    }

    public static void addSwarmWave(Vec3 origin, Vec3 direction, long gameTime) {
        swarmWaves.add(origin, direction, gameTime);
    }

    public static void receive(ConstructShotMessage packet) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(packet.dimension())) return;
        long tick = level.getGameTime();
        for (var update : packet.updates()) shots.accept(update, tick);
    }

    public static void clear() {
        shots.clear();
        trailMap.clear();
        visibleTrails.clear();
        swarmWaves.clear();
    }

    public static boolean advance(float partialTicks, Frustum frustum, long nowNanos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        long time = mc.level.getGameTime();
        swarmWaves.prepare(time, partialTicks, frustum);
        boolean hasShots = shots.prepare(time, partialTicks, frustum, mc.gameRenderer.getMainCamera().getPosition());
        visibleTrails.clear();
        if (trailMap.isEmpty()) return hasShots || swarmWaves.hasVisible();
        long now = nowNanos / 1_000_000L;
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
        return hasShots || !visibleTrails.isEmpty() || swarmWaves.hasVisible();
    }

    public static void render(WorldEffectRender.Frame frame, RenderTarget target, int sceneDepth) {
        ShaderInstance shader = ModShaders.getBulletTrailShader();
        if (shader == null) return;

        BUFFER.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (DroneBulletTrail trail : visibleTrails) {
            trail.appendVertices(BUFFER, frame.camera(), frame.right(), frame.up(), frame.partialTick(), scratch, visibleTrails.size() >= 96);
        }
        shots.appendVertices(BUFFER, frame.camera(), frame.right(), frame.up(), scratch);
        swarmWaves.appendVertices(BUFFER, frame.camera(), frame.right(), frame.up(), scratch);
        BufferBuilder.RenderedBuffer mesh = BUFFER.endOrDiscardIfEmpty();
        if (mesh == null) return;

        WorldEffectRender.setupShader(shader, frame, target, sceneDepth);
        WorldEffectRender.draw(shader, mesh, false, sceneDepth <= 0);
    }
}
