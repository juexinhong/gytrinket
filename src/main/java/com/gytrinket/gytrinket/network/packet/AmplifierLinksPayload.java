package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.shield.type.AmplifierRenderer;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

public record AmplifierLinksPayload(int ownerId, List<Link> links) implements CustomPacketPayload {
    public static final int MAX_TARGETS = 6;
    public static final int MAX_LINES = 4;
    public record Link(int targetId, int lines) {}

    public static final Type<AmplifierLinksPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("gytrinket", "amplifier_links"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AmplifierLinksPayload> STREAM_CODEC =
            StreamCodec.ofMember(AmplifierLinksPayload::write, AmplifierLinksPayload::read);

    public AmplifierLinksPayload {
        links = List.copyOf(links);
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(ownerId);
        buf.writeCollection(links, (buffer, link) -> {
            buffer.writeVarInt(link.targetId());
            buffer.writeByte(link.lines());
        });
    }

    private static AmplifierLinksPayload read(RegistryFriendlyByteBuf buf) {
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
        return new AmplifierLinksPayload(ownerId, links);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AmplifierLinksPayload msg, IPayloadContext context) {
        context.enqueueWork(() -> AmplifierRenderer.update(msg));
    }
}
