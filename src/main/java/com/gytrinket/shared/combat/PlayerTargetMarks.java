package com.gytrinket.shared.combat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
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
        return MarkedTargetSelection.isMarked(marksByPlayer, playerId, target.getUUID(), server.getTickCount());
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
        MarkedTargetSelection.include(marks, now, id -> {
            Entity entity = serverLevel.getEntity(id);
            if (entity instanceof LivingEntity target && target.isAlive()) {
                return target;
            }
            return null;
        }, candidates, canTarget);
    }

    public void removeTarget(UUID targetId) {
        MarkedTargetSelection.removeTarget(marksByPlayer, targetId);
    }

    public void pruneExpired(int now) {
        MarkedTargetSelection.pruneExpired(marksByPlayer, now);
    }

    public void clearPlayer(UUID playerId) {
        marksByPlayer.remove(playerId);
    }

    public void clear() {
        marksByPlayer.clear();
    }

    /**
     * Pure marked-target bookkeeping shared by all three versions.
     * Minecraft-specific loaded-entity lookup and liveness checks are supplied by the caller's resolver,
     * so expiry, ordering and dedup behavior can be regression tested without a server.
     */
    static final class MarkedTargetSelection {
        // Skip indexing small lists. See PlayerTargetMarksBenchmark for the crossover cases.
        private static final long DEDUP_INDEX_THRESHOLD = 8192L;

        private MarkedTargetSelection() {}

        public static <T> void include(Map<UUID, Long> marks, int now, Function<UUID, T> resolveLoaded,
                                       List<T> candidates, Predicate<T> canTarget) {
            if (marks == null || marks.isEmpty()) {
                return;
            }
            if ((long) marks.size() * candidates.size() < DEDUP_INDEX_THRESHOLD) {
                for (Map.Entry<UUID, Long> entry : marks.entrySet()) {
                    Long expiresAt = entry.getValue();
                    if (expiresAt == null || now >= expiresAt) continue;
                    T target = resolveLoaded.apply(entry.getKey());
                    if (target != null && !candidates.contains(target) && canTarget.test(target)) {
                        candidates.add(target);
                    }
                }
                return;
            }
            includeIndexed(marks, now, resolveLoaded, candidates, canTarget);
        }

        private static <T> void includeIndexed(Map<UUID, Long> marks, int now, Function<UUID, T> resolveLoaded,
                                               List<T> candidates, Predicate<T> canTarget) {
            // A clear bit proves absence. A set bit still needs an equality check, since
            // multiple entities may hash to the same slot. No per-entity nodes are allocated.
            int bits = 4096;
            long expected = (long) candidates.size() + marks.size();
            while (bits < expected * 8 && bits < (1 << 26)) bits <<= 1;
            BitSet present = new BitSet(bits);
            for (T candidate : candidates) {
                if (candidate != null) present.set(slot(candidate, bits));
            }
            for (Map.Entry<UUID, Long> entry : marks.entrySet()) {
                Long expiresAt = entry.getValue();
                if (expiresAt == null || now >= expiresAt) continue;
                T target = resolveLoaded.apply(entry.getKey());
                if (target == null) continue;
                int slot = slot(target, bits);
                if (present.get(slot) && candidates.contains(target)) continue;
                if (canTarget.test(target)) {
                    candidates.add(target);
                    present.set(slot);
                }
            }
        }

        private static int slot(Object target, int bits) {
            int hash = target.hashCode();
            return (hash ^ (hash >>> 16)) & (bits - 1);
        }

        public static boolean isMarked(Map<UUID, Map<UUID, Long>> marksByPlayer, UUID playerId, UUID targetId, int now) {
            if (marksByPlayer == null || playerId == null || targetId == null) {
                return false;
            }
            Map<UUID, Long> marks = marksByPlayer.get(playerId);
            if (marks == null) {
                return false;
            }
            Long expiresAt = marks.get(targetId);
            return expiresAt != null && now < expiresAt;
        }

        public static void removeTarget(Map<UUID, Map<UUID, Long>> marksByPlayer, UUID targetId) {
            marksByPlayer.values().removeIf(marks -> {
                marks.remove(targetId);
                return marks.isEmpty();
            });
        }

        public static void pruneExpired(Map<UUID, Map<UUID, Long>> marksByPlayer, int now) {
            marksByPlayer.values().removeIf(marks -> {
                marks.values().removeIf(expiresAt -> expiresAt <= now);
                return marks.isEmpty();
            });
        }
    }
}
