package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructData;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.NearDeathExplosionBehavior;
import com.gytrinket.gytrinket.event.PlayerUpdateManager;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class FinalOrderTests {
    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void equipFinalOrder(net.minecraft.server.level.ServerPlayer pilot) {
        var slots = PlayerStoreManager.getOrCreatePlayerStore(pilot).getItemHandler();
        slots.setStackInSlot(0, new ItemStack(ModItems.DRONE_MODULE.get()));
        slots.setStackInSlot(1, new ItemStack(ModItems.ASSAULT_DRONE_MODULE.get()));
        slots.setStackInSlot(2, new ItemStack(ModItems.LAST_ORDER_MODULE.get()));
        PlayerUpdateManager.triggerPlayerUpdate(pilot);
    }

    @GameTest(template = "verify_empty", batch = "final_order")
    public static void finalOrderSweepsGlaucusFinsOnce(GameTestHelper test) {
        var world = test.getLevel();
        var pilot = ProjectileSplashTests.newPlayer(test);
        var center = test.absoluteVec(new Vec3(3.5, 1, 3.5));
        var origin = new Vec3(center.x, world.getMaxBuildHeight() - 32, center.z);
        var boss = test.spawn(ModEntities.GLAUCUS.get(), 2, 1, 2);
        class Probe extends DroneConstructEntity {
            int blasts;

            Probe() {
                super(ModEntities.DRONE_CONSTRUCT.get(), world);
                setOwnerUUID(pilot.getUUID());
                setPos(origin);
                setYRot(0);
                setXRot(0);
            }

            @Override
            public net.minecraft.world.entity.LivingEntity getOwner() {
                return pilot;
            }

            @Override
            public void explodeAndRemove() {
                blasts++;
                super.explodeAndRemove();
            }
        }

        try {
            pilot.setPos(origin.add(-9, 0, 0));
            equipFinalOrder(pilot);
            var drone = new Probe();
            boss.setPos(origin.add(0, 0, 6));
            var parts = boss.getParts();
            for (var part : parts) part.setPos(boss.position());

            // 两片鳍刚好伸入本刻前方，初始碰撞箱和本体均不相交。
            var start = drone.getBoundingBox();
            for (int i = parts.length - 2; i < parts.length; i++) {
                var fin = parts[i];
                fin.setPos(origin.x, origin.y, start.maxZ + 0.1 + fin.getBbWidth() / 2);
                check(!start.intersects(fin.getBoundingBox()), "Fixture starts inside a fin");
            }
            var behavior = new NearDeathExplosionBehavior();
            check(behavior.tryPreventDeath(drone, net.minecraft.world.damagesource.DamageSource.GENERIC) && drone.isExploding(),
                    "Glaucus must be a valid charge target");
            behavior.onTick(drone);
            var sweep = start.expandTowards(drone.getDeltaMovement());
            check(!sweep.intersects(boss.getBoundingBox())
                            && sweep.intersects(parts[parts.length - 2].getBoundingBox())
                            && sweep.intersects(parts[parts.length - 1].getBoundingBox()),
                    "Sweep must touch both fins without touching the parent");
            check(!drone.isRemoved() && drone.blasts == 0, "Charge exploded before the next tick");
            boss.discard();
            behavior.onTick(drone);
            check(drone.isRemoved() && drone.blasts == 1,
                    "Two swept fins must schedule exactly one blast even after the boss disappears");
        } finally {
            boss.discard();
            HostileTargetManager.clearPlayerData(pilot.getUUID());
            ConstructManager.getInstance().clearPlayerData(pilot);
            ProjectileSplashTests.onlinePlayers(pilot).remove(pilot.getUUID());
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "final_order")
    public static void finalOrderRequiresValidTargetAndLeavesOrbit(GameTestHelper test) {
        var world = test.getLevel();
        var pilot = ProjectileSplashTests.newPlayer(test);
        var cause = net.minecraft.world.damagesource.DamageSource.GENERIC;
        // 在已加载区块上空隔离索敌范围，避免其他测试遗留的怪物参与判断。
        var center = test.absoluteVec(new Vec3(3.5, 1, 3.5));
        var origin = new Vec3(center.x, world.getMaxBuildHeight() - 32, center.z);
        pilot.setPos(origin.add(-9, 0, 0));

        class Probe extends DroneConstructEntity {
            int blasts;

            Probe() {
                super(ModEntities.DRONE_CONSTRUCT.get(), world);
                setOwnerUUID(pilot.getUUID());
                setArrayType(DroneArrayType.Types.ORBIT);
                setPos(origin);
                setNoAi(true);
            }

            // 本版的测试玩家只注册进服务器在线表，不进入世界玩家列表。
            @Override
            public net.minecraft.world.entity.LivingEntity getOwner() {
                return pilot;
            }

            void trigger() {
                setHealth(0);
                die(cause);
            }

            @Override
            public void explodeAndRemove() {
                blasts++;
                super.explodeAndRemove();
            }
        }

        var manager = ConstructManager.getInstance();
        var board = world.getScoreboard();
        var team = board.addPlayerTeam("gy_final_test");
        var neutral = test.spawn(EntityType.COW, 2, 1, 2);
        var enemy = test.spawn(EntityType.CREEPER, 3, 1, 2);
        var ally = test.spawn(EntityType.CREEPER, 4, 1, 2);
        try {
            neutral.setPos(origin.add(0, 0, 4));
            enemy.setPos(origin.add(4, 0, 0));
            ally.setPos(origin.add(-2, 0, 0));
            enemy.setInvulnerable(true);
            board.addPlayerToTeam(pilot.getScoreboardName(), team);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
            check(!new NearDeathExplosionBehavior().tryPreventDeath(new Probe(), cause),
                    "Without the module, final order must not intercept death");
            equipFinalOrder(pilot);
            check(DefsQueries.playerHasEquippedMechanic(world.getServer(), pilot.getUUID(), "near_death_explosion_items"),
                    "Drone, assault drone and last order modules must activate final order");

            var empty = new Probe();
            var type = empty.getConstructTypeId();
            int previousCount = manager.getPlayerConstructCountByType(pilot, type);
            manager.registerConstructEntity(pilot.getUUID(), type, empty);
            manager.addConstruct(pilot, new DroneConstructData(type, empty.getUUID(),
                    empty.getMaxHealth(), DroneArrayType.Types.ORBIT));
            empty.trigger();
            check(empty.isRemoved() && !empty.isExploding() && empty.blasts == 0,
                    "Unmarked, invulnerable and allied mobs must allow immediate silent removal");
            check(!manager.activeEntityView(pilot.getUUID(), type).containsKey(empty.getUUID())
                            && manager.getPlayerConstructCountByType(pilot, type) == previousCount,
                    "Final order must release the drone registration and slot");

            HostileTargetManager.markTarget(pilot, neutral);
            check(HostileTargetManager.isMarkedBy(pilot.getUUID(), neutral), "Player mark was not applied");
            var charge = new Probe();
            charge.getEntityData().packDirty();
            charge.trigger();
            check(charge.isExploding() && !charge.isRemoved() && charge.getHealth() == 1,
                    "A player mark alone must allow the 1 HP charge");
            var changes = charge.getEntityData().packDirty();
            check(changes != null, "Missing entity data update");
            var replica = new Probe();
            replica.getEntityData().assignValues(changes);
            check(replica.isExploding(), "Tracking clients must receive the charge flag");
            charge.tick();
            check(charge.distanceToSqr(origin) < 4 && charge.getExplosionTimer()
                            == Config.NEAR_DEATH_EXPLOSION_TIMEOUT_TICKS.get() - 1,
                    "Charge must tick without snapping back into orbit");

            var saved = charge.saveWithoutId(new CompoundTag());
            check(saved.getBoolean("is_exploding"), "Missing charge flag in entity save");
            var restored = new Probe();
            restored.load(saved);
            check(restored.isExploding() && restored.getExplosionTimer() == charge.getExplosionTimer()
                            && restored.getExplosionSpeed() == charge.getExplosionSpeed(),
                    "Reload must preserve the remaining charge timer and speed");
            check(!restored.getPersistentData().contains("NDEExploding"), "New charges must store only one flag");
            restored.getPersistentData().putBoolean("NDEExploding", true);
            var legacySave = restored.saveWithoutId(new CompoundTag());
            legacySave.remove("is_exploding");
            var legacy = new Probe();
            legacy.load(legacySave);
            check(legacy.isExploding() && legacy.getExplosionTimer() == charge.getExplosionTimer()
                            && legacy.getExplosionSpeed() == charge.getExplosionSpeed()
                            && !legacy.getPersistentData().contains("NDEExploding"),
                    "Older saves must migrate the charge flag without losing speed or remaining time");

            neutral.discard();
            enemy.setInvulnerable(false);
            charge.tick();
            check(!charge.isRemoved() && charge.isExploding() && charge.blasts == 0,
                    "An available hostile must replace a lost mark");

            var timeout = new Probe();
            timeout.trigger();
            check(timeout.isExploding(), "An unmarked hostile must allow final order");
            timeout.setExplosionTimer(0);
            enemy.setPos(origin);
            var impact = new Probe();
            impact.trigger();
            impact.tick();
            check(!impact.isRemoved() && impact.blasts == 0, "A swept hit must resolve on the next tick");

            enemy.discard();
            charge.tick();
            check(charge.isRemoved() && charge.blasts == 0, "Lost last target must end the charge immediately");
            impact.tick();
            timeout.tick();
            check(impact.isRemoved() && impact.blasts == 1, "Pending hit must survive target loss");
            check(timeout.isRemoved() && timeout.blasts == 1, "Expired timer must survive target loss");
        } finally {
            neutral.discard();
            enemy.discard();
            ally.discard();
            board.removePlayerTeam(team);
            HostileTargetManager.clearPlayerData(pilot.getUUID());
            manager.clearPlayerData(pilot);
            ProjectileSplashTests.onlinePlayers(pilot).remove(pilot.getUUID());
        }
        test.succeed();
    }
}
