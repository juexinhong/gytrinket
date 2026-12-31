package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMissileEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretVariantManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class CombatLifecycleTests {
    @GameTest(template = "verify_empty", batch = "combat_lifecycle")
    public static void secondaryDamageIsScopedToOwner(GameTestHelper test) {
        var target = test.spawn(EntityType.COW, 2, 1, 2);
        var level = test.getLevel();
        var a = ModEntities.DRONE_CONSTRUCT.get().create(level);
        var b = ModEntities.DRONE_CONSTRUCT.get().create(level);
        var c = ModEntities.DRONE_CONSTRUCT.get().create(level);
        a.setOwnerUUID(UUID.randomUUID());
        b.setOwnerUUID(a.getOwnerUUID());
        c.setOwnerUUID(UUID.randomUUID());
        float[] totals = new float[3];
        int[] calls = new int[3];
        var sources = java.util.List.of(a, b, c);
        for (int i = 0; i < sources.size(); i++) {
            int slot = i;
            SecondaryDamageMerger.accumulate(target, "owner_test", i + 1, sources.get(i), (hit, amount) -> {
                totals[slot] += amount;
                calls[slot]++;
            });
        }
        test.runAfterDelay(Config.SECONDARY_DAMAGE_MERGE_WINDOW_TICKS.get() + 2L, () -> {
            check(calls[0] == 1 && calls[1] == 0 && calls[2] == 1, "Incorrect number of owner batches");
            check(totals[0] == 3 && totals[2] == 3, "Damage credited to another owner");
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "combat_lifecycle")
    public static void transferReloadAndSelfDamage(GameTestHelper test) {
        var turret = ModEntities.TURRET_CONSTRUCT.get().create(test.getLevel());
        UUID owner = UUID.randomUUID();
        turret.setOwnerUUID(owner);
        turret.setVariantFlags(TurretConstructEntity.VARIANT_POINT_DEFENSE);
        var saved = new CompoundTag();
        var list = new ListTag();
        var entry = new CompoundTag();
        entry.putUUID("ownerUUID", owner);
        entry.putUUID("playerUUID", owner);
        entry.putUUID("protectedEntityUUID", turret.getUUID());
        list.add(entry);
        list.add(entry.copy());
        list.add(new CompoundTag());
        saved.put("gytrinket.shield_transfers", list);
        try {
            check(TurretVariantManager.pointDefenseShield(turret).power() == 1, "Unprotected turret gained power");
            ShieldTransferManager.loadTransfersFromNBT(saved);
            ShieldTransferManager.loadTransfersFromNBT(saved);
            check(ShieldTransferManager.getTransferData(owner).size() == 1, "Duplicate transfer");
            var bonus = TurretVariantManager.pointDefenseShield(turret);
            check(Math.abs(bonus.power() - 1.3) < 1e-5 && Math.abs(bonus.radius() - 1.3) < 1e-5,
                    "Point defense did not receive both shield multipliers");
            InvincibilityMarkerManager.addMarker(turret, 10);
            float before = turret.getHealth();
            turret.hurt(ModDamageTypes.getConstructSelfDamageSource(test.getLevel()), 1);
            check(turret.getHealth() < before, "Invincibility marker blocked construct self damage");
        } finally {
            InvincibilityMarkerManager.removeMarker(turret);
            ShieldTransferManager.clearTransferForEntity(turret.getUUID());
        }
        check(!ShieldTransferManager.isEntityProtected(owner, turret.getUUID()), "Stale reverse mapping");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "combat_lifecycle", timeoutTicks = 360)
    public static void submergedTurretKeepsAir(GameTestHelper test) {
        test.setBlock(2, 1, 2, Blocks.STONE);
        for (int y = 2; y <= 5; y++) test.setBlock(2, y, 2, Blocks.WATER);
        var turret = ModEntities.TURRET_CONSTRUCT.get().create(test.getLevel());
        turret.setNoAi(true);
        turret.setPortable(true);
        turret.setRedstoneEnergy(100);
        turret.setPos(test.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 2, 2.5)));
        test.getLevel().addFreshEntity(turret);
        test.runAfterDelay(325, () -> {
            check(!turret.isRemoved() && turret.isUnderWater(), "Turret left water");
            check(turret.getAirSupply() == turret.getMaxAirSupply(), "Turret spent oxygen");
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "combat_lifecycle")
    public static void offlineCommanderAfterReload(GameTestHelper test) {
        var level = test.getLevel();
        var cow = test.spawn(EntityType.COW, 2, 1, 2);
        var turret = ModEntities.TURRET_CONSTRUCT.get().create(level);
        turret.setOwnerUUID(UUID.randomUUID());
        var origin = cow.position().add(0, 0.5, 0);
        var direction = new net.minecraft.world.phys.Vec3(0, 0, 1);
        var missile = new TurretMissileEntity(level, turret, cow, 5, 2);
        var saved = new CompoundTag();
        missile.addAdditionalSaveData(saved);
        var loaded = ModEntities.TURRET_MISSILE.get().create(level);
        loaded.readAdditionalSaveData(saved);
        loaded.setPos(origin);
        loaded.initLaunchDirection(direction);
        loaded.tick();
        check(!loaded.isRemoved(), "Orphaned missile acquired a non-hostile target");

        var bullet = new DroneBullet(level, turret, 2);
        saved = new CompoundTag();
        bullet.addAdditionalSaveData(saved);
        var reloaded = ModEntities.DRONE_BULLET.get().create(level);
        reloaded.readAdditionalSaveData(saved);
        check(!reloaded.tryImmediateSpawnHit(origin, origin.add(direction)), "Orphaned bullet hit a bystander");
        float before = cow.getHealth();
        var shell = new ExplosiveProjectile(level, turret, 2);
        shell.setPos(origin);
        shell.setDeltaMovement(direction);
        shell.finishFlight();
        check(cow.getHealth() == before, "Offline commander lost explosion filtering");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "combat_lifecycle")
    public static void partialAttributeDependencies(GameTestHelper test) {
        UUID owner = UUID.randomUUID();
        var damage = new PlayerAttributesCalculatedEvent(owner, Map.of(), null, Set.of("attack_damage_independent"));
        check(damage.affects("attack_damage_independent") && !damage.affects("combo")
                && !damage.affectsConstructs() && !damage.affectsConstructCount(), "Ghost refreshed unrelated stats");
        var mixed = new PlayerAttributesCalculatedEvent(owner, Map.of(), null,
                Set.of("attack_damage_independent", "construct_basic_non_weapon_count_percent"));
        check(mixed.affectsConstructs() && mixed.affectsConstructCount(), "Mixed update lost count change");
        var full = new PlayerAttributesCalculatedEvent(owner, Map.of());
        check(full.affectsConstructs() && full.affectsConstructCount() && full.affects("combo"), "Incomplete reload");
        test.succeed();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
