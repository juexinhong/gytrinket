package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRedstone;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Comparator;

@Mixin(DispenserBlock.class)
public abstract class DispenserBlockMixin {
    @WrapOperation(method = "dispenseFrom", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/dispenser/DispenseItemBehavior;dispense(Lnet/minecraft/core/dispenser/BlockSource;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack gytrinket$chargePortableTurret(DispenseItemBehavior behavior, BlockSource source,
                                                     ItemStack stack, Operation<ItemStack> original) {
        if (PortableTurretRedstone.energyPerItem(stack) == 0) {
            return original.call(behavior, source, stack);
        }

        Direction facing = source.state().getValue(DispenserBlock.FACING);
        AABB front = new AABB(source.pos().relative(facing));
        Vec3 center = front.getCenter();
        TurretConstructEntity turret = source.level()
                .getEntitiesOfClass(TurretConstructEntity.class, PortableTurretRedstone.blockInteractionSearchArea(front),
                        target -> PortableTurretRedstone.canUse(target)
                                && PortableTurretRedstone.intersectsBlockInteractionArea(target, front, facing))
                .stream().min(Comparator.comparingDouble(target -> target.distanceToSqr(center))).orElse(null);
        if (turret == null) {
            return original.call(behavior, source, stack);
        }

        int accepted = PortableTurretRedstone.insert(turret, stack, 1, false);
        if (accepted == 0) {
            source.level().levelEvent(LevelEvent.SOUND_DISPENSER_FAIL, source.pos(), 0);
            return stack;
        }
        stack.shrink(accepted);
        source.level().levelEvent(LevelEvent.SOUND_DISPENSER_DISPENSE, source.pos(), 0);
        source.level().levelEvent(LevelEvent.PARTICLES_SHOOT_SMOKE, source.pos(), facing.get3DDataValue());
        return stack;
    }
}
