package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class AssaultAttackMessage {
    public AssaultAttackMessage() {}

    public void toBytes(FriendlyByteBuf buf) {}

    public AssaultAttackMessage(FriendlyByteBuf buf) {}

    public void handle(Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        // 兼容旧客户端。服务端攻击事件驱动强袭。
        context.setPacketHandled(true);
    }
}
