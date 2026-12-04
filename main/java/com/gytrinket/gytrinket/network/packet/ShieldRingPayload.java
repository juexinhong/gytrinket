package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.config.ClientConfig;
import com.gytrinket.gytrinket.core.shield.ShieldRingLayout;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Consumer;

/** The entity-relative description of one staggered hexagonal shield ring. */
public record ShieldRingPayload(int entityId, double originHeight, Vec3 direction,
                                int burstId, boolean inward, boolean stagger) implements CustomPacketPayload {
    public static final Type<ShieldRingPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("gytrinket", "shield_ring"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShieldRingPayload> STREAM_CODEC =
            StreamCodec.ofMember(ShieldRingPayload::write, ShieldRingPayload::read);

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeDouble(originHeight);
        buf.writeVec3(direction);
        buf.writeVarInt(burstId);
        buf.writeBoolean(inward);
        buf.writeBoolean(stagger);
    }

    private static ShieldRingPayload read(RegistryFriendlyByteBuf buf) {
        return new ShieldRingPayload(buf.readVarInt(), buf.readDouble(), buf.readVec3(),
                buf.readVarInt(), buf.readBoolean(), buf.readBoolean());
    }

    @Override
    public Type<ShieldRingPayload> type() { return TYPE; }

    public static void handle(ShieldRingPayload ring, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (ring.burstId != 0 || (ClientConfig.isLoaded() && ClientConfig.SHIELD_IDLE_PARTICLE_ENABLED.get())) {
                ring.forEachParticle(point -> ShieldParticlePacket.spawn(point, ring.direction));
            }
        });
    }

    public void forEachParticle(Consumer<ShieldParticlePacket> sink) {
        ShieldRingLayout.visit(direction, inward, stagger, (dir, delay) -> sink.accept(point(dir, delay)));
    }

    private ShieldParticlePacket point(Vec3 dir, int delay) {
        return new ShieldParticlePacket(entityId, 0, originHeight, 0, dir.x, dir.y, dir.z,
                dir.x, dir.y, dir.z, delay, burstId);
    }
}
