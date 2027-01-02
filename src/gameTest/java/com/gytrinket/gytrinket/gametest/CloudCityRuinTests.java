package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.blocks.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayDeque;
import java.util.HashSet;

import static com.gytrinket.gytrinket.core.world.CloudCityRuinLayout.*;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class CloudCityRuinTests {
    @GameTest(template = "empty", batch = "cloud_city_ruin")
    public static void glassOnlyInTwoFlatWindows(GameTestHelper test) {
        // Inspect the finished layout, including damaged walls, submerged floors, crown, branches and pedestal.
        for (BlockPos pos : BlockPos.betweenClosed(-RADIUS, BOTTOM, -RADIUS, RADIUS, TOP, RADIUS)) {
            var state = LAYOUT.at(pos.getX(), pos.getY(), pos.getZ());
            int x = Math.abs(pos.getX());
            boolean window = pos.getZ() == 11 && pos.getY() >= 7 && pos.getY() <= 9 && x >= 1 && x <= 3;
            if (window) {
                test.assertTrue(state != null && state.is(Blocks.GLASS), "Expected plain glass at " + pos);
            } else if (state != null && (state.getBlock() instanceof TransparentBlock
                    || state.getBlock() instanceof StainedGlassPaneBlock || state.is(Blocks.GLASS_PANE))) {
                test.fail("Unexpected glazing at " + pos + " " + state);
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "cloud_city_ruin")
    public static void drownedTowerHasOneReachableCore(GameTestHelper test) {
        int cores = 0;
        var remaining = new HashSet<BlockPos>();
        for (BlockPos pos : BlockPos.betweenClosed(-RADIUS, BOTTOM, -RADIUS, RADIUS, TOP, RADIUS)) {
            var state = LAYOUT.at(pos.getX(), pos.getY(), pos.getZ());
            if (state == null || state.is(Blocks.WATER)) continue;
            if (state.is(ModBlocks.LIGHT_POINT_CORE.get())) cores++;
            test.assertTrue(!state.is(BlockTags.LEAVES) && !state.is(ModBlocks.GOLDEN_LEAVES.get()), "Living canopy");
            remaining.add(pos.immutable());
        }
        test.assertTrue(cores == 1 && LAYOUT.at(0, 1, 0).is(ModBlocks.LIGHT_POINT_CORE.get())
                && LAYOUT.at(0, 0, 0).is(ModBlocks.INLAID_SLATE.get()), "Missing or misplaced tower core");
        for (int z = -24; z < 0; z++) {
            for (int x = -1; x <= 1; x++) {
                var floor = LAYOUT.at(x, 0, z);
                test.assertTrue(floor != null && floor.getFluidState().isEmpty()
                        && LAYOUT.at(x, 1, z) == null && LAYOUT.at(x, 2, z) == null, "Blocked causeway at " + z);
            }
        }
        for (int y = BOTTOM + 1; y < 0; y++) {
            test.assertTrue(LAYOUT.at(0, y, 0).is(Blocks.WATER), "Air pocket below the core at " + y);
        }
        // Every broken arch, window and dead branch must still have a face connection to the tower.
        var queue = new ArrayDeque<BlockPos>();
        queue.add(BlockPos.ZERO);
        remaining.remove(BlockPos.ZERO);
        while (!queue.isEmpty()) {
            var pos = queue.removeFirst();
            for (Direction side : Direction.values()) {
                var next = pos.relative(side);
                if (remaining.remove(next)) queue.addLast(next);
            }
        }
        if (!remaining.isEmpty()) test.fail("Detached ruin blocks " + remaining.size() + " at "
                + remaining.stream().limit(20).toList());
        test.succeed();
    }
}
