package com.gytrinket.gytrinket.items;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.storage.PlayerStore;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

public final class LightCondenserItem extends Item {
    public LightCondenserItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.is(this) || !player.isAlive() || player.isSpectator() || player.isShiftKeyDown()) {
            return InteractionResultHolder.fail(stack);
        }
        if (level.isClientSide) return InteractionResultHolder.success(stack);
        if (!(player instanceof ServerPlayer)) return InteractionResultHolder.fail(stack);

        PlayerStore store = PlayerStoreManager.getOrCreatePlayerStore(player);
        int limit = Config.LIGHT_CONDENSER_MAX_USES.get();
        if (!store.tryExpand(limit)) {
            player.displayClientMessage(Component.translatable("message.gytrinket.light_condenser_limit", limit), true);
            return InteractionResultHolder.fail(stack);
        }

        if (player.isCreative()) {
            // 原版会还原创造模式下 use 返回栈的数量，直接替换手中物品并保持原栈不变。
            ItemStack remaining = stack.copy();
            remaining.shrink(1);
            player.setItemInHand(hand, remaining.isEmpty() ? ItemStack.EMPTY : remaining);
            player.inventoryMenu.broadcastChanges();
        } else {
            stack.shrink(1);
        }
        player.displayClientMessage(Component.translatable("message.gytrinket.light_condenser_used",
                store.getItemHandler().getSlots(), store.getExpansionCount(), limit), true);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, @javax.annotation.Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.gytrinket.light_condenser").withStyle(ChatFormatting.GRAY));
    }
}
