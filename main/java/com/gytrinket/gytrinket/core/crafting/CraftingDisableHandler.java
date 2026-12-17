package com.gytrinket.gytrinket.core.crafting;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.random_build.PoolRefundRecipe;
import com.gytrinket.gytrinket.core.upgrade.UpgradeManager;
import com.gytrinket.gytrinket.event.QuickEquipEvent;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 合成禁用与昂贵配方选择系统
 * <p>
 * 合成禁用由配置文件 {@link Config#DISABLE_CRAFTING_MODE} 控制，可选 3 个阶段：
 * <ul>
 *   <li>0：不禁用合成</li>
 *   <li>1：禁用本模组（gytrinket 命名空间）下注册了本模组实际效果（属性或特殊机制）的物品的合成</li>
 *   <li>2：禁用所有注册了本模组实际效果的物品的合成（不限命名空间）</li>
 * </ul>
 * 昂贵配方版本由 {@link Config#EXPENSIVE_RECIPES_ENABLED} 控制：本模组物品的昂贵版本配方
 * 以 {@code <原配方ID>_expensive} 命名存放在数据包中（见 data/gytrinket/recipe/*_expensive.json）。
 * 启用昂贵配方时移除对应的普通配方、保留昂贵配方；关闭时反之。
 * <p>
 * 实现方式：通过 {@link AddReloadListenerEvent} 追加一个配方重载监听器，在配方加载完成后
 * 调用 {@link #filterRecipes}，使用 RecipeManager 的公共 API（getRecipes/replaceRecipes）
 * 移除不应生效的配方，使合成台/背包合成无法产出。修改配置后执行 /reload 即可生效。
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class CraftingDisableHandler {

    /** 昂贵版本配方 ID 后缀（例如 shield_gy_expensive） */
    public static final String EXPENSIVE_SUFFIX = "_expensive";

    private CraftingDisableHandler() {}

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        // 追加到数据包重载监听器末尾，确保在 RecipeManager 加载完配方之后执行
        // 注意：服务器启动早期的配方重载阶段 ServerLifecycleHooks.getCurrentServer() 仍为 null，
        // 此时由 onServerAboutToStart 兜底过滤（启动完成后由 ServerAboutToStartEvent 触发）
        event.addListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager resourceManager, ProfilerFiller profilerFiller) {
                return null;
            }

            @Override
            protected void apply(Void prepared, ResourceManager resourceManager, ProfilerFiller profilerFiller) {
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                if (server != null) {
                    filterRecipes(server.getRecipeManager(), server);
                }
            }
        });
    }

    /**
     * 服务器启动兜底：启动流程中配方重载发生在 ServerAboutToStart 之前（此时 getCurrentServer 为 null，
     * AddReloadListener 无法取到 RecipeManager），因此在此处对已加载完成的配方执行一次过滤。
     */
    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        filterRecipes(event.getServer().getRecipeManager(), event.getServer());
    }

    /**
     * 过滤配方：移除输出为禁用物品的配方并重建配方表。
     * 被移除的配方（含升级配方）会先快照到 {@link UpgradeManager}，
     * 使升级系统不依赖被过滤的配方表，升级界面照常可用。
     * <p>
     * 同时按 {@link Config#EXPENSIVE_RECIPES_ENABLED} 选择普通配方或
     * {@code *_expensive} 昂贵版本配方。
     */
    public static void filterRecipes(RecipeManager recipeManager) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        filterRecipes(recipeManager, server);
    }

    public static void filterRecipes(RecipeManager recipeManager, MinecraftServer server) {
        int mode = Config.DISABLE_CRAFTING_MODE.get();
        boolean expensive = Config.areExpensiveRecipesEnabled();
        RegistryAccess access = server.registryAccess();
        List<RecipeHolder<?>> kept = new ArrayList<>();
        boolean changed = false;
        Set<ResourceLocation> allIds = new HashSet<>();
        for (RecipeHolder<?> holder : recipeManager.getRecipes()) {
            allIds.add(holder.id());
        }
        // 每次过滤前清空并重建快照
        UpgradeManager.clearUpgradeRecipeSnapshot();
        for (RecipeHolder<?> holder : recipeManager.getRecipes()) {
            ResourceLocation id = holder.id();
            boolean isExpensiveVariant = id.getPath().endsWith(EXPENSIVE_SUFFIX);
            if (isExpensiveVariant) {
                if (!expensive) {
                    changed = true;
                    continue;
                }
            } else if (expensive) {
                ResourceLocation expensiveId = ResourceLocation.fromNamespaceAndPath(
                        id.getNamespace(), id.getPath() + EXPENSIVE_SUFFIX);
                if (allIds.contains(expensiveId)) {
                    // 昂贵模式使用昂贵版本配方替换普通配方
                    changed = true;
                    continue;
                }
            }
            Recipe<?> recipe = holder.value();
            if (mode > 0 && isCraftingDisabled(recipe, access, mode)) {
                // 快照被移除的配方（含升级配方），供升级系统独立读取
                UpgradeManager.snapshotUpgradeRecipe(
                        recipe.getResultItem(access).getItem(), recipe);
                changed = true;
                continue;
            }
            kept.add(holder);
        }
        if (changed) {
            recipeManager.replaceRecipes(kept);
        }
    }

    /** 判定配方输出物品是否应被禁用合成 */
    private static boolean isCraftingDisabled(Recipe<?> recipe, RegistryAccess access, int mode) {
        // 反悔配方（构建池物品 → 点点光辉）不受合成禁用影响：无论禁用模式如何，反悔机制始终可用
        if (recipe instanceof PoolRefundRecipe) {
            return false;
        }
        ItemStack result = recipe.getResultItem(access);
        if (result.isEmpty()) {
            return false;
        }
        String itemId = BuiltInRegistries.ITEM.getKey(result.getItem()).toString();
        // 未注册本模组属性/特殊机制的物品不受影响
        if (!QuickEquipEvent.isQuickEquipItem(itemId, result.getItem())) {
            return false;
        }
        // 模式 2：所有注册了实际效果的物品
        if (mode == 2) {
            return true;
        }
        // 模式 1：仅本模组命名空间
        ResourceLocation rl = BuiltInRegistries.ITEM.getKey(result.getItem());
        return rl != null && rl.getNamespace().equals(gytrinket.MODID);
    }
}
