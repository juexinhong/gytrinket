package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.blocks.CloudBlock;
import com.gytrinket.gytrinket.blocks.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class IslandBuildingTests {
    @GameTest(template = "empty", batch = "island_building")
    public static void cityMaterialsAndClouds(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        for (var entry : List.of(ModBlocks.INLAID_SLATE, ModBlocks.GOLDEN_LEAVES, ModBlocks.ARCHIVE_STANDARD,
                ModBlocks.AMBER_GLASS, ModBlocks.AMBER_GLASS_PANE, ModBlocks.STAR_GLASS, ModBlocks.STAR_GLASS_PANE,
                ModBlocks.GILDED_LAMP, ModBlocks.CLOUD_SILVER, ModBlocks.CLOUD_LILAC, ModBlocks.CLOUD_PEARL,
                ModBlocks.CLOUD_SHADOW, ModBlocks.CLOUD_WISP)) {
            var block = entry.get();
            var id = entry.getId();
            var recipe = level.getRecipeManager().byKey(id).orElseThrow(() -> new AssertionError("No recipe for " + id));
            test.assertTrue(recipe.value().getResultItem(level.registryAccess()).is(block.asItem()), "Wrong output for " + id);
            var unlock = id.withPrefix("recipes/building_blocks/");
            test.assertTrue(level.getServer().getAdvancements().get(unlock) != null, "No recipe unlock for " + id);
            test.assertTrue(BuiltInLootTables.EMPTY.equals(block.getLootTable())
                    && Block.getDrops(block.defaultBlockState(), level, pos, null).isEmpty(), "Mining loot for " + id);
            if (!(block instanceof CloudBlock)) continue;

            var state = block.defaultBlockState();
            level.setBlock(pos, state, 2);
            test.assertTrue(state.getCollisionShape(level, pos).isEmpty() && !state.getShape(level, pos).isEmpty(),
                    "Cloud must be selectable without collision: " + id);
            test.assertTrue(state.isPathfindable(PathComputationType.LAND)
                    && state.isPathfindable(PathComputationType.AIR), "Cloud obstructs paths: " + id);
            var cow = EntityType.COW.create(level);
            cow.moveTo(pos.getX() - 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
            cow.move(MoverType.SELF, new Vec3(2, 0, 0));
            test.assertTrue(cow.getX() > pos.getX() + 1.49, "Mob blocked by " + id);
            cow.discard();
        }
        test.succeed();
    }
}
