package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.compat.TaczCombat;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "com.tacz.guns.item.ModernKineticGunScriptAPI", remap = false)
abstract class TaczScriptShootMixin {
    @Shadow private LivingEntity shooter;

    @ModifyArg(method = "shootOnce", at = @At(value = "INVOKE",
            target = "Lcom/tacz/guns/util/CycleTaskHelper;addCycleTask(Ljava/util/function/BooleanSupplier;JI)V"), index = 1)
    private long gytrinket$assaultBurstInterval(long period) {
        // 单次击发使用 TaCZ 的 1ms 循环占位值。
        return period > 1 ? TaczCombat.scaledInterval(period, TaczCombat.assaultMultiplier(shooter)) : period;
    }
}
