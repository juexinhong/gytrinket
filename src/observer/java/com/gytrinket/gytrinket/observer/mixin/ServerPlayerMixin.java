package com.gytrinket.gytrinket.observer.mixin;

import com.gytrinket.gytrinket.observer.damage.DamageProbe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 服务端玩家的最外层入口。{@code ServerPlayer.hurt} 比 {@code Player.hurt} 还多三道门，
 * 而且**都不会触发任何事件**：
 * <ul>
 *   <li>{@code spawnInvulnerableTime > 0}：登录/重生后原版给 60 tick 的出生保护，
 *       被模组刷高或反复重置就是“怎么打都不掉血”的伪无敌；</li>
 *   <li>PvP/友伤判定（{@code canHarmPlayer}）；</li>
 *   <li>专用服 + 允许 PvP 时的摔落伤害特判。</li>
 * </ul>
 * 从这一层开始记，才能看到“连 Player.hurt 都没进”的受击。
 */
@Mixin(value = ServerPlayer.class)
public abstract class ServerPlayerMixin {

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"), require = 0)
    private void observer$hurtEnter(DamageSource source, float amount,
                                    CallbackInfoReturnable<Boolean> callback) {
        DamageProbe.hurtEnter((ServerPlayer) (Object) this, source, amount, "ServerPlayer.hurt");
    }

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("RETURN"), require = 0)
    private void observer$hurtExit(DamageSource source, float amount,
                                   CallbackInfoReturnable<Boolean> callback) {
        DamageProbe.hurtExit((ServerPlayer) (Object) this, callback.getReturnValueZ());
    }
}
