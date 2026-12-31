package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.crafting.CraftingDisableHandler;
import com.gytrinket.gytrinket.core.crafting.RecipeFilterAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 服务端 RecipeManager 动态过滤：
 * 保留全部配方对象（登录时完整同步给客户端，供 JEI 隐藏 / 显示），但按当前合成禁用模式与
 * 昂贵配方开关过滤所有基于类型查询的结果，并让带缓存 lastRecipe 的查询忽略已失效的缓存项。
 * 配置变更时只需递增过滤版本号，无需重载数据包或重新同步整张配方表。
 */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin implements RecipeFilterAccess {

    @Unique
    private boolean gytrinket$recipeFilterEnabled;

    @Unique
    private int gytrinket$recipeFilterRevision = Integer.MIN_VALUE;

    @Unique
    private Map<RecipeType<?>, Collection<?>> gytrinket$filteredByType = new IdentityHashMap<>();

    @Override
    public void gytrinket$enableRecipeFilter() {
        this.gytrinket$recipeFilterEnabled = true;
        this.gytrinket$recipeFilterRevision = Integer.MIN_VALUE;
        this.gytrinket$filteredByType = new IdentityHashMap<>();
    }

    @Override
    public boolean gytrinket$isRecipeFilterEnabled() {
        return this.gytrinket$recipeFilterEnabled;
    }

    @Inject(method = "byType", at = @At("RETURN"), cancellable = true)
    @SuppressWarnings({"unchecked", "rawtypes"})
    private <T extends Recipe<?>> void gytrinket$filterByType(
            RecipeType<T> recipeType, CallbackInfoReturnable<Collection<RecipeHolder<T>>> cir) {
        if (!this.gytrinket$recipeFilterEnabled) {
            return;
        }
        int revision = CraftingDisableHandler.recipeFilterRevision();
        if (this.gytrinket$recipeFilterRevision != revision) {
            this.gytrinket$filteredByType.clear();
            this.gytrinket$recipeFilterRevision = revision;
        }
        Collection<RecipeHolder<T>> current = cir.getReturnValue();
        Collection<RecipeHolder<T>> cached = (Collection<RecipeHolder<T>>) this.gytrinket$filteredByType.get(recipeType);
        if (cached == null) {
            List<RecipeHolder<T>> kept = new ArrayList<>(current.size());
            for (RecipeHolder<T> holder : current) {
                if (CraftingDisableHandler.isServerRecipeActive(holder)) {
                    kept.add(holder);
                }
            }
            cached = Collections.unmodifiableList(kept);
            this.gytrinket$filteredByType.put(recipeType, cached);
        }
        cir.setReturnValue(cached);
    }

    /** 缓存查询可能持有配置切换前选中的 lastRecipe，已失效时清空以回退到过滤后的配方集合 */
    @ModifyVariable(
            method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/crafting/RecipeHolder;)Ljava/util/Optional;",
            at = @At("HEAD"), argsOnly = true)
    private RecipeHolder<?> gytrinket$filterLastRecipe(RecipeHolder<?> lastRecipe) {
        if (this.gytrinket$recipeFilterEnabled && lastRecipe != null
                && !CraftingDisableHandler.isServerRecipeActive(lastRecipe)) {
            return null;
        }
        return lastRecipe;
    }
}
