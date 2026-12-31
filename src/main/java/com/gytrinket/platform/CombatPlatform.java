package com.gytrinket.platform;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Version-specific world and damage access for the shared combat rules. */
public final class CombatPlatform {
    private CombatPlatform() {}

    public static Level level(Entity entity) {
        return entity.getLevel();
    }

    public static boolean isExecution(DamageSource source) {
        return ModDamageTypes.is(source, ModDamageTypes.EXECUTE_DAMAGE);
    }

    public static DamageSource executionSource(LivingEntity target, Player owner) {
        return ModDamageTypes.getExecuteDamageSource(level(target), owner);
    }
}
