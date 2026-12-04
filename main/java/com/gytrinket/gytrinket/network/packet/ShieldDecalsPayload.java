package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.shield.type.ShieldGroundRenderer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.UUID;

/** Public ground effects on one entity. Pool sizes and cooldowns stay in the owner's HUD packet. */
public record ShieldDecalsPayload(UUID owner, int anchorId, List<Visual> visuals) implements CustomPacketPayload {
    public record Visual(String itemId, boolean aura, int stacks, float progress,
                         float auraRadius, float siphonRadius, float amplifierRadius) {
        public static Visual from(SyncShieldPayload.ItemShieldState state) {
            return new Visual(state.itemId, state.auraDamaging, state.siphonStacks, (float) state.amplificationProgress,
                    (float) state.auraRadius, (float) state.siphonRadius, (float) state.amplificationRadius);
        }

        public SyncShieldPayload.ItemShieldState asItemState() {
            var state = new SyncShieldPayload.ItemShieldState(itemId, aura, stacks, progress);
            state.auraRadius = auraRadius;
            state.siphonRadius = siphonRadius;
            state.amplificationRadius = amplifierRadius;
            return state;
        }
    }

    public static final Type<ShieldDecalsPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("gytrinket", "shield_decals"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShieldDecalsPayload> STREAM_CODEC =
            StreamCodec.ofMember(ShieldDecalsPayload::write, ShieldDecalsPayload::read);

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeUUID(owner);
        buf.writeVarInt(anchorId);
        buf.writeCollection(visuals, (b, v) -> {
            b.writeUtf(v.itemId);
            b.writeBoolean(v.aura);
            b.writeVarInt(v.stacks);
            b.writeFloat(v.progress);
            b.writeFloat(v.auraRadius);
            b.writeFloat(v.siphonRadius);
            b.writeFloat(v.amplifierRadius);
        });
    }

    private static ShieldDecalsPayload read(RegistryFriendlyByteBuf buf) {
        return new ShieldDecalsPayload(buf.readUUID(), buf.readVarInt(), buf.readList(b ->
                new Visual(b.readUtf(), b.readBoolean(), b.readVarInt(), b.readFloat(),
                        b.readFloat(), b.readFloat(), b.readFloat())));
    }

    @Override
    public Type<ShieldDecalsPayload> type() { return TYPE; }

    public static void handle(ShieldDecalsPayload msg, IPayloadContext context) {
        context.enqueueWork(() -> ShieldGroundRenderer.update(msg));
    }
}
