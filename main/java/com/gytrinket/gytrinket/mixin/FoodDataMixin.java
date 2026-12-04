package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.modifier.player.health.PlayerHealthManager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 让原版饥饿/饱和回血判定使用生命锁定后的当前生命软上限。
 * <p>
 * 原版 {@link FoodData#tick(Player)} 用 {@link Player#isHurt()}（当前生命 &lt; 最大生命）
 * 决定是否消耗饱和/饥饿回血。生命锁定只压低当前生命软上限、最大生命本身不变，
 * 因此满到锁定上限时原版仍会继续消耗饥饿/饱和尝试回血，随后才被 {@code LivingHealEvent} 限制。
 * <p>
 * 这里把两处回血判定改为“当前生命 &lt; 锁定后软上限”，
 * 到锁定上限即视为已满，不再消耗饱和/饥饿；低于上限时仍走原版回血与消耗逻辑。
 */
@Mixin(FoodData.class)
public class FoodDataMixin {

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;isHurt()Z")
    )
    private boolean gytrinket$isHurtForLockedHealth(Player player) {
        return player.isHurt() && player.getHealth() < PlayerHealthManager.getPlayerHealthCap(player);
    }
}
