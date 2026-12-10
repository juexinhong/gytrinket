package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;

import com.gytrinket.gytrinket.core.level.ModLevelEventHandler;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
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

    @Redirect(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/LivingEntity;invulnerableTime:I",
                    opcode = Opcodes.GETFIELD))
    private int gytrinket$ignoreCooldownForGlaucus(LivingEntity target, DamageSource source, float amount) {
        return ModDamageTypes.is(source, ModDamageTypes.GLAUCUS_AOE_DAMAGE)
                || ModDamageTypes.is(source, ModDamageTypes.GLAUCUS_DART_DAMAGE)
                ? 0 : target.invulnerableTime;
    }

    @Inject(method = "playHurtSound", at = @At("HEAD"), cancellable = true)
    private void gytrinket$onPlayHurtSound(DamageSource source, CallbackInfo ci) {
        if (ModDamageTypes.hasNoHurtEffect(source)) {
            ci.cancel();
        }
    }
}

