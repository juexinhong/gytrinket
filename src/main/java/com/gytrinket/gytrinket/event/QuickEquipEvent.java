package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.compat.ShieldEquipmentPolicy;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.core.random_build.RandomBuildManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.storage.PlayerStore;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@EventBusSubscriber(modid = gytrinket.MODID)
public class QuickEquipEvent {

    private QuickEquipEvent() {}

    @SubscribeEvent
    public static void onPlayerRightClick(PlayerInteractEvent.RightClickItem event) {
        if (event.isCanceled()) return;

        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();

        if (player.level().isClientSide()) {
            return;
        }

        if (stack.isEmpty()) {
            return;
        }

        // 自定义属性或特殊机制不能抢占代币和凝光器的右键用途。
        if (stack.getItem() == RandomBuildManager.getTokenItem()
                || stack.getItem() instanceof com.gytrinket.gytrinket.items.LightCondenserItem) {
            return;
        }

        Item item = stack.getItem();
        String itemId = BuiltInRegistries.ITEM.getKey(item).toString();

        if (!isQuickEquipItem(itemId, item)) {
            return;
        }

        // Pack mode: let Curios handle a shield's normal equip action; never insert it into the core.
        if (!ShieldEquipmentPolicy.canPlaceInCore(stack)) {
            return;
        }

        // 饰品类物品（Curios 可穿戴）：最合适的装备位置在饰品栏，禁止快速装备到光点核心
        if (RandomBuildManager.isTrinketItem(item)) {
            return;
        }

        event.setCanceled(true);

        PlayerStore store = PlayerStoreManager.getPlayerStore(player);
        if (store == null) {
            return;
        }

        ItemStackHandler handler = store.getItemHandler();

        if (hasSameItemInStore(handler, item)) {
            player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.already_exists"));
            return;
        }

        List<String> newShieldTypes = getItemShieldTypes(item);

        if (!newShieldTypes.isEmpty()) {
            handleShieldEquip(player, handler, stack, item, newShieldTypes);
        } else {
            handleNormalEquip(player, handler, stack);
        }
    }

    private static void handleShieldEquip(Player player, ItemStackHandler handler, ItemStack stack, Item item, List<String> newShieldTypes) {
        List<Integer> shieldSlots = findShieldItemSlots(handler);

        if (shieldSlots.isEmpty()) {
            handleNormalEquip(player, handler, stack);
            return;
        }

        boolean newIsCompatible = newShieldTypes.stream().allMatch(Config::isShieldTypeCompatible);

        if (!newIsCompatible) {
            if (!canPayQuickEquipCost(player)) {
                return;
            }

            transferItemsToPlayer(player, handler, shieldSlots);

            consumeQuickEquipCost(player);

            addToStore(handler, stack);
            player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.shield_swapped"));
        } else {
            List<Integer> incompatibleSlots = new ArrayList<>();
            for (int slot : shieldSlots) {
                ItemStack slotStack = handler.getStackInSlot(slot);
                List<String> slotTypes = getItemShieldTypes(slotStack.getItem());
                boolean slotHasIncompatible = slotTypes.stream().anyMatch(type -> !Config.isShieldTypeCompatible(type));
                if (slotHasIncompatible) {
                    incompatibleSlots.add(slot);
                }
            }

            if (!incompatibleSlots.isEmpty()) {
                if (!canPayQuickEquipCost(player)) {
                    return;
                }

                transferItemsToPlayer(player, handler, incompatibleSlots);

                consumeQuickEquipCost(player);
            }

            if (!hasEmptySlot(handler)) {
                player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.core_full"));
                return;
            }

            addToStore(handler, stack);
            if (!incompatibleSlots.isEmpty()) {
                player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.shield_swapped"));
            } else {
                player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.success"));
            }
        }
    }

    private static void handleNormalEquip(Player player, ItemStackHandler handler, ItemStack stack) {
        if (!hasEmptySlot(handler)) {
            player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.core_full"));
            return;
        }

        if (!canPayQuickEquipCost(player)) {
            return;
        }

        consumeQuickEquipCost(player);

        addToStore(handler, stack);
        player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.success"));
    }

