package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.damage.ExecuteDamageHandler;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.level.ModLevelEventHandler;
import com.gytrinket.shared.combat.ExecuteDamage;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin implements ExecuteDamage.KillCredit {

    @Shadow protected boolean dead;
    @Shadow protected Player lastHurtByPlayer;
    @Shadow protected int lastHurtByPlayerTime;

    @Shadow protected abstract boolean isAlwaysExperienceDropper();

    @Unique private boolean gytrinket$executed;

    // 图腾判定通过后再换源，覆盖自行实现 die（不调用 super）的实体。
    @ModifyArg(method = "hurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;die(Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private DamageSource gytrinket$attributeLethalHit(DamageSource source) {
        return ExecuteDamageHandler.deathSource((LivingEntity) (Object) this, source);
    }

    // 部分 Boss 在自己的扣血逻辑中直接调用 die。已换源的伤害在这里原样通过。
    @ModifyVariable(method = "die", at = @At("HEAD"), argsOnly = true)
    private DamageSource gytrinket$attributeDirectDeath(DamageSource source) {
        return ExecuteDamageHandler.deathSource((LivingEntity) (Object) this, source);
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void gytrinket$skipDuplicateExecution(DamageSource source, CallbackInfo ci) {
        // 例如堕落圣骑在 LivingHurtEvent 内已 die，外层 hurt 随后还会调用一次。
        // Forge 在检查 dead 之前就发死亡事件，必须在这里拦住重复计数。
        if (dead && gytrinket$executed) {
            ci.cancel();
        } else {
            gytrinket$executed = false;
        }
    }

    @Override
    public void gytrinket$creditExecution(Player owner) {
        lastHurtByPlayer = owner;
        lastHurtByPlayerTime = 100; // 与 LivingEntity.hurt 的玩家命中窗口一致
        gytrinket$executed = true;
    }

    @Inject(method = "dropExperience", at = @At("TAIL"))
    private void gytrinket$shareEnvironmentalDeathExp(CallbackInfo callback) {
        LivingEntity entity = (LivingEntity) (Object) this;
        if (lastHurtByPlayerTime <= 0 && !isAlwaysExperienceDropper()
                && !(entity instanceof Player)) {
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

