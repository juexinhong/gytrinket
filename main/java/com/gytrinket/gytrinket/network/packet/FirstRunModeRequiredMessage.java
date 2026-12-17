package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：首次运行配置尚未完成，H 键面板必须限制为游玩模式选择界面。
 */
public class FirstRunModeRequiredMessage {
    public FirstRunModeRequiredMessage() {}

    public void toBytes(FriendlyByteBuf buf) {}

    public FirstRunModeRequiredMessage(FriendlyByteBuf buf) {}

    public void handle(Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.gytrinket.gytrinket.client.network.ClientPacketHandler.handleFirstRunModeRequired());
        });
        context.setPacketHandled(true);
    }
}
