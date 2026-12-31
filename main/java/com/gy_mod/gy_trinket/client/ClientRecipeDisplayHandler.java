package com.gy_mod.gy_trinket.client;

import com.gy_mod.gy_trinket.compat.jei.GyTrinketJeiPlugin;
import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.crafting.CraftingDisableHandler;
import com.gy_mod.gy_trinket.gytrinket;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.client.searchtree.SearchRegistry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RecipesUpdatedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * 客户端配方显示刷新。
 * <p>
 * 服务端始终把完整配方表同步给客户端（保留普通 / 昂贵 / 被禁用配方对象），客户端只按当前
 * 配置本地重建配方书集合，并通过可选的 JEI 插件隐藏或显示对应配方。配置变更（如首次运行
 * 选择玩法模式）因此不需要服务端重载数据包、重发整张配方表，也不会触发 JEI 全量重建导致卡死。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = net.minecraftforge.api.distmarker.Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientRecipeDisplayHandler {

    private static boolean configSyncedThisSession;
    private static int lastRefreshedDisableMode = Integer.MIN_VALUE;
    private static boolean lastRefreshedExpensive;

    private ClientRecipeDisplayHandler() {}

    /**
     * 收到服务端配置同步：首次同步或配方相关配置与上次刷新时不同则刷新显示。
     * 单人 / 局域网下客户端与服务端共享同一份静态 Config，不能依赖“接收前旧值”判断变化，
     * 因此这里与上次实际刷新时的配置状态比较。
     */
    public static void onConfigValuesSynced() {
        int mode = Config.DISABLE_CRAFTING_MODE.get();
        boolean expensive = Config.areExpensiveRecipesEnabled();
        if (!configSyncedThisSession
                || lastRefreshedDisableMode != mode
                || lastRefreshedExpensive != expensive) {
            configSyncedThisSession = true;
            refreshAll();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRecipesUpdated(RecipesUpdatedEvent event) {
        refreshAll();
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        resetSessionState();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        resetSessionState();
    }

    private static void resetSessionState() {
        configSyncedThisSession = false;
        lastRefreshedDisableMode = Integer.MIN_VALUE;
        lastRefreshedExpensive = false;
    }

    /** 依据当前配置重建客户端配方书集合并刷新 JEI 显示 */
    public static void refreshAll() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        lastRefreshedDisableMode = Config.DISABLE_CRAFTING_MODE.get();
        lastRefreshedExpensive = Config.areExpensiveRecipesEnabled();
        RecipeManager recipeManager = minecraft.level.getRecipeManager();
        RegistryAccess registryAccess = minecraft.level.registryAccess();
        List<Recipe<?>> activeRecipes = CraftingDisableHandler.filterActiveRecipes(
                recipeManager.getRecipes(), registryAccess);

        ClientRecipeBook recipeBook = minecraft.player.getRecipeBook();
        recipeBook.setupCollections(activeRecipes, registryAccess);
        for (RecipeCollection collection : recipeBook.getCollections()) {
            collection.updateKnownRecipes(recipeBook);
        }
        minecraft.populateSearchTree(SearchRegistry.RECIPE_COLLECTIONS, recipeBook.getCollections());
        if (minecraft.screen instanceof RecipeUpdateListener listener) {
            listener.recipesUpdated();
        }

        refreshJei();
    }

    private static void refreshJei() {
        if (ModList.get().isLoaded("jei")) {
            GyTrinketJeiPlugin.refresh();
        }
    }

    /**
     * 专用服务器客户端没有服务端定义快照，配方过滤判定需使用客户端同步的定义 / 物品属性。
     * 单人 / 局域网集成服务器环境下服务端定义就在同一 JVM 中，直接走服务端判定即可。
     */
    public static boolean isRegisteredEffectItemClient(String itemId) {
        if (com.gy_mod.gy_trinket.client.ClientItemAttributes.getItemAttributes(itemId) != null) {
            return true;
        }
        return !com.gy_mod.gy_trinket.core.defs.DefsManager.clientItemShieldTypes(itemId).isEmpty()
                || com.gy_mod.gy_trinket.core.defs.DefsManager.clientIsSpecialMechanic(itemId);
    }
}
