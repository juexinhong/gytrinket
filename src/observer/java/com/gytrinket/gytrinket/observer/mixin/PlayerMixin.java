package com.gytrinket.gytrinket.observer.mixin;

import com.gytrinket.gytrinket.observer.damage.DamageProbe;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 玩家受击的真正入口是 {@link Player#hurt}，它比 {@code LivingEntity.hurt} 多几道门：
 * {@code abilities.invulnerable}、难度缩放、{@code amount == 0} 直接返回。
 * 每条链从这一层开始记，才能看到“连 LivingEntity.hurt 都没进”的情况。
 */
@Mixin(value = Player.class)
public abstract class PlayerMixin {

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"), require = 0)
    private void observer$hurtEnter(DamageSource source, float amount,
                                    CallbackInfoReturnable<Boolean> callback) {
        DamageProbe.hurtEnter((Player) (Object) this, source, amount, "Player.hurt");
    }

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("RETURN"), require = 0)
    private void observer$hurtExit(DamageSource source, float amount,
                                   CallbackInfoReturnable<Boolean> callback) {
        DamageProbe.hurtExit((Player) (Object) this, callback.getReturnValueZ());
    }
}
