package com.gytrinket.portableturret.mixin;

import com.gytrinket.portableturret.ModProjectileWaterParticles;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
public abstract class EntityWaterParticleMixin {
    /** 本模组弹射物入水时不生成 BUBBLE/SPLASH 粒子，音效与 SPLASH 游戏事件保持不变。 */
    @WrapOperation(method = "doWaterSplashEffect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void portableTurret$suppressWaterSplashParticles(Level level, ParticleOptions particle,
                                                              double x, double y, double z,
                                                              double xSpeed, double ySpeed, double zSpeed,
                                                              Operation<Void> original) {
        if (ModProjectileWaterParticles.isSuppressed(this)) {
            return;
        }
        original.call(level, particle, x, y, z, xSpeed, ySpeed, zSpeed);
    }
}
