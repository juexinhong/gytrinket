package com.gy_mod.gy_trinket.gametest;

import com.gy_mod.gy_trinket.core.entity.construct.AbstractConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.ConstructManager;
import com.gy_mod.gy_trinket.core.entity.construct.IConstruct;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneArrayType;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneConstruct;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmConstruct;
import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretConstruct;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanConstruct;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class ConstructRecallTests {
    private static final ConstructManager MANAGER = ConstructManager.getInstance();

    private static AbstractConstructEntity deploy(Player owner, IConstruct construct) {
        construct.onCreated();
        MANAGER.addConstruct(owner, construct.createData(construct.getEntityUUID()));
        return (AbstractConstructEntity) MANAGER.activeEntityView(owner.getUUID(), construct.getConstructId())
                .get(construct.getEntityUUID());
    }

    @GameTest(template = "verify_empty", batch = "construct_recall")
    public static void recallWithoutEntityTicks(GameTestHelper test) {
        var level = test.getLevel();
        var owner = test.makeMockPlayer();
        var destination = test.absoluteVec(new Vec3(2, 2, 2));
        owner.setPos(destination.add(256, 0, 0));
        var source = owner.chunkPosition();
        boolean forced = level.setChunkForced(source.x, source.z, true);
        try {
            var drone = deploy(owner, new DroneConstruct("drone", DroneArrayType.Types.PURSUIT, List.of(), owner, 5));
            var wingman = deploy(owner, new WingmanConstruct("wingman", owner, 20));
            var swarm = deploy(owner, new SwarmConstruct("swarm", owner, 5, 1));
            var turret = deploy(owner, new TurretConstruct("turret", owner, 20));
            var turretPos = turret.position();
            var followers = List.of(drone, wingman, swarm);
            for (var follower : followers) follower.setDeltaMovement(0.5, 0, 0);
            drone.setHealth(2);

            // Only the player's manager runs. The source entities never get a movement tick.
            owner.setPos(destination);
            MANAGER.tick(owner);
            for (var follower : followers) {
                String type = follower.getConstructTypeId();
                test.assertTrue(follower.distanceToSqr(owner) < 64, type + " left at the source");
                test.assertTrue(follower.getDeltaMovement().equals(Vec3.ZERO), type + " retained old velocity");
                test.assertTrue(MANAGER.activeEntityView(owner.getUUID(), type).get(follower.getUUID()) == follower
                        && follower.isAlive(), type + " replaced or unregistered");
            }
            test.assertTrue(drone.getHealth() == 2 && MANAGER.getPlayerConstructCount(owner) == 4,
                    "Recall must preserve damage and construct slots");
            test.assertTrue(turret.position().equals(turretPos), "Stationary turret moved with owner");
            test.assertTrue(level.getEntity(wingman.getUUID()) == wingman, "Wingman missing at destination");
        } finally {
            MANAGER.destroyAllConstructEntities(owner);
            MANAGER.clearPlayerData(owner);
            if (forced) level.setChunkForced(source.x, source.z, false);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "construct_recall")
    public static void serverTickRecallsFrozenWingman(GameTestHelper test) {
        var level = test.getLevel();
        var players = level.getServer().getPlayerList();
        var owner = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "RecallTest"));
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        players.placeNewPlayer(connection, owner);
        var dest = test.absoluteVec(new Vec3(2, 2, 2));
        owner.teleportTo(dest.x + 256, dest.y, dest.z);
        var source = owner.chunkPosition();
        boolean forced = level.setChunkForced(source.x, source.z, true);
        var wingman = deploy(owner, new WingmanConstruct("wingman", owner, 20));
        // ServerLevel calls Mob.checkDespawn even for a frozen mob in a forced chunk.
        // Keep this fixture registered for the full 256-block recall test.
        wingman.setPersistenceRequired();
        wingman.canUpdate(false);
        // Let registration cleanup run before teleporting. Only the periodic server check can recover it.
        test.runAfterDelay(2, () -> owner.teleportTo(dest.x, dest.y, dest.z));
        test.runAfterDelay(24, () -> {
            try {
                test.assertTrue(wingman.isAlive() && wingman.distanceToSqr(owner) < 64
                        && level.getEntity(wingman.getUUID()) == wingman, "Server left frozen wingman behind");
            } finally {
                players.remove(owner);
                channel.finishAndReleaseAll();
                if (forced) level.setChunkForced(source.x, source.z, false);
            }
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "construct_recall")
    public static void lostEntityFreesBuildSlot(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        owner.setPos(test.absoluteVec(new Vec3(2, 2, 2)));
        String key = "gytrinket:wingman_module";
        try {
            var wingman = deploy(owner, new WingmanConstruct("wingman", owner, 20, key));
            test.assertTrue(!MANAGER.canCreateConstructForInstance(owner, "wingman", key, 1), "Slot not occupied");
            wingman.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            test.assertTrue(MANAGER.canCreateConstructForInstance(owner, "wingman", key, 1), "Slot still occupied");
            MANAGER.tick(owner);
            test.assertTrue(MANAGER.activeEntityView(owner.getUUID(), "wingman").isEmpty()
                    && MANAGER.getPlayerConstructCount(owner) == 0, "Stale wingman can re-register on reload");
        } finally {
            MANAGER.destroyAllConstructEntities(owner);
            MANAGER.clearPlayerData(owner);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "construct_recall")
    public static void activeArraysSurviveOwnerTeleport(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        owner.setPos(test.absoluteVec(new Vec3(2, 2, 2)));
        try {
            for (var array : List.of(DroneArrayType.Types.ORBIT, DroneArrayType.Types.GUARD)) {
                var drone = (DroneConstructEntity) deploy(owner, new DroneConstruct("drone", array, List.of(), owner, 5));
                owner.setPos(owner.position().add(0, 50, 0));
                array.getBehavior().updatePosition(drone, owner, 0, 0.05F);
                test.assertTrue(drone.isAlive() && drone.distanceToSqr(owner) < 16, array.getId() + " lost its drone");
            }
        } finally {
            MANAGER.destroyAllConstructEntities(owner);
            MANAGER.clearPlayerData(owner);
        }
        test.succeed();
    }
}
