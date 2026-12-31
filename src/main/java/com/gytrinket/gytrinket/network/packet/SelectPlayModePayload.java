package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.config.PlayModeManager;
import com.gytrinket.gytrinket.core.crafting.CraftingDisableHandler;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 客户端 -> 服务端：玩家在首次运行选择界面选择游玩模式。
 * 服务端应用对应配置、关闭首次运行标记并立即应用合成禁用/昂贵配方规则。
 * 配方规则通过服务端动态过滤即时生效，不会重载数据包或重发整张配方表。
 */
public record SelectPlayModePayload(int mode) implements CustomPacketPayload {
    public static final Type<SelectPlayModePayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath("gytrinket", "select_play_mode"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SelectPlayModePayload> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, SelectPlayModePayload::mode,
        SelectPlayModePayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(SelectPlayModePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!PlayModeManager.applySelection(payload.mode())) {
                // 已不再需要选择（或模式无效）：刷新面板；仍需要选择时会重新下发限制界面
                NetworkHandler.sendPanelUpdate(player);
                return;
            }
            MinecraftServer server = player.getServer();
            if (server != null) {
                // 刷新服务端动态配方过滤，应用合成禁用/昂贵配方（不重载数据包）
                CraftingDisableHandler.applyRecipeConfigChange(server);
            }
            NetworkHandler.sendConfigValuesToAllPlayers(player, false);
            NetworkHandler.sendPanelUpdate(player);
        });
    }
}
