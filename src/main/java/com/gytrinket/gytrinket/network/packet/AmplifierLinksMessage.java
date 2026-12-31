package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.shield.type.AmplifierRenderer;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

import java.util.ArrayList;
import java.util.List;

public record AmplifierLinksMessage(int ownerId, List<Link> links) {
    public static final int MAX_TARGETS = 6;
    public static final int MAX_LINES = 4;
    public record Link(int targetId, int lines) {}

    public AmplifierLinksMessage {
        links = List.copyOf(links);
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeVarInt(ownerId);
        buf.writeCollection(links, (buffer, link) -> {
            buffer.writeVarInt(link.targetId());
            buffer.writeByte(link.lines());
        });
    }

    public static AmplifierLinksMessage read(FriendlyByteBuf buf) {
        int ownerId = buf.readVarInt();
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_TARGETS) throw new DecoderException("Invalid amplifier link count: " + count);
        List<Link> links = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int targetId = buf.readVarInt();
            int lines = buf.readUnsignedByte();
            if (lines < 1 || lines > MAX_LINES) throw new DecoderException("Invalid amplifier line count: " + lines);
            links.add(new Link(targetId, lines));
        }
        return new AmplifierLinksMessage(ownerId, links);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> AmplifierRenderer.update(this)));
        context.setPacketHandled(true);
    }
}
