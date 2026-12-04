package com.gytrinket.gytrinket.client.shield.type;

import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class SiphonRenderer {
    private static final int HOLD_TICKS = 8;
    private static final int MAX_WAKES = 32;
    private static final ArrayDeque<TargetWake> WAKES = new ArrayDeque<>();
    private static int nextWakeSeq = 0;

    /** 按 (receiverId, targetId) 绑定的目标入涡雾效：实时跟随实体位置，绝不因位移过大重复生成 */
    private static final class TargetWake {
        final int receiverId;
        final int targetId;
        Vec3 lastPos;
        Vec3 feet;
        float targetWidth;
        float targetHeight;
        final float seed;
        long lastTick;
        boolean active;
        float alpha;
        float previousAlpha;

        TargetWake(int receiverId, int targetId, Vec3 pos, Vec3 feet, float targetWidth, float targetHeight, long tick) {
            this.receiverId = receiverId;
            this.targetId = targetId;
            this.lastPos = pos;
            this.feet = feet;
            this.targetWidth = targetWidth;
            this.targetHeight = targetHeight;
            this.seed = ((++nextWakeSeq * 0.61803399f) % 1.0f);
            this.lastTick = tick;
            this.active = true;
            this.alpha = 0.0f;
            this.previousAlpha = 0.0f;
        }

        boolean tickAndFinished(net.minecraft.client.multiplayer.ClientLevel level, long now) {
            previousAlpha = alpha;
            boolean stillAlive = true;
            if (targetId >= 0) {
                Entity entity = level.getEntity(targetId);
                if (entity != null && entity.isAlive()) {
                    lastPos = entity.position();
                    targetWidth = entity.getBbWidth();
                    targetHeight = entity.getBbHeight();
                } else {
                    stillAlive = false;
                }
            }
            if (!stillAlive || now - lastTick > HOLD_TICKS) {
                active = false;
            }
            alpha = Mth.clamp(alpha + (active ? 0.16f : -0.11f), 0.0f, 1.0f);
            return !active && previousAlpha <= 0.002f && alpha <= 0.002f;
        }
    }

    private SiphonRenderer() {}

    public static void addInfall(Vec3 source, Vec3 feet, double targetHeight, int receiverId) {
        addInfall(source, feet, targetHeight, receiverId, -1);
    }

    public static void addInfall(Vec3 source, Vec3 feet, double targetHeight, int receiverId, int targetId) {
        var level = Minecraft.getInstance().level;
        if (level == null || !Double.isFinite(targetHeight) || !Double.isFinite(source.distanceToSqr(feet))) return;
        long tick = level.getGameTime();
        Vec3 initialPos = source;
        float width = 0.65f;
        float height = (float) Mth.clamp(targetHeight, 0.4, 3.0);
        if (targetId >= 0) {
            Entity entity = level.getEntity(targetId);
            if (entity != null) {
                initialPos = entity.position();
                width = entity.getBbWidth();
                height = entity.getBbHeight();
            }
            // 按实体 ID 严格匹配：目标在范围内无论移动多快，都始终同步同一雾效实例，绝不重新生成
            for (TargetWake wake : WAKES) {
                if (wake.receiverId == receiverId && wake.targetId == targetId) {
                    wake.lastPos = initialPos;
                    wake.feet = feet;
                    wake.targetWidth = width;
                    wake.targetHeight = height;
                    wake.lastTick = tick;
                    wake.active = true;
                    return;
                }
            }
        } else {
            for (TargetWake wake : WAKES) {
                if (wake.targetId < 0 && wake.receiverId == receiverId && tick - wake.lastTick <= HOLD_TICKS
                        && wake.feet.distanceToSqr(feet) < 6.0 && wake.lastPos.distanceToSqr(source) < 2.25 * 2.25) {
                    wake.lastPos = source;
                    wake.feet = feet;
                    wake.lastTick = tick;
                    wake.active = true;
                    return;
                }
            }
        }
        if (WAKES.size() >= MAX_WAKES) WAKES.removeFirst();
        WAKES.addLast(new TargetWake(receiverId, targetId, initialPos, feet, width, height, tick));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (level == null || Minecraft.getInstance().isPaused()) return;
        long now = level.getGameTime();
        WAKES.removeIf(wake -> wake.tickAndFinished(level, now));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        WAKES.clear();
        SiphonSceneDepth.release();
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        ShieldGroundRenderer.render(event, ShieldGroundRenderer.Style.SIPHON);
    }

    static void draw(List<ShieldGroundRenderer.Field> fields, Matrix4f pose, Vec3 camera,
                     Vector3f camRight, Vector3f camUp, float time, long tick, float partial) {
        var level = Minecraft.getInstance().level;
        List<SiphonRibbonMesh.Ribbon> ribbons = new ArrayList<>();
        for (var field : fields) SiphonRibbonMesh.addSurfaceCrests(ribbons, field);

        for (TargetWake wake : WAKES) {
            float rawAlpha = Mth.clamp(Mth.lerp(partial, wake.previousAlpha, wake.alpha), 0.0f, 1.0f);
            float opacity = rawAlpha * rawAlpha * (3.0f - 2.0f * rawAlpha);
            if (opacity <= 0.004f) continue;

            // 实时插值获取目标当前位置，确保零延迟同步
            Vec3 pos = wake.lastPos;
            if (level != null && wake.targetId >= 0) {
                Entity entity = level.getEntity(wake.targetId);
                if (entity != null && entity.isAlive()) {
                    pos = new Vec3(
                            Mth.lerp(partial, entity.xOld, entity.getX()),
                            Mth.lerp(partial, entity.yOld, entity.getY()),
                            Mth.lerp(partial, entity.zOld, entity.getZ()));
                    wake.lastPos = pos;
                }
            }

            var field = findField(fields, wake, pos, camera);
            if (field == null) continue;

            float x = (float) (pos.x - camera.x) - field.x();
            float z = (float) (pos.z - camera.z) - field.z();
            float worldDist = Mth.sqrt(x * x + z * z);
            // 目标离开圆柱半径后立刻进入平滑渐隐
            if (worldDist > field.radius() + wake.targetWidth * 0.65f + 0.35f) {
                wake.active = false;
            }
            if (worldDist < 0.22f) continue;

            float angle = (float) Math.atan2(z, x);
            float baseLift = (float) (pos.y - camera.y) - field.y();
            SiphonRibbonMesh.addTargetWake(ribbons, field, angle, worldDist, baseLift,
                    wake.targetWidth, wake.targetHeight, opacity, wake.seed);
        }

        var shader = ModShaders.getShieldFieldShader();
        boolean textured = shader != null;

        // Pass 1: Soft Screen-blend deep ocean-teal basin ground illumination (Mode 8 支持光影 SceneDepth 遮挡)
        var glowFormat = textured ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.POSITION_COLOR;
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, glowFormat);
        SiphonRibbonMesh.drawGlow(buffer, pose, fields, textured);
        if (textured) ShieldGroundRenderer.drawSurface(buffer, shader, time, 8, true);
        else ShieldGroundRenderer.drawColors(buffer, true);

        // Pass 2: 下方目标入涡雾 -> 自适应视差下沉3D涡流盘 -> 表面流丝与上方目标入涡雾（单次 draw call，上下遮挡层次正确）
        boolean hasBelow = false;
        for (int i = 0; i < ribbons.size(); i++) {
            SiphonRibbonMesh.Ribbon r = ribbons.get(i);
            if (r.isInfall() && r.sourceLift() < 0.0f) {
                hasBelow = true;
                break;
            }
        }
        var surfaceFormat = textured ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.POSITION_COLOR;
        buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, surfaceFormat);
        if (hasBelow) {
            SiphonRibbonMesh.drawStreams(buffer, pose, ribbons, textured, true, false);
        }
        SiphonRibbonMesh.drawWhirlpoolDisc(buffer, pose, fields, textured);
        SiphonRibbonMesh.drawStreams(buffer, pose, ribbons, textured, false, true);
        if (textured) ShieldGroundRenderer.drawSurface(buffer, shader, time, 3, false);
        else ShieldGroundRenderer.drawColors(buffer, false);

        // Pass 3: Velocity-stretched swirling suction droplets (Mode 4, Screen blend)
        if (textured) {
            buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            SiphonRibbonMesh.drawAccents(buffer, pose, fields, ribbons, camRight, camUp, time);
            ShieldGroundRenderer.drawSurface(buffer, shader, time, 4, true);
        }
    }

    private static ShieldGroundRenderer.Field findField(List<ShieldGroundRenderer.Field> fields,
                                                        TargetWake wake, Vec3 targetPos, Vec3 camera) {
        ShieldGroundRenderer.Field best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (var field : fields) {
            if (wake.receiverId >= 0 && wake.receiverId != field.seed()) continue;
            double x = targetPos.x - camera.x - field.x();
            double z = targetPos.z - camera.z - field.z();
            // 允许渐隐中的离场目标短暂保有归属场，避免边缘突然截断
            double limit = field.radius() + wake.targetWidth * 0.65 + (wake.active ? 0.65 : 2.0);
            if (x * x + z * z > limit * limit) continue;
            double dx = wake.feet.x - camera.x - field.x();
            double dz = wake.feet.z - camera.z - field.z();
            double distance = dx * dx + dz * dz;
            if (wake.receiverId < 0 && distance > 2.0) continue;
            if (best == null || distance < bestDistance || (distance == bestDistance && field.radius() > best.radius())) {
                bestDistance = distance;
                best = field;
            }
        }
        return best;
    }
}
