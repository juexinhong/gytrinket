package com.gy_mod.gy_trinket.gametest;

import com.gy_mod.gy_trinket.core.attack_mode.PlayerAttackLockManager;
import com.gy_mod.gy_trinket.core.entity.construct.*;
import com.gy_mod.gy_trinket.core.entity.construct.drone.*;
import com.gy_mod.gy_trinket.core.entity.construct.drone.behavior.PursuitBehavior;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmConstruct;
import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretConstruct;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanConstruct;
import com.gy_mod.gy_trinket.core.projectile.ConstructShot;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class ConstructCombatTests {
    private static final ConstructManager MANAGER = ConstructManager.getInstance();

    private static AbstractConstructEntity deploy(ServerPlayer owner, IConstruct construct) {
        construct.onCreated();
        MANAGER.addConstruct(owner, construct.createData(construct.getEntityUUID()));
        return (AbstractConstructEntity) MANAGER.activeEntityView(owner.getUUID(), construct.getConstructId())
                .get(construct.getEntityUUID());
    }

    private static void withOwner(GameTestHelper test, java.util.function.Consumer<ServerPlayer> action) {
        var level = test.getLevel();
        var players = level.getServer().getPlayerList();
        var owner = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "CommandTest"));
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        players.placeNewPlayer(connection, owner);
        try {
            var point = test.absoluteVec(new Vec3(2.5, 1, 1.5));
            owner.moveTo(point.x, point.y, point.z, 0, 0);
            action.accept(owner);
        } finally {
            MANAGER.destroyAllConstructEntities(owner);
            MANAGER.clearPlayerData(owner);
            HostileTargetManager.clearPlayerData(owner.getUUID());
            PlayerAttackLockManager.unlockPlayer(owner.getUUID());
            players.remove(owner);
            channel.finishAndReleaseAll();
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "construct_melee")
    public static void lockedMeleeMarksPastPet(GameTestHelper test) {
        withOwner(test, owner -> {
            var pet = test.spawn(EntityType.WOLF, 2, 1, 2);
            pet.tame(owner);
            var target = test.spawn(EntityType.COW, 2, 1, 4);
            owner.setXRot(15);
            PlayerAttackLockManager.lockPlayer(owner.getUUID());
            float health = target.getHealth();
            owner.attack(pet);
            test.assertTrue(!HostileTargetManager.isMarkedBy(owner.getUUID(), pet), "Pet was marked");
            test.assertTrue(HostileTargetManager.isMarkedBy(owner.getUUID(), target), "No mark behind pet");
            HostileTargetManager.clearPlayerData(owner.getUUID());
            test.setBlock(2, 2, 3, Blocks.STONE);
            test.setBlock(2, 1, 3, Blocks.STONE);
            owner.attack(pet);
            test.assertTrue(!HostileTargetManager.isMarkedBy(owner.getUUID(), target), "Marked through wall");
            test.setBlock(2, 2, 3, Blocks.AIR);
            test.setBlock(2, 1, 3, Blocks.AIR);
            owner.attack(target);
            test.assertTrue(HostileTargetManager.isMarkedBy(owner.getUUID(), target), "Blocked attack lost mark");
            test.assertTrue(target.getHealth() == health && pet.getHealth() == pet.getMaxHealth(), "Attack lock bypassed");
            HostileTargetManager.clearPlayerData(owner.getUUID());
            PlayerAttackLockManager.unlockPlayer(owner.getUUID());
            owner.attack(pet);
            test.assertTrue(pet.getHealth() == pet.getMaxHealth() && target.getHealth() < health,
                    "Unlocked melee hit pet instead of target");
            test.assertTrue(HostileTargetManager.isMarkedBy(owner.getUUID(), target), "Unlocked melee lost mark");
        });
    }

    @GameTest(template = "verify_empty", batch = "construct_targets")
    public static void followersForgetDistantMarks(GameTestHelper test) {
        withOwner(test, owner -> {
            // 从负高度开始的结构向上 90 格仍可能落在自然刷怪范围。给 60 格召回测试留足净空。
            owner.setPos(owner.getX(), test.getLevel().getMaxBuildHeight() - 80, owner.getZ());
            var drone = (DroneConstructEntity) deploy(owner,
                    new DroneConstruct("drone", DroneArrayType.Types.PURSUIT, List.of(), owner, 5));
            var wingman = deploy(owner, new WingmanConstruct("wingman", owner, 20));
            var swarm = deploy(owner, new SwarmConstruct("swarm", owner, 5, 1));
            var turret = deploy(owner, new TurretConstruct("turret", owner, 20));
            test.assertTrue(turret.getZ() < owner.getZ() && turret.getYRot() == owner.getYRot(), "Turret deployment");
            var target = test.spawn(EntityType.COW, 2, 1, 4);
            // 保持目标在测试区块内，标记系统只解析已经加载的生物。
            target.setPos(turret.position());
            turret.setPos(target.position().add(-70, 0, 0));
            HostileTargetManager.markTarget(owner, target);
            test.assertTrue(HostileTargetManager.withinMarkedTurretRange(turret, target), "70 is inclusive");
            // 给炮台放置临时支点，避免重力引入垂直距离，导致边界样本超过 70 格。
            var floor = turret.blockPosition().below();
            var previous = test.getLevel().getBlockState(floor);
            try {
                test.getLevel().setBlock(floor, Blocks.STONE.defaultBlockState(), 2);
                turret.tickCount = 4 + Math.floorMod(-turret.getId(), 4);
                turret.tick();
            } finally {
                test.getLevel().setBlock(floor, previous, 2);
            }
            float yaw = turret.getYRot();
            test.assertTrue(yaw < 0, "Turret did not aim at mark at 70 blocks, yaw=" + yaw
                    + ", distance=" + turret.distanceToSqr(target) + ", marked=" + HostileTargetManager.isMarkedBy(owner.getUUID(), target)
                    + ", owner=" + (turret.getOwner() == owner) + ", loaded=" + (test.getLevel().getEntity(target.getUUID()) == target));
            turret.setPos(target.position().add(-70.01, 0, 0));
            test.assertTrue(!HostileTargetManager.withinMarkedTurretRange(turret, target), "70 is a hard cap");
            turret.tick();
            test.assertTrue(turret.getYRot() == yaw, "Turret retained out-of-range lock");
            target.setPos(owner.position().add(0, 55, 0));
            var behavior = (PursuitBehavior) drone.getBehavior();
            behavior.updatePosition(drone, owner, 0, 0.05F);
            test.assertTrue(behavior.getTrackedTarget(drone) != null && behavior.getTrackedTarget(drone).target() == target,
                    "Failed to acquire isolated mark, candidate=" + behavior.getTrackedTarget(drone)
                            + ", owner=" + owner.position() + ", drone=" + drone.position() + ", target=" + target
                            + ", marked=" + HostileTargetManager.isMarkedBy(owner.getUUID(), target)
                            + ", attackable=" + HostileTargetManager.shouldAttackPlayer(target, owner)
                            + ", loaded=" + (test.getLevel().getEntity(target.getUUID()) == target));
            wingman.tick();
            swarm.tickCount = Math.floorMod(-swarm.getId(), 4);
            swarm.tick();
            var followers = List.of(drone, wingman, swarm);
            for (var unit : followers) {
                unit.setPos(owner.position().add(0, 60, 0));
                test.assertTrue(!unit.shouldRecall(owner), "Marked target lost at 60 " + unit.getConstructTypeId());
                unit.setPos(owner.position().add(0, 60.01, 0));
                test.assertTrue(unit.shouldRecall(owner), "Failed to recall " + unit.getConstructTypeId());
            }
            var nearest = test.spawn(EntityType.CREEPER, 2, 1, 3);
            nearest.setPos(owner.position().add(2, 0, 0));
            owner.tickCount = 20;
            MANAGER.tick(owner);
            for (var unit : followers) {
                test.assertTrue(unit.distanceToSqr(owner) < 64, "Not returned " + unit.getConstructTypeId());
                unit.setPos(owner.position().add(0, 50, 0));
                test.assertTrue(unit.shouldRecall(owner), "Stale target after recall " + unit.getConstructTypeId());
            }
            owner.tickCount = 40;
            MANAGER.tick(owner);
            behavior.updatePosition(drone, owner, 0, 0.05F);
            test.assertTrue(behavior.getTrackedTarget(drone) != null && behavior.getTrackedTarget(drone).target() == nearest,
                    "Cached distant mark overrode nearby target after recall");
            wingman.tick();
            swarm.tickCount = Math.floorMod(-swarm.getId(), 4);
            swarm.tick();
            for (var unit : List.of(wingman, swarm)) {
                unit.setPos(owner.position().add(0, 50, 0));
                test.assertTrue(unit.shouldRecall(owner), "Old mark preferred after recall " + unit.getConstructTypeId());
            }
            test.assertTrue(HostileTargetManager.isMarkedBy(owner.getUUID(), target), "Recall erased player mark");
            nearest.discard();
            target.discard();
        });
    }

    @GameTest(template = "verify_empty", batch = "construct_volley", timeoutTicks = 100)
    public static void denseUnderwaterVolley(GameTestHelper test) {
        var level = test.getLevel();
        var owner = test.makeMockPlayer();
        Vec3 origin = test.absoluteVec(new Vec3(1.5, 3.5, 2.5));
        owner.setPos(origin.add(0, -2, 0));
        for (int x = 1; x <= 4; x++) test.setBlock(x, 3, 2, Blocks.WATER);
        test.setBlock(5, 3, 2, Blocks.STONE);
        List<ConstructShot> volley = new ArrayList<>();
        for (int i = 0; i < 512; i++) {
            ConstructShot shot = i % 2 == 0 ? new DroneBullet(level, owner, 1)
                    : new ExplosiveProjectile(level, owner, 1);
            shot.setPos(origin);
            shot.setDeltaMovement(0.1, 0, 0);
            shot.launch();
            volley.add(shot);
        }
        test.runAfterDelay(30, () -> {
            for (var shot : volley) {
                test.assertTrue(!shot.isAddedToWorld() && level.getEntity(shot.getId()) == null, "World tracked a shot");
                test.assertTrue(shot.tickCount >= 28 && !shot.isRemoved(), "Shot never advanced");
                test.assertTrue(Math.abs(shot.getX() - origin.x - shot.tickCount * 0.1) < 1.0E-6, "Water drag");
            }
        });
        test.runAfterDelay(64, () -> {
            for (var shot : volley) {
                test.assertTrue(shot.isRemoved() && shot.tickCount == 60, "Lifetime");
                test.assertTrue(Math.abs(shot.getX() - origin.x - 6.0) < 1.0E-6, "Blocked or decelerated");
            }
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "construct_impacts")
    public static void firstHitAndBlast(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        var level = test.getLevel();
        // 复用测试世界时，地面可能留有其他批次的实体。整条弹道和两个靶子一起上移。
        int targetY = 25;
        Vec3 origin = test.absoluteVec(new Vec3(1, targetY + 1, 2.5));
        owner.setPos(origin.add(-1, -1, 0));
        var direct = test.spawn(EntityType.CREEPER, 3, targetY, 2);
        var splash = test.spawn(EntityType.CREEPER, 4, targetY, 2);
        for (var mob : List.of(direct, splash)) {
            mob.setNoAi(true);
            mob.setNoGravity(true);
        }
        var shell = new ExplosiveProjectile(level, owner, 1);
        var bullet = new DroneBullet(level, owner, 1);
        for (var shot : List.of(shell, bullet)) {
            shot.setPos(origin);
            shot.setDeltaMovement(4, 0, 0);
            shot.launch();
        }
        test.runAfterDelay(16, () -> {
            try {
                test.assertTrue(shell.isRemoved() && bullet.isRemoved() && shell.tickCount == 1 && bullet.tickCount == 1,
                        "Did not stop on first hit");
                test.assertTrue(shell.position().equals(bullet.position()) && shell.getX() < direct.getX(), "Wrong impact");
                test.assertTrue(direct.getHealth() <= 18 && splash.getHealth() < 20 && splash.getHealth() > direct.getHealth(),
                        "Lost direct damage or wave " + direct.getHealth() + " / " + splash.getHealth());
            } finally {
                direct.discard();
                splash.discard();
            }
            test.succeed();
        });
    }
}
