package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.items.PortableTurretPackItem;
import com.gytrinket.gytrinket.registry.ModRecipes;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/** 使用原版无序配方的材料、配方书展示与网络格式，只在合成时继承包装状态。 */
public final class EternalTurretUpgradeRecipe extends ShapelessRecipe {
    private EternalTurretUpgradeRecipe(ShapelessRecipe recipe) {
        super(recipe.getGroup(), recipe.category(), recipe.getResultItem(RegistryAccess.EMPTY), recipe.getIngredients());
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack result = super.assemble(input, registries);
        for (int i = 0; i < input.size(); i++) {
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
        private final MapCodec<EternalTurretUpgradeRecipe> codec = RecipeSerializer.SHAPELESS_RECIPE.codec()
                .xmap(EternalTurretUpgradeRecipe::new, recipe -> recipe);
        private final StreamCodec<RegistryFriendlyByteBuf, EternalTurretUpgradeRecipe> stream =
                RecipeSerializer.SHAPELESS_RECIPE.streamCodec().map(EternalTurretUpgradeRecipe::new, recipe -> recipe);

        @Override
        public MapCodec<EternalTurretUpgradeRecipe> codec() {
            return codec;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, EternalTurretUpgradeRecipe> streamCodec() {
            return stream;
        }
    }
}
