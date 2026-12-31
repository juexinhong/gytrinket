package com.gytrinket.portableturret;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** The relocated combat code must use the standalone mod's own damage registry key. */
final class CombatPlatform {
    private CombatPlatform() {}

    public static Level level(Entity entity) {
        return entity.level();
    }

    public static boolean isExecution(DamageSource source) {
        return source.is(TurretKillAttribution.EXECUTE_DAMAGE);
    }

    public static DamageSource executionSource(LivingEntity target, Player owner) {
        return target.damageSources().source(TurretKillAttribution.EXECUTE_DAMAGE, owner, owner);
    }
}
