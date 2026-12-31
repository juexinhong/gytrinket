package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.ConstructShotTrails;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/** 每发直线弹仅同步发射和终点。WAVE 的向量指向溅射末端，不再逐发另发爆炸包。 */
public record ConstructShotPayload(ResourceLocation dimension, List<Update> updates) implements CustomPacketPayload {
    public static final Type<ConstructShotPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("gytrinket", "construct_shots"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConstructShotPayload> STREAM_CODEC =
            StreamCodec.ofMember(ConstructShotPayload::encode, ConstructShotPayload::decode);

    public static final int MAX_COUNT = 256;
    public enum Kind { BULLET, CANNON, SHELL, END, WAVE }
    public record Update(int id, Kind kind, Vec3 position, Vec3 vector) {}

    public ConstructShotPayload {
        if (updates.isEmpty() || updates.size() > MAX_COUNT) throw new IllegalArgumentException("Invalid shot count");
        updates = List.copyOf(updates);
    }

    public static ConstructShotPayload decode(RegistryFriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        int size = buf.readVarInt();
        if (size <= 0 || size > MAX_COUNT) throw new IllegalArgumentException("Invalid shot count");
        List<Update> updates = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            int id = buf.readVarInt();
            Kind kind = buf.readEnum(Kind.class);
            Vec3 pos = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3 vector = kind == Kind.END ? Vec3.ZERO : new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
            updates.add(new Update(id, kind, pos, vector));
        }
        return new ConstructShotPayload(dimension, updates);
    }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeVarInt(updates.size());
        for (Update update : updates) {
            buf.writeVarInt(update.id);
            buf.writeEnum(update.kind);
            buf.writeDouble(update.position.x).writeDouble(update.position.y).writeDouble(update.position.z);
            if (update.kind != Kind.END) {
                buf.writeFloat((float) update.vector.x).writeFloat((float) update.vector.y).writeFloat((float) update.vector.z);
            }
        }
    }

    @Override
    public Type<ConstructShotPayload> type() { return TYPE; }

    public static void handle(ConstructShotPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ConstructShotTrails.receive(payload));
    }
}
