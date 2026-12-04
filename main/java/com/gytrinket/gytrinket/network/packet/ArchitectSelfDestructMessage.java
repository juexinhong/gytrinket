package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.core.architect_fuselage.ArchitectFuselageManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public final class ArchitectSelfDestructMessage {
    public ArchitectSelfDestructMessage() {}
    public ArchitectSelfDestructMessage(FriendlyByteBuf buffer) {}
    public void toBytes(FriendlyByteBuf buffer) {}

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> {
            var player = context.getSender();
            if (player != null) ArchitectFuselageManager.triggerManualSelfDestruct(player);
        });
        context.setPacketHandled(true);
    }
}
