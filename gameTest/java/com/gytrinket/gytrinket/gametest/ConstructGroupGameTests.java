package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayType;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidCalculator;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidConfig;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidHelper;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class ConstructGroupGameTests {
    @GameTest(template = "empty")
    public static void guardContactAndTargetOrder(GameTestHelper test) {
        var level = test.getLevel();
        var owner = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "guard-owner"));
        var origin = test.absoluteVec(new Vec3(3, 95, 3));
        owner.setPos(origin);
        var drone = ModEntities.DRONE_CONSTRUCT.get().create(level);
        var far = EntityType.HUSK.create(level);
        var near = EntityType.HUSK.create(level);
        var cache = ConstructGroupCache.getInstance();
        try {
            drone.setOwnerUUID(owner.getUUID());
            drone.setArrayType(DroneArrayType.Types.GUARD);
            far.setPos(origin.add(5, 0, 0));
            near.setPos(origin.add(3, 0, 0));
            level.addFreshEntity(far);
            level.addFreshEntity(near);
            var query = origin.add(4, 0, 0);
            test.assertTrue(cache.findNearestTarget(owner.getUUID(), owner, query, 12) == near,
                    "Equidistant targets must prefer the one closest to the owner");
            test.assertTrue(cache.findTargetsInRange(owner.getUUID(), owner, query, 12).equals(List.of(near, far)),
                    "Ordered target list disagrees with nearest query");
            drone.setPos(near.position());
            drone.getBehavior().updatePosition(drone, owner, 0, 0.05F);
            test.assertTrue(Math.abs(near.getDeltaMovement().x - 0.05) < 1e-6 && far.getDeltaMovement().equals(Vec3.ZERO),
                    "Guard contact must repel only the touching hostile");
            drone.setPos(far.position());
            drone.getBehavior().updatePosition(drone, owner, 0, 0.05F);
            test.assertTrue(Math.abs(far.getDeltaMovement().x - 0.05) < 1e-6
                    && Math.abs(near.getDeltaMovement().x - 0.05) < 1e-6, "Cached contacts used a stale guard box");
            far.setPos(origin.add(32, 0, 0));
            drone.setPos(far.position());
            far.setDeltaMovement(Vec3.ZERO);
            drone.getBehavior().updatePosition(drone, owner, 0, 0.05F);
            test.assertTrue(Math.abs(far.getDeltaMovement().x - 0.05) < 1e-6, "Returning guard missed a distant enemy");
        } finally {
            far.discard();
            near.discard();
            drone.discard();
            cache.clearPlayerCache(owner.getUUID());
            owner.discard();
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void swarmMembershipAndMotion(GameTestHelper test) {
        var level = test.getLevel();
        var id = UUID.randomUUID();
        var manager = ConstructManager.getInstance();
        var cache = ConstructGroupCache.getInstance();
        var first = ModEntities.SWARM_CONSTRUCT.get().create(level);
        var second = ModEntities.SWARM_CONSTRUCT.get().create(level);
        var replacement = ModEntities.SWARM_CONSTRUCT.get().create(level);
        var type = SwarmConstructTypes.SWARM;
        manager.registerConstructEntity(id, type, second);
        manager.registerConstructEntity(id, type, first);
        var view = manager.activeEntityView(id, type);
        var snapshot = manager.getActiveConstructEntities(id, type);
        second.setPos(3, 0, 0);
        first.setPos(0, 0, 0);
        var original = cache.getSwarmFlight(id, second, level);
        Runnable cleanup = () -> {
            for (var swarm : List.of(first, second, replacement)) manager.unregisterConstructEntity(id, type, swarm.getUUID());
            cache.clearPlayerCache(id);
        };
        second.setPos(0.3, 0, 0);
        test.runAfterDelay(1, () -> {
            var moved = cache.getSwarmFlight(id, second, level);
            manager.unregisterConstructEntity(id, type, first.getUUID());
            manager.registerConstructEntity(id, type, replacement);
            test.runAfterDelay(1, () -> {
                try {
                    var changed = cache.getSwarmFlight(id, second, level);
                    test.assertTrue(original.separation().equals(Vec3.ZERO) && moved.separation().x > 0,
                            "Position change ignored for unchanged roster");
                    test.assertTrue(original.slot().equals(moved.slot()) && original.slot().angle() > 0
                            && changed.slot().angle() == 0, "Equal-sized roster replacement kept old slot order");
                    test.assertTrue(snapshot.containsKey(first.getUUID()) && !view.containsKey(first.getUUID())
                            && view.containsKey(replacement.getUUID()), "Snapshot and active view semantics changed");
                } finally {
                    cleanup.run();
                }
                test.succeed();
            });
        });
    }

    @GameTest(template = "empty")
    public static void wingmanForceMatchesSeparatePasses(GameTestHelper test) {
        var level = test.getLevel();
        var wing = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        var first = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        var second = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        wing.setPos(0, 0, 0);
        first.setPos(1, 0, 0);
        second.setPos(0, 3, 0);
        first.setDeltaMovement(0, 0, 0.2);
        second.setDeltaMovement(0.1, 0, 0);
        var config = new BoidConfig(2, 3, 0.06, 8, 0.015, 5, 0.02);
        var positions = List.of(first.position(), second.position());
        Vec3 expected = BoidCalculator.separation(wing.position(), positions, 2, 3, 0.06)
                .add(BoidCalculator.cohesion(wing.position(), positions, 2, 8, 0.015))
                .add(BoidCalculator.alignment(wing.getDeltaMovement(),
                        List.of(first.getDeltaMovement(), second.getDeltaMovement()), 5, 0.02));
        test.assertTrue(expected.equals(BoidHelper.calculateBoidForce(wing, List.of(wing, first, second), config)),
                "Combined boid force changed");
        test.succeed();
    }
}
