package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRedstone;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockSource;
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
    @Redirect(method = "dispenseFrom", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/dispenser/DispenseItemBehavior;dispense(Lnet/minecraft/core/BlockSource;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack gytrinket$chargePortableTurret(DispenseItemBehavior behavior, BlockSource source,
                                                     ItemStack stack) {
        if (PortableTurretRedstone.energyPerItem(stack) == 0) {
            return behavior.dispense(source, stack);
        }

        Direction facing = source.getBlockState().getValue(DispenserBlock.FACING);
        AABB front = new AABB(source.getPos().relative(facing));
        Vec3 center = front.getCenter();
        TurretConstructEntity turret = source.getLevel()
                .getEntitiesOfClass(TurretConstructEntity.class, PortableTurretRedstone.blockInteractionSearchArea(front),
                        target -> PortableTurretRedstone.canUse(target)
                                && PortableTurretRedstone.intersectsBlockInteractionArea(target, front, facing))
                .stream().min(Comparator.comparingDouble(target -> target.distanceToSqr(center))).orElse(null);
        if (turret == null) {
            return behavior.dispense(source, stack);
        }

        int accepted = PortableTurretRedstone.insert(turret, stack, 1, false);
        if (accepted == 0) {
            source.getLevel().levelEvent(LevelEvent.SOUND_DISPENSER_FAIL, source.getPos(), 0);
            return stack;
        }
        stack.shrink(accepted);
        source.getLevel().levelEvent(LevelEvent.SOUND_DISPENSER_DISPENSE, source.getPos(), 0);
        source.getLevel().levelEvent(LevelEvent.PARTICLES_SHOOT, source.getPos(), facing.get3DDataValue());
        return stack;
    }
}
