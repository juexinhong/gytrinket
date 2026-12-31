package com.gytrinket.gytrinket.observer.damage;

import com.gytrinket.gytrinket.observer.ObserverMod;
// Inline the bounds so Observer also runs with older main jars lacking MessageValidation.
import static com.gytrinket.shared.network.MessageValidation.DAMAGE_CHAIN_MAX;
import static com.gytrinket.shared.network.MessageValidation.DAMAGE_CHAIN_MIN;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public record DamageChainPayload(int count) {
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ObserverMod.MODID, "damage_chain"),
            () -> PROTOCOL, DamageChainPayload::acceptsVersion, DamageChainPayload::acceptsVersion);

    private static boolean acceptsVersion(String version) {
        return PROTOCOL.equals(version) || NetworkRegistry.ABSENT.equals(version)
                || NetworkRegistry.ACCEPTVANILLA.equals(version);
    }

    public static void register() {
        CHANNEL.messageBuilder(DamageChainPayload.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder((packet, buffer) -> buffer.writeVarInt(packet.count()))
                .decoder(buffer -> new DamageChainPayload(buffer.readVarInt()))
                .consumerMainThread((packet, context) -> {
                    ServerPlayer player = context.get().getSender();
                    if (player != null) {
                        DamageChainRecorder.printToPlayer(player, Math.max(DAMAGE_CHAIN_MIN, Math.min(DAMAGE_CHAIN_MAX, packet.count())));
                    }
                }).add();
    }

    public static boolean request(net.minecraft.network.Connection connection, int count) {
        if (!CHANNEL.isRemotePresent(connection)) {
            return false;
        }
        CHANNEL.sendToServer(new DamageChainPayload(count));
        return true;
    }
}
