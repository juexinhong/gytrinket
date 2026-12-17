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
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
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
 * 实现方式：通过 {@link AddReloadListenerEvent} 记录本次重载新建的资源对象，在所有重载监听器
 * （含数据驱动物品定义）执行完毕后的 {@link TagsUpdatedEvent} 中调用 {@link #filterRecipes}，
 * 使用 RecipeManager 的公共 API（getRecipes/replaceRecipes）移除不应生效的配方，使合成台/背包合成
 * 无法产出。
 * <p>
 * 重载时必须过滤本次重载新建的 {@link ReloadableServerResources#getRecipeManager()}，
 * 而不是 {@link ServerLifecycleHooks#getCurrentServer()} 仍持有的旧配方表；否则新配方表会在
 * 重载完成后以未过滤状态覆盖旧配方表，导致已解锁配方重新可用。配置项在游戏内修改后会立即
 * 收紧当前配方表并触发一次配方重载，无需手动 /reload。
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class CraftingDisableHandler {

    /** 昂贵版本配方 ID 后缀（例如 shield_gy_expensive） */
    public static final String EXPENSIVE_SUFFIX = "_expensive";
    /** 游戏内配置项 ID：合成禁用模式 */
    private static final String CONFIG_DISABLE_MODE = "crafting_disable.disableCraftingMode";
    /** 游戏内配置项 ID：昂贵配方版本 */
    private static final String CONFIG_EXPENSIVE_RECIPES = "crafting_disable.expensiveRecipes";
    /**
     * 最近一次完整配方加载中出现过的昂贵配方 ID。
     * 昂贵模式关闭时这些配方会被移出 RecipeManager；运行时立刻切换到昂贵模式、尚未完成重载的
     * 短暂窗口内，仍需要依据该集合把对应的标准配方一并禁用。
     */
    private static final Set<ResourceLocation> KNOWN_EXPENSIVE_RECIPE_IDS = new HashSet<>();
    /** 本次资源重载创建、尚未在标签更新阶段完成配方过滤的服务器资源 */
    private static volatile ReloadableServerResources pendingServerResources;

    private CraftingDisableHandler() {}

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        // 仅记录本次重载新建的资源；配方过滤需等待所有重载监听器（尤其是定义加载）执行完毕
        pendingServerResources = event.getServerResources();
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() != TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            return;
        }
        ReloadableServerResources serverResources = pendingServerResources;
        if (serverResources == null) {
            return;
        }
        pendingServerResources = null;
        // 此时服务器资源已完成重载（玩家列表随后同步配方），且 definitions/config 已由监听器刷新
        filterRecipes(serverResources.getRecipeManager(), event.getRegistryAccess(), true);
    }

    /** 该配置项变化后是否需要重载配方表以应用合成禁用 / 昂贵配方规则 */
    public static boolean requiresRecipeReload(String configId) {
        return CONFIG_DISABLE_MODE.equals(configId) || CONFIG_EXPENSIVE_RECIPES.equals(configId);
    }

    /**
     * 配置变更后立即收紧当前配方表，并触发完整的数据包重载，重新加载被旧规则过滤的配方。
     * 先过滤当前配方表可避免等待异步重载期间继续用旧配方合成；重载完成后由监听器应用新规则。
     */
    public static void applyRecipeConfigChange(MinecraftServer server) {
        filterRecipes(server.getRecipeManager(), server.registryAccess(), false);
        server.reloadResources(new ArrayList<>(server.getPackRepository().getSelectedIds()));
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
        filterRecipes(recipeManager, server.registryAccess(), false);
    }

    public static void filterRecipes(RecipeManager recipeManager, MinecraftServer server) {
        filterRecipes(recipeManager, server.registryAccess(), false);
    }

    /**
     * @param freshRecipeLoad true 表示 recipeManager 刚由数据包完整加载，可刷新昂贵配方 ID 集合；
     *                        false 表示对当前已过滤配方表做即时收紧，保留已知昂贵配方 ID
     */
    public static void filterRecipes(RecipeManager recipeManager, RegistryAccess access, boolean freshRecipeLoad) {
        if (freshRecipeLoad) {
            KNOWN_EXPENSIVE_RECIPE_IDS.clear();
            for (RecipeHolder<?> holder : recipeManager.getRecipes()) {
                ResourceLocation id = holder.id();
                if (isExpensiveRecipeId(id)) {
                    KNOWN_EXPENSIVE_RECIPE_IDS.add(id);
                }
            }
        }

        int mode = Config.DISABLE_CRAFTING_MODE.get();
        boolean expensive = Config.areExpensiveRecipesEnabled();
        List<RecipeHolder<?>> kept = new ArrayList<>();
        boolean changed = false;
        Set<ResourceLocation> allIds = new HashSet<>();
        for (RecipeHolder<?> holder : recipeManager.getRecipes()) {
            allIds.add(holder.id());
        }
        // 每次重载配方前清空依赖旧 Recipe 实例的缓存；被移除配方随后重新写入快照
        UpgradeManager.clearRecipeCaches();
        for (RecipeHolder<?> holder : recipeManager.getRecipes()) {
            ResourceLocation id = holder.id();
            boolean isExpensiveVariant = isExpensiveRecipeId(id);
            if (isExpensiveVariant) {
                if (!expensive) {
                    changed = true;
                    continue;
                }
            } else if (expensive) {
                ResourceLocation expensiveId = expensiveRecipeId(id);
                if (allIds.contains(expensiveId) || KNOWN_EXPENSIVE_RECIPE_IDS.contains(expensiveId)) {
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

    private static boolean isExpensiveRecipeId(ResourceLocation id) {
        return id.getPath().endsWith(EXPENSIVE_SUFFIX);
    }

    private static ResourceLocation expensiveRecipeId(ResourceLocation id) {
        return ResourceLocation.fromNamespaceAndPath(id.getNamespace(), id.getPath() + EXPENSIVE_SUFFIX);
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
