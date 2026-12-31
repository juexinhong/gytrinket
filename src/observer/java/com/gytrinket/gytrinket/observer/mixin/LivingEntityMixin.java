package com.gytrinket.gytrinket.observer.mixin;

import com.gytrinket.gytrinket.observer.damage.DamageProbe;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 受击链的两个关键事实只有字节码层面拿得到：
 * <ul>
 *   <li>{@code hurt()} 被调用时的“进入状态”（血量、无敌帧、lastHurt、护甲、模式……）；</li>
 *   <li>{@code hurt()} 的返回值——原版大量伪无敌表现为「返回 false 但什么都没发生」。</li>
 * </ul>
 * {@code setHealth} 则用来抓“掉血后又被补回去”（伪无敌最典型的组合）。
 * <p>
 * 这里不判断任何逻辑，只取状态/返回值交给 {@link DamageProbe}，
 * 所以即使别的模组改了这些方法，最多是钩子失效（会有 {@code require = 0} 兜底 + status 自检），
 * 不会因为我们强行改流程而崩游戏。
 */
@Mixin(value = LivingEntity.class)
public abstract class LivingEntityMixin {

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"), require = 0)
    private void observer$hurtEnter(DamageSource source, float amount,
                                    CallbackInfoReturnable<Boolean> callback) {
        DamageProbe.hurtEnter((LivingEntity) (Object) this, source, amount, "LivingEntity.hurt");
    }

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("RETURN"), require = 0)
    private void observer$hurtExit(DamageSource source, float amount,
                                   CallbackInfoReturnable<Boolean> callback) {
        DamageProbe.hurtExit((LivingEntity) (Object) this, callback.getReturnValueZ());
    }

    @Inject(method = "setHealth(F)V", at = @At("HEAD"), require = 0)
    private void observer$setHealth(float health, CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        DamageProbe.onSetHealth(self, self.getHealth(), health);
    }
}
