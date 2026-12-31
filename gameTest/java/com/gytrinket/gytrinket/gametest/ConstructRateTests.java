package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMissileEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidConfig;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidHelper;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode.MeleeWeaponMode;
import com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode.BowWeaponMode;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayParams;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructTypes;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretCounterArtilleryManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmFlight;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class ConstructRateTests {
    private static void near(double expected, double actual, String label) {
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 0.0001) {
            throw new IllegalStateException(label + " expected " + expected + ", got " + actual);
        }
    }

    @GameTest(template = "verify_empty", batch = "salvo_queries")
    @SuppressWarnings("unchecked")
    public static void counterPriorityAfterFiltering(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        Vec3 pivot = test.absoluteVec(new Vec3(3, 2, 3));
        var owner = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "counter-pilot"));
        owner.setPos(pivot);
        var gun = ModEntities.TURRET_CONSTRUCT.get().create(level);
        gun.setOwnerUUID(owner.getUUID());
        gun.setPos(pivot);
        var friend = new Arrow(EntityType.ARROW, level);
        friend.setOwner(owner);
        friend.setPos(pivot.add(0, 0, 0.5));
        var first = new Arrow(EntityType.ARROW, level);
        var second = new Arrow(EntityType.ARROW, level);
        first.setPos(pivot.add(0, 0, 2));
        second.setPos(first.position());
        var params = TurretCounterArtilleryManager.class.getDeclaredField("PLAYER_PARAMS");
        params.setAccessible(true);
        var map = (java.util.Map<UUID, Object>) params.get(null);
        var type = Class.forName(TurretCounterArtilleryManager.class.getName() + "$CounterArtilleryParams");
        var ctor = type.getDeclaredConstructor(double.class, double.class, double.class, double.class);
        ctor.setAccessible(true);
        try {
            map.put(owner.getUUID(), ctor.newInstance(3.0, 2.0, 0.45, 16.0));
            for (var arrow : List.of(friend, first, second)) {
                arrow.setDeltaMovement(0, 0, -0.5);
                if (!level.addFreshEntity(arrow)) throw new AssertionError("arrow spawn");
            }
            if (TurretCounterArtilleryManager.acquirePriorityProjectileTarget(gun, owner, pivot, 16) != first)
                throw new AssertionError("friend filter or same-score order");
            first.setDeltaMovement(0, 0, 0.5);
            if (TurretCounterArtilleryManager.acquirePriorityProjectileTarget(gun, owner, pivot, 16) != second)
                throw new AssertionError("approaching owner priority");
            second.discard();
            if (TurretCounterArtilleryManager.acquirePriorityProjectileTarget(gun, owner, pivot, 16) != first)
                throw new AssertionError("discarded target");
        } finally {
            map.remove(owner.getUUID());
            friend.discard();
            first.discard();
            second.discard();
            gun.discard();
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "salvo_queries")
    public static void salvoDoesNotReuseHits(GameTestHelper test) {
        var level = test.getLevel();
        Vec3 center = test.absoluteVec(new Vec3(3, 2, 3));
        AABB area = new AABB(center, center).inflate(1.0);
        var target = EntityType.PIG.create(level);
        target.setPos(center);
        try {
            var empty = ConstructShotBatch.salvo(level);
            near(0, empty.beamHits(area, center, e -> e == target, area::intersects).size(), "before spawn");
            near(0, empty.blastHits(area, center, e -> e == target, area::intersects).size(), "before blast");
            Vec3 start = center.add(-1, 0.2, 0), end = center.add(1, 0.2, 0);
            if (MultipartHitScan.findFirstOnPath(level, start, end, 0.3, e -> e == target, empty.missilePaths()) != null)
                throw new AssertionError("unexpected missile hit");
            if (!level.addFreshEntity(target)) throw new AssertionError("salvo spawn");
            var query = ConstructShotBatch.salvo(level);
            if (query == empty || query != ConstructShotBatch.salvo(level)) throw new AssertionError("salvo lifetime");
            if (MultipartHitScan.findFirstOnPath(level, start, end, 0.3, e -> e == target, query.missilePaths()) == null)
                throw new AssertionError("same tick missile missed");
            near(1, query.beamHits(area, center, e -> e == target, area::intersects).size(), "same tick beam");
            near(0, query.beamHits(area, center, e -> false, area::intersects).size(), "different owner");
            near(1, query.blastHits(area, center, e -> e == target, area::intersects).size(), "same tick blast");
            target.setPos(center.add(3, 0, 0));
            near(0, query.beamHits(area, center, e -> e == target, area::intersects).size(), "moved out");
            target.setPos(center);
            target.discard();
            near(0, query.blastHits(area, center, e -> e == target, area::intersects).size(), "removed target");
            for (int n = 0; n < 6; n++) {
                if (ConstructShotBatch.fullInterceptionEffect(level, center) != (n < 3))
                    throw new AssertionError("unexpected interception density");
            }
            if (!ConstructShotBatch.fullInterceptionEffect(level, center.add(-4, 0, 0)))
                throw new AssertionError("unrelated impact was thinned");
        } finally {
            target.discard();
        }
        test.runAfterDelay(1, () -> {
            if (!ConstructShotBatch.fullInterceptionEffect(level, center)) throw new AssertionError("stale FX count");
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "formation_density")
    public static void denseNeighborsRetainSparseFlanks(GameTestHelper test) {
        var level = test.getLevel();
        checkDensity(level, 128);
        checkDensity(level, 257);
        test.succeed();
    }

    private static void checkDensity(net.minecraft.server.level.ServerLevel level, int perSide) {
        var config = new BoidConfig(2.0, 3.0, 0.06, 8.0, 0.015, 5.0, 0.02);
        var self = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        self.setPos(0, 1, 0);
        var allies = new java.util.ArrayList<net.minecraft.world.entity.LivingEntity>();
        allies.add(self);
        for (int j = 0; j < 2 * perSide; j++) {
            var other = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
            other.setPos(j < perSide ? -1 : 1, 1, 0);
            other.setDeltaMovement(j < perSide ? 0.1 : -0.1, 0, 0);
            allies.add(other);
        }
        var flank = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        flank.setPos(0, 1, 5);
        flank.setDeltaMovement(0, 0.5, 0);
        allies.add(flank);
        for (int tick = 0; tick < 8; tick++) {
            var neighbors = BoidHelper.Neighbors.prepare(allies, tick);
            Vec3 expected = BoidHelper.calculateBoidForce(self, allies, config);
            Vec3 actual = BoidHelper.calculateBoidForce(self, neighbors, config);
            if (expected.distanceToSqr(actual) > 1.0E-16 || actual.z <= 0 || actual.y <= 0) {
                throw new AssertionError("Dense cell weighting lost isolated neighbor");
            }
            flank.setDeltaMovement(0, tick + 1, 0);
        }
    }

    @GameTest(template = "verify_empty", batch = "shot_owner_grids")
    public static void separateFriendlyCandidates(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var a = ModEntities.SWARM_CONSTRUCT.get().create(level);
        var b = ModEntities.SWARM_CONSTRUCT.get().create(level);
        Vec3 center = test.absoluteVec(new Vec3(3, 2, 3));
        a.setOwnerUUID(first);
        b.setOwnerUUID(second);
        a.setPos(center.add(0, 0, -0.6));
        b.setPos(center.add(0, 0, 0.6));
        var group = ConstructGroupCache.getInstance();
        var ctor = MultipartHitScan.PathCandidates.class.getDeclaredConstructor(
                net.minecraft.world.level.Level.class, UUID.class);
        ctor.setAccessible(true);
        try {
            if (!level.addFreshEntity(a) || !level.addFreshEntity(b)) throw new AssertionError("Grid setup");
            AABB area = new AABB(center, center).inflate(1.8);
            for (UUID owner : List.of(first, second)) {
                var ally = owner.equals(first) ? a : b;
                var other = ally == a ? b : a;
                var grid = ctor.newInstance(level, owner);
                var hit = MultipartHitScan.findFirstOnPath(level, center.add(0, 0, -1.4), center.add(0, 0, 1.4),
                        0.3, e -> e == a || e == b, grid);
                if (hit == null || hit.target() != other) throw new AssertionError("Owner-specific path");
                var wave = grid.collectWave(area, center, e -> e == a || e == b, box -> true);
                if (wave.size() != 1 || wave.get(0).target() != other) throw new AssertionError("Wave grid");
                var arc = group.swarmAttacks(owner, level).candidates(area);
                if (arc.contains(ally) || !arc.contains(other)) throw new AssertionError("Swarm owner isolation");
            }
            var unowned = new MultipartHitScan.PathCandidates(level);
            near(2, unowned.collectWave(area, center, e -> e == a || e == b, box -> true).size(), "Unowned");
            var narrow = new AABB(center, center).inflate(0.1);
            near(0, unowned.collectWave(narrow, center, e -> e == a || e == b, box -> true).size(), "Narrow phase");
        } finally {
            a.discard();
            b.discard();
            group.clearPlayerCache(first);
            group.clearPlayerCache(second);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "construct_rates")
    public static void swarmOrbitStaysInReach(GameTestHelper test) throws ReflectiveOperationException {
        var limit = SwarmFlight.class.getDeclaredMethod("limitAttackOrbit", Vec3.class, Vec3.class,
                Vec3.class, double.class, double.class, double.class);
        limit.setAccessible(true);
        Vec3 tangent = new Vec3(0.0, 0.0, 0.1);
        for (double height : new double[]{0.3, 2, 8}) {
            Vec3 center = new Vec3(0, height * 0.7, 0);
            Vec3 inside = center.add(1, 0, 0);
            if (limit.invoke(null, inside, tangent, Vec3.ZERO, height, 3.0, 0.3) != tangent) {
                throw new AssertionError("Unchanged inner orbit");
            }
            for (double x : new double[]{2.99, 3, 7}) {
                Vec3 pos = center.add(x, 0, 0);
                Vec3 v = (Vec3) limit.invoke(null, pos, new Vec3(0.4, 0.1, 0.3), Vec3.ZERO, height, 3.0, 0.3);
                double range = pos.add(v).distanceTo(center);
                if (v.length() > 1.500001 || (x <= 3 ? range > 3 : range >= x)) {
                    throw new AssertionError("Orbit crosses attack range or fails to recover");
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "rapid_formation", timeoutTicks = 180)
    public static void rapidFormation(GameTestHelper test) {
        var world = test.getLevel();
        var pilot = new FakePlayer(world, new GameProfile(UUID.randomUUID(), "relay-owner"));
        pilot.setPos(test.absoluteVec(new Vec3(3, 2, 1)));
        pilot.setYRot(0);
        world.addNewPlayer(pilot);
        var target = test.spawn(EntityType.HUSK, 3, 2, 6);
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setInvulnerable(true);
        var manager = ConstructManager.getInstance();
        class Member extends DroneConstructEntity {
            int shots;
            Member() {
                super(ModEntities.DRONE_CONSTRUCT.get(), world);
                setOwnerUUID(pilot.getUUID());
                setArrayType(DroneArrayType.Types.FORMATION);
                setPos(pilot.position());
                setAttackSpeedMultiplier(100);
                manager.registerConstructEntity(pilot.getUUID(), DroneConstructTypes.DRONE, this);
            }
            @Override public void triggerAttackAnimation() { shots++; }
        }
        var units = List.of(new Member(), new Member(), new Member(), new Member(), new Member(), new Member());
        int delay = Config.FORMATION_ATTACK_PASS_DELAY.get();
        // 两翼各三台。模拟两种更新顺序，翼根每刻射击时翼尖也必须按相同频率跟进。
        int length = delay * 2 + 5;
        for (int n = 0; n < length; n++) {
            int tick = n;
            test.runAfterDelay(n + 1, () -> {
                for (int k = 0; k < units.size(); k++) {
                    var drone = units.get((tick & 1) == 0 ? k : units.size() - 1 - k);
                    drone.setAttackCooldown(0);
                    drone.tick();
                }
                if (tick + 1 == length) {
                    try {
                        for (var drone : units) {
                            near(length - delay * drone.getWingIndex(), drone.shots,
                                    "Formation slot " + drone.getDroneIndex());
                        }
                    } finally {
                        for (var drone : units) manager.unregisterConstructEntity(pilot.getUUID(),
                                DroneConstructTypes.DRONE, drone.getUUID());
                        ConstructGroupCache.getInstance().clearPlayerCache(pilot.getUUID());
                        pilot.discard();
                    }
                    test.succeed();
                }
            });
        }
    }

    @GameTest(template = "verify_empty", batch = "construct_rates")
    public static void sharedAttackRates(GameTestHelper test) {
        var level = test.getLevel();
        var turret = ModEntities.TURRET_CONSTRUCT.get().create(level);
        var wingman = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        for (var unit : List.<AbstractConstructEntity>of(turret, wingman,
                ModEntities.DRONE_CONSTRUCT.get().create(level), ModEntities.SWARM_CONSTRUCT.get().create(level))) {
            unit.setAttackSpeedMultiplier(2);
            unit.setLowHpAttackSpeedMultiplier(1.25);
            var normal = unit.attackRate(1, 2, 1);
            near(4, normal.cooldownTicks(), "Ordinary cooldown");
            near(1, normal.overflowDamageMultiplier(), "Ordinary damage");
            unit.setAttackSpeedMultiplier(32);
            var rapid = unit.attackRate(1, 2, 1);
            near(1, rapid.cooldownTicks(), "One volley per tick");
            near(12, rapid.scaleDamage(3), "Low HP and mode speed count once");
        }
        var cannon = turret.attackRate(1, 2, 2);
        near(2, cannon.effectiveShotsPerTick(), "Twin cannon cap");
        near(2, cannon.overflowDamageMultiplier(), "Twin cannon overflow");
        var weapon = wingman.attackRate(1, 2, 0.5);
        near(2, weapon.cooldownTicks(), "Interceptor weapon cooldown");
        near(8, weapon.overflowDamageMultiplier(), "Interceptor weapon overflow");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "construct_rates", timeoutTicks = 120)
    public static void shellDamageSurvivesReload(GameTestHelper test) {
        var level = test.getLevel();
        var wingman = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        var shell = new ExplosiveProjectile(level, wingman, 2, 3);
        near(6, shell.getDamage(), "Direct damage at launch");
        var saved = new CompoundTag();
        shell.addAdditionalSaveData(saved);
        wingman.setAttackSpeedMultiplier(100);
        var reloaded = ModEntities.EXPLOSIVE_PROJECTILE.get().create(level);
        reloaded.readAdditionalSaveData(saved);
        near(6, reloaded.getDamage(), "No second multiplication on load");

        saved.remove("overflowDamageMultiplier");
        saved.putFloat("damage", 2);
        var legacy = ModEntities.EXPLOSIVE_PROJECTILE.get().create(level);
        legacy.readAdditionalSaveData(saved);
        near(2, legacy.getDamage(), "Legacy direct damage");

        var boostedTarget = test.spawn(EntityType.CREEPER, 1, 1, 2);
        var legacyTarget = test.spawn(EntityType.CREEPER, 5, 1, 2);
        boostedTarget.setNoAi(true);
        legacyTarget.setNoAi(true);
        for (var shot : List.of(reloaded, legacy)) {
            shot.setOwner(wingman);
            shot.setPos((shot == reloaded ? boostedTarget : legacyTarget).getBoundingBox().getCenter());
            shot.setDeltaMovement(0, 0, 1);
            shot.finishFlight();
        }
        double wave = Config.getWingmanExplosionDamage();
        test.runAfterDelay(Config.SECONDARY_DAMAGE_MERGE_WINDOW_TICKS.get() + 2, () -> {
            near(3 * wave, boostedTarget.getMaxHealth() - boostedTarget.getHealth(), "Saved wave multiplier");
            near(wave, legacyTarget.getMaxHealth() - legacyTarget.getHealth(), "Legacy wave multiplier");
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "construct_rates")
    public static void independentWeapons(GameTestHelper test) {
        var level = test.getLevel();
        var owner = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "wing-rate"));
        var wing = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        wing.setOwnerUUID(owner.getUUID());
        wing.setAttackSpeedMultiplier(10);
        wing.setWeaponAttackSpeedMultiplier(8);
        var bow = new BowWeaponMode();
        var ranged = bow.rate(wing, new ItemStack(Items.BOW), owner);
        near(2, ranged.cooldownTicks(), "Bow cap");
        near(2, ranged.overflowDamageMultiplier(), "Bow speed");
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        target.setNoAi(true);
        wing.setPos(target.position().add(1, 0, 0));
        wing.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(1);
        var melee = new MeleeWeaponMode();
        var stick = new ItemStack(Items.STICK);
        near(6.4, melee.rate(wing, stick, owner).overflowDamageMultiplier(), "Melee speed");
        float health = target.getHealth();
        near(2, melee.attackWithCooldown(wing, target, stick, owner), "Melee cap");
        near(6.4, health - target.getHealth(), "Melee applies overflow once");
        near(1, wing.getAttributeValue(Attributes.ATTACK_DAMAGE), "Weapon hit leaves other shots untouched");
        near(1, wing.attackRate(1, 1, 1).overflowDamageMultiplier(), "Shell excludes weapon speed");

        var drone = ModEntities.DRONE_CONSTRUCT.get().create(level);
        drone.setOwnerUUID(owner.getUUID());
        drone.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(1);
        drone.setAttackSpeedMultiplier(40 * drone.getBaseAttackInterval());
        near(3, drone.arrayAttackDamage(DroneArrayParams.SET_PURSUIT, true), "Pursuit speed");
        near(1, drone.getAttackCooldown(), "Pursuit volley cap");
        drone.setAttackCooldown(7);
        near(3.2, drone.arrayAttackDamage(DroneArrayParams.SET_FORMATION, false), "Formation damage");
        near(7, drone.getAttackCooldown(), "Relay does not rewrite local cooldown");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "construct_rates")
    public static void swarmFrameLifetime(GameTestHelper test) {
        var level = test.getLevel();
        var owner = UUID.randomUUID();
        var other = UUID.randomUUID();
        var cache = ConstructGroupCache.getInstance();
        var target = test.spawn(EntityType.CREEPER, 2, 1, 3);
        target.setNoAi(true);
        var frame = cache.swarmAttacks(owner, level);
        var box = target.getBoundingBox().inflate(2);
        var candidates = frame.candidates(box);
        if (!candidates.contains(target) || candidates != frame.candidates(box.move(1, 0, 0))
                || frame.candidates(box.move(32, 0, 0)).contains(target)) {
            throw new IllegalStateException("Incorrect swarm candidate coverage");
        }
        var p = target.position();
        if (!frame.playArcSound(p) || !frame.playArcSound(p) || !frame.playArcSound(p)
                || frame.playArcSound(p) || !frame.playArcSound(p.add(12, 0, 0))
                || !frame.playRepairSound() || frame.playRepairSound()
                || !cache.swarmAttacks(other, level).playArcSound(p)) {
            throw new IllegalStateException("Swarm audio limits must be local to the owner and position");
        }
        test.runAfterDelay(1, () -> {
            var next = cache.swarmAttacks(owner, level);
            if (next == frame || !next.playRepairSound() || !next.playArcSound(p)) {
                throw new IllegalStateException("Swarm frame outlived its tick");
            }
            cache.clearPlayerCache(owner);
            cache.clearPlayerCache(other);
            test.succeed();
        });
    }

    // 固定目标和朝向，隔离飞行与随机初始冷却。仍走实际电弧范围、敌我判定、合并与受伤事件。
    private static void arc(SwarmConstructEntity swarm, LivingEntity owner, LivingEntity target, double modeSpeed) {
        try {
            var attack = SwarmConstructEntity.class.getDeclaredMethod("executeArcAttack",
                    LivingEntity.class, LivingEntity.class, double.class, double.class);
            attack.setAccessible(true);
            attack.invoke(swarm, owner, target, 3.0, modeSpeed);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to fire swarm arc", e);
        }
    }

    @GameTest(template = "verify_empty", batch = "construct_rates", timeoutTicks = 120)
    public static void sameTickSwarmArcs(GameTestHelper test) {
        var level = test.getLevel();
        var owner = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "swarm-rate"));
        var target = test.spawn(EntityType.CREEPER, 2, 1, 3);
        var firstOnly = test.spawn(EntityType.CREEPER, 1, 1, 3);
        var secondOnly = test.spawn(EntityType.CREEPER, 3, 1, 3);
        var edge = test.spawn(EntityType.CREEPER, 5, 1, 3);
        var neutral = test.spawn(EntityType.COW, 2, 1, 2);
        for (var mob : List.of(target, firstOnly, secondOnly, edge, neutral)) mob.setNoAi(true);

        var first = ModEntities.SWARM_CONSTRUCT.get().create(level);
        var second = ModEntities.SWARM_CONSTRUCT.get().create(level);
        Vec3 start = target.position().add(0, target.getEyeHeight() * 0.5, -1);
        for (var bee : List.of(first, second)) {
            bee.setOwnerUUID(owner.getUUID());
            bee.setPos(start.add(bee == first ? -0.3 : 0.3, 0, 0));
            bee.setYRot(0);
            bee.setXRot(0);
            bee.setAttackCooldown(0);
            bee.setAttackSpeedMultiplier(40.0 * bee.getBaseAttackInterval());
            bee.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(1);
        }

        var protection = new CompoundTag();
        protection.putUUID("owner", owner.getUUID());
        secondOnly.getPersistentData().put("gytrinket.shield_transfer", protection);
        try {
            arc(first, owner, target, 1);
            near(1, first.getAttackCooldown(), "First swarm cooldown");
            arc(first, owner, target, 1);
            // 关闭合并时，首击的易伤即时生效。隔离易伤以便两种配置使用同一断言。
            VulnerabilityManager.clearAllVulnerabilities(target);
            secondOnly.getPersistentData().remove("gytrinket.shield_transfer");
            firstOnly.getPersistentData().put("gytrinket.shield_transfer", protection);
            arc(second, owner, target, 2);
            near(1, second.getAttackCooldown(), "Broken shield cooldown");
        } finally {
            firstOnly.getPersistentData().remove("gytrinket.shield_transfer");
            secondOnly.getPersistentData().remove("gytrinket.shield_transfer");
            ConstructGroupCache.getInstance().clearPlayerCache(owner.getUUID());
        }

        test.runAfterDelay(Config.SECONDARY_DAMAGE_MERGE_WINDOW_TICKS.get() + 2, () -> {
            near(6, target.getMaxHealth() - target.getHealth(), "Two arcs, no cooldown replay");
            near(2, firstOnly.getMaxHealth() - firstOnly.getHealth(), "Newly protected target");
            near(4, secondOnly.getMaxHealth() - secondOnly.getHealth(), "Protection removed this tick");
            near(4, edge.getMaxHealth() - edge.getHealth(), "Each arc checks its own origin");
            near(0, neutral.getMaxHealth() - neutral.getHealth(), "Neutral target");
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "drone_reload")
    public static void defenseDroneRestoresCollision(GameTestHelper test) {
        var level = test.getLevel();
        var original = ModEntities.DRONE_CONSTRUCT.get().create(level);
        original.addEffectTag(DroneConstructEntity.DroneEffectTag.DEFENSE);
        CompoundTag data = new CompoundTag();
        original.addAdditionalSaveData(data);
        var copy = ModEntities.DRONE_CONSTRUCT.get().create(level);
        copy.readAdditionalSaveData(data);
        if (copy.noPhysics || !copy.isDefenseDrone()) throw new AssertionError("Defense collision lost on reload");
        copy.removeEffectTag(DroneConstructEntity.DroneEffectTag.DEFENSE);
        if (!copy.noPhysics || copy.isDefenseDrone()) throw new AssertionError("Normal drone still collides");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "muzzle_scan")
    public static void muzzleCacheIsScopedAndSeesNewTargets(GameTestHelper test) {
        var level = test.getLevel();
        var turret = ModEntities.TURRET_CONSTRUCT.get().create(level);
        var orphan = new DroneBullet(level, turret, 1);
        if (ConstructShotBatch.muzzleCandidates(level, orphan) != null) throw new AssertionError("Ownerless cache");
        turret.setOwnerUUID(UUID.randomUUID());
        var shot = new DroneBullet(level, turret, 1);
        var first = ConstructShotBatch.muzzleCandidates(level, shot);
        if (first == null || first != ConstructShotBatch.muzzleCandidates(level, new DroneBullet(level, turret, 1))) {
            throw new AssertionError("Same gun did not reuse its muzzle scan");
        }
        turret.setOwnerUUID(UUID.randomUUID());
        if (first == ConstructShotBatch.muzzleCandidates(level, new DroneBullet(level, turret, 1))) {
            throw new AssertionError("Different owners shared a muzzle scan");
        }
        Vec3 start = test.absoluteVec(new Vec3(1.5, 2.5, 1.5));
        Vec3 end = start.add(1.0, 0, 0);
        var target = EntityType.CREEPER.create(level);
        target.setNoAi(true);
        target.setPos(end);
        if (MultipartHitScan.findFirstOnPath(level, start, end, 0.3, e -> e == target, first) != null) {
            throw new AssertionError("Hit before spawn");
        }
        if (!level.addFreshEntity(target)) throw new AssertionError("Test spawn failed");
        try {
            var updated = ConstructShotBatch.muzzleCandidates(level, shot);
            if (MultipartHitScan.findFirstOnPath(level, start, end, 0.3, e -> e == target, updated) == null) {
                throw new AssertionError("New close target missed by muzzle scan");
            }
        } finally {
            target.discard();
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "missile_resume")
    public static void reloadRestoresOnlyUnfiredPairs(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var gun = ModEntities.TURRET_CONSTRUCT.get().create(level);
        Vec3 pos = test.absoluteVec(new Vec3(2, 2, 2));
        gun.setPos(pos);
        gun.setOwnerUUID(UUID.randomUUID());
        gun.setVariantFlags(TurretConstructEntity.VARIANT_WAR_MACHINE);
        var saved = new CompoundTag();
        gun.addAdditionalSaveData(saved);
        saved.putInt("reloadTotalTicks", 6);
        saved.putInt("reloadTicksRemaining", 6);
        saved.putInt("volleyPairs", 15);
        saved.putInt("volleyFired", 0);
        saved.putFloat("volleyDamage", 1.5F);
        saved.putDouble("volleyRadius", 2.2);
        saved.putDouble("volleyScale", 1.25);
        gun.readAdditionalSaveData(saved);
        var launch = TurretConstructEntity.class.getDeclaredMethod("tickWarMachineReloadMissiles",
                Vec3.class, LivingEntity.class);
        launch.setAccessible(true);
        var remaining = TurretConstructEntity.class.getDeclaredField("reloadTicksRemaining");
        remaining.setAccessible(true);
        var box = gun.getBoundingBox().inflate(8);
        try {
            for (int j = 0; j < 6; j++) {
                launch.invoke(gun, pos, null);
                remaining.setInt(gun, 5 - j);
                if (j == 1) {
                    var midway = new CompoundTag();
                    gun.addAdditionalSaveData(midway);
                    near(3, midway.getInt("volleyFired"), "Six missiles before unload");
                    near(1.25, midway.getDouble("volleyScale"), "Burst snapshot survived");
                    gun = ModEntities.TURRET_CONSTRUCT.get().create(level);
                    gun.setPos(pos);
                    gun.readAdditionalSaveData(midway);
                }
            }
            near(30, level.getEntitiesOfClass(TurretMissileEntity.class, box).size(), "Exactly fifteen pairs after resume");
            saved.remove("volleyFired");
            gun.readAdditionalSaveData(saved);
            launch.invoke(gun, pos, null);
            near(30, level.getEntitiesOfClass(TurretMissileEntity.class, box).size(), "Legacy saves cannot replay a volley");
        } finally {
            for (var missile : level.getEntitiesOfClass(TurretMissileEntity.class, box)) missile.discard();
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "turret_contacts")
    public static void missileCachesKeepEnemiesAndRealContacts(GameTestHelper test) {
        var level = test.getLevel();
        var gun = ModEntities.TURRET_CONSTRUCT.get().create(level);
        var other = ModEntities.TURRET_CONSTRUCT.get().create(level);
        var here = test.absoluteVec(new Vec3(3, 2, 3));
        gun.setPos(here);
        other.setPos(here);
        var ally = UUID.randomUUID();
        gun.setOwnerUUID(ally);
        other.setOwnerUUID(ally);
        var box = gun.getBoundingBox().inflate(1);
        var foreign = UUID.randomUUID();
        var missiles = new java.util.ArrayList<TurretMissileEntity>();
        if (!level.addFreshEntity(other)) throw new AssertionError("Second turret was not spawned");
        try {
            for (int j = 0; j < 32; j++) {
                var missile = ModEntities.TURRET_MISSILE.get().create(level);
                missile.setPos(here);
                if (!level.addFreshEntity(missile)) throw new AssertionError("Missile was not spawned");
                missiles.add(missile);
            }
            var query = ConstructShotBatch.salvo(level);
            near(0, query.missileBlasts(ally).find(box, here, e -> e == other, box::intersects).size(), "Same owner blast");
            near(1, query.missileBlasts(foreign).find(box, here, e -> e == other, box::intersects).size(), "Enemy blast");
            var to = here.add(0, 0.5, 0);
            if (MultipartHitScan.findFirstOnPath(level, here, to, 0.3, e -> e == other, query.missilePaths(ally)) != null
                    || MultipartHitScan.findFirstOnPath(level, here, to, 0.3, e -> e == other, query.missilePaths(foreign)) == null)
                throw new AssertionError("Missile paths crossed owners");
            near(1, ConstructShotBatch.turretContacts(level, gun, box, e -> e == other || missiles.contains(e)).size(),
                    "Visible turret without its missiles");
            other.setPos(here.add(4, 0, 0));
            near(0, ConstructShotBatch.turretContacts(level, gun, box, e -> e == other).size(), "Moved out of contact");
            var cart = EntityType.MINECART.create(level);
            cart.setPos(here);
            if (!level.addFreshEntity(cart)) throw new AssertionError("Minecart was not spawned");
            try {
                near(1, ConstructShotBatch.turretContacts(level, gun, box, e -> e == cart).size(), "New vehicle");
                near(32, level.getEntities(gun, box, missiles::contains).size(), "Unrelated queries retain all missiles");
            } finally {
                cart.discard();
            }
        } finally {
            for (var missile : missiles) missile.discard();
            other.discard();
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "missile_visuals")
    public static void missileVisualsRespectGroups(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var player = ProjectileSplashTests.newPlayer(test);
        var gun = ModEntities.TURRET_CONSTRUCT.get().create(level);
        gun.setOwnerUUID(player.getUUID());
        var target = test.spawn(EntityType.CREEPER, 3, 1, 3);
        target.setNoAi(true);
        var origin = test.absoluteVec(new Vec3(1, 2, 1));
        var launch = TurretMissileEntity.class.getDeclaredMethod("shareLaunchTrail",
                TurretConstructEntity.class, LivingEntity.class, int.class);
        launch.setAccessible(true);
        var first = new TurretMissileEntity(level, gun, target, 1, 2);
        var copy = new TurretMissileEntity(level, gun, target, 1, 2);
        first.setPos(origin);
        copy.setPos(origin);
        first.initLaunchDirection(new Vec3(1, 0, 0));
        copy.initLaunchDirection(new Vec3(1, 0, 0));
        launch.invoke(first, gun, target, 1);
        if (!level.addFreshEntity(first)) throw new AssertionError("Missile was not spawned");
        var extras = new java.util.ArrayList<TurretMissileEntity>();
        try {
            launch.invoke(copy, gun, target, 1);
            if (!level.addFreshEntity(copy) || !first.broadcastToPlayer(player) || copy.broadcastToPlayer(player)
                    || level.getEntity(copy.getId()) != copy) throw new AssertionError("Only the trail should be shared");
            var query = ConstructShotBatch.salvo(level);
            var other = UUID.randomUUID();
            if (query.matchingLaunch(copy, other, target, 1) != null
                    || query.matchingLaunch(copy, player.getUUID(), target, -1) != null
                    || query.matchingLaunch(copy, player.getUUID(), gun, 1) != null)
                throw new AssertionError("Distinct missile groups lost their trails");
            // 同格内不同角度先保留。达到密度门槛后，只允许小角度的近似弹道共享。
            var sparse = new TurretMissileEntity(level, gun, target, 1, 2);
            sparse.setPos(origin);
            sparse.initLaunchDirection(new Vec3(1, 0.06, 0));
            if (query.matchingLaunch(sparse, player.getUUID(), target, 1) != null)
                throw new AssertionError("Sparse launches must keep their own trails");
            extras.add(sparse);
            if (!level.addFreshEntity(sparse)) throw new AssertionError("Sparse launch failed");
            for (int sign : new int[] {-1, 1}) {
                var extra = new TurretMissileEntity(level, gun, target, 1, 2);
                extra.setPos(origin);
                extra.initLaunchDirection(new Vec3(0, 0, sign));
                if (query.matchingLaunch(extra, player.getUUID(), target, 1) != null)
                    throw new AssertionError("Different headings must stay separate");
                extras.add(extra);
                if (!level.addFreshEntity(extra)) throw new AssertionError("Extra launch failed");
            }
            copy.initLaunchDirection(new Vec3(1, -0.06, 0));
            if (query.matchingLaunch(copy, player.getUUID(), target, 1) != first)
                throw new AssertionError("Dense near-parallel launches must share");
            copy.initLaunchDirection(new Vec3(0, 1, 0));
            if (query.matchingLaunch(copy, player.getUUID(), target, 1) != null)
                throw new AssertionError("Diverging missiles must remain visible");
            copy.setPos(origin.add(2.0, 0, 0));
            var split = TurretMissileEntity.class.getDeclaredMethod("checkSharedTrail",
                    net.minecraft.server.level.ServerLevel.class, Vec3.class);
            split.setAccessible(true);
            split.invoke(copy, level, copy.position());
            if (!copy.broadcastToPlayer(player) || level.getEntity(copy.getId()) != copy || copy.isRemoved())
                throw new AssertionError("Split flight must restore tracking without replacing the projectile");
            var fx = query.missileBlasts(player.getUUID());
            if (!fx.showEffect(origin, 2) || fx.showEffect(origin, 2)
                    || !fx.showEffect(origin.add(2, 0, 0), 2) || !fx.showEffect(origin, 4)
                    || !query.missileBlasts(other).showEffect(origin, 2))
                throw new AssertionError("Distinct blast centers, radii and owners must be retained");
        } finally {
            first.discard();
            copy.discard();
            for (var extra : extras) extra.discard();
        }
        test.succeed();
    }
}
