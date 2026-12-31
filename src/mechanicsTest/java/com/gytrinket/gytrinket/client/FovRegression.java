package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.mixin.FovSpeedCacheMixin;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

import java.util.Set;
import java.util.List;

import static net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
import static net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE;

public final class FovRegression {
    // 无游戏启动器的回归环境中，直接执行同一份缓存读写逻辑并统计遍历次数。
    private static final class Cache extends FovSpeedCacheMixin {
        int scans;
        Set<AttributeModifier> modifiers = Set.of();

        void update(List<AttributeModifier> next) {
            modifiers = Set.copyOf(next);
            gytrinket$invalidateFovMultiplier(null);
        }

        @Override
        public Set<AttributeModifier> getModifiers() {
            scans++;
            return modifiers;
        }

        void checkStable(float expected) {
            int before = scans;
            for (int tick = 0; tick < 200; tick++) {
                check(expected, (float) gytrinket$fovMultiplier());
            }
            if (scans != before + 1) {
                throw new AssertionError("Expected one modifier scan in 200 ticks, got " + (scans - before));
            }
        }
    }

    public static void run() {
        Cache cache = new Cache();
        cache.checkStable(1.0F);
        var body = new AttributeModifier(ResourceLocation.parse("gytrinket:movement_speed"), 0.4, ADD_MULTIPLIED_TOTAL);
        var synced = roundTrip(body);
        for (int tick = 0; tick < 40; tick++) {
            List<AttributeModifier> modifiers = switch (tick % 3) {
                case 0 -> List.of();
                case 1 -> List.of(body);
                default -> List.of(synced);
            };
            cache.update(modifiers);
            double speed = modifiers.isEmpty() ? 0.1 : 0.14;
            float raw = ((float) speed / 0.1F + 1) / 2;
            check(1, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), speed, 0.1F, raw, raw, 1));
        }

        cache.update(List.of(synced));
        cache.checkStable(1.4F);
        check(1, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), 0.168, 0.1F, 1.34F, 1, 1));
        check(0.1F, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), 0.168, 0.1F, 1.34F, 0.1F, 1));
        check(1.1F, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), 0.168, 0.1F, 1.34F, 1.34F, 1));
        check(1, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), 0.168, 0, 1, 1, 1));
        check(1, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), 0.168, 0.1F, 1.34F, 1, 0));

        var sprint = new AttributeModifier(ResourceLocation.parse("minecraft:sprinting"), 0.3, ADD_MULTIPLIED_TOTAL);
        var penalty = new AttributeModifier(ResourceLocation.parse("gytrinket:attack_penalty_assault"), -0.6, ADD_MULTIPLIED_TOTAL);
        cache.update(List.of(synced, sprint));
        cache.update(List.of(synced, sprint, penalty));
        cache.checkStable(0.56F);
        double speed = 0.1 * 1.4 * 1.3 * 0.4;
        float raw = ((float) speed / 0.1F + 1) / 2;
        check(1.15F, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), speed, 0.1F, raw, raw, 1));
        check(1.075F, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), speed, 0.1F, raw, (float) ((1.0 + raw) / 2), 0.5));
        float bowFlying = raw * 1.1F * 0.85F;
        check(1.15F * 1.1F * 0.85F, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), speed, 0.1F, bowFlying, bowFlying, 1));
        var additive = new AttributeModifier(body.id(), 0.04, ADD_VALUE);
        cache.update(List.of(additive));
        cache.checkStable(1.0F);
        check(1.2F, FovHandler.correctFov(cache.gytrinket$fovMultiplier(), 0.14, 0.1F, 1.2F, 1.2F, 1));
    }

    private static AttributeModifier roundTrip(AttributeModifier modifier) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            AttributeModifier.STREAM_CODEC.encode(buffer, modifier);
            return AttributeModifier.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    private static void check(float expected, float actual) {
        if (!Float.isFinite(actual) || Math.abs(expected - actual) > 1.0E-6F) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
