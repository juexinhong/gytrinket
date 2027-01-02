package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.blocks.ModBlocks;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.menu.LightPointCoreMenu;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.gytrinket.shared.crafting.RecipeVariantRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.gytrinket.gytrinket.gametest.CoreTestSupport.check;
import static com.gytrinket.gytrinket.gametest.ProjectileSplashTests.newPlayer;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class LightPointCoreHarvestTests {
    @GameTest(template = "verify_empty", batch = "light_point_core_harvest")
    public static void noCoreRecipes(GameTestHelper test) {
        var level = test.getLevel();
        var recipes = level.getRecipeManager();
        var id = ModItems.LIGHT_POINT_CORE.getId();
        check(test, recipes.byKey(id).isEmpty() && recipes.byKey(RecipeVariantRules.expensiveRecipeId(id)).isEmpty(),
                "Normal or expensive core recipe is still registered");
        for (var recipe : recipes.getRecipes()) {
            if (recipe.getResultItem().is(ModItems.LIGHT_POINT_CORE.get())) {
                test.fail("Unexpected core recipe " + recipe.getId());
            }
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "light_point_core_harvest")
    public static void emptyHandCanRemoveModuleBeforeMining(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        var player = newPlayer(test);
        try {
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(Vec3.atBottomCenterOf(pos.north(2)));
            player.getInventory().clearContent();
            var slots = PlayerStoreManager.getOrCreatePlayerStore(player).getItemHandler();
            var module = ModItems.SHIELD_AMPLIFIER_MODULE.get();
            slots.setStackInSlot(0, new ItemStack(module));
            level.setBlockAndUpdate(pos, ModBlocks.LIGHT_POINT_CORE.get().defaultBlockState());
            player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false));
            check(test, player.containerMenu instanceof LightPointCoreMenu, "Core menu did not open");
            player.containerMenu.quickMoveStack(player, 0);
            check(test, slots.getStackInSlot(0).isEmpty() && player.getInventory().countItem(module) == 1,
                    "Player could not remove an equipped module on site");
            player.closeContainer();
        } finally {
            CoreTestSupport.releasePlayer(player);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "light_point_core_harvest")
    public static void coreRequiresNetheriteAndDropsOnce(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        var area = new AABB(pos);
        var state = ModBlocks.LIGHT_POINT_CORE.get().defaultBlockState();
        check(test, state.requiresCorrectToolForDrops() && state.is(BlockTags.MINEABLE_WITH_PICKAXE)
                && state.is(Tags.Blocks.NEEDS_NETHERITE_TOOL) && !state.is(BlockTags.NEEDS_IRON_TOOL), "Core tool tags");
        var player = newPlayer(test);
        try {
            player.setGameMode(GameType.SURVIVAL);
            level.setBlockAndUpdate(pos, state);
            var diamondSilk = new ItemStack(Items.DIAMOND_PICKAXE);
            diamondSilk.enchant(Enchantments.SILK_TOUCH, 1);
            for (var tool : List.of(ItemStack.EMPTY, new ItemStack(Items.IRON_PICKAXE),
                    new ItemStack(Items.DIAMOND_PICKAXE), diamondSilk, new ItemStack(Items.NETHERITE_AXE))) {
                player.setItemInHand(InteractionHand.MAIN_HAND, tool);
                state.attack(level, pos, player);
                check(test, !state.canHarvestBlock(level, pos, player)
                        && state.getDestroyProgress(player, level, pos) == 0, "Wrong tool can mine core: " + tool);
                // Bypass progress to exercise the server's final check after a tool swap.
                player.gameMode.destroyBlock(pos);
                check(test, level.getBlockState(pos) == state && level.getEntitiesOfClass(ItemEntity.class, area).isEmpty(),
                        "Core removed or duplicated with " + tool);
            }

            var fortune = new ItemStack(Items.NETHERITE_PICKAXE);
            fortune.enchant(Enchantments.BLOCK_FORTUNE, 3);
            var silk = new ItemStack(Items.NETHERITE_PICKAXE);
            silk.enchant(Enchantments.SILK_TOUCH, 1);
            var worn = new ItemStack(Items.NETHERITE_PICKAXE);
            worn.setDamageValue(worn.getMaxDamage() - 1);
            for (var tool : List.of(new ItemStack(Items.NETHERITE_PICKAXE), fortune, silk, worn)) {
                level.setBlockAndUpdate(pos, state);
                player.setItemInHand(InteractionHand.MAIN_HAND, tool);
                check(test, state.canHarvestBlock(level, pos, player)
                        && state.getDestroyProgress(player, level, pos) > 0, "Cannot mine using " + tool);
                check(test, player.gameMode.destroyBlock(pos) && level.isEmptyBlock(pos), "Core remained after mining");
                var drops = level.getEntitiesOfClass(ItemEntity.class, area);
                check(test, drops.size() == 1 && drops.get(0).getItem().is(ModItems.LIGHT_POINT_CORE.get())
                        && drops.get(0).getItem().getCount() == 1, "Expected a single core with " + tool);
                drops.get(0).discard();
            }

            player.setGameMode(GameType.CREATIVE);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            level.setBlockAndUpdate(pos, state);
            player.gameMode.destroyBlock(pos);
            check(test, level.isEmptyBlock(pos) && level.getEntitiesOfClass(ItemEntity.class, area).isEmpty(),
                    "Creative removal must remain available without drops");
        } finally {
            CoreTestSupport.releasePlayer(player);
        }
        test.succeed();
    }
}
