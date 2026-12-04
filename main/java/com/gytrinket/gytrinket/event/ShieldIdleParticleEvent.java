package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 护盾待机粒子特效
 * <p>
 * 当玩家拥有护盾时，每隔60刻触发一次待机粒子效果：
 * 1. 在玩家脚底生成六边形护盾粒子（从中心向外扩展，与伤害系统无方向粒子一致）
 * 2. 20刻后在玩家头顶生成六边形护盾粒子（从外向中心收缩）
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class ShieldIdleParticleEvent {

    // 待机粒子触发间隔（刻）
    private static final int IDLE_INTERVAL_TICKS = 60;
    // 脚底粒子产生后，头顶粒子的延迟（刻）
    private static final int HEAD_PARTICLE_DELAY_TICKS = 20;
    // 每个玩家的tick计数器，用于控制触发间隔
    private static final Map<UUID, Integer> tickCounters = new HashMap<>();
    // 上方粒子延迟计数器，到期时以最新玩家位置生成
    private static final Map<UUID, Integer> upperParticleCounters = new HashMap<>();

    private ShieldIdleParticleEvent() {}

    /**
     * 重置指定玩家的待机粒子计时器和上方粒子延迟，
     * 伤害系统触发护盾粒子时调用，避免两者同时出现
     */
    public static void resetIdleTimer(UUID playerUUID) {
        tickCounters.remove(playerUUID);
        upperParticleCounters.remove(playerUUID);
    }

    /**
     * 立即触发一次完整的待机粒子流程（侧下方+延迟后侧上方），
     * 供伤害系统无方向伤害时调用
     */
    public static void triggerIdleParticles(ServerPlayer player) {
        resetIdleTimer(player.getUUID());
        generateIdleParticles(player);
    }

    /**
     * 服务端每tick触发，检查是否到达待机粒子触发间隔
     */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID playerUUID = player.getUUID();
            double currentShield = ShieldManager.getCurrentShield(playerUUID);
            // 护盾值<=0时不生成粒子，并清除计数器
            if (currentShield <= 0) {
                tickCounters.remove(playerUUID);
                upperParticleCounters.remove(playerUUID);
                continue;
            }

            // 处理上方粒子延迟：到期时以最新玩家位置生成
            Integer upperTicks = upperParticleCounters.get(playerUUID);
            if (upperTicks != null) {
                if (upperTicks <= 1) {
                    upperParticleCounters.remove(playerUUID);
                    sendIdleRing(player, true);
                } else {
                    upperParticleCounters.put(playerUUID, upperTicks - 1);
                }
            }

            int ticks = tickCounters.getOrDefault(playerUUID, 0) + 1;
            if (ticks >= IDLE_INTERVAL_TICKS) {
                ticks = 0;
                generateIdleParticles(player);
            }
            tickCounters.put(playerUUID, ticks);
        }
    }

    /**
     * 玩家退出时清理tick计数器，避免内存泄漏
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer) {
            UUID uuid = event.getEntity().getUUID();
            tickCounters.remove(uuid);
            upperParticleCounters.remove(uuid);
        }
    }

    /**
     * 生成待机粒子：
     * 1. 立即生成下方粒子（中心向外扩展）
     * 2. 注册上方粒子延迟计数器，20刻后以最新玩家位置生成
     */
    private static void generateIdleParticles(ServerPlayer player) {
        sendIdleRing(player, false);
        upperParticleCounters.put(player.getUUID(), HEAD_PARTICLE_DELAY_TICKS);
    }

    private static void sendIdleRing(ServerPlayer owner, boolean inward) {
        if (ShieldTransferManager.shouldProtectPlayer(owner)) {
            sendIdleRingAt(owner, inward);
        } else {
            for (LivingEntity anchor : ShieldTransferManager.getProtectedEntities(owner.getUUID(), owner.level())) {
                sendIdleRingAt(anchor, inward);
            }
        }
    }

    private static void sendIdleRingAt(LivingEntity anchor, boolean inward) {
        double yaw = Math.toRadians(anchor.getYRot());
        double side = (inward ? -1 : 1) * Math.sqrt(0.5);
        Vec3 direction = new Vec3(side * Math.cos(yaw), -side, side * Math.sin(yaw));
        NetworkHandler.sendShieldRing(anchor, anchor.getBbHeight() / 2.0, direction, 0, inward);
    }
}
