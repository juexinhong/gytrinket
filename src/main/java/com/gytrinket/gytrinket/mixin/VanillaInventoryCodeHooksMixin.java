package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRedstone;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.Optional;

@Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
public abstract class VanillaInventoryCodeHooksMixin {
    @Inject(method = "getItemHandler(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/core/Direction;)Ljava/util/Optional;",
            at = @At("RETURN"), cancellable = true)
    private static void gytrinket$findTurretInventory(Level level, double x, double y, double z, Direction side,
            CallbackInfoReturnable<Optional<Pair<IItemHandler, Object>>> cir) {
        if (cir.getReturnValue().isPresent() || side == null) {
            return;
        }
        Vec3 center = new Vec3(x, y, z);
        AABB target = AABB.ofSize(center, 1.0D, 1.0D, 1.0D);
        Direction facing = side.getOpposite();
        level.getEntitiesOfClass(TurretConstructEntity.class, PortableTurretRedstone.blockInteractionSearchArea(target),
                turret -> PortableTurretRedstone.canUse(turret)
                        && PortableTurretRedstone.intersectsBlockInteractionArea(turret, target, facing))
                .stream().min(Comparator.comparingDouble(turret -> turret.distanceToSqr(center)))
                .ifPresent(turret -> cir.setReturnValue(Optional.of(Pair.of(
                        PortableTurretRedstone.automation(turret, side), turret))));
    }
}
