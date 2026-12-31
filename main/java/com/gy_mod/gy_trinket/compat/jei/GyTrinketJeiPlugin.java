package com.gy_mod.gy_trinket.compat.jei;

import com.gy_mod.gy_trinket.core.crafting.CraftingDisableHandler;
import com.gy_mod.gy_trinket.gytrinket;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * 可选 JEI 联动：客户端配方管理器始终保留完整配方对象，JEI 启动时会把它们全部登记；
 * 配置变化时通过 hideRecipes / unhideRecipes 即时隐藏或恢复本模组规则排除的配方，
 * 避免触发 JEI 全量重启（在大型整合包中会造成长时间卡死）。
 */
@JeiPlugin
public final class GyTrinketJeiPlugin implements IModPlugin {

    private static final ResourceLocation UID = new ResourceLocation(gytrinket.MODID, "recipe_visibility");

    private static IJeiRuntime runtime;
    /** 由本插件隐藏的配方对象（JEI 内部按对象引用比较，必须保留 RecipeManager 中的原始实例） */
    private static final Set<Recipe<?>> hiddenByUs = Collections.newSetFromMap(new IdentityHashMap<>());

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
        hiddenByUs.clear();
        refresh();
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
        hiddenByUs.clear();
    }

    /** 按客户端当前配置同步 JEI 中配方的隐藏 / 显示状态（需在主线程调用） */
    public static void refresh() {
        IJeiRuntime currentRuntime = runtime;
        if (currentRuntime == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        RecipeManager recipeManager = minecraft.level.getRecipeManager();
        RegistryAccess registryAccess = minecraft.level.registryAccess();
        Collection<Recipe<?>> allRecipes = recipeManager.getRecipes();

        Set<ResourceLocation> allRecipeIds = new HashSet<>(allRecipes.size());
        for (Recipe<?> recipe : allRecipes) {
            allRecipeIds.add(recipe.getId());
        }

        Set<Recipe<?>> inactive = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Recipe<?> recipe : allRecipes) {
            if (!CraftingDisableHandler.isRecipeActive(recipe, registryAccess, allRecipeIds)) {
                inactive.add(recipe);
            }
        }

        Set<Recipe<?>> newlyHidden = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Recipe<?> recipe : inactive) {
            if (hiddenByUs.add(recipe)) {
                newlyHidden.add(recipe);
            }
        }
        Set<Recipe<?>> newlyShown = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Recipe<?> recipe : new ArrayList<>(hiddenByUs)) {
            if (!inactive.contains(recipe)) {
                hiddenByUs.remove(recipe);
                newlyShown.add(recipe);
            }
        }

        IRecipeManager jeiRecipeManager = currentRuntime.getRecipeManager();
        apply(jeiRecipeManager, RecipeTypes.CRAFTING, RecipeType.CRAFTING, CraftingRecipe.class, newlyHidden, true);
        apply(jeiRecipeManager, RecipeTypes.CRAFTING, RecipeType.CRAFTING, CraftingRecipe.class, newlyShown, false);
        apply(jeiRecipeManager, RecipeTypes.SMELTING, RecipeType.SMELTING, SmeltingRecipe.class, newlyHidden, true);
        apply(jeiRecipeManager, RecipeTypes.SMELTING, RecipeType.SMELTING, SmeltingRecipe.class, newlyShown, false);
        apply(jeiRecipeManager, RecipeTypes.BLASTING, RecipeType.BLASTING, BlastingRecipe.class, newlyHidden, true);
        apply(jeiRecipeManager, RecipeTypes.BLASTING, RecipeType.BLASTING, BlastingRecipe.class, newlyShown, false);
        apply(jeiRecipeManager, RecipeTypes.SMOKING, RecipeType.SMOKING, SmokingRecipe.class, newlyHidden, true);
        apply(jeiRecipeManager, RecipeTypes.SMOKING, RecipeType.SMOKING, SmokingRecipe.class, newlyShown, false);
        apply(jeiRecipeManager, RecipeTypes.CAMPFIRE_COOKING, RecipeType.CAMPFIRE_COOKING, CampfireCookingRecipe.class, newlyHidden, true);
        apply(jeiRecipeManager, RecipeTypes.CAMPFIRE_COOKING, RecipeType.CAMPFIRE_COOKING, CampfireCookingRecipe.class, newlyShown, false);
        apply(jeiRecipeManager, RecipeTypes.STONECUTTING, RecipeType.STONECUTTING, StonecutterRecipe.class, newlyHidden, true);
        apply(jeiRecipeManager, RecipeTypes.STONECUTTING, RecipeType.STONECUTTING, StonecutterRecipe.class, newlyShown, false);
        apply(jeiRecipeManager, RecipeTypes.SMITHING, RecipeType.SMITHING, SmithingRecipe.class, newlyHidden, true);
        apply(jeiRecipeManager, RecipeTypes.SMITHING, RecipeType.SMITHING, SmithingRecipe.class, newlyShown, false);
    }

    private static <T> void apply(IRecipeManager jeiRecipeManager,
                                  mezz.jei.api.recipe.RecipeType<T> jeiType,
                                  RecipeType<?> minecraftType,
                                  Class<T> recipeClass,
                                  Collection<Recipe<?>> changedRecipes,
                                  boolean hide) {
        if (changedRecipes.isEmpty()) {
            return;
        }
        List<T> matching = new ArrayList<>();
        for (Recipe<?> recipe : changedRecipes) {
            if (recipe.getType() == minecraftType && recipeClass.isInstance(recipe)) {
                matching.add(recipeClass.cast(recipe));
            }
        }
        if (matching.isEmpty()) {
            return;
        }
        if (hide) {
            jeiRecipeManager.hideRecipes(jeiType, matching);
        } else {
            jeiRecipeManager.unhideRecipes(jeiType, matching);
        }
    }
}
