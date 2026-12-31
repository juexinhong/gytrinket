package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public record DroneBeamMessage(double x, double y, double z, double dx, double dy, double dz,
                               float length, int duration, boolean commander) {
    public DroneBeamMessage(FriendlyByteBuf buffer) {
        this(buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble(), buffer.readDouble(), buffer.readFloat(), buffer.readVarInt(), buffer.readBoolean());
    }

    public void toBytes(FriendlyByteBuf buffer) {
        buffer.writeDouble(x);
        buffer.writeDouble(y);
        buffer.writeDouble(z);
        buffer.writeDouble(dx);
        buffer.writeDouble(dy);
        buffer.writeDouble(dz);
        buffer.writeFloat(length);
        buffer.writeVarInt(duration);
        buffer.writeBoolean(commander);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.gytrinket.gytrinket.client.effect.dronebeam.DroneBeamVisualManager.addBeam(
                        x, y, z, dx, dy, dz, length, duration, commander)));
        context.setPacketHandled(true);
    }
}
