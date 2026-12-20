package com.gytrinket.gytrinket.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 同一刻发出的攻击波。保留世界坐标精度，单位方向每轴只需两个字节。 */
public class SwarmWaveBatchMessage {
    public record Wave(Vec3 origin, Vec3 direction) {}

    public static final int MAX_WAVES = 256;

    private final List<Wave> waves;

    public SwarmWaveBatchMessage(List<Wave> waves) {
        if (waves.isEmpty() || waves.size() > MAX_WAVES) throw new IllegalArgumentException("Invalid wave count");
        this.waves = List.copyOf(waves);
    }

    public SwarmWaveBatchMessage(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 1 || count > MAX_WAVES) throw new IllegalArgumentException("Invalid wave count");
        List<Wave> decoded = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Vec3 origin = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3 direction = new Vec3(buf.readShort(), buf.readShort(), buf.readShort()).normalize();
            decoded.add(new Wave(origin, direction));
        }
        this.waves = List.copyOf(decoded);
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeVarInt(waves.size());
        for (Wave wave : waves) {
            buf.writeDouble(wave.origin().x);
            buf.writeDouble(wave.origin().y);
            buf.writeDouble(wave.origin().z);
            buf.writeShort((int) Math.round(wave.direction().x * Short.MAX_VALUE));
            buf.writeShort((int) Math.round(wave.direction().y * Short.MAX_VALUE));
            buf.writeShort((int) Math.round(wave.direction().z * Short.MAX_VALUE));
        }
    }

    public List<Wave> waves() {
        return waves;
    }

    public void handle(Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                for (Wave wave : waves) {
                    com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager.addSwarmWave(
                            wave.origin(), wave.direction());
                }
            });
        });
        context.setPacketHandled(true);
    }
}
