package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record ReflectShieldWavePacket(double x, double y, double z, double dirX, double dirY, double dirZ,
                                      double length, double sizeScale, int positionSyncEntityId, double offsetDistance) {
    public ReflectShieldWavePacket(FriendlyByteBuf buffer) {
        this(buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble(), buffer.readDouble(), buffer.readVarInt(), buffer.readDouble());
    }

    public void toBytes(FriendlyByteBuf buffer) {
        buffer.writeDouble(x);
        buffer.writeDouble(y);
        buffer.writeDouble(z);
        buffer.writeDouble(dirX);
        buffer.writeDouble(dirY);
        buffer.writeDouble(dirZ);
        buffer.writeDouble(length);
        buffer.writeDouble(sizeScale);
        buffer.writeVarInt(positionSyncEntityId);
        buffer.writeDouble(offsetDistance);
    }

    public void handle(Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.addReflectWave(
                        x, y, z, dirX, dirY, dirZ, length, sizeScale, positionSyncEntityId, offsetDistance, -1)));
        context.setPacketHandled(true);
    }
}