    /**
     * 快速装备每次消耗的升级点数量：
     * 配置为 0 时视为免费快速装备；否则直接跟随构建池单次兑换消耗的升级点数量
     * （基础 1 点 × random_build.upgradePointsMultiplier，默认 8 点）。
     */
    private static int quickEquipUpgradePointCost() {
        if (Config.getQuickEquipUpgradePointsCost() <= 0) {
            return 0;
        }
        return RandomBuildManager.getEquipUpgradePointCost();
    }

    private static boolean canPayQuickEquipCost(Player player) {
        int cost = quickEquipUpgradePointCost();
        if (cost <= 0) {
            return true;
        }
        if (ModLevelManager.getUpgradePoints(player.getUUID()) < cost) {
            player.sendSystemMessage(Component.translatable("message.gytrinket.quick_equip.not_enough_points"));
            return false;
        }
        return true;
    }

    private static void consumeQuickEquipCost(Player player) {
        int cost = quickEquipUpgradePointCost();
        if (cost > 0) {
            ModLevelManager.consumeUpgradePoints(player.getUUID(), cost);
        }
    }

    private static List<String> getItemShieldTypes(Item item) {
        ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
        if (rl == null) {
            return List.of();
        }
        return Config.getItemShieldTypes(rl);
    }

    private static List<Integer> findShieldItemSlots(ItemStackHandler handler) {
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack slotStack = handler.getStackInSlot(i);
            if (!slotStack.isEmpty() && !getItemShieldTypes(slotStack.getItem()).isEmpty()) {
                slots.add(i);
            }
        }
        return slots;
    }

    /**
     * 判定物品是否"注册了属性或特殊机制"（可装备类物品：模块/护盾/机身等）。
     * <p>
     * 各路径职责单一：
     * <ol>
     *   <li>本模组属性（{@link DefsManager#getEffectiveItemAttributes}，权威定义 + 覆写层）</li>
     *   <li>护盾类型（item_shield_types）</li>
     *   <li>特殊机制声明（special_mechanics 路径，文件存在即声明，
     *       {@link Config#isSpecialMechanicItem}）——快速装备只检查该路径</li>
     * </ol>
     */
    public static boolean isQuickEquipItem(String itemId, Item item) {
        if (DefsManager.getEffectiveItemAttributes(itemId) != null) {
            return true;
        }

        return !getItemShieldTypes(item).isEmpty()
                || Config.isSpecialMechanicItem(item);
    }

    private static boolean hasSameItemInStore(ItemStackHandler handler, Item item) {
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack slotStack = handler.getStackInSlot(i);
            if (!slotStack.isEmpty() && slotStack.getItem() == item) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasEmptySlot(ItemStackHandler handler) {
        for (int i = 0; i < handler.getSlots(); i++) {
            if (handler.getStackInSlot(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static int countUniqueItems(ItemStackHandler handler) {
        Set<Item> uniqueItems = new HashSet<>();
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (!stack.isEmpty()) {
                uniqueItems.add(stack.getItem());
            }
        }
        return uniqueItems.size();
    }

    private static void addToStore(ItemStackHandler handler, ItemStack stack) {
        for (int i = 0; i < handler.getSlots(); i++) {
            if (handler.getStackInSlot(i).isEmpty()) {
                ItemStack singleStack = stack.copy();
                singleStack.setCount(1);
                handler.setStackInSlot(i, singleStack);
                stack.shrink(1);
                break;
            }
        }
    }

    private static void transferItemsToPlayer(Player player, ItemStackHandler handler, List<Integer> slots) {
        for (int slot : slots) {
            ItemStack slotStack = handler.getStackInSlot(slot);
            if (!slotStack.isEmpty()) {
                handler.setStackInSlot(slot, ItemStack.EMPTY);
                player.addItem(slotStack);
            }
        }
    }
}
