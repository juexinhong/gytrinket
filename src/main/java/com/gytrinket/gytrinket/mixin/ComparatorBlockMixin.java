package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRedstone;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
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
        int signal = gytrinket$turretSignalAt(level, pos.relative(facing), facing);
        if (signal > vanillaSignal) {
            cir.setReturnValue(signal);
        }
    }

    // Vanilla combines analog sources here after confirming the intervening block conducts redstone.
    @WrapOperation(method = "getInputSignal", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
    private int gytrinket$readTurretThroughBlock(int frameSignal, int blockSignal, Operation<Integer> original,
                                                 @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos,
                                                 @Local Direction facing) {
        return Math.max(original.call(frameSignal, blockSignal),
                gytrinket$turretSignalAt(level, pos.relative(facing, 2), facing));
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
