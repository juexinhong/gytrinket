package com.gytrinket.portableturret.mixin;

import com.gytrinket.portableturret.TurretKillAttribution;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class TurretExecutionMixin implements TurretKillAttribution.KillCredit {

    @Shadow protected boolean dead;
    @Shadow protected Player lastHurtByPlayer;
    @Shadow protected int lastHurtByPlayerTime;

    @Unique private boolean portableTurret$executed;

    // 图腾判定通过后再换源，覆盖自行实现 die（不调用 super）的实体。
    @ModifyArg(method = "hurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;die(Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private DamageSource portableTurret$attributeLethalHit(DamageSource source) {
        return TurretKillAttribution.deathSource((LivingEntity) (Object) this, source);
    }

    // 部分 Boss 在自己的扣血逻辑中直接调用 die。已换源的伤害在这里原样通过。
    @ModifyVariable(method = "die", at = @At("HEAD"), argsOnly = true)
    private DamageSource portableTurret$attributeDirectDeath(DamageSource source) {
        return TurretKillAttribution.deathSource((LivingEntity) (Object) this, source);
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void portableTurret$skipDuplicateExecution(DamageSource source, CallbackInfo ci) {
        // 部分 Boss 在受伤回调内已 die，外层 hurt 随后还会调用一次。
        // NeoForge 在检查 dead 之前就发死亡事件，必须在这里拦住重复计数。
        if (dead && portableTurret$executed) {
            ci.cancel();
        } else {
            portableTurret$executed = false;
        }
    }

    @Override
    public void portableTurret$creditExecution(Player owner) {
        lastHurtByPlayer = owner;
        lastHurtByPlayerTime = 100; // 与 LivingEntity.hurt 的玩家命中窗口一致
        portableTurret$executed = true;
    }
}
