package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.shield.type.ShieldGroundRenderer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

import java.util.List;
import java.util.UUID;

/** Public ground effects on one entity. Pool sizes and cooldowns stay in the owner's HUD packet. */
public record ShieldDecalsMessage(UUID owner, int anchorId, List<Visual> visuals) {
    public record Visual(String itemId, boolean aura, int stacks, float progress,
                         float auraRadius, float siphonRadius, float amplifierRadius) {
        public static Visual from(SyncShieldMessage.ItemShieldState state) {
            return new Visual(state.itemId, state.auraDamaging, state.siphonStacks, (float) state.amplificationProgress,
                    (float) state.auraRadius, (float) state.siphonRadius, (float) state.amplificationRadius);
        }

        public SyncShieldMessage.ItemShieldState asItemState() {
            var state = new SyncShieldMessage.ItemShieldState(itemId, aura, stacks, progress);
            state.auraRadius = auraRadius;
            state.siphonRadius = siphonRadius;
            state.amplificationRadius = amplifierRadius;
            return state;
        }
    }

    public void toBytes(FriendlyByteBuf buf) {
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

    public static ShieldDecalsMessage read(FriendlyByteBuf buf) {
        return new ShieldDecalsMessage(buf.readUUID(), buf.readVarInt(), buf.readList(b ->
                new Visual(b.readUtf(), b.readBoolean(), b.readVarInt(), b.readFloat(),
                        b.readFloat(), b.readFloat(), b.readFloat())));
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ShieldGroundRenderer.update(this)));
        context.setPacketHandled(true);
    }
}
