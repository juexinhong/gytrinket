package com.gytrinket.gytrinket.storage;

import com.gytrinket.gytrinket.compat.ShieldEquipmentPolicy;
import com.gytrinket.gytrinket.event.PlayerLightPointStoreChangedEvent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.Collections;
import java.util.UUID;
import java.util.function.Supplier;

/** 玩家的光点核心。每次成功扩容增加一格，已获得的格数不随配置回退。 */
public class PlayerStore {
    public static final int BASE_SLOTS = 27;
    public static final int MAX_EXPANSIONS = 27;
    public static final String EXPANSION_COUNT_TAG = "ExpansionCount";

    private final UUID playerUUID;
    private final CoreItems itemHandler = new CoreItems();

    public PlayerStore(UUID playerUUID) {
        this.playerUUID = playerUUID;
    }

    public int getExpansionCount() {
        return itemHandler.getSlots() - BASE_SLOTS;
    }

    public boolean tryExpand(int maxUses) {
        if (getExpansionCount() >= Math.min(maxUses, MAX_EXPANSIONS)) return false;
        itemHandler.growTo(itemHandler.getSlots() + 1);
        handleContentChange();
        return true;
    }

    /** 登录与死亡克隆期间先恢复完整内容，待玩家数据就绪后由生命周期事件统一同步。 */
    public void loadFromNBT(CompoundTag tag, Supplier<HolderLookup.Provider> registries) {
        ListTag items = tag.getList("Items", Tag.TAG_COMPOUND);
        int expansions = Math.max(0, Math.min(MAX_EXPANSIONS, tag.getInt(EXPANSION_COUNT_TAG)));
        int capacity = BASE_SLOTS + expansions;
        // 旧存档按列表下标存放；稀疏列表按 Slot 存放。即使计数缺失也保留高位物品。
        for (int i = 0; i < items.size(); i++) {
            int slot = slotIndex(items.getCompound(i), i);
            if (slot >= 0 && slot < BASE_SLOTS + MAX_EXPANSIONS) capacity = Math.max(capacity, slot + 1);
        }
        itemHandler.growTo(capacity);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag item = items.getCompound(i);
            int slot = slotIndex(item, i);
            if (slot >= 0 && slot < itemHandler.getSlots() && !item.isEmpty()) {
                itemHandler.restore(slot, ItemStack.parseOptional(registries.get(), item));
            }
        }
    }

    private static int slotIndex(CompoundTag item, int index) {
        return item.contains("Slot", Tag.TAG_ANY_NUMERIC) ? item.getInt("Slot") : index;
    }

    private final class CoreItems extends ItemStackHandler {
        CoreItems() {
            super(BASE_SLOTS);
        }

        void growTo(int capacity) {
            if (capacity <= getSlots()) return;
            // ItemStackHandler.setSize 会清空原物品。替换内部列表，保留菜单持有的处理器引用。
            NonNullList<ItemStack> larger = NonNullList.withSize(capacity, ItemStack.EMPTY);
            Collections.copy(larger, stacks);
            stacks = larger;
        }

        void restore(int slot, ItemStack stack) {
            stacks.set(slot, stack);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return ShieldEquipmentPolicy.canPlaceInCore(stack) && super.isItemValid(slot, stack);
        }

        @Override
        protected void onContentsChanged(int slot) {
            super.onContentsChanged(slot);
            handleContentChange();
        }
    }

    void handleContentChange() {
        NeoForge.EVENT_BUS.post(new PlayerLightPointStoreChangedEvent(playerUUID));
    }

    public UUID getPlayerUUID() {
        return playerUUID;
    }

    public ItemStackHandler getItemHandler() {
        return itemHandler;
    }
}
