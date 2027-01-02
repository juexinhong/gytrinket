package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.event.PlayerUpdateManager;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

final class PlayerEquipmentFixture {
    private PlayerEquipmentFixture() {}

    static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    static void equip(ServerPlayer player, Item... items) {
        var store = PlayerStoreManager.getOrCreatePlayerStore(player);
        var handler = store.getItemHandler();
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) {
                handler.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
        for (int i = 0; i < items.length; i++) {
            handler.setStackInSlot(i, new ItemStack(items[i]));
        }
        PlayerUpdateManager.triggerPlayerUpdate(player);
    }
}
