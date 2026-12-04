package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 护盾破裂：一次破裂只发一个包，碎片由客户端在本地铺满整层球面。
 * <p>
 * 为什么不像受击粒子那样一颗一个包：破裂的碎片是锚定在世界坐标上的
 * （碎掉就不会再跟着人跑），逐颗发包会因为延迟把壳面拆散、错位；
 * 而壳体分布是纯几何的，客户端用同一个种子能铺出完全一样的碎片。
 * <p>
 * 字段：{@code entityId} 护盾主体的实体 id（碎片锚定位置已由服务端算好，仅用于批次让位）、
 * {@code x/y/z} 护盾球心世界坐标、{@code dirX/Y/Z} 冲击方向（球心 → 受击点，未归一化也行；全 0 = 没有方向）、
 * {@code burstId} 本次破裂的编号（比它旧的受击粒子全部作废）、{@code seed} 整簇碎片分布的随机种子。
 */
public class ShieldBreakBurstPacket {

    private final int entityId;
    private final double x, y, z;
    private final double dirX, dirY, dirZ;
    private final int burstId;
    private final int seed;

    public ShieldBreakBurstPacket(int entityId,
                                  double x, double y, double z,
                                  double dirX, double dirY, double dirZ,
                                  int burstId, int seed) {
        this.entityId = entityId;
        this.x = x;
        this.y = y;
        this.z = z;
        this.dirX = dirX;
        this.dirY = dirY;
        this.dirZ = dirZ;
        this.burstId = burstId;
        this.seed = seed;
    }

    public ShieldBreakBurstPacket(FriendlyByteBuf buf) {
        this.entityId = buf.readInt();
        this.x = buf.readDouble();
        this.y = buf.readDouble();
        this.z = buf.readDouble();
        this.dirX = buf.readDouble();
        this.dirY = buf.readDouble();
        this.dirZ = buf.readDouble();
        this.burstId = buf.readVarInt();
        this.seed = buf.readInt();
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeDouble(dirX);
        buf.writeDouble(dirY);
        buf.writeDouble(dirZ);
        buf.writeVarInt(burstId);
        buf.writeInt(seed);
    }

    public void handle(Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.gytrinket.gytrinket.client.effect.particle.ShieldParticleRenderManager.getInstance()
                    .spawnBreakBurst(entityId, x, y, z, dirX, dirY, dirZ, burstId, seed));
        });
        context.setPacketHandled(true);
    }
}
