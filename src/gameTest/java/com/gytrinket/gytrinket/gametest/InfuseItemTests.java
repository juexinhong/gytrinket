package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.shared.crafting.RecipeVariantRules;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class InfuseItemTests {
    @GameTest(template = "verify_empty", batch = "infuse_item")
    public static void infuseDefinitionAndRecipes(GameTestHelper test) {
        var level = test.getLevel();
        var id = ModItems.INFUSE_MODULE.getId();
        String item = id.toString();
        if (!Config.isInfuseItem(ModItems.INFUSE_MODULE.get())
                || !DefsManager.getItemSet("primary_shield_amplification_items").contains(item)) {
            test.fail("Missing Infuse item set");
        }
        var required = List.of(List.of("gytrinket:electric_energy_release_module"), List.of("gytrinket:giant_star_module"));
        if (!required.equals(DefsManager.getDependenciesAll().get(item))) test.fail("Missing Infuse prerequisites");
        if (MechanicValueDefs.getParams("infuse_items").size() != 4) test.fail("Missing Infuse parameter");
        for (var param : MechanicValueDefs.getParams("infuse_items")) {
            double actual = DefsQueries.resolveMechanicValueForItem(level.getServer(), item, "infuse_items", param.key(), -1);
            if (actual != param.defaultValue()) test.fail("Unexpected Infuse definition for " + param.key());
        }
        for (var recipeId : List.of(id, RecipeVariantRules.expensiveRecipeId(id))) {
            var recipe = level.getRecipeManager().byKey(recipeId).orElseThrow();
            var output = recipe.getResultItem();
            if (!output.is(ModItems.INFUSE_MODULE.get()) || output.getCount() != 1) test.fail("Output of " + recipeId);
            var ring = recipeId.equals(id) ? Items.OBSIDIAN : Items.CRYING_OBSIDIAN;
            var slots = recipe.getIngredients();
            if (slots.size() != 9) test.fail("Expected a full grid for " + recipeId);
            for (int i = 0; i < 9; i++) {
                var ingredient = i == 4 ? ModItems.LIGHT_BULB.get() : ring;
                if (!slots.get(i).test(new ItemStack(ingredient))) test.fail("Slot " + i + " of " + recipeId);
            }
        }
        test.succeed();
    }
}
