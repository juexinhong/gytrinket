package com.gytrinket.shared.combat;

import com.gytrinket.shared.combat.PlayerTargetMarks.MarkedTargetSelection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Regression cases for marked-target ordering, dedup, expiry and loaded/chunk boundaries. */
public final class PlayerTargetMarksRegression {
    private PlayerTargetMarksRegression() {}

    public static void run() {
        emptyMarksLeaveCandidatesUntouched();
        includesLoadedAliveTargetsAfterExistingCandidates();
        skipsExpiredUnloadedAndDisallowedTargets();
        keepsCandidateOrderAndDeduplicates();
        denseMarksUseIndexedDedupWithoutReordering();
        denseHashCollisions();
        crossLevelAndCleanup();
    }

    private static void emptyMarksLeaveCandidatesUntouched() {
        List<Target> candidates = new ArrayList<>(List.of(new Target("base")));
        MarkedTargetSelection.include(null, 10, id -> new Target("unexpected"), candidates, target -> true);
        MarkedTargetSelection.include(Map.of(), 10, id -> new Target("unexpected"), candidates, target -> true);
        check(candidates.size() == 1 && candidates.get(0).id.equals("base"),
                "missing or empty marks must not resolve or append anything");
    }

    private static void includesLoadedAliveTargetsAfterExistingCandidates() {
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID markedId = UUID.fromString("00000000-0000-0000-0000-000000000010");
        Map<UUID, Long> marks = Map.of(markedId, 100L);
        Target base = new Target("base");
        Target marked = new Target("marked");
        List<Target> candidates = new ArrayList<>(List.of(base));
        Map<UUID, Target> loaded = Map.of(markedId, marked);

        MarkedTargetSelection.include(marks, 99, loaded::get, candidates, target -> true);
        check(candidates.equals(List.of(base, marked)), "marked loaded target is appended after queried candidates");
    }

    private static void skipsExpiredUnloadedAndDisallowedTargets() {
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID expired = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID unloaded = UUID.fromString("00000000-0000-0000-0000-000000000011");
        UUID disallowed = UUID.fromString("00000000-0000-0000-0000-000000000012");
        UUID alive = UUID.fromString("00000000-0000-0000-0000-000000000013");
        Map<UUID, Long> marks = new LinkedHashMap<>();
        marks.put(expired, 50L);
        marks.put(unloaded, 100L);
        marks.put(disallowed, 100L);
        marks.put(alive, 100L);
        Map<UUID, Target> loaded = Map.of(disallowed, new Target("disallowed"), alive, new Target("alive"));
        List<Target> candidates = new ArrayList<>();

        int[] resolved = {0};
        MarkedTargetSelection.include(marks, 50, id -> {
            resolved[0]++;
            return loaded.get(id);
        }, candidates, target -> !target.id.equals("disallowed"));

        check(candidates.size() == 1 && candidates.get(0).id.equals("alive"),
                "expired, unloaded and rejected targets are not appended");
        check(resolved[0] == 3, "expired marks are rejected before resolving loaded entities");
    }

    private static void keepsCandidateOrderAndDeduplicates() {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000020");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000021");
        UUID third = UUID.fromString("00000000-0000-0000-0000-000000000022");
        Map<UUID, Long> marks = new LinkedHashMap<>();
        marks.put(first, 100L);
        marks.put(second, 100L);
        marks.put(third, 100L);
        Target base = new Target("base");
        Target alreadyPresent = new Target("present");
        Target secondTarget = new Target("second");
        Target thirdTarget = new Target("third");
        Map<UUID, Target> loaded = Map.of(first, alreadyPresent, second, secondTarget, third, thirdTarget);
        List<Target> candidates = new ArrayList<>(List.of(base, alreadyPresent));

        MarkedTargetSelection.include(marks, 10, loaded::get, candidates, target -> true);
        check(candidates.equals(List.of(base, alreadyPresent, secondTarget, thirdTarget)),
                "existing order is kept, already-present targets are not duplicated, marks stay in iteration order");
    }

    private static void denseMarksUseIndexedDedupWithoutReordering() {
        Map<UUID, Long> marks = new LinkedHashMap<>();
        Map<UUID, Target> loaded = new LinkedHashMap<>();
        List<Target> expectedAdded = new ArrayList<>();
        List<Target> base = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            base.add(new Target("base-" + i));
        }
        Target present = base.get(3);
        for (int i = 0; i < 128; i++) {
            UUID id = new UUID(0x2000_0000_0000_0000L, i);
            Target target = i == 3 ? present : new Target("marked-" + i);
            marks.put(id, 100L);
            if (i % 4 != 0 || i == 3) {
                loaded.put(id, target);
                if (i != 3) expectedAdded.add(target);
            }
        }
        List<Target> candidates = new ArrayList<>(base);
        MarkedTargetSelection.include(marks, 10, loaded::get, candidates, target -> true);
        List<Target> expected = new ArrayList<>(base);
        expected.addAll(expectedAdded);
        check(candidates.equals(expected), "dense marks preserve order and deduplicate through the indexed path");
    }

    private static void denseHashCollisions() {
        // "Aa" and "BB" share a hash code. Equal targets also arrive under distinct UUIDs.
        List<String> candidates = new ArrayList<>();
        candidates.add("Aa");
        for (int i = 1; i < 64; i++) candidates.add("base-" + i);
        Map<UUID, Long> marks = new LinkedHashMap<>();
        for (int i = 0; i < 128; i++) marks.put(new UUID(0, i), 20L);
        MarkedTargetSelection.include(marks, 10,
                id -> new String(id.getLeastSignificantBits() % 2 == 0 ? "Aa" : "BB"),
                candidates, target -> true);
        check(candidates.size() == 65 && candidates.get(64).equals("BB"),
                "collisions do not hide targets and equal values are appended only once");
    }

    private static void crossLevelAndCleanup() {
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID target = UUID.fromString("00000000-0000-0000-0000-000000000010");
        Map<UUID, Map<UUID, Long>> marksByPlayer = new HashMap<>();
        Map<UUID, Long> marks = new HashMap<>();
        marks.put(target, 100L);
        marksByPlayer.put(player, marks);

        // Same player marks, different ServerLevel resolver: the target is not in that level, so it stays out.
        List<Target> otherLevelCandidates = new ArrayList<>();
        MarkedTargetSelection.include(marks, 10, id -> null, otherLevelCandidates, value -> true);
        check(otherLevelCandidates.isEmpty(), "cross-level lookup cannot append entities from another dimension");

        check(MarkedTargetSelection.isMarked(marksByPlayer, player, target, 99), "active marks are visible");
        check(!MarkedTargetSelection.isMarked(marksByPlayer, player, target, 100), "expiry is exclusive at the end tick");
        check(!MarkedTargetSelection.isMarked(marksByPlayer, UUID.randomUUID(), target, 10), "player isolation");

        MarkedTargetSelection.pruneExpired(marksByPlayer, 100);
        check(marksByPlayer.isEmpty(), "expired player maps are pruned completely");

        marksByPlayer.put(player, new HashMap<>(Map.of(target, 200L)));
        MarkedTargetSelection.removeTarget(marksByPlayer, target);
        check(marksByPlayer.isEmpty(), "target removal drops empty player maps");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Target {
        final String id;

        Target(String id) {
            this.id = id;
        }

        @Override
        public String toString() {
            return id;
        }
    }
}
