package com.gytrinket.gytrinket.client.effect.dronebeam;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricBox;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 无人机光束炮客户端视觉特效管理器。
 * <p>
 * 接收服务端 {@link com.gytrinket.gytrinket.network.packet.DroneBeamPayload} 后注册 3D 体积等离子光束，
 * 同时兼容原生管线（AFTER_WEATHER + SceneDepth）与 Iris 光影（AFTER_PARTICLES 保存矩阵 → AFTER_LEVEL 合成）。
 */
public final class DroneBeamVisualManager {

    private static final List<BeamVisualData> BEAMS = new ArrayList<>();

    // Iris 光影两阶段缓存矩阵
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;

    private record Ray(Vec3 origin, Vec3 forward, float length, int duration, boolean commander) {}
    private static long prepared = Long.MIN_VALUE;
    private static boolean dirty;

    private DroneBeamVisualManager() {}

    private static void prepare(long time) {
        if (prepared == time && !dirty) return;
        prepared = time;
        dirty = false;
        BEAMS.removeIf(beam -> beam.isExpired(time));
        if (BEAMS.size() < 64) return;
        // 仅压缩同一发射点、方向和长度的重叠体积，保留最新三层的点火、主体和余辉。
        // 从后往前标记，再按原顺序绘制，避免改变不同光束的混合顺序。
        var layers = new HashMap<Ray, Integer>();
        for (int i = BEAMS.size() - 1; i >= 0; i--) {
            var beam = BEAMS.get(i);
            var ray = new Ray(beam.box.origin(), beam.box.forward(), beam.length, beam.durationTicks, beam.isCommander);
            if (layers.merge(ray, 1, Integer::sum) > 3) BEAMS.set(i, null);
        }
        BEAMS.removeIf(java.util.Objects::isNull);
    }

    public static void addBeam(double startX, double startY, double startZ,
                               double dirX, double dirY, double dirZ,
                               float length, int durationTicks, boolean isCommander) {
        Minecraft mc = Minecraft.getInstance();
        long currentTime = mc.level != null ? mc.level.getGameTime() : 0L;

        Vec3 dir = new Vec3(dirX, dirY, dirZ);
        dir = dir.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 0.0, 1.0) : dir.normalize();
        float safeLen = Math.max(0.5f, length);
        int safeDuration = Math.max(1, durationTicks);
        float seed = ThreadLocalRandom.current().nextFloat();

        dirty = true;
        BEAMS.add(new BeamVisualData(
                new Vec3(startX, startY, startZ), dir,
                safeLen, currentTime, safeDuration,
                seed, isCommander
        ));
    }

    public static void clear() {
        BEAMS.clear();
        prepared = Long.MIN_VALUE;
        dirty = false;
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedPoseStackMatrix = null;
    }

    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (ShaderModCompat.isRenderingShadows()) return;

        long currentTime = mc.level.getGameTime();
        prepare(currentTime);
        if (BEAMS.isEmpty()) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        if (shaderActive) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                DroneBeamVolumetricRenderer.renderBeamsIris(
                        event, BEAMS,
                        savedProjectionMatrix, savedModelViewMatrix, savedPoseStackMatrix);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            DroneBeamVolumetricRenderer.renderBeamsVanilla(event, BEAMS);
        }
    }

    public static float getProgress(BeamVisualData beam, long currentTime, float partialTick) {
        return Mth.clamp((currentTime - beam.startTime + partialTick) / (float) beam.durationTicks, 0.0f, 1.0f);
    }

    public static final class BeamVisualData {
        final VolumetricBox box;
        public final float length;
        public final long startTime;
        public final int durationTicks;
        public final float seed;
        public final boolean isCommander;

        private BeamVisualData(Vec3 origin, Vec3 forward, float length, long startTime, int durationTicks,
                               float seed, boolean isCommander) {
            float boost = isCommander ? 1.15f : 1.0f;
            this.box = VolumetricBox.along(origin, forward, 0.62f * boost, 0.56f * boost, length + 0.58f * boost);
            this.length = length;
            this.startTime = startTime;
            this.durationTicks = durationTicks;
            this.seed = seed;
            this.isCommander = isCommander;
        }

        public boolean isExpired(long currentTime) {
            return currentTime - startTime >= durationTicks;
        }
    }
}
