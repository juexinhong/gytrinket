package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretManager;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.items.PortableTurretPackItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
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
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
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

    @GameTest(template = "verify_empty", batch = "combat_lifecycle")
    public static void eternalTurretDropsAggro(GameTestHelper test) {
        var turret = test.spawn(ModEntities.TURRET_CONSTRUCT.get(), 2, 2, 2);
        turret.setPortable(true);
        turret.setEternal(true);
        var ordinary = test.spawn(ModEntities.TURRET_CONSTRUCT.get(), 4, 2, 4);
        ordinary.setPortable(true);
        var husk = test.spawn(EntityType.HUSK, 3, 2, 2);
        var other = test.spawn(EntityType.HUSK, 3, 2, 4);
        var brain = test.spawn(EntityType.PIGLIN, 2, 2, 3).getBrain();
        var combat = TargetingConditions.forCombat().ignoreLineOfSight();
        check(husk.canAttack(turret) && combat.test(husk, turret), "Healthy turret not targetable");
        husk.setTarget(turret);
        other.setTarget(ordinary);
        brain.setMemory(MemoryModuleType.ATTACK_TARGET, turret);
        check(husk.getTarget() == turret && brain.isMemoryValue(MemoryModuleType.ATTACK_TARGET, turret),
                "Mobs failed to lock onto healthy turret");

        turret.hurt(net.minecraft.world.damagesource.DamageSource.mobAttack(husk), 10000);
        check(turret.isWrecked() && turret.isInvulnerable(), "Missing vanilla invulnerability");
        check(husk.getTarget() == null && !brain.hasMemoryValue(MemoryModuleType.ATTACK_TARGET),
                "Mobs retained their wrecked target");
        check(!husk.canAttack(turret) && !combat.test(husk, turret), "Wrecked turret remained a combat target");
        husk.setTarget(turret);
        check(husk.getTarget() == null, "Mob directly reacquired wrecked turret");
        check(other.getTarget() == ordinary && combat.test(other, ordinary), "Unrelated turret lost aggro");

        turret.setHealth(turret.getMaxHealth());
        turret.tick();
        check(!turret.isWrecked() && !turret.isInvulnerable() && combat.test(husk, turret),
                "Full repair did not restore targetability");
        husk.setTarget(turret);
        check(husk.getTarget() == turret, "Mob cannot reacquire repaired turret");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "combat_lifecycle")
    public static void eternalTurretRepairAndReload(GameTestHelper test) throws ReflectiveOperationException {
        // 直接检查锁定对象。若目标恰好位于炮口前方，即使索敌成功，偏航角也可以不变。
        var tracking = TurretConstructEntity.class.getDeclaredField("currentTarget");
        tracking.setAccessible(true);
        var level = test.getLevel();
        var source = net.minecraft.world.damagesource.DamageSource.GENERIC;
        var turret = ModEntities.TURRET_CONSTRUCT.get().create(level);
        turret.setPortable(true);
        turret.setEternal(true);
        turret.setRedstoneEnergy(20);
        test.setBlock(2, 1, 2, Blocks.STONE);
        turret.setPos(test.absoluteVec(new Vec3(2.5, 2, 2.5)));
        turret.setNoAi(true);
        turret.hurt(source, 10000);
        check(turret.isAlive() && turret.isWrecked() && turret.getHealth() == 1, "Lethal hit killed eternal turret");
        check(turret.isInvulnerableTo(source) && !turret.hurt(source, 10000), "Wrecked turret took damage");
        for (int i = 0; i < 7; i++) turret.tick();
        var saved = new CompoundTag();
        turret.addAdditionalSaveData(saved);
        var owner = test.makeMockPlayer();
        owner.setPos(turret.position().add(0, 0, -1));
        var hostile = test.spawn(EntityType.HUSK, 4, 2, 2);
        hostile.setPos(turret.position().add(2, 0, 0));
        var loaded = new TurretConstructEntity(ModEntities.TURRET_CONSTRUCT.get(), level) {
            @Override
            public net.minecraft.world.entity.LivingEntity getOwner() {
                return owner;
            }
        };
        loaded.setPos(turret.position());
        loaded.readAdditionalSaveData(saved);
        loaded.setOwnerUUID(owner.getUUID());
        loaded.setYRot(0);
        loaded.tickCount = 4 + ((-loaded.getId()) & 3); // Make the staggered scan due when ticking manually.
        check(loaded.isEternal() && loaded.isWrecked(), "Reload cleared wrecked state");
        float before = loaded.getHealth();
        for (int i = 0; i < 12; i++) loaded.tick();
        check(loaded.getHealth() == before && loaded.getRedstoneEnergy() == 20, "Repaired early or spent redstone");
        check(tracking.get(loaded) == null && loaded.getYRot() == 0 && loaded.getAimPitch() == 35,
                "Wrecked turret tracked a hostile");
        loaded.tick();
        check(Math.abs(loaded.getHealth() - before - 1 - 0.005 * loaded.getMaxHealth()) < 1e-5,
                "Repair amount or timer changed on reload");
        loaded.setHealth(loaded.getMaxHealth() - 0.25F);
        for (int i = 0; i < 20; i++) loaded.tick();
        check(!loaded.isWrecked() && !loaded.isInvulnerableTo(source) && loaded.getHealth() == loaded.getMaxHealth(),
                "Fully repaired turret stayed wrecked");
        for (int i = 0; i < 4 && tracking.get(loaded) == null; i++) {
            loaded.tickCount++;
            loaded.tick();
        }
        check(tracking.get(loaded) != null, "Repaired turret did not resume tracking at " + loaded.position()
                + ", target " + hostile.position() + ", alive " + hostile.isAlive()
                + ", turret alive " + loaded.isAlive() + ", death time " + loaded.deathTime
                + ", owner " + (loaded.getOwner() == owner && owner.isAlive())
                + ", aim " + loaded.getAimPitch() + ", scan " + ((loaded.tickCount + loaded.getId()) & 3)
                + ", line of sight " + com.gytrinket.shared.combat.TurretLineOfSight.canSee(loaded,
                        loaded.position().add(0, 0.81, 0), hostile.position().add(0, 1, 0)));
        loaded.hurt(source, 10000);
        check(loaded.isWrecked() && loaded.isAlive(), "Eternal protection worked only once");
        var ordinary = ModEntities.TURRET_CONSTRUCT.get().create(level);
        ordinary.setPortable(true);
        ordinary.hurt(source, 10000);
        check(!ordinary.isAlive() && !ordinary.isWrecked(), "Ordinary turret gained death protection");
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "combat_lifecycle")
    public static void eternalTurretPacking(GameTestHelper test) {
        var level = test.getLevel();
        var owner = test.makeMockPlayer();
        var hand = InteractionHand.MAIN_HAND;
        test.setBlock(2, 1, 2, Blocks.STONE);
        var base = test.absolutePos(new BlockPos(2, 1, 2));
        var hit = new BlockHitResult(Vec3.atCenterOf(base), Direction.UP, base, false);
        owner.setPos(Vec3.atCenterOf(base).add(0, 0.5, -2));
        owner.setYRot(0);
        owner.setXRot(20);
        var ordinary = ModEntities.TURRET_CONSTRUCT.get().create(level);
        ordinary.setPortable(true);
        ordinary.setHealth(7.25F);
        ordinary.setRedstoneEnergy(14.5);
        var original = PortableTurretPackItem.createFromTurret(ordinary);
        var id = new ResourceLocation("gytrinket", "eternal_turret");
        var recipe = (ShapelessRecipe) level.getRecipeManager().byKey(id).orElseThrow();
        var menu = net.minecraft.world.inventory.ChestMenu.threeRows(1, owner.getInventory());
        var input = new net.minecraft.world.inventory.CraftingContainer(menu, 2, 2);
        input.setItem(0, new ItemStack(Items.NETHER_STAR));
        input.setItem(3, original);
        check(!recipe.isSpecial() && recipe.getIngredients().size() == 2 && recipe.matches(input, level),
                "Missing shapeless recipe for eternal upgrade");
        var upgraded = recipe.assemble(input);
        check(upgraded.is(ModItems.ETERNAL_TURRET.get()) && PortableTurretPackItem.getStoredHealth(upgraded) == 7.25F
                && PortableTurretPackItem.getStoredMaxHealth(upgraded) == ordinary.getMaxHealth()
                && !PortableTurretPackItem.hasStoredHealth(recipe.getResultItem()), "Incorrect health or shared result");
        owner.setItemInHand(hand, upgraded);
        try {
            ModItems.ETERNAL_TURRET.get().useOn(new UseOnContext(owner, hand, hit));
            var turret = PortableTurretManager.getLivePortableTurrets(owner.getUUID()).get(0);
            check(turret.isEternal() && owner.getItemInHand(hand).is(ModItems.EMPTY_PORTABLE_TURRET_PACK.get()),
                    "Eternal deployment did not return an empty pack");
            check(turret.getHealth() == 7.25F && turret.getRedstoneEnergy() == 14.5, "Upgrade lost health or energy");
            turret.hurt(net.minecraft.world.damagesource.DamageSource.GENERIC, 10000);
            turret.setHealth(0.375F);
            turret.setRedstoneEnergy(18);
            check(turret.isWrecked(), "Turret recovered before full health");
            ModItems.EMPTY_PORTABLE_TURRET_PACK.get().use(level, owner, hand);
            var packed = owner.getItemInHand(hand);
            check(turret.isRemoved() && packed.is(ModItems.ETERNAL_TURRET.get())
                    && PortableTurretPackItem.getStoredHealth(packed) == 0.375F, "Packing lost type or HP");
            ModItems.ETERNAL_TURRET.get().useOn(new UseOnContext(owner, hand, hit));
            var redeployed = PortableTurretManager.getLivePortableTurrets(owner.getUUID()).get(0);
            check(redeployed.isEternal() && !redeployed.isWrecked() && redeployed.getHealth() == 0.375F
                    && redeployed.getRedstoneEnergy() == 18, "Redeployment lost state or retained the wreck");
        } finally {
            for (var turret : PortableTurretManager.getLivePortableTurrets(owner.getUUID())) turret.discard();
        }
        test.succeed();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
