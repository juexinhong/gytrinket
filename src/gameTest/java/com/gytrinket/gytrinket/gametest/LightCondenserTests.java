package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.menu.LightPointCoreMenu;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.gytrinket.gytrinket.storage.datacenter.PlayerDataCenter;
import com.gytrinket.gytrinket.storage.datacenter.PlayerDataStorage;
import com.gytrinket.gytrinket.storage.datacenter.slot.LightPointStoreSlot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import static com.gytrinket.gytrinket.gametest.ProjectileSplashTests.newPlayer;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class LightCondenserTests {
    private static void releasePlayer(ServerPlayer player) {
        ProjectileSplashTests.onlinePlayers(player).remove(player.getUUID());
        PlayerDataCenter.clearPlayerData(player.getUUID());
        PlayerDataStorage.get(player.getServer()).removePlayerData(player.getUUID());
    }

    @GameTest(template = "verify_empty", batch = "light_condenser")
    public static void condenserUseAndSave(GameTestHelper test) {
        var player = newPlayer(test);
        player.setGameMode(GameType.SURVIVAL);
        var store = PlayerStoreManager.getOrCreatePlayerStore(player);
        var stacks = store.getItemHandler();
        stacks.setStackInSlot(26, new ItemStack(Items.EMERALD));
        var stack = new ItemStack(ModItems.LIGHT_CONDENSER.get(), 4);
        player.setItemInHand(InteractionHand.OFF_HAND, stack);
        for (int i = 1; i <= 4; i++) {
            stack.use(test.getLevel(), player, InteractionHand.OFF_HAND);
            int used = Math.min(i, 3);
            if (store.getExpansionCount() != used || stacks.getSlots() != 27 + used
                    || player.getOffhandItem().getCount() != 4 - used || !stacks.getStackInSlot(26).is(Items.EMERALD)) {
                test.fail("Unexpected capacity, cost or contents after use " + i);
            }
        }
        var serializer = new LightPointStoreSlot();
        var tag = new CompoundTag();
        serializer.saveToNBT(tag, store);
        var emptyTail = serializer.loadFromNBT(tag);
        if (emptyTail.getItemHandler().getSlots() != 30 || emptyTail.tryExpand(1)) {
            test.fail("A lower limit must preserve earned slots, including empty ones");
        }
        stacks.setStackInSlot(29, new ItemStack(Items.DIAMOND));
        var backup = serializer.loadFromNBT(PlayerStoreManager.saveToNBT(player));
        if (backup.getExpansionCount() != 3 || !backup.getItemHandler().getStackInSlot(29).is(Items.DIAMOND))
            test.fail("Core snapshot did not preserve expanded slot");
        var storage = PlayerDataStorage.get(player.getServer());
        var previous = new CompoundTag();
        previous.putString("other", "preserve");
        storage.putPlayerData(player.getUUID(), previous);
        net.minecraftforge.event.ForgeEventFactory.firePlayerSavingEvent(player, new java.io.File("."), player.getStringUUID());
        var saved = storage.getPlayerData(player.getUUID());
        var online = serializer.loadFromNBT(saved.getCompound(serializer.getKey()));
        if (!"preserve".equals(saved.getString("other")) || online == null || online.getExpansionCount() != 3
                || !online.getItemHandler().getStackInSlot(29).is(Items.DIAMOND)) test.fail("Expanded core not saved online");
        serializer.saveToNBT(tag, store);
        var loaded = serializer.loadFromNBT(tag);
        if (!loaded.getItemHandler().getStackInSlot(29).is(Items.DIAMOND)
                || !loaded.getItemHandler().getStackInSlot(26).is(Items.EMERALD)
                || loaded.tryExpand(3) || !loaded.tryExpand(4)) test.fail("Expansion or inventory lost on reload");
        var legacy = new CompoundTag();
        legacy.putUUID("playerUUID", player.getUUID());
        var old = serializer.loadFromNBT(legacy);
        if (old.getItemHandler().getSlots() != 27 || old.tryExpand(0)) test.fail("Legacy capacity or disabled expansion");
        releasePlayer(player);
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "light_condenser")
    public static void condenserIsItemOnly(GameTestHelper test) {
        var item = ModItems.LIGHT_CONDENSER.get();
        // An upgraded Forge world may retain the old block ID as a dummy AirBlock.
        var block = ForgeRegistries.BLOCKS.getValue(ModItems.LIGHT_CONDENSER.getId());
        if (item instanceof BlockItem || (block != null && !(block instanceof AirBlock)))
            test.fail("Condenser must only be registered as an item");

        var level = test.getLevel();
        var player = newPlayer(test);
        try {
            player.setGameMode(GameType.SURVIVAL);
            var store = PlayerStoreManager.getOrCreatePlayerStore(player);
            var hand = InteractionHand.MAIN_HAND;
            player.setItemInHand(hand, new ItemStack(item, 4));
            var pos = test.absolutePos(new BlockPos(2, 2, 2));
            var floor = pos.below();
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            player.setPos(Vec3.atBottomCenterOf(pos.north(2)));
            var top = new BlockHitResult(Vec3.atCenterOf(floor).relative(Direction.UP, 0.5), Direction.UP, floor, false);

            // Simulate the normal client fallback from an unhandled block click to item use.
            for (int i = 0; i <= 4; i++) {
                player.setShiftKeyDown(i == 0 || i == 4);
                var result = player.gameMode.useItemOn(player, level, player.getMainHandItem(), hand, top);
                if (result == InteractionResult.PASS)
                    player.gameMode.useItem(player, level, player.getMainHandItem(), hand);
                int used = Math.min(i, 3);
                if (!level.isEmptyBlock(pos) || !level.getBlockState(floor).is(Blocks.STONE)
                        || store.getExpansionCount() != used || player.getMainHandItem().getCount() != 4 - used)
                    test.fail("Unexpected placement, expansion or cost after ground click " + i);
            }
        } finally {
            releasePlayer(player);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "light_condenser")
    public static void expandedCoreTransfers(GameTestHelper test) {
        var player = newPlayer(test);
        for (int count : new int[]{27, 28, 30, 36, 37, 46, 54}) {
            var core = new SimpleContainer(count);
            for (int s = 0; s < count - 1; s++) core.setItem(s, new ItemStack(Items.STONE, 64));
            player.getInventory().clearContent();
            player.getInventory().setItem(9, new ItemStack(Items.DIAMOND));
            var menu = new LightPointCoreMenu(1, player.getInventory(), core);
            if (menu.slots.size() != count + 36 || menu.coreSlotCount() != count
                    || menu.getSlot(count - 1).y + 18 >= menu.getSlot(count).y) test.fail("Overlapping core " + count);
            menu.quickMoveStack(player, count);
            if (!core.getItem(count - 1).is(Items.DIAMOND)) test.fail("Could not fill new slot " + count);
            menu.quickMoveStack(player, count - 1);
            if (!core.getItem(count - 1).isEmpty() || player.getInventory().countItem(Items.DIAMOND) != 1)
                test.fail("Could not retrieve item from slot " + count);
            core.clearContent();
            core.setItem(count - 1, new ItemStack(Items.EMERALD));
            menu.sortContainer();
            if (!core.getItem(0).is(Items.EMERALD) || core.countItem(Items.EMERALD) != 1) test.fail("Sort ignored last slot");
            menu.removed(player);
        }
        releasePlayer(player);
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "light_condenser")
    public static void glaucusDropsExactlyOneCondenser(GameTestHelper test) {
        var level = test.getLevel();
        var player = newPlayer(test);
        for (int looting : new int[]{0, 3}) {
            var weapon = new ItemStack(Items.DIAMOND_SWORD);
            if (looting > 0) weapon.enchant(Enchantments.MOB_LOOTING, looting);
            player.setItemInHand(InteractionHand.MAIN_HAND, weapon);
            var boss = test.spawn(ModEntities.GLAUCUS.get(), 2, 2, 2);
            boss.setHealth(0);
            boss.die(net.minecraft.world.damagesource.DamageSource.playerAttack(player));
            var drops = level.getEntitiesOfClass(ItemEntity.class, boss.getBoundingBox().inflate(5),
                    item -> item.getItem().is(ModItems.LIGHT_CONDENSER.get()));
            if (drops.size() != 1 || drops.get(0).getItem().getCount() != 1)
                test.fail("Expected one light condenser with Looting " + looting);
            drops.get(0).discard();
            boss.discard();
        }
        releasePlayer(player);
        test.succeed();
    }
}
