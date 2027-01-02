package com.gytrinket.gytrinket;

import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.gytrinket.gytrinket.client.effect.particle.ShieldShardMeshRegression;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager;
import com.gytrinket.gytrinket.core.damage.ReflectDamageHandler;
import com.gytrinket.gytrinket.network.packet.ReflectShieldWavePacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

public final class VfxRegression {
    public static void main(String[] args) {
        ShieldShardMeshRegression.run();
        equal(0.3, ReflectDamageHandler.BASE_EXPLOSION_DAMAGE);
        equal(0, ReflectDamageHandler.DAMAGE_THRESHOLD);
        double growth = ReflectDamageHandler.computeLengthGrowthRatio(2.0, 2.0);
        equal(1.0, growth);
        equal(7.0 / 9.0, ReflectDamageHandler.computeReflectWidthMultiplier(growth));
        equal(0.07, ReflectDamageHandler.computeReflectVisualSizeScale(growth));

        equal(2.0, EnergyWaveVisualManager.waveWidth(40.0));
        var wave = ReflectShieldVisualManager.computeAnimation(0.3f, 24.0f, 0.07f);
        if (!(wave.mainLen() > wave.mainHW() && wave.mainAlpha() > 0.0f)) {
            throw new AssertionError("expected a visible, elongated reflect wave");
        }

        var packet = new ReflectShieldWavePacket(2.5, 64.5, -7.5, 0.6, 0.0, 0.8, 24.0, 0.07, 543, 1.0);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            packet.toBytes(buffer);
            if (!packet.equals(new ReflectShieldWavePacket(buffer)) || buffer.isReadable()) {
                throw new AssertionError("reflect shield visual packet round trip");
            }
        } finally {
            buffer.release();
        }
    }

    private static void equal(double expected, double actual) {
        if (Math.abs(expected - actual) > 1e-6) {
            throw new AssertionError(expected + " != " + actual);
        }
    }
}
