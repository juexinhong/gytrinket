package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRedstone;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ComparatorBlock.class)
public abstract class ComparatorBlockMixin {
    @Inject(method = "getInputSignal", at = @At("RETURN"), cancellable = true)
    private void gytrinket$readTurretEnergy(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Integer> cir) {
        int vanillaSignal = cir.getReturnValueI();
        if (vanillaSignal == 15) {
            return;
        }

        Direction facing = state.getValue(ComparatorBlock.FACING);
        BlockPos input = pos.relative(facing);
        int signal = gytrinket$turretSignalAt(level, input, facing);
        BlockState front = level.getBlockState(input);
        if (!front.hasAnalogOutputSignal() && front.isRedstoneConductor(level, input)) {
            signal = Math.max(signal, gytrinket$turretSignalAt(level, input.relative(facing), facing));
        }
        if (signal > vanillaSignal) {
            cir.setReturnValue(signal);
        }
    }

    @Unique
    private static int gytrinket$turretSignalAt(Level level, BlockPos pos, Direction facing) {
        AABB target = new AABB(pos);
        int signal = Integer.MIN_VALUE;
        for (TurretConstructEntity turret : level.getEntitiesOfClass(TurretConstructEntity.class,
                PortableTurretRedstone.blockInteractionSearchArea(target), PortableTurretRedstone::canUse)) {
            if (PortableTurretRedstone.intersectsBlockInteractionArea(turret, target, facing)) {
                signal = Math.max(signal, PortableTurretRedstone.comparatorOutput(turret.getRedstoneEnergy()));
            }
        }
        return signal;
    }
}
