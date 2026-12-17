package com.gytrinket.shared.combat;

import com.gytrinket.shared.combat.PlayerTargetMarks.MarkedTargetSelection;

import com.sun.management.ThreadMXBean;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Headless micro-benchmark for marked-target selection (0, small and dense mark sets).
 * Run with the mechanicsTest classpath: {@code gradlew marksBenchmark}.
 */
public final class PlayerTargetMarksBenchmark {
    private static final int WARMUP_QUERIES = 4_000;
    private static final int SAMPLE_QUERIES = 8_000;
    private static final int ALLOCATION_QUERIES = 4_000;
    private static final int[] MARK_COUNTS = {0, 4, 128};
    private static final int[] CANDIDATE_COUNTS = {8, 64, 256};

    private static volatile long sink;

    private PlayerTargetMarksBenchmark() {}

    public static void main(String[] args) {
        // Warm up every strategy on the largest shapes before any sample is timed.
        for (String strategy : List.of("linear", "hybrid", "indexed")) {
            Scenario warm = scenario(128, 256);
            for (int i = 0; i < WARMUP_QUERIES; i++) {
                reset(warm.candidates, warm.baseCandidates);
                invoke(strategy, warm);
                sink += warm.candidates.size();
            }
        }
        System.gc();
        System.out.printf("timed queries=%d, allocation queries=%d%n",
                SAMPLE_QUERIES, ALLOCATION_QUERIES);
        System.out.println("strategy | marks | candidates(base->final) | alloc bytes/query | p50 ns | p95 ns");
        for (int markCount : MARK_COUNTS) {
            for (int candidateCount : CANDIDATE_COUNTS) {
                Scenario data = scenario(markCount, candidateCount);
                for (String strategy : List.of("linear", "hybrid", "indexed")) {
                    measure(strategy, data);
                }
            }
        }
    }

    private static void measure(String strategy, Scenario data) {
        List<Target> candidates = data.candidates;
        for (int i = 0; i < WARMUP_QUERIES; i++) {
            reset(candidates, data.baseCandidates);
            invoke(strategy, data);
            sink += candidates.size();
        }

        long[] samples = new long[SAMPLE_QUERIES];
        for (int i = 0; i < SAMPLE_QUERIES; i++) {
            reset(candidates, data.baseCandidates);
            long start = System.nanoTime();
            invoke(strategy, data);
            samples[i] = System.nanoTime() - start;
            sink += candidates.size();
        }
        long before = allocatedBytes();
        for (int i = 0; i < ALLOCATION_QUERIES; i++) {
            reset(candidates, data.baseCandidates);
            invoke(strategy, data);
            sink += candidates.size();
        }
        long after = allocatedBytes();
        double allocPerQuery = (after - before) / (double) ALLOCATION_QUERIES;
        java.util.Arrays.sort(samples);
        long p50 = samples[(int) (SAMPLE_QUERIES * 0.50)];
        long p95 = samples[(int) (SAMPLE_QUERIES * 0.95)];
        System.out.printf("%-8s | %5d | %3d -> %-3d | %17.1f | %6d | %6d%n",
                strategy, data.markCount, data.baseCandidateCount, candidates.size(), allocPerQuery, p50, p95);
    }

    private static Scenario scenario(int markCount, int candidateCount) {
        Map<UUID, Long> marks = new HashMap<>();
        Map<UUID, Target> loaded = new HashMap<>();
        List<Target> baseCandidates = new ArrayList<>(candidateCount);
        for (int i = 0; i < markCount; i++) {
            UUID id = new UUID(0x1000_0000_0000_0000L, i);
            marks.put(id, 10_000L);
            if (i % 4 != 0) {
                loaded.put(id, new Target(i));
            }
        }
        // Put a few marked targets into the base world query result to exercise dedup hits.
        int present = Math.min(4, markCount);
        for (int i = 0; i < present; i++) {
            UUID id = new UUID(0x1000_0000_0000_0000L, i);
            Target target = loaded.get(id);
            if (target != null) baseCandidates.add(target);
        }
        for (int i = baseCandidates.size(); i < candidateCount; i++) {
            baseCandidates.add(new Target(100_000 + i));
        }
        while (baseCandidates.size() > candidateCount) {
            baseCandidates.remove(baseCandidates.size() - 1);
        }
        return new Scenario(markCount, candidateCount, marks, loaded::get, baseCandidates,
                new ArrayList<>(candidateCount + markCount));
    }

    private static void invoke(String strategy, Scenario data) {
        if (strategy.equals("hybrid")) {
            MarkedTargetSelection.include(data.marks, 10, data.resolver, data.candidates, target -> true);
        } else if (strategy.equals("linear")) {
            includeLinear(data.marks, 10, data.resolver, data.candidates, target -> true);
        } else {
            includeIndexed(data.marks, 10, data.resolver, data.candidates, target -> true);
        }
    }

    /** Linear dedup before the measured hybrid threshold. */
    static <T> void includeLinear(Map<UUID, Long> marks, int now, Function<UUID, T> resolveLoaded,
                                  List<T> candidates, Predicate<T> canTarget) {
        if (marks == null || marks.isEmpty()) return;
        for (Map.Entry<UUID, Long> entry : marks.entrySet()) {
            Long expiresAt = entry.getValue();
            if (expiresAt == null || now >= expiresAt) continue;
            T target = resolveLoaded.apply(entry.getKey());
            if (target == null || candidates.contains(target)) continue;
            if (canTarget.test(target)) candidates.add(target);
        }
    }

    /** Always-indexed candidate-set variant measured against linear dedup. */
    static <T> void includeIndexed(Map<UUID, Long> marks, int now, Function<UUID, T> resolveLoaded,
                                   List<T> candidates, Predicate<T> canTarget) {
        if (marks == null || marks.isEmpty()) return;
        Set<T> present = new HashSet<>(candidates);
        for (Map.Entry<UUID, Long> entry : marks.entrySet()) {
            Long expiresAt = entry.getValue();
            if (expiresAt == null || now >= expiresAt) continue;
            T target = resolveLoaded.apply(entry.getKey());
            if (target == null || present.contains(target)) continue;
            if (canTarget.test(target)) {
                candidates.add(target);
                present.add(target);
            }
        }
    }

    private static void reset(List<Target> candidates, List<Target> baseCandidates) {
        candidates.clear();
        for (int i = 0; i < baseCandidates.size(); i++) {
            candidates.add(baseCandidates.get(i));
        }
    }

    private static long allocatedBytes() {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemorySupported()) {
            throw new IllegalStateException("Thread allocated memory accounting is unavailable");
        }
        if (!bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        return bean.getThreadAllocatedBytes(Thread.currentThread().getId());
    }

    private static final class Scenario {
        final int markCount;
        final int baseCandidateCount;
        final Map<UUID, Long> marks;
        final Function<UUID, Target> resolver;
        final List<Target> baseCandidates;
        final List<Target> candidates;

        Scenario(int markCount, int baseCandidateCount, Map<UUID, Long> marks, Function<UUID, Target> resolver,
                 List<Target> baseCandidates, List<Target> candidates) {
            this.markCount = markCount;
            this.baseCandidateCount = baseCandidateCount;
            this.marks = marks;
            this.resolver = resolver;
            this.baseCandidates = baseCandidates;
            this.candidates = candidates;
        }
    }

    private static final class Target {
        final int id;

        Target(int id) {
            this.id = id;
        }
    }
}
