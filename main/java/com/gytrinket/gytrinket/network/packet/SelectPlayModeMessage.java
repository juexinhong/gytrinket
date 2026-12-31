package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.config.PlayModeManager;
import com.gytrinket.gytrinket.core.crafting.CraftingDisableHandler;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：玩家在首次运行选择界面选择游玩模式。
 * 服务端应用对应配置、关闭首次运行标记并立即应用合成禁用/昂贵配方规则。
 * 配方规则通过服务端动态过滤即时生效，不会重载数据包或重发整张配方表。
 */
public class SelectPlayModeMessage {
    public int mode;

    public SelectPlayModeMessage() {}

    public SelectPlayModeMessage(int mode) {
        this.mode = mode;
    }

    public SelectPlayModeMessage(FriendlyByteBuf buf) {
        this.mode = buf.readVarInt();
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeVarInt(mode);
    }

    public void handle(Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) return;
            if (!PlayModeManager.applySelection(mode)) {
                NetworkHandler.sendPanelUpdate(player);
                return;
            }
            MinecraftServer server = player.getServer();
            if (server != null) {
                CraftingDisableHandler.applyRecipeConfigChange(server);
            }
            NetworkHandler.sendConfigValuesToAllPlayers(player, false);
            NetworkHandler.sendPanelUpdate(player);
        });
        context.setPacketHandled(true);
    }
}
