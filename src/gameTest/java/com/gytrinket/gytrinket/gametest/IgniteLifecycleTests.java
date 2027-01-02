package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.ignite.IIgniteSource.DefaultIgniteSource;
import com.gytrinket.gytrinket.core.ignite.IgniteManager;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class IgniteLifecycleTests {
    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private record Hit(long tick, float damage, Entity initiator) {}

    @GameTest(template = "verify_empty", batch = "ignite_lifecycle")
    public static void cadenceAndCallbackChanges(GameTestHelper test) {
        var world = test.getLevel();
        long start = world.getGameTime();
        var hits = new ArrayList<Hit>();
        class Target extends Cow {
            Runnable onHit;

            Target(int id) {
                super(EntityType.COW, world);
                setUUID(new UUID(0, id));
            }

            @Override
            public boolean hurt(DamageSource source, float damage) {
                hits.add(new Hit(getLevel().getGameTime() - start, damage, IgniteManager.getCurrentIgniteInitiator(this)));
                if (onHit != null) {
                    Runnable callback = onHit;
                    onHit = null;
                    callback.run();
                }
                return true;
            }
        }

        // HashSet 快照中 17 号目标先于 2 号结算，即使该映射之前扩过容。
        var first = new Target(17);
        var second = new Target(2);
        var added = new Target(3);
        var owner = new DefaultIgniteSource(second);
        IgniteManager.applyIgniteTicks(second, "other", 4, null, 41, false);
        IgniteManager.applyIgniteTicks(first, "pulse", 1, owner, 21, false);
        IgniteManager.applyIgniteTicks(first, "pulse", 99, owner, 41, false);
        IgniteManager.applyIgniteTicks(first, "stack", 2, owner, 20, true);
        IgniteManager.applyIgniteTicks(first, "stack", 3, owner, 21, true);

        test.runAfterDelay(4, () -> {
            check(hits.equals(List.of(new Hit(0, 1, second), new Hit(0, 2, second),
                    new Hit(0, 3, second), new Hit(0, 4, null))), "Initial ignite order: " + hits);
            hits.clear();
            IgniteManager.applyOrRefreshIgnite(first, "pulse", 5, new DefaultIgniteSource(added), 2);
            IgniteManager.applyOrRefreshIgnite(first, "pulse", 1, owner, 1);
            first.onHit = () -> {
                // 伤害回调中移除尚未结算的目标，新目标等到下一轮快照才参与。
                IgniteManager.clearIgniteName(second, "other");
                IgniteManager.applyIgniteTicks(added, "new", 7, owner, 21, false);
            };
        });
        test.runAfterDelay(22, () -> {
            check(hits.equals(List.of(new Hit(20, 5, added), new Hit(20, 3, second))),
                    "Refresh cadence, expiry or callback changed: " + hits);
            check(!IgniteManager.hasIgniteName(first, "stack") && !IgniteManager.isIgniting(second),
                    "Expired or removed layer still active");
            hits.clear();
        });
        test.runAfterDelay(46, () -> {
            check(hits.equals(List.of(new Hit(40, 5, added), new Hit(40, 7, second))),
                    "Stale snapshot or changed credit: " + hits);
            check(!IgniteManager.isIgniting(first) && !IgniteManager.isIgniting(added)
                    && IgniteManager.getCurrentIgniteInitiator(first) == null, "Ignite state leaked");
            test.succeed();
        });
    }
}
