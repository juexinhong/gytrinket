package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.damage_last.LastDamageManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Player.class)
public class PlayerMixin {
    @Redirect(method = "actuallyHurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;setHealth(F)V"))
    private void gytrinket$recordHealthDamage(Player player, float health, DamageSource source, float amount) {
        float previousHealth = player.getHealth();
        player.setHealth(health);
        if (player instanceof ServerPlayer serverPlayer) {
            LastDamageManager.onHealthDamageApplied(serverPlayer, source, previousHealth - player.getHealth());
        }
    }
}
