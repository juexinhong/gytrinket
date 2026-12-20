package com.gytrinket.gytrinket.network;

import com.gytrinket.gytrinket.network.packet.SwarmWaveBatchMessage;
import com.gytrinket.gytrinket.network.packet.SwarmWaveBatchMessage.Wave;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 仅合并视觉消息，伤害和攻击冷却仍由蜂群在攻击当刻处理。 */
@Mod.EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public final class SwarmWaveSync {
    private static final Map<ServerLevel, List<Wave>> PENDING = new IdentityHashMap<>();
    private static final double RANGE_SQR = 96.0 * 96.0;

    private SwarmWaveSync() {}

    static void queue(ServerLevel level, Vec3 origin, Vec3 direction) {
        if (level.players().isEmpty()) return;
        PENDING.computeIfAbsent(level, unused -> new ArrayList<>()).add(new Wave(origin, direction));
    }

    @SubscribeEvent
    public static void flush(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (PENDING.isEmpty()) return;
        try {
            PENDING.forEach((level, waves) -> {
                for (ServerPlayer viewer : level.players()) send(viewer, waves);
            });
        } finally {
            PENDING.clear();
        }
    }

    private static void send(ServerPlayer viewer, List<Wave> waves) {
        // FakePlayer 和已断开的连接没有可用的网络连接。
        if (viewer.connection == null || viewer.connection.getConnection() == null
                || viewer.connection.getConnection().channel() == null) return;
        List<Wave> nearby = null;
        for (Wave wave : waves) {
            Vec3 pos = wave.origin();
            if (viewer.distanceToSqr(pos.x, pos.y, pos.z) >= RANGE_SQR) continue;
            if (nearby == null) nearby = new ArrayList<>(Math.min(waves.size(), SwarmWaveBatchMessage.MAX_WAVES));
            nearby.add(wave);
            if (nearby.size() == SwarmWaveBatchMessage.MAX_WAVES) {
                NetworkHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> viewer),
                        new SwarmWaveBatchMessage(nearby));
                nearby.clear();
            }
        }
        if (nearby != null && !nearby.isEmpty()) {
            NetworkHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> viewer),
                    new SwarmWaveBatchMessage(nearby));
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        PENDING.clear();
    }
}
