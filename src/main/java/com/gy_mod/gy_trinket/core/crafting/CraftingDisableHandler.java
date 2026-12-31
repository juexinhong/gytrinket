package com.gy_mod.gy_trinket.core.crafting;

import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.random_build.PoolRefundRecipe;
import com.gy_mod.gy_trinket.core.upgrade.UpgradeManager;
import com.gy_mod.gy_trinket.event.QuickEquipEvent;
import com.gy_mod.gy_trinket.gytrinket;
import com.gytrinket.shared.crafting.RecipeVariantRules;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collection;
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
 * 以 {@code <原配方ID>_expensive} 命名存放在数据包中（见 data/gytrinket/recipes/*_expensive.json）。
 * 启用昂贵配方时对应的普通配方不再生效、保留昂贵配方；关闭时反之。
 * <p>
 * 实现方式：服务端的 {@link RecipeManager} 保留全部配方（登录时完整同步给客户端，使 JEI 能持有
 * 全部配方对象并即时隐藏 / 显示），通过 {@code RecipeManagerMixin} 在按类型查询配方时依据当前配置
 * 动态过滤结果。配置修改（例如首次运行选择玩法模式）只需刷新过滤缓存，不再调用
 * {@code MinecraftServer.reloadResources} 重载全部数据包与 KubeJS 脚本，也不会向客户端重发整张
 * 配方表导致 JEI 重建全部配方而长时间卡死。
 * <p>
 * 客户端在收到配置同步后，用同一套规则本地重建配方书集合并通过可选的 JEI 插件隐藏 / 显示配方，
 * 因此无需等待服务端重载或重新同步配方。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class CraftingDisableHandler {

    /** 昂贵版本配方 ID 后缀（例如 shield_gy_expensive） */
    public static final String EXPENSIVE_SUFFIX = RecipeVariantRules.EXPENSIVE_SUFFIX;
    /** 游戏内配置项 ID：合成禁用模式 */
    private static final String CONFIG_DISABLE_MODE = "crafting_disable.disableCraftingMode";
    /** 游戏内配置项 ID：昂贵配方版本 */
    private static final String CONFIG_EXPENSIVE_RECIPES = "crafting_disable.expensiveRecipes";
    /** 最近一次服务端配方加载得到的全部配方 ID（未过滤） */
    private static volatile Set<ResourceLocation> knownRecipeIds = Set.of();
    /** 最近一次服务端配方加载使用的注册表访问器 */
    private static volatile RegistryAccess serverRegistryAccess;
    /** 过滤规则版本号；配置或定义变化时递增，使服务端 RecipeManager 的过滤缓存失效 */
    private static volatile int recipeFilterRevision;
    /** 本次资源重载创建、尚未在标签更新阶段完成安装的服务器资源 */
    private static volatile ReloadableServerResources pendingServerResources;

    private CraftingDisableHandler() {}

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        // 仅记录本次重载新建的资源；过滤规则需等待所有重载监听器（尤其是定义加载）执行完毕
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
        // 此时服务器资源已完成重载，且 definitions/config 已由监听器刷新
        installServerFilter(serverResources.getRecipeManager(), event.getRegistryAccess());
        UpgradeManager.clearRecipeCaches();
    }

    /** 兜底：若初始资源加载阶段未经过数据包重载事件，服务器启动完成时补装过滤 */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        RecipeManager recipeManager = server.getRecipeManager();
        boolean installed = recipeManager instanceof RecipeFilterAccess access
                && access.gytrinket$isRecipeFilterEnabled();
        if (!installed || serverRegistryAccess == null) {
            installServerFilter(recipeManager, server.registryAccess());
            UpgradeManager.clearRecipeCaches();
        }
    }

    /** 该配置项变化后是否需要刷新配方规则以应用合成禁用 / 昂贵配方 */
    public static boolean requiresRecipeReload(String configId) {
        return CONFIG_DISABLE_MODE.equals(configId) || CONFIG_EXPENSIVE_RECIPES.equals(configId);
    }

    /**
     * 配置变更后立即应用新的合成禁用 / 昂贵配方规则。
     * <p>
     * 不重载数据包、不重发整张配方表：服务端查询过滤依据当前配置即时生效，客户端由配置同步包
     * 触发本地配方书与 JEI 显示的增量刷新。
     */
    public static void applyRecipeConfigChange(MinecraftServer server) {
        if (server != null) {
            installServerFilter(server.getRecipeManager(), server.registryAccess());
        } else {
            invalidateRecipeFilter();
        }
        UpgradeManager.clearRecipeCaches();
    }

    /** 标记服务端 RecipeManager 使用动态过滤，并记录完整配方 ID 集合与注册表访问器 */
    private static void installServerFilter(RecipeManager recipeManager, RegistryAccess access) {
        Set<ResourceLocation> ids = new HashSet<>();
        for (Recipe<?> recipe : recipeManager.getRecipes()) {
            ids.add(recipe.getId());
        }
        knownRecipeIds = Set.copyOf(ids);
        serverRegistryAccess = access;
        if (recipeManager instanceof RecipeFilterAccess accessor) {
            accessor.gytrinket$enableRecipeFilter();
        }
        invalidateRecipeFilter();
    }

    /** 清空服务端过滤缓存（配置或数据驱动定义变化后调用） */
    public static void invalidateRecipeFilter() {
        recipeFilterRevision++;
    }

    public static int recipeFilterRevision() {
        return recipeFilterRevision;
    }

    /** 服务端 RecipeManager 查询过滤使用：按当前配置判断配方是否生效 */
    public static boolean isServerRecipeActive(Recipe<?> recipe) {
        RegistryAccess access = serverRegistryAccess;
        if (access == null) {
            return true;
        }
        return isRecipeActive(recipe, access, knownRecipeIds);
    }

    /** 按当前配置过滤出生效配方（客户端重建配方书与 JEI 显示使用） */
    public static List<Recipe<?>> filterActiveRecipes(Collection<Recipe<?>> recipes, RegistryAccess access) {
        Set<ResourceLocation> allIds = new HashSet<>(recipes.size());
        for (Recipe<?> recipe : recipes) {
            allIds.add(recipe.getId());
        }
        List<Recipe<?>> kept = new ArrayList<>(recipes.size());
        for (Recipe<?> recipe : recipes) {
            if (isRecipeActive(recipe, access, allIds)) {
                kept.add(recipe);
            }
        }
        return kept;
    }

    /** 判断单个配方在当前配置下是否生效（昂贵变体 + 合成禁用） */
    public static boolean isRecipeActive(Recipe<?> recipe, RegistryAccess access, Set<ResourceLocation> allRecipeIds) {
        if (!RecipeVariantRules.isVariantAllowed(recipe.getId(), allRecipeIds, Config.areExpensiveRecipesEnabled())) {
            return false;
        }
        int mode = Config.DISABLE_CRAFTING_MODE.get();
        return mode <= 0 || !isCraftingDisabled(recipe, access, mode);
    }

    public static boolean isExpensiveRecipeId(ResourceLocation id) {
        return RecipeVariantRules.isExpensiveRecipeId(id);
    }

    public static ResourceLocation expensiveRecipeId(ResourceLocation id) {
        return RecipeVariantRules.expensiveRecipeId(id);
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
        ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(result.getItem());
        if (itemKey == null) {
            return false;
        }
        // 模式 1 不影响其他命名空间的输出，跳过后续属性、护盾和机制查询。
        if (mode == 1 && !itemKey.getNamespace().equals(gytrinket.MODID)) return false;
        String itemId = itemKey.toString();
        // 未注册本模组属性/特殊机制的物品不受影响
        if (!isRegisteredEffectItem(itemId, result.getItem())) {
            return false;
        }
        // 模式 2：所有注册了实际效果的物品
        if (mode == 2) {
            return true;
        }
        // 模式 1：仅本模组命名空间
        return itemKey.getNamespace().equals(gytrinket.MODID);
    }

    private static boolean isRegisteredEffectItem(String itemId, net.minecraft.world.item.Item item) {
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()
                && net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer() == null) {
            // 联机专用服务器客户端：没有服务端定义快照，使用已同步到客户端的定义与属性
            return com.gy_mod.gy_trinket.client.ClientRecipeDisplayHandler.isRegisteredEffectItemClient(itemId);
        }
        return QuickEquipEvent.isQuickEquipItem(itemId, item);
    }
}
