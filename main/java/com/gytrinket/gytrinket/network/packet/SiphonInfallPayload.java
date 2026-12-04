package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.shield.type.SiphonRenderer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Visual-only target wake sync carrying both receiver and target entity IDs for real-time tracking. */
public record SiphonInfallPayload(int receiverId, int targetId, Vec3 origin, Vec3 feet, float targetHeight)
        implements CustomPacketPayload {
    public static final Type<SiphonInfallPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("gytrinket", "siphon_infall"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SiphonInfallPayload> STREAM_CODEC =
            StreamCodec.ofMember(SiphonInfallPayload::write, SiphonInfallPayload::read);

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(receiverId);
        buffer.writeVarInt(targetId);
        buffer.writeVec3(origin);
        buffer.writeVec3(feet);
        buffer.writeFloat(targetHeight);
    }

    private static SiphonInfallPayload read(RegistryFriendlyByteBuf buffer) {
        return new SiphonInfallPayload(buffer.readVarInt(), buffer.readVarInt(), buffer.readVec3(),
                buffer.readVec3(), buffer.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SiphonInfallPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> SiphonRenderer.addInfall(payload.origin(), payload.feet(),
                payload.targetHeight(), payload.receiverId(), payload.targetId()));
    }
}
