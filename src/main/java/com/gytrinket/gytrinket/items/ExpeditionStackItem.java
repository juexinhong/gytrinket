package com.gytrinket.gytrinket.items;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Preserves the recipe and starter stack limit on Forge versions that use item NBT. */
final class ExpeditionStackItem extends Item {
    ExpeditionStackItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        return stack.getTag() != null && stack.getTag().getBoolean("ExpeditionSingle")
                ? 1 : super.getMaxStackSize(stack);
    }
}
