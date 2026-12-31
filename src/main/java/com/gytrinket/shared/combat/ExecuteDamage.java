package com.gytrinket.shared.combat;

import com.gytrinket.platform.CombatPlatform;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.function.BiFunction;

/** Attribute the original death without reviving the victim or inflicting another hit. */
public final class ExecuteDamage {
    private ExecuteDamage() {}

    /** Implemented by LivingEntity to set vanilla's player loot and experience credit. */
    public interface KillCredit {
        void gytrinket$creditExecution(Player owner);
    }

    public static DamageSource deathSource(LivingEntity target, DamageSource source,
                                           BiFunction<DamageSource, LivingEntity, Player> findOwner) {
        if (CombatPlatform.level(target).isClientSide || CombatPlatform.isExecution(source)) {
            return source;
        }
        Player owner = findOwner.apply(source, target);
        return owner == null ? source : CombatPlatform.executionSource(target, owner);
    }
}
