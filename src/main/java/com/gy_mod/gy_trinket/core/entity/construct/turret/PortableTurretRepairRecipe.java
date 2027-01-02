package com.gy_mod.gy_trinket.core.entity.construct.turret;

import com.gy_mod.gy_trinket.items.ModItems;
import com.gy_mod.gy_trinket.items.PortableTurretPackItem;
import com.gy_mod.gy_trinket.registry.ModRecipes;
import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

/**
 * 便携炮台包装工作台修复配方：
 * 1 个受损的「便携炮台包装」与至少 1 个「炮台零件」合成，炮台一次恢复满血。
 * <p>
 * 明确限制：
 * <ul>
 *   <li>仅匹配受损的 {@link PortableTurretPackItem}，满血包装不可重复合成浪费零件；</li>
 *   <li>绝不接受「空便携炮台包装」，空包装无法通过合成变回便携炮台包装。</li>
 * </ul>
 */
public class PortableTurretRepairRecipe implements CraftingRecipe {

    private final ResourceLocation id;

    public PortableTurretRepairRecipe(ResourceLocation id) {
        this.id = id;
    }

    @Override
    public ResourceLocation getId() {
        return id;
    }

    @Override
    public boolean matches(CraftingContainer input, Level level) {
        return !findDamagedPack(input).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingContainer input, net.minecraft.core.RegistryAccess registries) {
        ItemStack pack = findDamagedPack(input);
        if (pack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack result = pack.copy();
        result.setCount(1);
        PortableTurretPackItem.setFullHealth(result);
        return result;
    }

    private static ItemStack findDamagedPack(CraftingContainer input) {
        ItemStack pack = ItemStack.EMPTY;
        boolean hasPart = false;

        for (int i = 0; i < input.getContainerSize(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.getItem() instanceof PortableTurretPackItem) {
                if (!pack.isEmpty()) {
                    return ItemStack.EMPTY;
                }
                pack = stack;
            } else if (stack.is(ModItems.TURRET_PART.get())) {
                hasPart = true;
            } else {
                // 含空便携炮台包装或任何其它物品均直接拒绝
                return ItemStack.EMPTY;
            }
        }

        return hasPart && PortableTurretPackItem.isTurretDamaged(pack) ? pack : ItemStack.EMPTY;
    }

    @Override
    public ItemStack getResultItem(net.minecraft.core.RegistryAccess registries) {
        return new ItemStack(ModItems.PORTABLE_TURRET_PACK.get());
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public CraftingBookCategory category() {
        return CraftingBookCategory.MISC;
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<? extends PortableTurretRepairRecipe> getSerializer() {
        return ModRecipes.PORTABLE_TURRET_REPAIR.get();
    }

    @Override
    public RecipeType<CraftingRecipe> getType() {
        return RecipeType.CRAFTING;
    }

    public static class Serializer implements RecipeSerializer<PortableTurretRepairRecipe> {
        @Override
        public PortableTurretRepairRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new PortableTurretRepairRecipe(id);
        }

        @Override
        public PortableTurretRepairRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new PortableTurretRepairRecipe(id);
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, PortableTurretRepairRecipe recipe) {}
    }
}
