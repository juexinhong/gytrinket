package com.gytrinket.gytrinket.core.entity.construct.turret;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.items.IItemHandler;

import javax.annotation.Nullable;

public final class PortableTurretRedstone {
    public static final int CAPACITY = 1000;
    private static final int DUST_ENERGY = 10;
    private static final int BLOCK_ENERGY = 90;

    private PortableTurretRedstone() {}

    public static int energyPerItem(ItemStack stack) {
        if (stack.is(Items.REDSTONE)) {
            return DUST_ENERGY;
        }
        return stack.is(Items.REDSTONE_BLOCK) ? BLOCK_ENERGY : 0;
    }

    public static boolean canUse(TurretConstructEntity turret) {
        return turret.isPortable() && turret.isAlive();
    }

    public static AABB blockInteractionSearchArea(AABB target) {
        // Include feet outside the target when the interaction volume reaches into it.
        return target.inflate(0.5D, 0.0D, 0.5D).expandTowards(0.0D, -1.0D, 0.0D);
    }

    public static boolean intersectsBlockInteractionArea(TurretConstructEntity turret, AABB target, Direction facing) {
        Vec3 feet = turret.position();
        if (facing == Direction.UP && feet.y < target.minY - 0.5D) {
            return false;
        }
        return blockInteractionArea(feet).intersects(target);
    }

    private static AABB blockInteractionArea(Vec3 feet) {
        return AABB.ofSize(feet.add(0.0D, 0.5D, 0.0D), 1.0D, 1.0D, 1.0D);
    }

    public static int comparatorOutput(double energy) {
        int signal = 0;
        for (int threshold = 10, step = 15; signal < 15 && energy >= threshold; threshold += step, step += 5) {
            signal++;
        }
        return signal;
    }

    static void notifyComparators(Level level, Vec3 feet) {
        AABB area = blockInteractionArea(feet);
        BlockPos min = new BlockPos(area.minX, area.minY, area.minZ);
        BlockPos max = new BlockPos(Mth.ceil(area.maxX) - 1, Mth.ceil(area.maxY) - 1, Mth.ceil(area.maxZ) - 1);
        for (BlockPos target : BlockPos.betweenClosed(min, max)) {
            level.updateNeighbourForOutputSignal(target.immutable(), Blocks.AIR);
        }
    }

    public static int insert(TurretConstructEntity turret, ItemStack stack, int limit, boolean simulate) {
        int energyPerItem = energyPerItem(stack);
        if (energyPerItem == 0 || !canUse(turret)) {
            return 0;
        }
        int space = (int) ((CAPACITY - turret.getRedstoneEnergy()) / energyPerItem);
        int accepted = Math.min(space, Math.min(stack.getCount(), limit));
        if (accepted > 0 && !simulate) {
            turret.setRedstoneEnergy(turret.getRedstoneEnergy() + accepted * energyPerItem);
        }
        return accepted;
    }

    @Nullable
    public static IItemHandler automation(TurretConstructEntity turret, @Nullable Direction side) {
        return canUse(turret) ? new RedstoneItemHandler(turret, side == Direction.DOWN) : null;
    }

    private record RedstoneItemHandler(TurretConstructEntity turret, boolean fromBelow) implements IItemHandler {
        private static final int INPUT_SLOT = 0;
        private static final int OUTPUT_SLOT = 1;

        @Override
        public int getSlots() {
            return fromBelow ? 2 : 1;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return extractItem(slot, Items.REDSTONE.getMaxStackSize(), true);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot != INPUT_SLOT) {
                return stack;
            }
            int accepted = insert(turret, stack, stack.getCount(), simulate);
            return accepted == 0 ? stack : copyWithCount(stack, stack.getCount() - accepted);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (!fromBelow || slot != OUTPUT_SLOT || amount <= 0 || !canUse(turret)) {
                return ItemStack.EMPTY;
            }
            int available = (int) (turret.getRedstoneEnergy() / DUST_ENERGY);
            int extracted = Math.min(available, Math.min(amount, getSlotLimit(slot)));
            if (extracted == 0) {
                return ItemStack.EMPTY;
            }
            if (!simulate) {
                turret.setRedstoneEnergy(turret.getRedstoneEnergy() - extracted * DUST_ENERGY);
            }
            return new ItemStack(Items.REDSTONE, extracted);
        }

        @Override
        public int getSlotLimit(int slot) {
            return Items.REDSTONE.getMaxStackSize();
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == INPUT_SLOT && energyPerItem(stack) > 0;
        }
    }
    private static ItemStack copyWithCount(ItemStack stack, int count) {
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack remainder = stack.copy();
        remainder.setCount(count);
        return remainder;
    }
}
