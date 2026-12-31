package com.gytrinket.portableturret;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.HashMap;
import java.util.Map;

public record ProjectileScalePayload(int entityId, float scale) implements CustomPacketPayload {
    private static final Type<ProjectileScalePayload> TYPE = new Type<>(PortableTurretMod.id("projectile_scale"));
    private static final StreamCodec<RegistryFriendlyByteBuf, ProjectileScalePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ProjectileScalePayload::entityId,
            ByteBufCodecs.FLOAT, ProjectileScalePayload::scale,
            ProjectileScalePayload::new);
    private static final Map<Integer, Float> CLIENT_SCALES = new HashMap<>();

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC,
                (payload, context) -> CLIENT_SCALES.put(payload.entityId(), payload.scale()));
    }

    @Override
    public Type<ProjectileScalePayload> type() {
        return TYPE;
    }

    public static float clientScale(int entityId) {
        return CLIENT_SCALES.getOrDefault(entityId, 1.0F);
    }

    static void removeClientScale(int entityId) {
        CLIENT_SCALES.remove(entityId);
    }

    static void clearClientScales() {
        CLIENT_SCALES.clear();
    }
}
