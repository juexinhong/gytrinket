package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.blocks.LightPointCoreBlockEntity;
import com.gytrinket.gytrinket.blocks.ModBlocks;
import com.gytrinket.gytrinket.core.world.IslandTeleporter;
import com.gytrinket.gytrinket.core.world.TownTemplatePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import static com.gytrinket.gytrinket.gametest.CoreTestSupport.check;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class CloudCityTravelTests {
    @GameTest(template = "verify_empty", batch = "cloud_city_travel")
    public static void towerCoreAndEmptyPedestalReturnToLatestEntry(GameTestHelper test) {
        var overworld = test.getLevel();
        var island = overworld.getServer().getLevel(IslandTeleporter.ISLAND_DIMENSION);
        check(test, island != null, "Missing island dimension");
        var entry = test.absolutePos(new BlockPos(3, 1, 4));
        var floor = entry.north(2).below();
        var originalEntry = overworld.getBlockState(entry);
        var originalFloor = overworld.getBlockState(floor);
        var player = ProjectileSplashTests.newPlayer(test);
        try {
            overworld.setBlockAndUpdate(entry, ModBlocks.LIGHT_POINT_CORE.get().defaultBlockState());
            overworld.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            player.setGameMode(GameType.SURVIVAL);
            var first = Vec3.atBottomCenterOf(floor.above());
            player.setPos(first);
            player.setShiftKeyDown(true);
            interact(player, entry);
            var gate = new Vec3(-8.5, TownTemplatePlacer.LIFT + 46, -158.5);
            check(test, player.getLevel() == island && player.position().equals(gate),
                    "First visit should arrive at the north gate, got " + player.position());

            var tower = IslandTeleporter.TOWER_CORE;
            var core = island.getBlockState(tower);
            check(test, core.is(ModBlocks.LIGHT_POINT_CORE.get())
                            && island.getBlockEntity(tower) instanceof LightPointCoreBlockEntity,
                    "Tower must generate a usable core");
            check(test, island.getBlockState(tower.below()).is(ModBlocks.STAR_GLASS.get()),
                    "Tower core should stand on star glass");
            var landing = Vec3.atBottomCenterOf(tower.north(2));
            player.setPos(landing);
            check(test, island.noCollision(player) && !island.isEmptyBlock(tower.north(2).below()),
                    "Player needs standing room beside the tower core");
            interact(player, tower);
            check(test, player.getLevel() == overworld && player.position().equals(first),
                    "Tower core should return the player to their entry point");

            var second = first.add(0.125, 0, 0);
            player.setPos(second);
            interact(player, entry);
            check(test, player.getLevel() == island && player.position().equals(landing),
                    "Subsequent visits should resume at the last island position");
            try {
                island.removeBlock(tower, false);
                player.setShiftKeyDown(false);
                interact(player, tower.below());
                check(test, player.getLevel() == island, "Ordinary use of the glass should not teleport");
                player.setShiftKeyDown(true);
                player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK));
                interact(player, tower.below());
                check(test, player.getLevel() == island, "Pedestal requires two empty hands");
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                interact(player, tower.below());
                check(test, player.getLevel() == overworld && player.position().equals(second),
                        "Empty pedestal should return the player to the latest entry point");
                check(test, island.isEmptyBlock(tower), "Returning must not regenerate the missing core");
            } finally {
                island.setBlockAndUpdate(tower, core);
            }
        } finally {
            CoreTestSupport.releasePlayer(player);
            overworld.setBlockAndUpdate(entry, originalEntry);
            overworld.setBlockAndUpdate(floor, originalFloor);
        }
        test.succeed();
    }

    private static void interact(ServerPlayer player, BlockPos pos) {
        var hit = new BlockHitResult(Vec3.upFromBottomCenterOf(pos, 1), Direction.UP, pos, false);
        player.gameMode.useItemOn(player, player.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }
}
