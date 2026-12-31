package com.gytrinket.gytrinket.network.packet;

import com.gytrinket.gytrinket.client.effect.particle.ShieldParticleRenderManager;
import com.gytrinket.gytrinket.client.effect.particle.ShieldParticleTimerManager;
import com.gytrinket.gytrinket.config.ClientConfig;
import com.gytrinket.gytrinket.core.shield.ShieldRingLayout;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record ShieldRingMessage(int entityId, double originHeight, Vec3 direction, int burstId,
                                boolean inward, boolean stagger) {
    public void toBytes(FriendlyByteBuf buffer) {
        buffer.writeVarInt(entityId);
        buffer.writeDouble(originHeight);
        buffer.writeDouble(direction.x);
        buffer.writeDouble(direction.y);
        buffer.writeDouble(direction.z);
        buffer.writeVarInt(burstId);
        buffer.writeBoolean(inward);
        buffer.writeBoolean(stagger);
    }

    public static ShieldRingMessage read(FriendlyByteBuf buffer) {
        int entity = buffer.readVarInt();
        double height = buffer.readDouble();
        var direction = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        return new ShieldRingMessage(entity, height, direction, buffer.readVarInt(),
                buffer.readBoolean(), buffer.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::spawn));
        }
        context.setPacketHandled(true);
    }

    private void spawn() {
        if (burstId == 0 && (!ClientConfig.isLoaded() || !ClientConfig.SHIELD_IDLE_PARTICLE_ENABLED.get())) return;
        ShieldRingLayout.visit(direction, inward, stagger, (point, delay) -> {
            if (delay > 0) {
                ShieldParticleTimerManager.getInstance().addPendingParticle(entityId, 0, originHeight, 0,
                        point.x, point.y, point.z, point.x, point.y, point.z, delay, burstId, direction);
            } else {
                ShieldParticleRenderManager.getInstance().addParticle(entityId, 0, originHeight, 0,
                        point.x, point.y, point.z, point.x, point.y, point.z, burstId, 0, direction);
            }
        });
    }
}
