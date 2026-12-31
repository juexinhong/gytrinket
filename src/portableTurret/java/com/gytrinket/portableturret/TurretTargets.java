package com.gytrinket.portableturret;

import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;

import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.List;

@EventBusSubscriber(modid = PortableTurretMod.MODID)
final class TurretTargets {
    private static final PlayerTargetMarks MARKS = new PlayerTargetMarks();
    private static final TagKey<EntityType<?>> EXCLUDED = TagKey.create(Registries.ENTITY_TYPE, PortableTurretMod.id("excluded_targets"));
    private static final TagKey<EntityType<?>> DANGEROUS = TagKey.create(Registries.ENTITY_TYPE, PortableTurretMod.id("dangerous_targets"));

    private TurretTargets() {}

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent.Post event) {
        if (event.getNewDamage() > 0.0F && !event.getSource().is(TurretKillAttribution.EXECUTE_DAMAGE)
                && event.getSource().getEntity() instanceof Player player) {
            MARKS.mark(player, event.getEntity(), PlayerTargetMarks.DEFAULT_DURATION_TICKS);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().getServer() != null) {
            MARKS.removeTarget(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        int now = event.getServer().getTickCount();
        if (now % 20 == 0) {
            MARKS.pruneExpired(now);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        MARKS.clear();
    }

    static boolean isMarkedBy(Player owner, Entity target) {
        return MARKS.isMarked(owner.getUUID(), target);
    }

    static void includeMarkedTargets(Level level, Player owner, List<LivingEntity> candidates) {
        MARKS.includeMarkedTargets(level, owner.getUUID(), candidates, target -> isTarget(target, owner));
    }

    static boolean isTarget(LivingEntity target, @Nullable Player owner) {
        return !(target instanceof Player) && !(target instanceof PortableTurret) && isHostile(target, owner);
    }

    static boolean isHostile(LivingEntity target, @Nullable Player owner) {
        if (!target.isAlive() || target.isSpectator() || target.isInvulnerable()
                || target.getType().is(EXCLUDED) || target instanceof Player player && player.getAbilities().invulnerable) {
            return false;
        }
        if (owner != null && (target == owner || owner.isAlliedTo(target)
                || target instanceof OwnableEntity ownable && owner.getUUID().equals(ownable.getOwnerUUID()))) {
            return false;
        }
        return target instanceof Mob mob && mob.getTarget() instanceof Player
                || target.getType().getCategory() == MobCategory.MONSTER
                || target.getType().is(DANGEROUS)
                || owner != null && isMarkedBy(owner, target);
    }
}
