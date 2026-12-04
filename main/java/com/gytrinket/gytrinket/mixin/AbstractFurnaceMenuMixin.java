package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.items.PortableTurretPackItem;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 允许在熔炉界面中通过 Shift+点击将受损的「便携炮台包装」快速移入烧炼输入槽。
 */
@Mixin(AbstractFurnaceMenu.class)
public abstract class AbstractFurnaceMenuMixin {

    @Inject(method = "canSmelt", at = @At("HEAD"), cancellable = true)
    private void gytrinket$allowDamagedPortableTurretPack(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (PortableTurretPackItem.canFurnaceRepair(stack)) {
            cir.setReturnValue(true);
        }
    }
}
