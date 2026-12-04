package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 护盾破裂：一次破裂只发一个包，碎片由客户端在本地铺满整层球面。
 * <p>
 * 为什么不像受击粒子那样一颗一个包：破裂的 40 多颗碎片是锚定在世界坐标上的
 * （碎掉就不会再跟着人跑），逐颗发包会因为延迟把壳面拆散、错位；
 * 而壳体分布是纯几何的，客户端用同一个种子能铺出完全一样的碎片。
 *
 * @param entityId 护盾主体的实体 id（碎片锚定位置已由服务端算好，仅用于批次让位）
 * @param x        护盾球心世界坐标
 * @param dirX     冲击方向（球心 → 受击点，未归一化也行；全 0 = 没有方向）
 * @param burstId  本次破裂的编号（比它旧的受击粒子全部作废）
 * @param seed     整簇碎片分布的随机种子
 */
public record ShieldBreakBurstPacket(
    int entityId,
    double x, double y, double z,
    double dirX, double dirY, double dirZ,
    int burstId,
    int seed
) implements CustomPacketPayload {

    public static final Type<ShieldBreakBurstPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath("gytrinket", "shield_break_burst"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShieldBreakBurstPacket> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ShieldBreakBurstPacket decode(RegistryFriendlyByteBuf buf) {
            return new ShieldBreakBurstPacket(
                buf.readInt(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readVarInt(),
                buf.readInt()
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, ShieldBreakBurstPacket msg) {
            buf.writeInt(msg.entityId);
            buf.writeDouble(msg.x);
            buf.writeDouble(msg.y);
            buf.writeDouble(msg.z);
            buf.writeDouble(msg.dirX);
            buf.writeDouble(msg.dirY);
            buf.writeDouble(msg.dirZ);
            buf.writeVarInt(msg.burstId);
            buf.writeInt(msg.seed);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(ShieldBreakBurstPacket payload, IPayloadContext context) {
        context.enqueueWork(() -> com.gytrinket.gytrinket.client.effect.particle.ShieldParticleRenderManager
            .getInstance()
            .spawnBreakBurst(payload.entityId, payload.x, payload.y, payload.z,
                payload.dirX, payload.dirY, payload.dirZ, payload.burstId, payload.seed));
    }
}
