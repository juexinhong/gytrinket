package com.gytrinket.gytrinket.compat;

import com.gytrinket.gytrinket.event.PlayerUpdateManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.event.CurioChangeEvent;
import top.theillusivec4.curios.api.event.CurioCanEquipEvent;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.Set;
import java.util.UUID;

/**
 * Curios 饰品栏可选联动（光点核心内容扩展）。
 * <p>
 * 仅当玩家安装了 Curios 饰品栏模组时生效：我们主动查询玩家穿戴在饰品栏中的物品，
 * 若这些物品注册了本模组的属性/特殊机制，则将其纳入光点核心内容系统的检查范围，
 * 并一同参与本模组的依赖与禁用判定。
 * <p>
 * 安全降级：本类所有引用 Curios API 的调用都位于方法体内，且入口统一经过
 * {@link #isCuriosLoaded()} 守卫；玩家未安装 Curios 时不会加载任何 Curios 类，
 * 扩展机制完全静默失效。
 * <p>
 * 事件监听由 {@link #init()} 在 mod 主类构造时按需注册，避免注解扫描加载本类导致
 * Curios 缺失时崩溃。
 */
public class CuriosCompat {

    public static final String CURIOS_MODID = "curios";

    private CuriosCompat() {}

    /**
     * 初始化：仅在 Curios 已加载时注册饰品栏变化事件监听。
     * 需在 mod 主类构造阶段调用。
     */
    public static void init() {
        if (isCuriosLoaded()) {
            CuriosApi.registerCurioPredicate(ResourceLocation.fromNamespaceAndPath("gytrinket", "shield"),
                    result -> ShieldEquipmentPolicy.isValidShieldStack(result.stack()));
            NeoForge.EVENT_BUS.register(CuriosCompat.class);
        }
    }

    /**
     * 判断 Curios 饰品栏模组是否已加载。
     */
    public static boolean isCuriosLoaded() {
        return ModList.get().isLoaded(CURIOS_MODID);
    }

    /**
     * 获取玩家已装备的饰品栏物品（不含外观槽）。
     * 未安装 Curios 时返回空列表。
     */
    public static List<ItemStack> getEquippedCurios(Player player) {
        List<ItemStack> stacks = new ArrayList<>();
        anyEquippedCurio(player, stack -> {
            stacks.add(stack);
            return false;
        });
        return stacks;
    }

    public static boolean anyEquippedCurio(Player player, Predicate<ItemStack> test) {
        if (!isCuriosLoaded() || player == null) {
            return false;
        }
        Optional<ICuriosItemHandler> inventory = CuriosApi.getCuriosInventory(player);
        if (inventory.isEmpty()) {
            return false;
        }
        for (var entry : inventory.get().getCurios().entrySet()) {
            IItemHandlerModifiable equipped = entry.getValue().getStacks();
            for (int i = 0; i < equipped.getSlots(); i++) {
                ItemStack stack = equipped.getStackInSlot(i);
                if (!stack.isEmpty() && ShieldEquipmentPolicy.isEffectiveCurio(stack, entry.getKey(), i) && test.test(stack)) {
                    return true;
                }
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onCurioCanEquip(CurioCanEquipEvent event) {
        if (!ShieldEquipmentPolicy.isShieldSlotOnly()) {
            return;
        }
        var context = event.getSlotContext();
        boolean shieldSlot = ShieldEquipmentPolicy.SHIELD_SLOT.equals(context.identifier());
        boolean shieldItem = ShieldEquipmentPolicy.isShieldItem(event.getStack());
        // The first shield slot accepts data-defined shields. Other slots cannot bypass this rule.
        if ((shieldSlot && (!shieldItem || context.index() != 0 || event.getStack().getCount() != 1))
                || (!shieldSlot && shieldItem)) {
            event.setEquipResult(TriState.FALSE);
            return;
        }
        if (shieldSlot) {
            ItemStack equipped = CuriosApi.getCuriosInventory(event.getEntity())
                    .flatMap(inventory -> inventory.getStacksHandler(ShieldEquipmentPolicy.SHIELD_SLOT))
                    .map(handler -> handler.getStacks().getStackInSlot(0))
                    .orElse(ItemStack.EMPTY);
            // Also block a second one-item insertion into an occupied slot. Curios validates
            // the incoming stack before ItemStackHandler merges it with the equipped stack.
            if (equipped != event.getStack() && !equipped.isEmpty()
                    && ItemStack.isSameItemSameComponents(equipped, event.getStack())) {
                event.setEquipResult(TriState.FALSE);
            }
        }
    }

    /**
     * 获取玩家已装备饰品栏物品的注册 ID 集合。
     * 未安装 Curios 时返回空集合。
     */
    public static Set<String> getEquippedCurioItemIds(Player player) {
        Set<String> ids = new LinkedHashSet<>();
        for (ItemStack stack : getEquippedCurios(player)) {
            if (!stack.isEmpty()) {
                ids.add(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            }
        }
        return ids;
    }

    /**
     * 从 UUID 解析在线玩家（服务端），离线或不存在返回 null。
     */
    public static ServerPlayer getServerPlayer(UUID playerUUID) {
        if (playerUUID == null) {
            return null;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null ? server.getPlayerList().getPlayer(playerUUID) : null;
    }

    /**
     * Curios reports a change for energy/NBT updates as well as equipment changes.
     * Compare the affected slot so equipping a second copy still updates the player's stats.
     */
    @SubscribeEvent
    public static void onCurioChange(CurioChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack from = event.getFrom();
        ItemStack to = event.getTo();
        if (from.getItem() == to.getItem() && from.getCount() == to.getCount()) return;
        String slot = event.getIdentifier();
        int index = event.getSlotIndex();
        if ((!from.isEmpty() && ShieldEquipmentPolicy.isEffectiveCurio(from, slot, index))
                || (!to.isEmpty() && ShieldEquipmentPolicy.isEffectiveCurio(to, slot, index))) {
            PlayerUpdateManager.triggerPlayerUpdate(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        PlayerUpdateManager.triggerPlayerUpdate(player);
    }
}
