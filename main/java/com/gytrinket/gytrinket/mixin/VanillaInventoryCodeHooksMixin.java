package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRedstone;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

@Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
public abstract class VanillaInventoryCodeHooksMixin {
    @WrapOperation(method = "getItemHandlerAt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> gytrinket$findAutomationTargets(Level level, Entity excluded, AABB target,
                                                               Predicate<? super Entity> filter, Operation<List<Entity>> original,
                                                               @Local(argsOnly = true) Direction side) {
        Direction facing = side.getOpposite();
        return original.call(level, excluded, PortableTurretRedstone.blockInteractionSearchArea(target),
                (Predicate<Entity>) entity -> filter.test(entity) && (entity instanceof TurretConstructEntity turret
                        && turret.isPortable() ? PortableTurretRedstone.intersectsBlockInteractionArea(turret, target, facing)
                        : entity.getBoundingBox().intersects(target)));
    }
}
