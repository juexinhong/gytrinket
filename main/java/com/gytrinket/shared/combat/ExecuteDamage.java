package com.gytrinket.shared.combat;

import com.gytrinket.platform.CombatPlatform;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiFunction;

/** Redirects a secondary attack's lethal hit to its owning player at the death event. */
public final class ExecuteDamage {
    private static final long DUPLICATE_DEATH_WINDOW_TICKS = 2L;
    private static final float EXECUTE_DAMAGE_BASE = 999.0F;
    private static final float REVIVE_HEALTH = 1.0F;

    private final Map<LivingEntity, Long> completedDeaths = Collections.synchronizedMap(new WeakHashMap<>());
    private final Set<LivingEntity> inProgress = new HashSet<>();

    public void redirectDeath(LivingEntity target, DamageSource source, Runnable cancelDeath,
                              BiFunction<DamageSource, LivingEntity, Player> findOwner) {
        var level = CombatPlatform.level(target);
        if (level.isClientSide || CombatPlatform.isExecution(source) || !inProgress.add(target)) {
            return;
        }

        try {
            Long markedAt = completedDeaths.remove(target);
            if (markedAt != null && level.getGameTime() - markedAt <= DUPLICATE_DEATH_WINDOW_TICKS) {
                cancelDeath.run();
                return;
            }

            Player owner = findOwner.apply(source, target);
            if (owner == null) {
                return;
            }

            // Cancel before hurt() can re-enter the death event.
            cancelDeath.run();
            target.setHealth(REVIVE_HEALTH);
            target.invulnerableTime = 0;
            target.hurt(CombatPlatform.executionSource(target, owner),
                    EXECUTE_DAMAGE_BASE + target.getMaxHealth() + target.getAbsorptionAmount());
        } finally {
            inProgress.remove(target);
        }
    }

    public void markDuplicate(LivingEntity target, DamageSource source, boolean canceled) {
        var level = CombatPlatform.level(target);
        if (level.isClientSide || !CombatPlatform.isExecution(source)) {
            return;
        }
        if (canceled) {
            completedDeaths.remove(target);
        } else {
            completedDeaths.put(target, level.getGameTime());
        }
    }
}
