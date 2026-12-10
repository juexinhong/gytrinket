package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.compat.TaczCombat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
abstract class TaczBulletMixin implements TaczCombat.DamageAccess {
    @Shadow private float explosionDamage;
    @Unique private float gytrinket$assaultDamageMultiplier = 1.0F;

    @Override
    public void gytrinket$scaleGunDamage(float multiplier) {
        gytrinket$assaultDamageMultiplier *= multiplier;
        explosionDamage *= multiplier;
    }

    @Inject(method = "getDamage", at = @At("RETURN"), cancellable = true)
    private void gytrinket$applyAssaultDamage(CallbackInfoReturnable<Float> cir) {
        if (gytrinket$assaultDamageMultiplier > 1.0F) {
            cir.setReturnValue(cir.getReturnValueF() * gytrinket$assaultDamageMultiplier);
        }
    }
}
