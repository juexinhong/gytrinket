package com.gytrinket.gytrinket.network;

import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.SwarmEnergyWavePayload;
import com.gytrinket.gytrinket.network.packet.SwarmWaveBatchPayload;
import com.gytrinket.gytrinket.network.packet.SwarmWaveBatchPayload.Wave;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 仅合并视觉消息，伤害和攻击冷却仍由蜂群在攻击当刻处理。 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class SwarmWaveSync {
    private static final Map<ServerLevel, List<Wave>> PENDING = new IdentityHashMap<>();
    private static final double RANGE_SQR = 96.0 * 96.0;

    private SwarmWaveSync() {}

    static void queue(ServerLevel level, Vec3 origin, Vec3 direction) {
        if (level.players().isEmpty()) return;
        PENDING.computeIfAbsent(level, unused -> new ArrayList<>()).add(new Wave(origin, direction));
    }

    @SubscribeEvent
    public static void flush(ServerTickEvent.Post event) {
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
        // FakePlayer 和已断开的连接没有可协商的网络通道。
        if (viewer.connection == null || viewer.connection.getConnection().channel() == null) return;
        boolean batch = viewer.connection.hasChannel(SwarmWaveBatchPayload.TYPE);
        List<Wave> nearby = null;
        for (Wave wave : waves) {
            Vec3 pos = wave.origin();
            if (viewer.distanceToSqr(pos) >= RANGE_SQR) continue;
            if (!batch) {
                Vec3 dir = wave.direction();
                PacketDistributor.sendToPlayer(viewer, new SwarmEnergyWavePayload(
                        -1, pos.x, pos.y, pos.z, dir.x, dir.y, dir.z, false));
                continue;
            }
            if (nearby == null) nearby = new ArrayList<>(Math.min(waves.size(), SwarmWaveBatchPayload.MAX_WAVES));
            nearby.add(wave);
            if (nearby.size() == SwarmWaveBatchPayload.MAX_WAVES) {
                PacketDistributor.sendToPlayer(viewer, new SwarmWaveBatchPayload(nearby));
                nearby.clear();
            }
        }
        if (nearby != null && !nearby.isEmpty()) PacketDistributor.sendToPlayer(viewer, new SwarmWaveBatchPayload(nearby));
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        PENDING.clear();
    }
}
