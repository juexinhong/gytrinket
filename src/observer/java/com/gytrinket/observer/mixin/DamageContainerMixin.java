package com.gytrinket.observer.mixin;

import com.gytrinket.observer.damage.DamageProbe;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code PostAttackInvulnerabilityTicks} 决定这次挨打之后有多久“无敌帧”。
 * 原版是 20；如果有模组把它调到几百/几千（或者反复重置），
 * 表现就是「每一下都打不动」的伪无敌 —— 这里把改写它的调用栈记下来。
 */
@Mixin(value = DamageContainer.class, remap = false)
public abstract class DamageContainerMixin {

    @Inject(method = "setPostAttackInvulnerabilityTicks", at = @At("HEAD"), require = 0)
    private void observer$onSetInvulnerabilityTicks(int ticks, CallbackInfo callback) {
        DamageProbe.onInvulnerabilityTicksSet((DamageContainer) (Object) this, ticks);
    }
}
