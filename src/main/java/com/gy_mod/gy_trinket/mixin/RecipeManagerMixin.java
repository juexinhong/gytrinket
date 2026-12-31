package com.gy_mod.gy_trinket.mixin;

import com.gy_mod.gy_trinket.core.crafting.CraftingDisableHandler;
import com.gy_mod.gy_trinket.core.crafting.RecipeFilterAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 服务端 RecipeManager 动态过滤：
 * 保留全部配方对象（登录时完整同步给客户端，供 JEI 隐藏 / 显示），但按当前合成禁用模式与
 * 昂贵配方开关过滤所有基于类型查询的结果（getRecipeFor / getAllRecipesFor / getRecipesFor）。
 * 配置变更时只需递增过滤版本号，无需重载数据包或重新同步整张配方表。
 */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin implements RecipeFilterAccess {

    @Unique
    private boolean gytrinket$recipeFilterEnabled;

    @Unique
    private int gytrinket$recipeFilterRevision = Integer.MIN_VALUE;

    @Unique
    private Map<RecipeType<?>, Map<ResourceLocation, ?>> gytrinket$filteredByType = new IdentityHashMap<>();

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
    private <C extends Container, T extends Recipe<C>> void gytrinket$filterByType(
            RecipeType<T> recipeType, CallbackInfoReturnable<Map<ResourceLocation, T>> cir) {
        if (!this.gytrinket$recipeFilterEnabled) {
            return;
        }
        int revision = CraftingDisableHandler.recipeFilterRevision();
        if (this.gytrinket$recipeFilterRevision != revision) {
            this.gytrinket$filteredByType.clear();
            this.gytrinket$recipeFilterRevision = revision;
        }
        Map<ResourceLocation, T> current = cir.getReturnValue();
        Map<ResourceLocation, T> cached = (Map<ResourceLocation, T>) this.gytrinket$filteredByType.get(recipeType);
        if (cached == null) {
            if (current.isEmpty()) {
                cached = current;
            } else {
                Map<ResourceLocation, T> kept = new LinkedHashMap<>();
                for (Map.Entry<ResourceLocation, T> entry : current.entrySet()) {
                    if (CraftingDisableHandler.isServerRecipeActive(entry.getValue())) {
                        kept.put(entry.getKey(), entry.getValue());
                    }
                }
                cached = Collections.unmodifiableMap(kept);
            }
            this.gytrinket$filteredByType.put(recipeType, cached);
        }
        cir.setReturnValue(cached);
    }
}
