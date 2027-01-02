package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.config.ConfigValueRegistry;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmInstanceParams;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanInstanceParams;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.function.ToIntFunction;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class MechanicFallbackTests {
    @GameTest(template = "empty", batch = "mechanic_fallbacks")
    public static void itemValuesTakePriorityOverLiveDefaults(GameTestHelper test) {
        checkJourney(test, "attackSpeedPerStack", "attack_speed_per_stack", 0.0075, 0.02);
        checkJourney(test, "movementSpeedPerStack", "movement_speed_per_stack", 0.0075, 0.03);
        checkJourney(test, "durationTicks", "duration_ticks", 100, 120);
        checkJourney(test, "maxStacks", "max_stacks", 40, 7);
        checkJourney(test, "decayIntervalTicks", "decay_interval_ticks", 3, 5);
        checkJourney(test, "decayPerInterval", "decay_per_interval", 2, 1);

        var server = test.getLevel().getServer();
        checkCount(test, "pursuit_array.droneMaxCount", "drone", "gytrinket:drone_module", 3,
                item -> DroneInstanceParams.getBaseCount(server, item));
        checkCount(test, "wingman.wingmanMaxCount", "wingman", "gytrinket:wingman_module", 1,
                item -> WingmanInstanceParams.getBaseCount(server, item));
        checkCount(test, "swarm.swarmMaxCount", "swarm", "gytrinket:mothership_body", 4,
                item -> SwarmInstanceParams.getBaseCount(server, item));
        test.succeed();
    }

    private static void checkJourney(GameTestHelper test, String id, String key, double packaged, double changed) {
        withGlobal(test, "journey." + id, changed, () -> {
            var server = test.getLevel().getServer();
            String set = "journey_module_items";
            double fallback = MechanicValueDefs.defaultValueOf(set, key, -1);
            if (fallback != changed || DefsManager.resolveMechanicValueForItem(
                    server, "minecraft:stone", set, key, fallback) != changed) {
                test.fail("Journey did not pick up global " + key);
            }
            if (DefsManager.resolveMechanicValueForItem(server, "gytrinket:journey_module", set, key, fallback) != packaged) {
                test.fail("Global replaced explicit Journey " + key);
            }
        });
    }

    private static void checkCount(GameTestHelper test, String id, String typeId, String item,
                                   int packaged, ToIntFunction<String> instanceCount) {
        var type = ConstructManager.getInstance().getConstructType(typeId);
        int changed = packaged + 5;
        withGlobal(test, id, changed, () -> {
            if (type.getMaxCount() != changed || instanceCount.applyAsInt("minecraft:stone") != changed
                    || MechanicValueDefs.defaultValueOf(typeId + "_module_items", "base_count", -1) != changed) {
                test.fail("Stale global construct count for " + id);
            }
            if (instanceCount.applyAsInt(item) != packaged) test.fail("Global replaced item count for " + item);
        });
    }

    private static void withGlobal(GameTestHelper test, String id, double value, Runnable check) {
        var entry = ConfigValueRegistry.byId(id);
        if (entry == null || entry.clientOnly) test.fail("Missing server setting " + id);
        double previous = entry.getter.getAsDouble();
        try {
            if (!ConfigValueRegistry.applyServer(id, value)) test.fail("Rejected setting " + id);
            check.run();
        } finally {
            entry.applier.accept(previous);
        }
    }
}
