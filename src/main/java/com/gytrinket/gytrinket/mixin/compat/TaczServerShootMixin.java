package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.compat.TaczCombat;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.shooter.ShooterDataHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityShoot", remap = false)
abstract class TaczServerShootMixin {
    @Shadow @Final private LivingEntity shooter;
    @Shadow @Final private ShooterDataHolder data;

    @Inject(method = "getShootCoolDown(J)J", at = @At("HEAD"), cancellable = true)
    private void gytrinket$assaultCooldown(long timestamp, CallbackInfoReturnable<Long> cir) {
        double multiplier = TaczCombat.assaultMultiplier(shooter);
        if (multiplier <= 1.0 || data.currentGunItem == null) {
            return;
        }
        ItemStack stack = data.currentGunItem.get();
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return;
        }
        TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).ifPresent(index -> {
            var fireMode = gun.getFireMode(stack);
            long original = TaczCombat.Guns.triggerInterval(shooter, stack, fireMode, index.getGunData());
            if (original >= 0) {
                long interval = TaczCombat.Guns.scaledTriggerInterval(original, multiplier, fireMode, index.getGunData());
                // 保留 TaCZ 用来平衡网络延迟的 5ms 窗口。
                cir.setReturnValue(Math.max(0L, interval - (timestamp - data.shootTimestamp) - 5L));
            }
        });
    }
}
