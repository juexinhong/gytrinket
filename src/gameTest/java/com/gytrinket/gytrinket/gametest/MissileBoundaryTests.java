package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class MissileBoundaryTests {
    @GameTest(template = "empty", batch = "missile_boundary")
    public static void underwaterFlightMatchesAir(GameTestHelper test) {
        var level = test.getLevel();
        test.setBlock(2, 2, 2, Blocks.WATER);
        test.setBlock(2, 3, 2, Blocks.WATER);
        test.setBlock(2, 5, 2, Blocks.AIR);
        var wet = ModEntities.TURRET_MISSILE.get().create(level);
        var dry = ModEntities.TURRET_MISSILE.get().create(level);
        var state = new net.minecraft.nbt.CompoundTag();
        wet.addAdditionalSaveData(state);
        check(state.getBoolean("LeftOwner"), "Missile still performs the vanilla owner sweep");
        state.remove("LeftOwner");
        wet.readAdditionalSaveData(state);
        state = new net.minecraft.nbt.CompoundTag();
        wet.addAdditionalSaveData(state);
        check(state.getBoolean("LeftOwner"), "Restored missile lost its flight settings");
        Vec3 launch = test.absoluteVec(new Vec3(2.5, 2.25, 2.5));
        wet.setPos(launch);
        dry.setPos(launch.add(0, 3, 0));
        check(!level.getFluidState(wet.blockPosition()).isEmpty(), "Wet fixture is dry");
        check(level.getFluidState(dry.blockPosition()).isEmpty(), "Air fixture is wet");
        Vec3 direction = new Vec3(1, 0, 0);
        wet.initLaunchDirection(direction);
        dry.initLaunchDirection(direction);
        wet.tickCount = dry.tickCount = 1;
        wet.tick();
        dry.tick();
        check(!wet.isRemoved() && !dry.isRemoved() && dry.getDeltaMovement().lengthSqr() > 0, "Flight stopped");
        check(wet.getDeltaMovement().equals(dry.getDeltaMovement()), "Water changed missile speed");
        check(wet.position().add(0, 3, 0).distanceToSqr(dry.position()) < 1.0E-12, "Water changed missile drift");
        wet.onAboveBubbleCol(true);
        check(wet.getDeltaMovement().equals(dry.getDeltaMovement()), "Downward bubble impulse");
        wet.onInsideBubbleColumn(false);
        check(wet.getDeltaMovement().equals(dry.getDeltaMovement()), "Upward bubble impulse");
        check(!wet.isInWater() && !wet.isPushedByFluid(), "Missile still affected by fluid");
        check(!wet.shouldBeSaved(), "Missile would be serialized on chunk unload");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "missile_boundary")
    public static void stopBeforeInactiveChunk(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos active = test.absolutePos(new BlockPos(2, 1, 2));
        check(level.isPositionEntityTicking(active), "Initial test chunk is inactive");
        for (int i = 0; i < 128 && level.isPositionEntityTicking(active.offset(16, 0, 0)); i++) {
            active = active.offset(16, 0, 0);
        }
        BlockPos inactive = active.offset(16, 0, 0);
        check(!level.isPositionEntityTicking(inactive), "No boundary in range");
        boolean wasLoaded = level.hasChunkAt(inactive);
        double edge = (inactive.getX() >> 4) * 16.0;
        Vec3 start = new Vec3(edge - 0.01, 300, inactive.getZ() + 0.5);
        var missile = ModEntities.TURRET_MISSILE.get().create(level);
        missile.setPos(start);
        missile.initLaunchDirection(new Vec3(1, 0, 0));
        missile.tickCount = 1;
        missile.tick();
        check(missile.isRemoved() && missile.position().equals(start), "Missile moved into an inactive chunk");
        check(level.hasChunkAt(inactive) == wasLoaded, "Missile loaded a chunk");
        test.succeed();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
