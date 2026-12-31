package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 无人机光束炮客户端视觉特效同步包（无实体化后替代 DroneBeamProjectile 实体同步）。
 */
public record DroneBeamPayload(double startX, double startY, double startZ,
                               double dirX, double dirY, double dirZ,
                               float length, int durationTicks,
                               boolean isCommander) implements CustomPacketPayload {
    public static final Type<DroneBeamPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("gytrinket", "drone_beam_fx"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DroneBeamPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public DroneBeamPayload decode(RegistryFriendlyByteBuf buf) {
            return new DroneBeamPayload(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readVarInt(),
                    buf.readBoolean()
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, DroneBeamPayload msg) {
            buf.writeDouble(msg.startX);
            buf.writeDouble(msg.startY);
            buf.writeDouble(msg.startZ);
            buf.writeDouble(msg.dirX);
            buf.writeDouble(msg.dirY);
            buf.writeDouble(msg.dirZ);
            buf.writeFloat(msg.length);
            buf.writeVarInt(msg.durationTicks);
            buf.writeBoolean(msg.isCommander);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(DroneBeamPayload payload, IPayloadContext context) {
        context.enqueueWork(() ->
                com.gytrinket.gytrinket.client.effect.dronebeam.DroneBeamVisualManager.addBeam(
                        payload.startX, payload.startY, payload.startZ,
                        payload.dirX, payload.dirY, payload.dirZ,
                        payload.length, payload.durationTicks,
                        payload.isCommander
                )
        );
    }
}
