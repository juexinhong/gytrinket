package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/** 同一刻发出的攻击波。保留世界坐标精度，单位方向每轴只需两个字节。 */
public record SwarmWaveBatchPayload(List<Wave> waves) implements CustomPacketPayload {
    public record Wave(Vec3 origin, Vec3 direction) {}

    public static final int MAX_WAVES = 256;
    public static final Type<SwarmWaveBatchPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("gytrinket", "swarm_wave_batch"));

    public SwarmWaveBatchPayload {
        if (waves.isEmpty() || waves.size() > MAX_WAVES) throw new IllegalArgumentException("Invalid wave count");
        waves = List.copyOf(waves);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, SwarmWaveBatchPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SwarmWaveBatchPayload decode(RegistryFriendlyByteBuf buf) {
            int count = buf.readVarInt();
            if (count < 1 || count > MAX_WAVES) throw new IllegalArgumentException("Invalid wave count");
            var waves = new ArrayList<Wave>(count);
            for (int i = 0; i < count; i++) {
                Vec3 origin = buf.readVec3();
                Vec3 direction = new Vec3(buf.readShort(), buf.readShort(), buf.readShort()).normalize();
                waves.add(new Wave(origin, direction));
            }
            return new SwarmWaveBatchPayload(waves);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, SwarmWaveBatchPayload payload) {
            buf.writeVarInt(payload.waves.size());
            for (Wave wave : payload.waves) {
                buf.writeVec3(wave.origin);
                buf.writeShort((int) Math.round(wave.direction.x * Short.MAX_VALUE));
                buf.writeShort((int) Math.round(wave.direction.y * Short.MAX_VALUE));
                buf.writeShort((int) Math.round(wave.direction.z * Short.MAX_VALUE));
            }
        }
    };

    @Override
    public Type<SwarmWaveBatchPayload> type() { return TYPE; }

    public static void handle(SwarmWaveBatchPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            for (Wave wave : payload.waves) {
                EnergyWaveVisualManager.addSwarmWave(wave.origin, wave.direction);
            }
        });
    }
}
