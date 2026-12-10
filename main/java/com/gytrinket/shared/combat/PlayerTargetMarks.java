package com.gytrinket.shared.combat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Server-side marks, resolved by UUID so they do not keep entities or chunks loaded. */
public final class PlayerTargetMarks {
    public static final int DEFAULT_DURATION_TICKS = 5 * 60 * 20;

    private final Map<UUID, Map<UUID, Long>> marksByPlayer = new HashMap<>();

    public void mark(Player player, LivingEntity target, int durationTicks) {
        var server = target.getServer();
        if (server == null || target == player || !target.isAlive()) {
            return;
        }
        marksByPlayer.computeIfAbsent(player.getUUID(), id -> new HashMap<>())
                .put(target.getUUID(), (long) server.getTickCount() + durationTicks);
    }

    public boolean isMarked(UUID playerId, Entity target) {
        var server = target.getServer();
        if (server == null || !target.isAlive()) {
            return false;
        }
        Map<UUID, Long> marks = marksByPlayer.get(playerId);
        if (marks == null) {
            return false;
        }
        Long expiresAt = marks.get(target.getUUID());
        return expiresAt != null && server.getTickCount() < expiresAt;
    }

    public void includeMarkedTargets(Level level, UUID playerId, List<LivingEntity> candidates,
                                     Predicate<LivingEntity> canTarget) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        Map<UUID, Long> marks = marksByPlayer.get(playerId);
        if (marks == null) {
            return;
        }
        int now = serverLevel.getServer().getTickCount();
        marks.forEach((id, expiresAt) -> {
            if (now < expiresAt && serverLevel.getEntity(id) instanceof LivingEntity target
                    && target.isAlive() && !candidates.contains(target) && canTarget.test(target)) {
                candidates.add(target);
            }
        });
    }

    public void removeTarget(UUID targetId) {
        marksByPlayer.values().removeIf(marks -> {
            marks.remove(targetId);
            return marks.isEmpty();
        });
    }

    public void pruneExpired(int now) {
        marksByPlayer.values().removeIf(marks -> {
            marks.values().removeIf(expiresAt -> expiresAt <= now);
            return marks.isEmpty();
        });
    }

    public void clearPlayer(UUID playerId) {
        marksByPlayer.remove(playerId);
    }

    public void clear() {
        marksByPlayer.clear();
    }
}
