package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 -> 客户端：首次运行配置尚未完成，H 键面板必须限制为游玩模式选择界面。
 */
public record FirstRunModeRequiredPayload() implements CustomPacketPayload {
    public static final Type<FirstRunModeRequiredPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath("gytrinket", "first_run_mode_required"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FirstRunModeRequiredPayload> STREAM_CODEC =
        StreamCodec.unit(new FirstRunModeRequiredPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(FirstRunModeRequiredPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            com.gytrinket.gytrinket.client.network.ClientPacketHandler.handleFirstRunModeRequired();
        });
    }
}
