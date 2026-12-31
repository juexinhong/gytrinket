package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.client.FovHandler;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

@Mixin(AttributeInstance.class)
public abstract class FovSpeedCacheMixin implements FovHandler.SpeedCache {
    // 0 表示未计算，1 表示无需补偿。只在视野事件读取移速时才遍历修饰符。
    @Unique private double gytrinket$cachedFovMultiplier;

    @Shadow public abstract Set<AttributeModifier> getModifiers(AttributeModifier.Operation operation);

    @Inject(method = "setDirty", at = @At("HEAD"))
    protected void gytrinket$invalidateFovMultiplier(CallbackInfo ci) {
        gytrinket$cachedFovMultiplier = 0.0;
    }

    @Override
    public double gytrinket$fovMultiplier() {
        if (gytrinket$cachedFovMultiplier == 0.0) {
            gytrinket$cachedFovMultiplier = FovHandler.calculateMultiplier(
                    getModifiers(AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
        return gytrinket$cachedFovMultiplier;
    }
}
