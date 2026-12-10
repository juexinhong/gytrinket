package com.gytrinket.shared.combat;

import com.gy_mod.gy_trinket.core.damage.ModDamageTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingDeathEvent;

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

    private final ResourceKey<DamageType> executeType;
    private final Map<LivingEntity, Long> completedDeaths = Collections.synchronizedMap(new WeakHashMap<>());
    private final Set<LivingEntity> inProgress = new HashSet<>();

    public ExecuteDamage(ResourceKey<DamageType> executeType) {
        this.executeType = executeType;
    }

    public void redirectDeath(LivingDeathEvent event, BiFunction<DamageSource, LivingEntity, Player> findOwner) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide || event.getSource().is(executeType) || !inProgress.add(target)) {
            return;
        }

        try {
            Long markedAt = completedDeaths.remove(target);
            if (markedAt != null && target.level().getGameTime() - markedAt <= DUPLICATE_DEATH_WINDOW_TICKS) {
                event.setCanceled(true);
                return;
            }

            Player owner = findOwner.apply(event.getSource(), target);
            if (owner == null) {
                return;
            }

            event.setCanceled(true);
            target.setHealth(REVIVE_HEALTH);
            target.invulnerableTime = 0;
            target.hurt(ModDamageTypes.getExecuteDamageSource(target.level(), owner),
                    EXECUTE_DAMAGE_BASE + target.getMaxHealth() + target.getAbsorptionAmount());
        } finally {
            inProgress.remove(target);
        }
    }

    public void markDuplicate(LivingDeathEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide || !event.getSource().is(executeType)) {
            return;
        }
        if (event.isCanceled()) {
            completedDeaths.remove(target);
        } else {
            completedDeaths.put(target, target.level().getGameTime());
        }
    }
}
