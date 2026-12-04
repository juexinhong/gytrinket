package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;

import com.gytrinket.gytrinket.core.level.ModLevelEventHandler;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Shadow protected int lastHurtByPlayerTime;

    @Shadow protected abstract boolean isAlwaysExperienceDropper();

    @Inject(method = "dropExperience", at = @At("TAIL"))
    private void gytrinket$shareEnvironmentalDeathExp(CallbackInfo callback) {
        LivingEntity entity = (LivingEntity) (Object) this;
        if (lastHurtByPlayerTime <= 0 && !isAlwaysExperienceDropper()
                && !(entity instanceof net.minecraft.world.entity.player.Player)) {
            ModLevelEventHandler.onDeathWithoutExperienceDrop(entity);
        }
    }

    @Inject(method = "playHurtSound", at = @At("HEAD"), cancellable = true)
    private void gytrinket$onPlayHurtSound(DamageSource source, CallbackInfo ci) {
        if (ModDamageTypes.hasNoHurtEffect(source)) {
            ci.cancel();
        }
    }
}

