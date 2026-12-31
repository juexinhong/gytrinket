package com.gy_mod.gy_trinket.mixin;

import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretMissileEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(ProjectileUtil.class)
public abstract class MissileCollisionMixin {
    // TurretMissileEntity 已在移动前做精确实体扫掠。保留方块射线供传送门和 Forge 撞击事件使用。
    @Inject(method = "getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;",
            at = @At("HEAD"), cancellable = true)
    private static void gytrinket$skipDuplicateMissileScan(Entity projectile, Predicate<Entity> filter,
                                                         CallbackInfoReturnable<HitResult> callback) {
        if (projectile.getClass() != TurretMissileEntity.class) return;
        Vec3 start = projectile.position();
        callback.setReturnValue(projectile.level().clip(new ClipContext(start, start.add(projectile.getDeltaMovement()),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, projectile)));
    }
}
