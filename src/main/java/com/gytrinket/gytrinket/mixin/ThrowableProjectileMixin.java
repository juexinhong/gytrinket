package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.projectile.ModProjectileWaterParticles;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ThrowableProjectile.class)
public abstract class ThrowableProjectileMixin {
    /** 本模组投掷类弹射物在水中移动时不再生成原版的气泡拖尾粒子。 */
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void gytrinket$suppressWaterBubbleTrail(Level level, ParticleOptions particle,
                                                   double x, double y, double z,
                                                   double xSpeed, double ySpeed, double zSpeed) {
        if (!ModProjectileWaterParticles.isSuppressed(this)) {
            level.addParticle(particle, x, y, z, xSpeed, ySpeed, zSpeed);
        }
    }
}
