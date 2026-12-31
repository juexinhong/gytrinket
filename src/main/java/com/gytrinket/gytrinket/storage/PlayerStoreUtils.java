package com.gytrinket.gytrinket.storage;

import com.gytrinket.gytrinket.compat.CuriosCompat;
import com.gytrinket.gytrinket.compat.ShieldEquipmentPolicy;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Consumer;

/**
 * 玩家存储工具类
 * 提供物品栏遍历检查的通用方法
 * <p>
 * 光点核心内容扩展：以下"已装备物品"统一指 光点核心存储 + Curios 饰品栏 的并集，
 * 未安装 Curios 时自动退化为仅光点核心存储。
 */
public class PlayerStoreUtils {

    private PlayerStoreUtils() {}

    /**
     * 获取玩家全部已装备物品（光点核心存储 + Curios 饰品栏），只读扫描用。
     */
    public static List<ItemStack> getAllEquippedStacks(Player player) {
        List<ItemStack> result = new ArrayList<>();
        addCoreStacks(player.getUUID(), result);
        if (CuriosCompat.isCuriosLoaded()) {
            result.addAll(CuriosCompat.getEquippedCurios(player));
        }
        return result;
    }

    /**
     * 获取玩家全部已装备物品，Curios 饰品栏在前、光点核心存储在后。
     * 护盾实例构建等需要"饰品优先"语义的扫描使用。
     */
    public static List<ItemStack> getEquippedStacksCuriosFirst(Player player) {
        List<ItemStack> result = new ArrayList<>();
        if (CuriosCompat.isCuriosLoaded()) {
            result.addAll(CuriosCompat.getEquippedCurios(player));
        }
        addCoreStacks(player.getUUID(), result);
        return result;
    }

    /**
     * 获取玩家全部已装备物品的注册 ID 集合（光点核心存储 + Curios 饰品栏）。
     */
    public static Set<String> getAllEquippedItemIds(Player player) {
        return equippedIds(player.getUUID(), player);
    }

    /**
     * 从 UUID 获取玩家已装备物品的注册 ID 集合。
     * 玩家在线时包含 Curios 饰品栏物品；离线时仅光点核心存储。
     */
    public static Set<String> getAllEquippedItemIds(UUID playerUUID) {
        return equippedIds(playerUUID, CuriosCompat.getServerPlayer(playerUUID));
    }

    private static Set<String> equippedIds(UUID id, Player player) {
        Set<String> ids = new LinkedHashSet<>();
        Predicate<ItemStack> collect = stack -> {
            ids.add(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            return false;
        };
        anyCoreStack(id, collect);
        if (player != null && CuriosCompat.isCuriosLoaded()) CuriosCompat.anyEquippedCurio(player, collect);
        return ids;
    }

    /**
     * 从 UUID 获取玩家已装备物品栈（光点核心存储 + Curios 饰品栏）。
     * 玩家在线时包含饰品栏物品；离线时仅光点核心存储。
     */
    public static List<ItemStack> getEquippedStacks(UUID playerUUID) {
        ServerPlayer player = CuriosCompat.getServerPlayer(playerUUID);
        if (player != null) {
            return getAllEquippedStacks(player);
        }
        // 离线兜底：仅光点核心存储
        List<ItemStack> result = new ArrayList<>();
        addCoreStacks(playerUUID, result);
        return result;
    }

    /** 按核心、饰品顺序读取，无需为每次查询创建完整的装备列表。 */
    public static void forEachEquipped(UUID id, Player player, Consumer<ItemStack> action) {
        Predicate<ItemStack> visit = stack -> {
            action.accept(stack);
            return false;
        };
        anyCoreStack(id, visit);
        if (player != null && CuriosCompat.isCuriosLoaded()) CuriosCompat.anyEquippedCurio(player, visit);
    }

    private static void addCoreStacks(UUID playerUUID, List<ItemStack> result) {
        anyCoreStack(playerUUID, stack -> {
            result.add(stack);
            return false;
        });
    }

    private static boolean anyCoreStack(UUID playerUUID, Predicate<ItemStack> test) {
        PlayerStore store = PlayerStoreManager.getPlayerStore(playerUUID);
        if (store == null) return false;
        var slots = store.getItemHandler();
        for (int i = 0; i < slots.getSlots(); i++) {
            ItemStack stack = slots.getStackInSlot(i);
            if (!stack.isEmpty() && ShieldEquipmentPolicy.canPlaceInCore(stack) && test.test(stack)) return true;
        }
        return false;
    }

    /**
     * 检查玩家是否拥有指定类型的活跃物品（未被禁用），范围含 Curios 饰品栏
     *
     * @param player 玩家
     * @param itemCheck 物品检查谓词
     * @return 是否拥有匹配的活跃物品
     */
    public static boolean hasActiveItem(Player player, Predicate<Item> itemCheck) {
        UUID id = player.getUUID();
        Predicate<ItemStack> active = stack -> itemCheck.test(stack.getItem()) && !DisableSystem.isItemDisabled(id, stack);
        return anyCoreStack(id, active) || (CuriosCompat.isCuriosLoaded() && CuriosCompat.anyEquippedCurio(player, active));
    }
}
