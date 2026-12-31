package com.gy_mod.gy_trinket.observer.mixin;

import com.gy_mod.gy_trinket.observer.damage.DamageProbe;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityMixin {
    @Inject(method = "isInvulnerableTo", at = @At("RETURN"))
    private void observer$invulnerability(DamageSource source, CallbackInfoReturnable<Boolean> callback) {
        if ((Object) this instanceof LivingEntity living) {
            DamageProbe.onInvulnerabilityCheck(living, callback.getReturnValueZ());
        }
    }
}
