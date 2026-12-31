package com.gytrinket.portableturret;

import com.gytrinket.portableturret.client.effects.SimulatedExplosionFXRenderer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

record SimulatedExplosionFXPayload(double x, double y, double z, double radius) implements CustomPacketPayload {
    private static final Type<SimulatedExplosionFXPayload> TYPE = new Type<>(PortableTurretMod.id("simulated_explosion_fx"));
    private static final StreamCodec<RegistryFriendlyByteBuf, SimulatedExplosionFXPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, SimulatedExplosionFXPayload::x,
            ByteBufCodecs.DOUBLE, SimulatedExplosionFXPayload::y,
            ByteBufCodecs.DOUBLE, SimulatedExplosionFXPayload::z,
            ByteBufCodecs.DOUBLE, SimulatedExplosionFXPayload::radius,
            SimulatedExplosionFXPayload::new);

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (payload, context) ->
                SimulatedExplosionFXRenderer.addEffect(payload.x, payload.y, payload.z, payload.radius));
    }

    static void send(ServerLevel level, Vec3 center, double radius) {
        double range = 96.0D + Math.abs(radius);
        SimulatedExplosionFXPayload payload = new SimulatedExplosionFXPayload(center.x, center.y, center.z, radius);
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(center) < range * range && player.connection.hasChannel(TYPE)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    @Override
    public Type<SimulatedExplosionFXPayload> type() {
        return TYPE;
    }
}
