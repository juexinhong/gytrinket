package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.compat.TaczCombat;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerShoot", remap = false)
abstract class TaczClientShootMixin {
    @Shadow @Final private LocalPlayer player;

    @Redirect(method = "getCoolDown", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(JJ)J"))
    private long gytrinket$assaultCooldown(long remaining, long minimum, IGun gun, ItemStack stack, GunData data) {
        double multiplier = TaczCombat.assaultMultiplier(player);
        if (multiplier <= 1.0) {
            return Math.max(remaining, minimum);
        }
        var fireMode = gun.getFireMode(stack);
        long original = TaczCombat.Guns.triggerInterval(player, stack, fireMode, data);
        if (original < 0) {
            return Math.max(remaining, minimum);
        }
        long interval = TaczCombat.Guns.scaledTriggerInterval(original, multiplier, fireMode, data);
        return Math.max(remaining - original + interval, minimum);
    }

    @Redirect(method = "doShoot", at = @At(value = "INVOKE",
            target = "Lcom/tacz/guns/resource/pojo/data/gun/GunData;getBurstShootInterval()J"))
    private long gytrinket$assaultBurstInterval(GunData gunData) {
        return TaczCombat.scaledInterval(gunData.getBurstShootInterval(), TaczCombat.assaultMultiplier(player));
    }
}
