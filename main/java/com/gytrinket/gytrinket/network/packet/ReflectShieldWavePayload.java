package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 反射护盾模块专属视觉特效同步包（与通用能量波特效彻底剥离）。
 */
public record ReflectShieldWavePayload(double x, double y, double z,
                                       double dirX, double dirY, double dirZ,
                                       double length,
                                       double sizeScale,
                                       int positionSyncEntityId,
                                       double offsetDistance) implements CustomPacketPayload {
    public static final Type<ReflectShieldWavePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("gytrinket", "reflect_shield_wave"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ReflectShieldWavePayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ReflectShieldWavePayload decode(RegistryFriendlyByteBuf buf) {
            return new ReflectShieldWavePayload(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readVarInt(),
                    buf.readDouble()
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, ReflectShieldWavePayload msg) {
            buf.writeDouble(msg.x);
            buf.writeDouble(msg.y);
            buf.writeDouble(msg.z);
            buf.writeDouble(msg.dirX);
            buf.writeDouble(msg.dirY);
            buf.writeDouble(msg.dirZ);
            buf.writeDouble(msg.length);
            buf.writeDouble(msg.sizeScale);
            buf.writeVarInt(msg.positionSyncEntityId);
            buf.writeDouble(msg.offsetDistance);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ReflectShieldWavePayload payload, IPayloadContext context) {
        context.enqueueWork(() ->
                com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.addReflectWave(
                        payload.x, payload.y, payload.z,
                        payload.dirX, payload.dirY, payload.dirZ,
                        payload.length,
                        payload.sizeScale,
                        payload.positionSyncEntityId,
                        payload.offsetDistance,
                        -1
                )
        );
    }
}
