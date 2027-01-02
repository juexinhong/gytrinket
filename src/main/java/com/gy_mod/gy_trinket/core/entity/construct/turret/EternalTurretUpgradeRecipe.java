package com.gy_mod.gy_trinket.core.entity.construct.turret;

import com.gy_mod.gy_trinket.items.ModItems;
import com.gy_mod.gy_trinket.items.PortableTurretPackItem;
import com.gy_mod.gy_trinket.registry.ModRecipes;
import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/** 使用原版无序配方的材料、配方书展示与网络格式，只在合成时继承包装状态。 */
public final class EternalTurretUpgradeRecipe extends ShapelessRecipe {
    private EternalTurretUpgradeRecipe(ShapelessRecipe recipe) {
        super(recipe.getId(), recipe.getGroup(), recipe.category(),
                recipe.getResultItem(RegistryAccess.EMPTY), recipe.getIngredients());
    }

    @Override
    public ItemStack assemble(CraftingContainer input, RegistryAccess registries) {
        ItemStack result = super.assemble(input, registries);
        for (int i = 0; i < input.getContainerSize(); i++) {
            ItemStack pack = input.getItem(i);
            if (pack.is(ModItems.PORTABLE_TURRET_PACK.get())) {
                PortableTurretPackItem.copyStoredState(pack, result);
                break;
            }
        }
        return result;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ModRecipes.ETERNAL_TURRET_UPGRADE.get();
    }

    public static final class Serializer implements RecipeSerializer<EternalTurretUpgradeRecipe> {
        @Override
        public EternalTurretUpgradeRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new EternalTurretUpgradeRecipe(RecipeSerializer.SHAPELESS_RECIPE.fromJson(id, json));
        }

        @Override
        public EternalTurretUpgradeRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new EternalTurretUpgradeRecipe(RecipeSerializer.SHAPELESS_RECIPE.fromNetwork(id, buffer));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, EternalTurretUpgradeRecipe recipe) {
            RecipeSerializer.SHAPELESS_RECIPE.toNetwork(buffer, recipe);
        }
    }
}
