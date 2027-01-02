package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.IConstruct;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstruct;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstruct;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstruct;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstruct;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructEntity;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class ConstructRecallTests {
    private static final ConstructManager MANAGER = ConstructManager.getInstance();

    private static void check(boolean condition, String message) {
        if (!condition) throw new net.minecraft.gametest.framework.GameTestAssertException(message);
    }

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

            // Consume the registration flag before teleporting. Only the periodic check can recover the group.
            owner.tickCount = 1;
            MANAGER.tick(owner);
            owner.setPos(destination);
            owner.tickCount = 20;
            MANAGER.tick(owner);
            for (var follower : followers) {
                String type = follower.getConstructTypeId();
                check(follower.distanceToSqr(owner) < 64, type + " left at the source");
                check(follower.getDeltaMovement().equals(Vec3.ZERO), type + " retained old velocity");
                check(MANAGER.activeEntityView(owner.getUUID(), type).get(follower.getUUID()) == follower
                        && follower.isAlive(), type + " replaced or unregistered");
            }
            check(drone.getHealth() == 2 && MANAGER.getPlayerConstructCount(owner) == 4,
                    "Recall must preserve damage and construct slots");
            check(turret.position().equals(turretPos), "Stationary turret moved with owner");
            check(level.getEntity(wingman.getUUID()) == wingman, "Wingman missing at destination");
        } finally {
            MANAGER.destroyAllConstructEntities(owner);
            MANAGER.clearPlayerData(owner);
            if (forced) level.setChunkForced(source.x, source.z, false);
        }
        test.succeed();
    }

    // GameTestServer in 1.19.2 has no profile cache for placeNewPlayer. The server
    // scheduler walks the list, not the UUID index installed by newPlayer.
    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> tickPlayers(PlayerList players) {
        try {
            var field = PlayerList.class.getDeclaredField("players");
            field.setAccessible(true);
            return (List<ServerPlayer>) field.get(players);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @GameTest(template = "verify_empty", batch = "construct_recall_server")
    public static void serverTickRecallsFrozenWingman(GameTestHelper test) {
        var level = test.getLevel();
        var players = tickPlayers(level.getServer().getPlayerList());
        var destination = test.absoluteVec(new Vec3(2, 2, 2));
        var owner = ProjectileSplashTests.newPlayer(test);
        var channel = (EmbeddedChannel) owner.connection.connection.channel();
        owner.setPos(destination.add(256, 0, 0));
        var source = owner.chunkPosition();
        boolean forced = level.setChunkForced(source.x, source.z, true);
        Runnable cleanup = () -> {
            try {
                MANAGER.destroyAllConstructEntities(owner);
                MANAGER.clearPlayerData(owner);
                players.remove(owner);
                level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
                CoreTestSupport.releasePlayer(owner);
            } finally {
                if (forced) level.setChunkForced(source.x, source.z, false);
                channel.finishAndReleaseAll();
            }
        };
        try {
            players.add(owner);
            level.addNewPlayer(owner);
            var construct = new WingmanConstruct("wingman", owner, 20);
            // Forge 43.2 still calls tick() on non-passengers with canUpdate(false).
            // Suppress all self-movement but keep the normal manager recall implementation.
            var wingman = new WingmanConstructEntity(level, owner.getUUID(), construct) {
                @Override public void tick() {}
            };
            wingman.setPersistenceRequired();
            wingman.setPos(owner.position().add(0, 2, 0));
            check(level.addFreshEntity(wingman), "Could not spawn frozen wingman");
            MANAGER.registerConstructEntity(owner.getUUID(), construct.getConstructId(), wingman);
            MANAGER.addConstruct(owner, construct.createData(wingman.getUUID()));

            // Consume the registration check at the source before the 20-tick periodic check.
            test.runAfterDelay(2, () -> {
                try {
                    owner.teleportTo(destination.x, destination.y, destination.z);
                    check(wingman.distanceToSqr(owner) >= 256 * 256, "Wingman did not stay at the source");
                } catch (RuntimeException | Error failure) {
                    cleanup.run();
                    throw failure;
                }
            });
            test.runAfterDelay(24, () -> {
                try {
                    check(owner.tickCount >= 20 && owner.distanceToSqr(destination) < 1, "Owner did not tick at destination");
                    check(wingman.isAlive() && wingman.distanceToSqr(owner) < 64
                            && level.getEntity(wingman.getUUID()) == wingman
                            && MANAGER.activeEntityView(owner.getUUID(), "wingman").get(wingman.getUUID()) == wingman,
                            "Server left the frozen wingman behind or replaced it");
                } finally {
                    cleanup.run();
                }
                test.succeed();
            });
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
    }

    @GameTest(template = "verify_empty", batch = "construct_recall")
    public static void lostEntityFreesBuildSlot(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        owner.setPos(test.absoluteVec(new Vec3(2, 2, 2)));
        String key = "gytrinket:wingman_module";
        try {
            var wingman = deploy(owner, new WingmanConstruct("wingman", owner, 20, key));
            check(!MANAGER.canCreateConstructForInstance(owner, "wingman", key, 1), "Slot not occupied");
            wingman.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            check(MANAGER.canCreateConstructForInstance(owner, "wingman", key, 1), "Slot still occupied");
            MANAGER.tick(owner);
            check(MANAGER.activeEntityView(owner.getUUID(), "wingman").isEmpty()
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
                check(drone.isAlive() && drone.distanceToSqr(owner) < 16, array.getId() + " lost its drone");
            }
        } finally {
            MANAGER.destroyAllConstructEntities(owner);
            MANAGER.clearPlayerData(owner);
        }
        test.succeed();
    }
}
