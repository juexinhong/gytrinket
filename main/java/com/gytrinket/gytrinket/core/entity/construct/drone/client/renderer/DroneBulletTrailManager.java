package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.client.effect.WorldEffectRender;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 无人机子弹 / 爆破弹拖尾管理器。
 * <p>
 * 维护所有活跃子弹的 {@link DroneBulletTrail}，单次合批渲染全部全视角光带，
 * 同时兼容原生管线与 Iris 光影（AFTER_PARTICLES 保存矩阵 → AFTER_LEVEL 采样场景深度合成）。
 */
public class DroneBulletTrailManager {
    private static final Map<Entity, DroneBulletTrail> trailMap = new HashMap<>();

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
        trailMap.computeIfAbsent(bullet, b -> new DroneBulletTrail(b, trailType, scale));
    }

    public static void clear() {
        trailMap.clear();
    }

    public static boolean advance(float partialTicks) {
        updateTrails(partialTicks);
        return !trailMap.isEmpty();
    }

    private static void updateTrails(float partialTicks) {
        Iterator<Map.Entry<Entity, DroneBulletTrail>> it = trailMap.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Entity, DroneBulletTrail> entry = it.next();
            DroneBulletTrail trail = entry.getValue();

            if (entry.getKey().isRemoved() && !trail.isDetached()) {
                trail.detach();
            }

            trail.updateFrame(partialTicks);

            if (trail.shouldBeRemoved()) {
                it.remove();
            }
        }
    }

    public static void render(WorldEffectRender.Frame frame, RenderTarget target, int sceneDepth) {
        ShaderInstance shader = ModShaders.getBulletTrailShader();
        if (shader == null) return;

        BUFFER.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (DroneBulletTrail trail : trailMap.values()) {
            trail.appendVertices(BUFFER, frame.camera(), frame.right(), frame.up(), frame.partialTick());
        }
        BufferBuilder.RenderedBuffer mesh = BUFFER.endOrDiscardIfEmpty();
        if (mesh == null) return;

        WorldEffectRender.setupShader(shader, frame, target, sceneDepth);
        WorldEffectRender.draw(shader, mesh, false, sceneDepth <= 0);
    }
}
