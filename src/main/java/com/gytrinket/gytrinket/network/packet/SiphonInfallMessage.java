package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.shield.type.SiphonRenderer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Visual-only target wake sync carrying both receiver and target entity IDs for real-time tracking. */
public record SiphonInfallMessage(int receiverId, int targetId, Vec3 origin, Vec3 feet, float targetHeight) {
    public void toBytes(FriendlyByteBuf buffer) {
        buffer.writeVarInt(receiverId);
        buffer.writeVarInt(targetId);
        buffer.writeDouble(origin.x);
        buffer.writeDouble(origin.y);
        buffer.writeDouble(origin.z);
        buffer.writeDouble(feet.x);
        buffer.writeDouble(feet.y);
        buffer.writeDouble(feet.z);
        buffer.writeFloat(targetHeight);
    }

    public static SiphonInfallMessage read(FriendlyByteBuf buffer) {
        return new SiphonInfallMessage(buffer.readVarInt(), buffer.readVarInt(), new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> SiphonRenderer.addInfall(origin, feet, targetHeight, receiverId, targetId)));
        context.setPacketHandled(true);
    }
}
