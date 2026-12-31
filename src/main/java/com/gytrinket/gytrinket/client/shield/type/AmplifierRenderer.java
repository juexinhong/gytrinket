package com.gytrinket.gytrinket.client.shield.type;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.client.shield.ShieldHudRenderer;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.AmplifierLinksMessage;
import com.gytrinket.gytrinket.network.packet.ShieldDecalsMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import com.mojang.math.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class AmplifierRenderer {
    private record Power(float charge, float radius, float opacity) {}
    private static final Map<Integer, Map<Integer, Signal>> SIGNALS = new HashMap<>();
    private static final Map<Integer, Map<UUID, Power>> REMOTE_POWER = new HashMap<>();

    private static final class Signal {
        int lines;
        boolean active;
        float opacity;
        float previousOpacity;
        Vec3 lastWorldPos;
        float lastWidth = 0.6f;

        boolean tickAndFinished() {
            previousOpacity = opacity;
            // 平滑渐出（约 8 tick）与渐隐（约 9 tick），杜绝敌人进出范围时能量线突变闪现/闪断
            opacity = Mth.clamp(opacity + (active ? 0.125f : -0.11f), 0, 1);
            return !active && previousOpacity <= 0.001f && opacity <= 0.001f;
        }
    }

    private AmplifierRenderer() {}

    public static void update(AmplifierLinksMessage payload) {
        if (Minecraft.getInstance().level == null) return;
        var existing = SIGNALS.get(payload.ownerId());
        if (existing == null && payload.links().isEmpty()) return;
        var signals = SIGNALS.computeIfAbsent(payload.ownerId(), ignored -> new HashMap<>());
        signals.values().forEach(signal -> signal.active = false);
        for (var link : payload.links()) {
            Signal signal = signals.computeIfAbsent(link.targetId(), ignored -> new Signal());
            signal.active = true;
            signal.lines = link.lines();
        }
    }

    static void updateCharge(ShieldDecalsMessage payload) {
        Power power = null;
        for (var visual : payload.visuals()) {
            if (visual.progress() > 0 && (power == null || visual.progress() > power.charge())) {
                power = new Power(visual.progress(), visual.amplifierRadius(), 1);
            }
        }
        if (power != null) {
            REMOTE_POWER.computeIfAbsent(payload.anchorId(), ignored -> new HashMap<>()).put(payload.owner(), power);
        } else {
            var anchor = REMOTE_POWER.get(payload.anchorId());
            if (anchor != null && anchor.remove(payload.owner()) != null && anchor.isEmpty()) {
                REMOTE_POWER.remove(payload.anchorId());
            }
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (Minecraft.getInstance().isPaused()) return;
        SIGNALS.values().removeIf(signals -> {
            signals.values().removeIf(Signal::tickAndFinished);
            return signals.isEmpty();
        });
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) return;
        SIGNALS.remove(event.getEntity().getId());
        REMOTE_POWER.remove(event.getEntity().getId());
        for (var anchor : REMOTE_POWER.values()) anchor.remove(event.getEntity().getUUID());
        REMOTE_POWER.values().removeIf(Map::isEmpty);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            SIGNALS.clear();
            REMOTE_POWER.clear();
        }
    }

    @SubscribeEvent
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        // 光影模式下延迟至 AFTER_LEVEL（Iris composite 之后）由 ShieldGroundRenderer 统一使用保存矩阵与 SceneDepth 渲染
        if (ShaderModCompat.isShaderPackInUse()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || ShaderModCompat.isRenderingShadows()) return;

        float partial = event.getPartialTick();
        Vec3 camera = event.getCamera().getPosition();
        float time = (mc.level.getGameTime() % 48000L) + partial;
        Matrix4f pose = event.getPoseStack().last().pose();
        ShieldGroundRenderer.runWorldPass(event, () -> drawBoards(mc, pose, camera, time, partial));
    }

    /** 解析本地玩家增幅护盾的锚点实体 ID：护盾移植时锚定被保护目标，否则锚定玩家自身 */
    public static int[] resolveLocalAnchorIds(int localPlayerId, int[] protectedEntityIds) {
        if (protectedEntityIds != null && protectedEntityIds.length > 0) {
            return protectedEntityIds;
        }
        return new int[]{localPlayerId};
    }

    static boolean hasBoards() {
        return !REMOTE_POWER.isEmpty() || !SIGNALS.isEmpty() || !AmplifierClientData.LOCAL.statesByItem.isEmpty();
    }

    /** 绘制所有可见增幅护盾电路（无光影 AFTER_PARTICLES 与光影 RenderLevelLastEvent 共用） */
    static void drawBoards(Minecraft mc, Matrix4f pose, Vec3 camera, float time, float partial) {
        if (mc.level == null || mc.player == null) return;
        Map<Integer, Power> poweredByAnchor = new HashMap<>();
        for (var entry : REMOTE_POWER.entrySet()) {
            int anchorId = entry.getKey();
            for (Power power : entry.getValue().values()) {
                poweredByAnchor.merge(anchorId, power,
                        (a, b) -> a.charge() >= b.charge() ? a : b);
            }
        }
        if (ShieldHudRenderer.getInstance().getCurrentShield() > 0) {
            Power localPower = null;
            for (var state : AmplifierClientData.getRenderStates()) {
                Power power = new Power((float) state.progress(partial), (float) state.size(partial) * 0.5f,
                        (float) state.alpha(partial));
                if (localPower == null || power.charge() > localPower.charge()) {
                    localPower = power;
                }
            }
            if (localPower != null) {
                for (int anchorId : resolveLocalAnchorIds(mc.player.getId(), SiphonClientData.getProtectedEntityIds())) {
                    poweredByAnchor.merge(anchorId, localPower,
                            (a, b) -> a.charge() >= b.charge() ? a : b);
                }
            }
        }
        if (poweredByAnchor.isEmpty() && SIGNALS.isEmpty()) return;

        var anchors = new HashSet<>(SIGNALS.keySet());
        anchors.addAll(poweredByAnchor.keySet());
        List<AmplifierCircuitMesh> boards = new ArrayList<>();
        for (int anchorId : anchors) {
            Entity anchor = mc.level.getEntity(anchorId);
            if (anchor == null || !anchor.isAlive()) continue;
            Vec3 center = position(anchor, partial, camera).add(0, 0.046, 0);
            if (center.lengthSqr() > 72 * 72) continue;
            var signals = SIGNALS.getOrDefault(anchorId, Map.of());
            Power power = poweredByAnchor.get(anchorId);
            float opacity = power == null ? 0 : power.opacity();
            int lineTotal = 0;
            for (Signal signal : signals.values()) {
                opacity = Math.max(opacity, Mth.lerp(partial, signal.previousOpacity, signal.opacity));
                if (signal.active) lineTotal += signal.lines;
            }
            if (opacity <= 0.004f) continue;
            float radius = power == null ? 3.82f : Math.max(0.50f, power.radius());
            float charge = power == null ? Math.min(0.88f, 0.13f * lineTotal) : Mth.clamp(power.charge(), 0, 1);
            var board = new AmplifierCircuitMesh(center, radius, opacity, charge, time + (anchorId & 63), anchorId);
            for (var entry : signals.entrySet()) {
                Signal signal = entry.getValue();
                float rawAlpha = Mth.clamp(Mth.lerp(partial, signal.previousOpacity, signal.opacity), 0.0f, 1.0f);
                float easedAlpha = rawAlpha * rawAlpha * (3.0f - 2.0f * rawAlpha);
                if (easedAlpha <= 0.004f) continue;
                Entity target = mc.level.getEntity(entry.getKey());
                Vec3 targetRel = null;
                if (target != null && target.isAlive()) {
                    Vec3 worldPos = new Vec3(
                            Mth.lerp(partial, target.xOld, target.getX()),
                            Mth.lerp(partial, target.yOld, target.getY()),
                            Mth.lerp(partial, target.zOld, target.getZ()));
                    signal.lastWorldPos = worldPos;
                    signal.lastWidth = target.getBbWidth();
                    targetRel = worldPos.subtract(camera);
                } else if (signal.lastWorldPos != null) {
                    // 目标死亡或离场后仍沿用最后位置平滑渐隐
                    signal.active = false;
                    targetRel = signal.lastWorldPos.subtract(camera);
                }
                if (targetRel != null) {
                    board.addTarget(targetRel, signal.lastWidth, signal.lines, entry.getKey(), easedAlpha);
                }
            }
            boards.add(board);
        }
        if (boards.isEmpty()) return;

        var shader = ModShaders.getShieldFieldShader();
        if (shader == null) {
            ShieldGroundRenderer.drawColors(AmplifierCircuitMesh.buildFallback(boards, pose), false);
            return;
        }
        // Screen-blend crimson ground light & subtle vertical holographic collars
        ShieldGroundRenderer.drawSurface(AmplifierCircuitMesh.buildScreenGlow(boards, pose), shader, time, 7, true);
        // Precision anti-aliased circuit rails & routed threat traces
        ShieldGroundRenderer.drawSurface(AmplifierCircuitMesh.buildCircuits(boards, pose), shader, time, 5, false);
        // Player core socket, dynamic enemy-amplification gauge, enemy lock-on rings, and terminal pads
        ShieldGroundRenderer.drawSurface(AmplifierCircuitMesh.buildNodes(boards, pose), shader, time, 6, false);
    }

    private static Vec3 position(Entity entity, float partial, Vec3 camera) {
        return new Vec3(Mth.lerp(partial, entity.xOld, entity.getX()) - camera.x,
                Mth.lerp(partial, entity.yOld, entity.getY()) - camera.y,
                Mth.lerp(partial, entity.zOld, entity.getZ()) - camera.z);
    }
}
