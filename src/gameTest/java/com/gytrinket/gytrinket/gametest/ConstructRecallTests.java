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
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class ConstructRecallTests {
    private static final ConstructManager MANAGER = ConstructManager.getInstance();

    private static AbstractConstructEntity deploy(Player owner, IConstruct construct) {
        construct.onCreated();
        MANAGER.addConstruct(owner, construct.createData(construct.getEntityUUID()));
        return (AbstractConstructEntity) MANAGER.activeEntityView(owner.getUUID(), construct.getConstructId())
                .get(construct.getEntityUUID());
    }

    @GameTest(template = "empty", batch = "construct_recall")
    public static void recallWithoutEntityTicks(GameTestHelper test) {
        var level = test.getLevel();
        var owner = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "recall-owner"));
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

    @GameTest(template = "empty", batch = "construct_recall")
    public static void serverTickRecallsFrozenWingman(GameTestHelper test) {
        var level = test.getLevel();
        var owner = GyTrinketGameTests.newPlayer(test);
        var channel = (EmbeddedChannel) owner.connection.getConnection().channel();
        var destination = test.absoluteVec(new Vec3(2, 2, 2));
        owner.teleportTo(destination.x + 256, destination.y, destination.z);
        var source = owner.chunkPosition();
        boolean forced = level.setChunkForced(source.x, source.z, true);
        var wingman = deploy(owner, new WingmanConstruct("wingman", owner, 20));
        // NeoForge 在 Pre 事件前已递增 tickCount，取消更新不能阻止远距离消失检查。
        wingman.setPersistenceRequired();
        Consumer<EntityTickEvent.Pre> freeze = event -> {
            if (event.getEntity() == wingman) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(EntityTickEvent.Pre.class, freeze);

        // 等注册引起的首次清理完成再传送，之后只靠玩家侧的周期检查召回。
        test.runAfterDelay(2, () -> owner.teleportTo(destination.x, destination.y, destination.z));
        test.runAfterDelay(24, () -> {
            try {
                test.assertTrue(wingman.isAlive() && wingman.distanceToSqr(owner) < 64
                        && level.getEntity(wingman.getUUID()) == wingman
                        && MANAGER.activeEntityView(owner.getUUID(), "wingman").get(wingman.getUUID()) == wingman,
                        "Server left the frozen wingman behind or replaced it");
            } finally {
                NeoForge.EVENT_BUS.unregister(freeze);
                MANAGER.destroyAllConstructEntities(owner);
                MANAGER.clearPlayerData(owner);
                level.getServer().getPlayerList().remove(owner);
                channel.finishAndReleaseAll();
                if (forced) level.setChunkForced(source.x, source.z, false);
            }
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "construct_recall")
    public static void lostEntityFreesBuildSlot(GameTestHelper test) {
        var owner = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "recall-owner"));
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

    @GameTest(template = "empty", batch = "construct_recall")
    public static void activeArraysSurviveOwnerTeleport(GameTestHelper test) {
        var owner = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "recall-owner"));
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
