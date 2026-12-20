package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.*;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.UUID;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class DroneArrayGameTests {
    @GameTest(template = "empty")
    public static void formationAndNearestTarget(GameTestHelper test) {
        var level = test.getLevel();
        var owner = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "array-owner"));
        var origin = test.absoluteVec(new Vec3(3, 2, 1));
        owner.setPos(origin);
        owner.setYRot(0);
        level.addNewPlayer(owner);
        var manager = ConstructManager.getInstance();
        var cache = ConstructGroupCache.getInstance();
        var drones = new ArrayList<DroneConstructEntity>();
        try {
            for (int i = 0; i < 5; i++) {
                var drone = new DroneConstructEntity(ModEntities.DRONE_CONSTRUCT.get(), level);
                drone.setOwnerUUID(owner.getUUID());
                drone.setArrayType(DroneArrayType.Types.FORMATION);
                drone.setCommander(i == 2 || i == 4);
                drone.setPos(origin);
                drone.setAttackCooldown(20);
                manager.registerConstructEntity(owner.getUUID(), DroneConstructTypes.DRONE, drone);
                drones.add(drone);
            }
            var left = drones.get(2);
            var right = drones.get(4);
            left.tick();
            test.assertTrue(left.getDroneIndex() == 0 && right.getDroneIndex() == 3
                    && left.isLeftSide() && !right.isLeftSide() && right.getWingIndex() == 0,
                    "One tick must assign both commander roots");
            test.assertTrue(drones.get(1).isWingEndDrone() && drones.get(3).isWingEndDrone()
                    && drones.get(1).getWingIndex() == 2, "Odd formation split changed");
            var near = test.spawn(EntityType.HUSK, 3, 2, 4);
            var far = test.spawn(EntityType.HUSK, 3, 2, 6);
            near.setNoAi(true);
            far.setNoAi(true);
            var candidates = cache.formationCandidates(owner, 7);
            test.assertTrue(candidates == cache.formationCandidates(owner, 7), "Candidate list not shared");
            test.assertTrue(!cache.formationCandidates(owner, 2).contains(far), "Different detection ranges were mixed");
            test.assertTrue(left.getBehavior().nearestTarget(left, owner, 7) == near, "Incorrect formation target");
            left.setAttackCooldown(0);
            left.tick();
            test.assertTrue(left.getAttackCooldown() > 0, "Ready wing root did not fire");
            for (var array : new DroneArrayType[]{DroneArrayType.Types.ORBIT, DroneArrayType.Types.GUARD}) {
                for (var drone : drones) drone.setArrayType(array);
                left.setAttackCooldown(20);
                left.tick();
                test.assertTrue(left.getDroneIndex() == 2 && right.getDroneIndex() == 4
                        && right.getTotalDrones() == 5, "Array switch must rebuild slots in ID order");
                var behavior = left.getBehavior();
                var targets = behavior.searchTargets(left, owner, 7);
                test.assertTrue(!targets.isEmpty() && targets.getFirst() == behavior.nearestTarget(left, owner, 7),
                        "Single-target selection diverged from sorted target list");
            }
        } finally {
            for (var drone : drones) manager.unregisterConstructEntity(owner.getUUID(), DroneConstructTypes.DRONE, drone.getUUID());
            cache.clearPlayerCache(owner.getUUID());
            owner.discard();
        }
        test.succeed();
    }
}
