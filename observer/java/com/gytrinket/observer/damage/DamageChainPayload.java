package com.gytrinket.observer.damage;

import com.gytrinket.observer.ObserverMod;
// Inline the bounds so Observer also runs with older main jars lacking MessageValidation.
import static com.gytrinket.shared.network.MessageValidation.DAMAGE_CHAIN_MAX;
import static com.gytrinket.shared.network.MessageValidation.DAMAGE_CHAIN_MIN;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 客户端按 I 键时发给服务端的「请把最近伤害链打到我的聊天栏」请求。
 * <p>
 * 走自定义 payload 而不走命令，是为了不需要 OP / 作弊权限：
 * 单人存档不开作弊、或者服务器不给 OP，都能用。
 */
public record DamageChainPayload(int count) implements CustomPacketPayload {

    public static final Type<DamageChainPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ObserverMod.MODID, "damage_chain"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DamageChainPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, DamageChainPayload::count,
                    DamageChainPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                int count = Math.max(DAMAGE_CHAIN_MIN, Math.min(DAMAGE_CHAIN_MAX, payload.count()));
                context.enqueueWork(() -> DamageChainRecorder.printToPlayer(player, count));
            }
        });
    }
}
