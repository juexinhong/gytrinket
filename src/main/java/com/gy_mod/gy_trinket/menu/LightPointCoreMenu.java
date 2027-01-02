package com.gy_mod.gy_trinket.menu;

import com.gy_mod.gy_trinket.storage.PlayerStore;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.extensions.IForgeMenuType;

/**
 * 光点核心容器菜单（每行 9 槽，末行按玩家已解锁容量创建）
 * 槽位 18px 格子、20px 间隔（与玩家面板一致），用于显示禁用物品遮罩
 */
public class LightPointCoreMenu extends AbstractContainerMenu {

    public static final MenuType<LightPointCoreMenu> TYPE = IForgeMenuType.create(
            (containerId, inventory, buf) -> {
                int count = buf != null && buf.isReadable() ? buf.readVarInt() : PlayerStore.BASE_SLOTS;
                return new LightPointCoreMenu(containerId, inventory, new SimpleContainer(checkedCapacity(count)));
            });

    private static final int COLUMNS = 9;
    private static final int STEP = 20;
    private final Container container;
    private final int coreSlotCount;

    private static int checkedCapacity(int count) {
        if (count < PlayerStore.BASE_SLOTS || count > PlayerStore.BASE_SLOTS + PlayerStore.MAX_EXPANSIONS) {
            throw new IllegalArgumentException("Invalid light point core capacity: " + count);
        }
        return count;
    }

    public int coreSlotCount() {
        return coreSlotCount;
    }

    public int extraHeight() {
        int rows = (coreSlotCount + COLUMNS - 1) / COLUMNS;
        int baseRows = (PlayerStore.BASE_SLOTS + COLUMNS - 1) / COLUMNS;
        return (rows - baseRows) * STEP;
    }

    public LightPointCoreMenu(int containerId, Inventory playerInventory, Container container) {
        super(TYPE, containerId);
        this.container = container;
        this.coreSlotCount = checkedCapacity(container.getContainerSize());
        container.startOpen(playerInventory.player);

        // 末行不补空槽，背包总是紧接最后一个真实槽号。
        for (int index = 0; index < coreSlotCount; index++) {
            int x = 9 + (index % COLUMNS) * STEP;
            int y = 19 + (index / COLUMNS) * STEP;
            addSlot(new Slot(container, index, x, y) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return com.gy_mod.gy_trinket.compat.ShieldEquipmentPolicy.canPlaceInCore(stack) && super.mayPlace(stack);
                }
            });
        }
        int offsetY = extraHeight();
        // 玩家背包：3 行（与光点核心容器间距 14px，容纳"玩家背包"分割标签）
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInventory, col + row * 9 + 9, 8 + col * STEP, 90 + offsetY + row * STEP));
            }
        }
        // 玩家快捷栏：1 行
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInventory, col, 8 + col * STEP, 154 + offsetY));
        }
    }

    /** Shift + 左键快速移动：容器槽 <-> 玩家背包/快捷栏 */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack itemstack = ItemStack.EMPTY;
        Slot slot = this.slots.get(index);
        if (slot != null && slot.hasItem()) {
            ItemStack stack = slot.getItem();
            itemstack = stack.copy();
            if (index < coreSlotCount) {
                // 容器 -> 玩家背包（优先快捷栏）
                if (!this.moveItemStackTo(stack, coreSlotCount, this.slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                // 玩家 -> 容器
                if (!this.moveItemStackTo(stack, 0, coreSlotCount, false)) {
                    return ItemStack.EMPTY;
                }
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            if (stack.getCount() == itemstack.getCount()) {
                return ItemStack.EMPTY;
            }
            slot.onTake(player, stack);
        }
        return itemstack;
    }

    /**
     * 一键整理光点核心容器（鼠标中键触发）：先合并同类可堆叠物品，再按创造物品栏排序
     * 排序规则 = 物品注册 ID 升序（与创造物品栏一致），同物品按数量降序
     */
    public void sortContainer() {
        // 取出全部非空物品并清空容器
        java.util.List<ItemStack> items = new java.util.ArrayList<>();
        for (int i = 0; i < coreSlotCount; i++) {
            ItemStack stack = this.container.getItem(i);
            if (!stack.isEmpty()) {
                items.add(stack.copy());
                this.container.setItem(i, ItemStack.EMPTY);
            }
        }
        if (items.isEmpty()) {
            return;
        }
        // 合并同类可堆叠物品（物品 + NBT 一致且目标未满堆）
        java.util.List<ItemStack> merged = new java.util.ArrayList<>();
        for (ItemStack stack : items) {
            boolean placed = false;
            if (stack.isStackable()) {
                for (ItemStack target : merged) {
                    if (target.getCount() < target.getMaxStackSize()
                            && ItemStack.isSameItemSameTags(target, stack)) {
                        int canAdd = Math.min(stack.getCount(), target.getMaxStackSize() - target.getCount());
                        target.grow(canAdd);
                        stack.shrink(canAdd);
                        if (stack.isEmpty()) {
                            placed = true;
                            break;
                        }
                    }
                }
            }
            if (!placed && !stack.isEmpty()) {
                merged.add(stack);
            }
        }
        // 排序：注册 ID 升序，同 ID 按数量降序
        merged.sort((a, b) -> {
            int ia = net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(a.getItem());
            int ib = net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(b.getItem());
            if (ia != ib) {
                return Integer.compare(ia, ib);
            }
            return Integer.compare(b.getCount(), a.getCount());
        });
        // 写回容器（防越界保护）
        for (int i = 0; i < merged.size() && i < coreSlotCount; i++) {
            this.container.setItem(i, merged.get(i));
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return container.stillValid(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        container.stopOpen(player);
    }
}
