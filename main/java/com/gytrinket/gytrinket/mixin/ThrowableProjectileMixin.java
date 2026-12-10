package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

@Mixin(ThrowableProjectile.class)
public class ThrowableProjectileMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult gytrinket$skipDuplicateBulletEntityQuery(Entity projectile, Predicate<Entity> filter,
                                                              Operation<HitResult> original) {
        if (projectile.getClass() != DroneBullet.class) {
            return original.call(projectile, filter);
        }
        // DroneBullet already sweeps for entities. Keep the vanilla block result for projectile impact hooks.
        Vec3 start = projectile.position();
        return projectile.level().clip(new ClipContext(start, start.add(projectile.getDeltaMovement()),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, projectile));
    }
}
