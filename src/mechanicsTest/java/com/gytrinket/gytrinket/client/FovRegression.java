package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.mixin.FovSpeedCacheMixin;
import com.gytrinket.gytrinket.core.modifier.player.movement.MovementSpeedManager;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;

import java.util.Set;
import java.util.UUID;

import static net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL;

public final class FovRegression {
    private static final String SYNCED = "Unknown synced attribute modifier";

    // 无游戏启动器的回归环境中，直接执行同一份缓存读写逻辑并统计遍历次数。
    private static final class Cache extends FovSpeedCacheMixin {
        int scans;
        final AttributeInstance speed = new AttributeInstance(new RangedAttribute("speed", 0.1, 0, 1024),
                ignored -> gytrinket$invalidateFovMultiplier(null));

        @Override
        public Set<AttributeModifier> getModifiers(AttributeModifier.Operation operation) {
            scans++;
            return speed.getModifiers(operation);
        }

        float correct(float walkingSpeed, float raw, float current, double scale) {
            return FovHandler.correctFov(gytrinket$fovMultiplier(), speed.getValue(), walkingSpeed, raw, current, scale);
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
        AttributeInstance speed = cache.speed;
        UUID body = MovementSpeedManager.MODIFIER_UUID;
        for (int tick = 0; tick < 40; tick++) {
            // 装卸、单机直接传递和网络同步均应得到相同的静止视野。
            if (tick % 3 != 0) {
                String name = tick % 3 == 1 ? "gytrinket:movement_speed" : SYNCED;
                speed.addTransientModifier(new AttributeModifier(body, name, 0.4, MULTIPLY_TOTAL));
            }
            float raw = ((float) speed.getValue() / 0.1F + 1) / 2;
            check(1, cache.correct(0.1F, raw, raw, 1));
            speed.removeModifier(body);
        }

        speed.addTransientModifier(new AttributeModifier(body, SYNCED, 0.4, MULTIPLY_TOTAL));
        cache.checkStable(1.4F);
        // 整合包已固定视野或接管瞄准时，外部速度波动不能再写回镜头。
        speed.setBaseValue(0.12);
        check(1, cache.correct(0.1F, 1.34F, 1, 1));
        check(0.1F, cache.correct(0.1F, 1.34F, 0.1F, 1));
        check(1.1F, cache.correct(0.1F, 1.34F, 1.34F, 1));
        check(1, cache.correct(0, 1, 1, 1));
        check(1, cache.correct(0.1F, 1.34F, 1, 0));

        speed.setBaseValue(0.1);
        speed.addTransientModifier(new AttributeModifier(new UUID(0, 1), SYNCED, 0.3, MULTIPLY_TOTAL));
        speed.addTransientModifier(new AttributeModifier(UUID.fromString("a1b2c3d4-e5f6-7890-abcd-ef0123456780"),
                SYNCED, -0.6, MULTIPLY_TOTAL));
        cache.checkStable(0.56F);
        float raw = ((float) speed.getValue() / 0.1F + 1) / 2;
        check(1.15F, cache.correct(0.1F, raw, raw, 1));
        check(1.075F, cache.correct(0.1F, raw, (float) ((1.0 + raw) / 2), 0.5));
        float bowFlying = raw * 1.1F * 0.85F;
        check(1.15F * 1.1F * 0.85F, cache.correct(0.1F, bowFlying, bowFlying, 1));
        check(0.0728F, (float) speed.getValue());
        speed.removeModifiers();
        cache.checkStable(1.0F);
    }

    private static void check(float expected, float actual) {
        if (!Float.isFinite(actual) || Math.abs(expected - actual) > 1.0E-6F) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
