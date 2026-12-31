package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.projectile.ModProjectileWaterParticles;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Entity.class)
public abstract class EntityWaterParticleMixin {
    /** 本模组弹射物入水时不生成 BUBBLE 粒子，音效与 SPLASH 游戏事件保持不变。 */
    @Redirect(method = "doWaterSplashEffect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V",
            ordinal = 0))
    private void gytrinket$suppressWaterSplashBubbles(Level level, ParticleOptions particle,
                                                     double x, double y, double z,
                                                     double xSpeed, double ySpeed, double zSpeed) {
        if (!ModProjectileWaterParticles.isSuppressed(this)) {
            level.addParticle(particle, x, y, z, xSpeed, ySpeed, zSpeed);
        }
    }

    /** 本模组弹射物入水时不生成 SPLASH 粒子，音效与 SPLASH 游戏事件保持不变。 */
    @Redirect(method = "doWaterSplashEffect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V",
            ordinal = 1))
    private void gytrinket$suppressWaterSplashParticles(Level level, ParticleOptions particle,
                                                       double x, double y, double z,
                                                       double xSpeed, double ySpeed, double zSpeed) {
        if (!ModProjectileWaterParticles.isSuppressed(this)) {
            level.addParticle(particle, x, y, z, xSpeed, ySpeed, zSpeed);
        }
    }
}
