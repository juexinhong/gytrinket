package com.gytrinket.gytrinket.storage.datacenter.slot;

import com.gytrinket.gytrinket.storage.PlayerStore;
import com.gytrinket.gytrinket.storage.datacenter.IDataSlot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.UUID;

public class LightPointStoreSlot implements IDataSlot<PlayerStore> {

    @Override
    public String getKey() {
        return "light_point_store";
    }

    @Override
    public int getPriority() {
        return 100;
    }

    @Override
    public PlayerStore getDefault(UUID playerUUID) {
        return new PlayerStore(playerUUID);
    }

    @Override
    public PlayerStore loadFromNBT(CompoundTag tag) {
        if (!tag.hasUUID("playerUUID")) return null;
        PlayerStore store = new PlayerStore(tag.getUUID("playerUUID"));
        store.loadFromNBT(tag, () -> ServerLifecycleHooks.getCurrentServer().registryAccess());
        return store;
    }

    @Override
    public void saveToNBT(CompoundTag tag, PlayerStore value) {
        tag.putUUID("playerUUID", value.getPlayerUUID());
        tag.putInt(PlayerStore.EXPANSION_COUNT_TAG, value.getExpansionCount());
        ItemStackHandler handler = value.getItemHandler();
        ListTag itemsTag = new ListTag();
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (!stack.isEmpty()) {
                CompoundTag itemTag = (CompoundTag) stack.save(
                    ServerLifecycleHooks.getCurrentServer().registryAccess()
                );
                itemTag.putByte("Slot", (byte) i);
                itemsTag.add(itemTag);
            }
        }
        tag.put("Items", itemsTag);
    }

    @Override
    public boolean isPersistent() {
        return true;
    }
}
