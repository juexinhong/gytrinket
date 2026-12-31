package com.gytrinket.portableturret;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

final class TurretItem extends Item {
    TurretItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(getDescriptionId() + ".desc").withStyle(ChatFormatting.GRAY));
        if (stack.is(PortableTurretMod.TURRET_COUNTER_ARTILLERY_MODULE.get())) {
            tooltip.add(Component.translatable(getDescriptionId() + ".bonus").withStyle(ChatFormatting.GRAY));
        }
    }
}
