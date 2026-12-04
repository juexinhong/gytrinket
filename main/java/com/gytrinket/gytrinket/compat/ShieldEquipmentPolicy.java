package com.gytrinket.gytrinket.compat;

import com.gytrinket.gytrinket.config.Config;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** Optional pack rule. Shield identity follows data definitions, including custom items. */
public final class ShieldEquipmentPolicy {
    public static final String SHIELD_SLOT = "shield";

    private ShieldEquipmentPolicy() {}

    public static boolean isShieldItem(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && !Config.getItemShieldTypes(BuiltInRegistries.ITEM.getKey(stack.getItem())).isEmpty();
    }

    /** Without Curios, retain the original core equipment behavior. */
    public static boolean isShieldSlotOnly() {
        return CuriosCompat.isCuriosLoaded() && Config.CURIOS_SHIELD_SLOT_ONLY.get();
    }

    public static boolean canPlaceInCore(ItemStack stack) {
        return !isShieldSlotOnly() || !isShieldItem(stack);
    }

    public static boolean isValidShieldStack(ItemStack stack) {
        return isShieldItem(stack) && (!isShieldSlotOnly() || stack.getCount() == 1);
    }

    public static boolean isEffectiveCurio(ItemStack stack, String identifier, int index) {
        return !isShieldSlotOnly() || !isShieldItem(stack)
                || (SHIELD_SLOT.equals(identifier) && index == 0 && stack.getCount() == 1);
    }
}
