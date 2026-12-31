package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 缔造机身手动自毁当前构造体数据包（客户端 → 服务端）。
 */
public record ArchitectSelfDestructPayload() implements CustomPacketPayload {

    public static final Type<ArchitectSelfDestructPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("gytrinket", "architect_self_destruct"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ArchitectSelfDestructPayload> STREAM_CODEC =
            StreamCodec.unit(new ArchitectSelfDestructPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchitectSelfDestructPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ArchitectFuselageManager.triggerManualSelfDestruct(player);
            }
        });
    }
}
