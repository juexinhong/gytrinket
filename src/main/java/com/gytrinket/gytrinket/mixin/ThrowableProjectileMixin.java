package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.projectile.ModProjectileWaterParticles;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMissileEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

@Mixin(ThrowableProjectile.class)
public class ThrowableProjectileMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult gytrinket$skipDuplicateMissileScan(Entity projectile, Predicate<Entity> filter,
                                                                   Operation<HitResult> original) {
        if (projectile.getClass() != TurretMissileEntity.class) {
            return original.call(projectile, filter);
        }
        // 导弹已精确扫掠实体，保留原版方块碰撞、传送门及撞击事件。
        Vec3 start = projectile.position();
        return projectile.level().clip(new ClipContext(start, start.add(projectile.getDeltaMovement()),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, projectile));
    }

    /** 本模组投掷类弹射物在水中移动时不再生成原版的气泡拖尾粒子。 */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void gytrinket$suppressWaterBubbleTrail(Level level, ParticleOptions particle,
                                                    double x, double y, double z,
                                                    double xSpeed, double ySpeed, double zSpeed,
                                                    Operation<Void> original) {
        if (ModProjectileWaterParticles.isSuppressed(this)) {
            return;
        }
        original.call(level, particle, x, y, z, xSpeed, ySpeed, zSpeed);
    }
}
