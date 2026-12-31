package com.gytrinket.portableturret.test;

import com.gytrinket.portableturret.ConstructDamageTiming;
import com.gytrinket.portableturret.ConstructTickWindow;
import com.gytrinket.portableturret.DamageAttributionWindow;
import com.gytrinket.portableturret.PortableTurret;
import com.gytrinket.portableturret.PortableTurretMod;
import com.gytrinket.portableturret.PortableTurretPackItem;
import com.gytrinket.portableturret.PortableTurretRepairRecipe;
import com.gytrinket.portableturret.TurretBullet;
import com.gytrinket.portableturret.TurretCounterArtilleryManager;
import com.gytrinket.portableturret.TurretLineOfSight;
import com.gytrinket.portableturret.TurretMissileEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Mod(PortableTurretGameTests.MODID)
@GameTestHolder(PortableTurretGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class PortableTurretGameTests {
    static final String MODID = "portable_turret_test";
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;

    @GameTest(template = "empty")
    public static void upgradesSurviveRetrievalRepairAndEntityReload(GameTestHelper test) {
        Player player = test.makeMockPlayer(GameType.SURVIVAL);
        PortableTurret turret = deploy(test, player, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        near(test, turret.getMaxHealth(), 30.0D, "New turret health");
        near(test, turret.getScale(), 1.5D, "Portable turret scale");
        near(test, turret.getAttributeBaseValue(Attributes.FOLLOW_RANGE), 40.0D, "New turret range");
        test.assertTrue(turret.isPickable(), "A deployed turret must be targetable by the interaction ray");

        Player other = test.makeMockPlayer(GameType.SURVIVAL);
        ItemStack unauthorized = new ItemStack(Items.COPPER_BLOCK);
        interact(test, turret, other, unauthorized);
        test.assertTrue(unauthorized.getCount() == 1, "Another player must not consume materials");
        near(test, turret.getMaxHealth(), 30.0D, "Another player must not upgrade the turret");

        var warMachine = PortableTurretMod.TURRET_WAR_MACHINE_MODULE.get();
        var pointDefense = PortableTurretMod.TURRET_POINT_DEFENSE_MODULE.get();
        var counterArtillery = PortableTurretMod.TURRET_COUNTER_ARTILLERY_MODULE.get();
        interact(test, turret, player, new ItemStack(warMachine));
        interact(test, turret, player, new ItemStack(pointDefense));
        near(test, turret.getMaxHealth(), 45.0D, "Point Defense health");
        ItemStack copper = new ItemStack(Items.COPPER_BLOCK, 3);
        interact(test, turret, player, copper);
        interact(test, turret, player, copper);
        test.assertTrue(copper.getCount() == 1, "Each copper upgrade consumes one block");
        near(test, turret.getMaxHealth(), 47.0D, "Copper gives exactly one max health per block");
        interact(test, turret, player, new ItemStack(counterArtillery));
        near(test, turret.getMaxHealth(), 50.0D, "Counter Artillery health bonus");
        var repeatedModule = new ItemStack(warMachine);
        interact(test, turret, player, repeatedModule);
        test.assertTrue(repeatedModule.getCount() == 1, "Repeated modules are kept");

        ItemStack redstone = new ItemStack(Items.REDSTONE_BLOCK, 3);
        interact(test, turret, player, redstone);
        interact(test, turret, player, redstone);
        test.assertTrue(redstone.getCount() == 1, "Each redstone upgrade consumes one block");
        near(test, turret.getAttributeValue(Attributes.ATTACK_DAMAGE), 0.451D, "Redstone raises base damage before the counter bonus");

        ItemStack stars = new ItemStack(Items.NETHER_STAR, 2);
        interact(test, turret, player, stars);
        interact(test, turret, player, stars);
        test.assertTrue(stars.getCount() == 1, "Regeneration costs exactly one Nether Star per turret");
        turret.setHealth(35.0F);
        interact(test, turret, player, new ItemStack(PortableTurretMod.EMPTY_PORTABLE_TURRET_PACK.get()));
        ItemStack packed = player.getItemInHand(HAND).copy();
        test.assertTrue(turret.isRemoved(), "Retrieval removes the deployed entity");
        test.assertTrue(PortableTurretPackItem.isTurretDamaged(packed), "Retrieval preserves damage");

        PortableTurret redeployed = deploy(test, player, packed.copy());
        checkUpgrades(test, redeployed, 35.0D);
        redeployed.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(25.0D);
        CompoundTag saved = redeployed.saveWithoutId(new CompoundTag());
        PortableTurret loaded = new PortableTurret(PortableTurretMod.TURRET.get(), test.getLevel());
        loaded.load(saved);
        checkUpgrades(test, loaded, 35.0D);
        near(test, loaded.getAttributeBaseValue(Attributes.FOLLOW_RANGE), 40.0D, "Turret range from an older save");
        test.assertTrue(player.getUUID().equals(loaded.getOwnerUUID()), "World save preserves ownership");

        CraftingInput repair = CraftingInput.of(2, 1, List.of(packed, new ItemStack(PortableTurretMod.TURRET_PART.get())));
        PortableTurretRepairRecipe recipe = PortableTurretRepairRecipe.INSTANCE;
        test.assertTrue(recipe.matches(repair, test.getLevel()), "Damaged packs can be repaired with a Turret Part");
        ItemStack repaired = recipe.assemble(repair, test.getLevel().registryAccess());
        redeployed.discard();
        PortableTurret repairedTurret = deploy(test, player, repaired);
        checkUpgrades(test, repairedTurret, 50.0D);
        repairedTurret.setHealth(35.0F);
        test.runAtTickTime(21, () -> {
            near(test, repairedTurret.getHealth(), 36.0D, "Nether Star regeneration heals 2% of max health per second");
            test.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void turretIsImmuneToItsOwnersAttacks(GameTestHelper test) {
        Player owner = test.makeMockPlayer(GameType.SURVIVAL);
        Player stranger = test.makeMockPlayer(GameType.SURVIVAL);
        PortableTurret turret = deploy(test, owner, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        var sources = test.getLevel().damageSources();
        float originalHealth = turret.getHealth();
        test.assertTrue(!turret.hurt(sources.playerAttack(owner), 5.0F), "The owner cannot hit their turret in melee");

        Arrow arrow = new Arrow(test.getLevel(), turret.getX(), turret.getY(), turret.getZ(),
                new ItemStack(Items.ARROW), null);
        arrow.setOwner(owner);
        test.assertTrue(!turret.hurt(sources.arrow(arrow, owner), 5.0F), "Owner-fired arrows cannot damage the turret");
        test.assertTrue(!turret.hurt(sources.arrow(arrow, null), 5.0F), "The projectile can supply the owner itself");

        Wolf wolf = test.spawn(EntityType.WOLF, new BlockPos(6, 1, 6));
        wolf.setOwnerUUID(owner.getUUID());
        test.assertTrue(!turret.hurt(sources.mobAttack(wolf), 5.0F), "The owner's wolf cannot damage the turret");

        var ownedExplosion = sources.explosion(null, null);
        DamageAttributionWindow.mark(turret, owner, ownedExplosion);
        try {
            test.assertTrue(!turret.hurt(ownedExplosion, 5.0F), "Owner-attributed simulated explosions are blocked");
        } finally {
            DamageAttributionWindow.unmark(turret);
        }
        near(test, turret.getHealth(), originalHealth, "Blocked hits preserve health");

        test.assertTrue(turret.hurt(sources.playerAttack(stranger), 2.0F), "Another player can damage the turret");
        turret.invulnerableTime = 0;
        Husk enemy = stationaryHusk(test, new BlockPos(7, 1, 6));
        test.assertTrue(turret.hurt(sources.mobAttack(enemy), 2.0F), "Enemy damage still applies");
        turret.invulnerableTime = 0;
        test.assertTrue(turret.hurt(sources.generic(), 2.0F), "Unattributed damage still applies");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void furnaceRepairPreservesInstalledModule(GameTestHelper test) {
        Player player = test.makeMockPlayer(GameType.SURVIVAL);
        PortableTurret turret = deploy(test, player, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        interact(test, turret, player, new ItemStack(PortableTurretMod.TURRET_POINT_DEFENSE_MODULE.get()));
        turret.setHealth(44.5F);
        interact(test, turret, player, new ItemStack(PortableTurretMod.EMPTY_PORTABLE_TURRET_PACK.get()));
        BlockPos furnacePos = new BlockPos(5, 0, 5);
        test.setBlock(furnacePos, Blocks.FURNACE);
        var furnace = (AbstractFurnaceBlockEntity) test.getLevel().getBlockEntity(test.absolutePos(furnacePos));
        furnace.setItem(0, player.getItemInHand(HAND));
        furnace.setItem(1, new ItemStack(Items.CHARCOAL));
        test.succeedWhen(() -> {
            ItemStack repaired = furnace.getItem(2);
            test.assertTrue(repaired.is(PortableTurretMod.PORTABLE_TURRET_PACK.get()), "Furnace should output the repaired pack");
            PortableTurret redeployed = deploy(test, player, repaired.copy());
            near(test, redeployed.getHealth(), 45.0D, "Furnace repairs full health and preserves Point Defense");
        });
    }

    @GameTest(template = "empty")
    public static void counterArtilleryWeakensAndDestroysIncomingProjectiles(GameTestHelper test) {
        Player owner = test.makeMockPlayer(GameType.SURVIVAL);
        PortableTurret turret = deploy(test, owner, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        Vec3 start = turret.position().add(0.0D, 1.0D, 0.0D);
        Vec3 arrowPos = start.add(0.0D, 0.0D, 4.0D);
        Arrow arrow = new Arrow(test.getLevel(), arrowPos.x, arrowPos.y, arrowPos.z, new ItemStack(Items.ARROW), null);
        arrow.setBaseDamage(2.0D);
        arrow.setDeltaMovement(0.0D, 0.0D, -1.0D);
        test.getLevel().addFreshEntity(arrow);
        test.assertTrue(!fireTestBullet(test, turret, start, 0.35F).isRemoved(),
                "An unupgraded turret must not intercept");
        interact(test, turret, owner, new ItemStack(PortableTurretMod.TURRET_COUNTER_ARTILLERY_MODULE.get()));
        test.assertTrue(TurretCounterArtilleryManager.acquirePriorityProjectileTarget(turret, owner, start, 25.0F) == arrow,
                "Counter Artillery prioritizes approaching arrows");

        float bulletDamage = (float) turret.getAttributeValue(Attributes.ATTACK_DAMAGE);
        TurretBullet bullet = fireTestBullet(test, turret, start, bulletDamage);
        test.assertTrue(bullet.isRemoved(), "The first interception consumes the turret bullet");
        near(test, arrow.getBaseDamage(), 2.0D - bulletDamage * 3.0D, "Arrow damage decreases by three times the shot damage");
        test.assertTrue(fireTestBullet(test, turret, start, bulletDamage).isRemoved() && arrow.isRemoved(),
                "Cumulative interception destroys the weakened projectile");

        SmallFireball fireball = new SmallFireball(EntityType.SMALL_FIREBALL, test.getLevel());
        fireball.setPos(arrowPos);
        fireball.setDeltaMovement(0.0D, 0.0D, -1.0D);
        test.getLevel().addFreshEntity(fireball);
        test.assertTrue(fireTestBullet(test, turret, start, bulletDamage).isRemoved(), "The turret should intercept fireballs");
        var pig = test.spawn(EntityType.PIG, new BlockPos(6, 1, 7));
        pig.hurt(test.getLevel().damageSources().fireball(fireball, null), 5.0F);
        near(test, pig.getMaxHealth() - pig.getHealth(), 5.0D - bulletDamage * 3.0D,
                "Non-arrow projectiles deal less damage after interception");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void counterArtilleryIgnoresArrowsEmbeddedInBlocks(GameTestHelper test) {
        Player owner = test.makeMockPlayer(GameType.SURVIVAL);
        PortableTurret turret = deploy(test, owner, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        interact(test, turret, owner, new ItemStack(PortableTurretMod.TURRET_COUNTER_ARTILLERY_MODULE.get()));

        test.setBlock(new BlockPos(2, 2, 5), Blocks.STONE);
        Vec3 start = turret.position().add(0.0D, 1.0D, 0.0D);
        Vec3 arrowPos = start.add(0.0D, 0.0D, 4.0D);
        Arrow arrow = new Arrow(test.getLevel(), arrowPos.x, arrowPos.y, arrowPos.z, new ItemStack(Items.ARROW), null);
        arrow.setDeltaMovement(0.0D, 0.0D, -1.0D);
        test.getLevel().addFreshEntity(arrow);
        test.assertTrue(TurretCounterArtilleryManager.acquirePriorityProjectileTarget(turret, owner, start, 40.0F) == arrow,
                "An approaching arrow is an interception target during flight");

        arrow.tick();
        test.assertTrue(arrow.saveWithoutId(new CompoundTag()).getBoolean("inGround") && !arrow.onGround(),
                "The arrow is embedded even though the generic on-ground flag is clear");
        test.assertTrue(TurretCounterArtilleryManager.acquirePriorityProjectileTarget(turret, owner, start, 40.0F) == null,
                "An embedded arrow is no longer an interception target");
        test.assertTrue(!TurretCounterArtilleryManager.isStillValidPriorityProjectile(arrow, turret, owner, start, 40.0F),
                "A cached arrow target must be dropped on impact");
        float damage = (float) turret.getAttributeValue(Attributes.ATTACK_DAMAGE);
        test.assertTrue(!fireTestBullet(test, turret, start, damage).isRemoved(),
                "Bullets do not intercept embedded arrows on their path");
        near(test, arrow.getBaseDamage(), 2.0D, "The arrow is left intact");
        test.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 75)
    @SuppressWarnings("removal")
    public static void warMachineFiresFifteenPairsAtUpgradedDamage(GameTestHelper test) {
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        owner.setPos(Vec3.atCenterOf(test.absolutePos(new BlockPos(0, 1, 0))));
        PortableTurret turret = deploy(test, owner, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        interact(test, turret, owner, new ItemStack(PortableTurretMod.TURRET_WAR_MACHINE_MODULE.get()));
        interact(test, turret, owner, new ItemStack(Items.REDSTONE_BLOCK, 1));

        Husk target = test.spawn(EntityType.HUSK, new BlockPos(2, 1, 7));
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setPos(turret.getX(), turret.getY() + 41.0D, turret.getZ());
        CompoundTag save = turret.saveWithoutId(new CompoundTag());
        save.putInt("ShotsInBurst", 63);
        turret.load(save);

        test.runAtTickTime(14, () -> {
            test.assertTrue(turret.saveWithoutId(new CompoundTag()).getInt("ShotsInBurst") == 63,
                    "The turret should hold fire beyond 40 blocks");
            target.setPos(turret.getX(), turret.getY() + 39.5D, turret.getZ());
        });

        Set<UUID> missiles = new HashSet<>();
        test.onEachTick(() -> test.getLevel().getEntitiesOfClass(TurretMissileEntity.class, test.getBounds().inflate(20.0D),
                missile -> missile.getOwner() == turret).forEach(missile -> {
                    if (missiles.add(missile.getUUID())) {
                        near(test, missile.saveWithoutId(new CompoundTag()).getFloat("blastDamage"), 0.38D,
                                "Redstone damage carries over to every missile");
                    }
                }));
        test.runAtTickTime(64, () -> {
            test.assertTrue(missiles.size() == 30, "Expected 30 missiles from one reload, found " + missiles.size());
            test.assertTrue(target.getHealth() < target.getMaxHealth(), "Hostile target within 40 blocks should take turret damage");
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "missile_lock")
    @SuppressWarnings("removal")
    public static void missileVolleyRechecksCoverAndReacquiresNearestEnemy(GameTestHelper test) {
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        owner.setPos(Vec3.atCenterOf(test.absolutePos(new BlockPos(0, 1, 0))));
        PortableTurret turret = deploy(test, owner, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        Husk target = stationaryHusk(test, new BlockPos(2, 1, 9));
        Vec3 start = turret.position().add(0, 1, 0);
        for (int i = 0; i < 2; i++) {
            TurretMissileEntity missile = new TurretMissileEntity(test.getLevel(), turret, target, 1.0F, 2.2D);
            missile.setPos(start);
            missile.tick();
            test.assertTrue(target.getUUID().equals(missile.saveWithoutId(new CompoundTag()).getUUID("targetUuid")),
                    "Both missiles retain their visible target");
        }
        for (int z = 3; z <= 8; z++) {
            test.setBlock(new BlockPos(2, 1, z), Blocks.STONE);
            test.setBlock(new BlockPos(2, 2, z), Blocks.STONE);
        }
        test.runAfterDelay(1, () -> {
            TurretMissileEntity missile = new TurretMissileEntity(test.getLevel(), turret, target, 1.0F, 2.2D);
            missile.setPos(start);
            missile.tickCount = 3;
            missile.tick();
            test.assertTrue(!missile.saveWithoutId(new CompoundTag()).hasUUID("targetUuid"),
                    "The previous tick's clear ray must expire behind six blocks");
            stationaryHusk(test, new BlockPos(8, 1, 2));
            Husk nearest = stationaryHusk(test, new BlockPos(5, 1, 2));
            test.spawn(EntityType.COW, new BlockPos(4, 1, 2));
            missile.tickCount = 4;
            missile.tick();
            test.assertTrue(nearest.getUUID().equals(missile.saveWithoutId(new CompoundTag()).getUUID("targetUuid")),
                    "A lost missile picks the nearest visible hostile on its next search tick");
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "attribution")
    @SuppressWarnings("removal")
    public static void onlyLethalTurretHitsAreAttributedToThePlayer(GameTestHelper test) {
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        owner.setPos(Vec3.atCenterOf(test.absolutePos(new BlockPos(0, 1, 0))));
        PortableTurret turret = new PortableTurret(PortableTurretMod.TURRET.get(), test.getLevel());
        CompoundTag turretData = new CompoundTag();
        turretData.putUUID("Owner", owner.getUUID());
        turret.readAdditionalSaveData(turretData);

        var kills = Stats.ENTITY_KILLED.get(EntityType.HUSK);
        int initialKills = owner.getStats().getValue(kills);
        Husk bulletTarget = stationaryHusk(test, new BlockPos(1, 1, 5));
        Vec3 shotOrigin = bulletTarget.position().add(0.0D, 1.0D, -2.0D);
        fireTestBullet(test, turret, shotOrigin, 1.0F);

        test.runAtTickTime(13, () -> {
            test.assertTrue(bulletTarget.getHealth() < bulletTarget.getMaxHealth(), "The nonlethal bullet hits its target");
            test.assertTrue(bulletTarget.getLastDamageSource().getEntity() == turret,
                    "Nonlethal bullets use the turret as the attacking entity");
            test.assertTrue(owner.getStats().getValue(kills) == initialKills, "A nonlethal hit must not count as a kill");
            bulletTarget.setHealth(0.1F);
            fireTestBullet(test, turret, shotOrigin, 1.0F);
        });

        test.runAtTickTime(27, () -> {
            test.assertTrue(bulletTarget.isDeadOrDying() && owner.getStats().getValue(kills) == initialKills + 1,
                    "A lethal bullet counts as exactly one player kill");
            Husk victim = stationaryHusk(test, new BlockPos(5, 1, 6));
            Husk survivor = stationaryHusk(test, new BlockPos(6, 1, 6));
            victim.setHealth(0.1F);
            BlockPos blastFloor = new BlockPos(5, 0, 6);
            test.setBlock(blastFloor, Blocks.STONE);
            TurretMissileEntity missile = new TurretMissileEntity(test.getLevel(), turret, victim, 1.0F, 2.2D);
            missile.setPos(victim.position().add(0.0D, 0.9D, 0.0D));
            missile.tick();

            test.assertTrue(missile.isRemoved() && victim.isDeadOrDying(), "The original simulated explosion hits on impact");
            test.assertTrue(owner.getStats().getValue(kills) == initialKills + 2, "The lethal blast counts as one player kill");
            test.assertTrue(survivor.getHealth() < survivor.getMaxHealth(), "The same blast damages nearby targets");
            var blastSource = survivor.getLastDamageSource();
            test.assertTrue(blastSource != null && blastSource.getEntity() == null && blastSource.getDirectEntity() == null,
                    "Nonlethal simulated explosions use an anonymous damage source");
            test.assertBlockPresent(Blocks.STONE, blastFloor);
            test.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void portableTurretFallsWithoutBeingPushed(GameTestHelper test) {
        Player player = test.makeMockPlayer(GameType.SURVIVAL);
        PortableTurret turret = deploy(test, player, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        BlockPos pedestal = new BlockPos(2, 1, 2);
        test.setBlock(pedestal, Blocks.STONE);
        Vec3 landing = Vec3.atBottomCenterOf(test.absolutePos(pedestal.above()));
        turret.setPos(landing.add(0.0D, 1.5D, 0.0D));
        turret.push(2.0D, 2.0D, 2.0D);
        turret.knockback(2.0D, 1.0D, 1.0D);
        turret.move(MoverType.PISTON, new Vec3(0.5D, 0.0D, 0.5D));
        turret.setDeltaMovement(1.0D, 2.0D, 1.0D);

        test.runAtTickTime(5, () -> test.assertTrue(turret.getY() < landing.y + 1.0D,
                "The deployed turret falls under full gravity"));
        test.runAtTickTime(18, () -> {
            near(test, turret.getX(), landing.x, "Horizontal position after a push");
            near(test, turret.getY(), landing.y, "Landing on the pedestal");
            near(test, turret.getZ(), landing.z, "Horizontal position after a push");
            near(test, turret.getHealth(), turret.getMaxHealth(), "Landing preserves health");
            test.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void lineOfSightAllowsFiveBlockingBlocks(GameTestHelper test) {
        Player player = test.makeMockPlayer(GameType.SURVIVAL);
        PortableTurret turret = deploy(test, player, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        Vec3 start = Vec3.atCenterOf(test.absolutePos(new BlockPos(4, 2, 1)));
        Vec3 end = Vec3.atCenterOf(test.absolutePos(new BlockPos(4, 2, 8)));
        for (int z = 2; z <= 6; z++) {
            test.setBlock(new BlockPos(4, 2, z), Blocks.STONE);
        }
        test.assertTrue(TurretLineOfSight.canSee(turret, start, end), "Five blocking blocks are visible through");
        test.setBlock(new BlockPos(4, 2, 7), Blocks.STONE);
        test.assertTrue(!TurretLineOfSight.canSee(turret, start, end), "Six blocking blocks hide the target");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeting", timeoutTicks = 240)
    @SuppressWarnings("removal")
    public static void arrowMarkLetsOwnerTurretAttackBeyondRangeAndCover(GameTestHelper test) {
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        owner.setPos(Vec3.atCenterOf(test.absolutePos(new BlockPos(0, 1, 2))));
        PortableTurret turret = deploy(test, owner, new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get()));
        test.assertTrue(turret.getOwner() == owner, "The deployed turret can resolve its owner");
        BlockPos pedestal = new BlockPos(2, 2, 2);
        test.setBlock(pedestal, Blocks.STONE);
        turret.setPos(Vec3.atBottomCenterOf(test.absolutePos(pedestal.above())));
        for (int z = 3; z <= 8; z++) {
            test.setBlock(new BlockPos(2, 3, z), Blocks.STONE);
        }
        var target = EntityType.COW.create(test.getLevel());
        target.setNoAi(true);
        target.setNoGravity(true);
        Vec3 targetPos = turret.position().add(0.0D, 0.0D, 43.0D);
        Set<ChunkPos> forcedChunks = new HashSet<>();
        int chunkX = turret.chunkPosition().x;
        int targetChunkZ = new ChunkPos(BlockPos.containing(targetPos)).z;
        for (int chunkZ = turret.chunkPosition().z; chunkZ <= targetChunkZ; chunkZ++) {
            if (test.getLevel().setChunkForced(chunkX, chunkZ, true)) {
                forcedChunks.add(new ChunkPos(chunkX, chunkZ));
            }
        }
        target.setPos(targetPos);
        Runnable cleanup = () -> {
            target.discard();
            forcedChunks.forEach(chunk -> test.getLevel().setChunkForced(chunk.x, chunk.z, false));
        };
        if (!test.getLevel().addFreshEntity(target)) {
            cleanup.run();
            test.fail("The distant target could not spawn");
            return;
        }

        // Forced chunks can expose an entity by UUID before it or the bullets can tick.
        test.onEachTick(new Runnable() {
            private long markedAt = -1;

            @Override
            public void run() {
                long tick = test.getTick();
                if (tick < 12) return;
                if (markedAt < 0 && !pathReady() && tick < 170) return;
                if (markedAt >= 0 && tick < markedAt + 63) return;
                boolean waitingForHit = false;
                try {
                    if (markedAt < 0) {
                        test.assertTrue(pathReady(), "The entire bullet path must tick before marking");
                        mark();
                        markedAt = tick;
                        waitingForHit = true;
                        return;
                    }
                    test.assertTrue(turret.saveWithoutId(new CompoundTag()).getInt("ShotsInBurst") > 0,
                            "The turret fires on the neutral marked target beyond both normal targeting limits");
                    test.assertTrue(target.getHealth() < target.getMaxHealth() - 1.0F,
                            "The turret's bullets reach the marked target");
                    test.succeed();
                } finally {
                    if (!waitingForHit) cleanup.run();
                }
            }

            private boolean pathReady() {
                if (target.tickCount == 0) return false;
                for (int z = turret.chunkPosition().z; z <= targetChunkZ; z++) {
                    if (!test.getLevel().isPositionEntityTicking(new BlockPos(chunkX << 4, target.getBlockY(), z << 4))) return false;
                }
                return true;
            }

            private void mark() {
                test.assertTrue(test.getLevel().getEntity(target.getUUID()) == target, "The target remains accessible across chunks");
                near(test, target.getHealth(), target.getMaxHealth(), "Before marking");
                test.assertTrue(turret.saveWithoutId(new CompoundTag()).getInt("ShotsInBurst") == 0,
                        "The turret does not fire on the unmarked target");
                Arrow arrow = new Arrow(test.getLevel(), owner.getX(), owner.getY(), owner.getZ(), new ItemStack(Items.ARROW), null);
                arrow.setOwner(owner);
                test.assertTrue(target.hurt(test.getLevel().damageSources().arrow(arrow, owner), 1.0F), "The owner's arrow marks its victim");
            }
        });
    }

    private static Husk stationaryHusk(GameTestHelper test, BlockPos pos) {
        Husk husk = test.spawn(EntityType.HUSK, pos);
        husk.setNoAi(true);
        husk.setNoGravity(true);
        return husk;
    }

    private static PortableTurret deploy(GameTestHelper test, Player player, ItemStack pack) {
        BlockPos pedestal = new BlockPos(2, 0, 2);
        test.setBlock(pedestal, Blocks.STONE);
        BlockPos block = test.absolutePos(pedestal);
        player.setItemInHand(HAND, pack);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(block).add(0.0D, 0.5D, 0.0D), Direction.UP, block, false);
        test.assertTrue(pack.getItem().useOn(new UseOnContext(player, HAND, hit)).consumesAction(), "The pack should deploy");
        test.assertTrue(player.getItemInHand(HAND).is(PortableTurretMod.EMPTY_PORTABLE_TURRET_PACK.get()),
                "Deployment replaces the filled pack with an empty pack");
        return test.getLevel().getEntitiesOfClass(PortableTurret.class, test.getBounds()).getFirst();
    }

    private static void interact(GameTestHelper test, PortableTurret turret, Player player, ItemStack stack) {
        player.setItemInHand(HAND, stack);
        test.assertTrue(turret.interact(player, HAND).consumesAction(), "Turret should handle " + stack.getItem());
    }

    private static void checkUpgrades(GameTestHelper test, PortableTurret turret, double health) {
        CompoundTag upgrades = turret.saveWithoutId(new CompoundTag()).getCompound("Upgrades");
        test.assertTrue(upgrades.getInt("Modules") == 7, "All three modules persist together");
        near(test, turret.getHealth(), health, "Persisted health");
        near(test, turret.getMaxHealth(), 50.0D, "Persisted maximum health");
        near(test, turret.getAttributeValue(Attributes.ATTACK_DAMAGE), 0.451D, "Persisted damage");
        test.assertTrue(upgrades.getBoolean("Regeneration"), "Permanent regeneration persists");
    }

    private static TurretBullet fireTestBullet(GameTestHelper test, PortableTurret turret, Vec3 start, float damage) {
        TurretBullet bullet = new TurretBullet(PortableTurretMod.BULLET.get(), test.getLevel());
        CompoundTag bulletSave = new CompoundTag();
        bulletSave.putFloat("Damage", damage);
        bullet.readAdditionalSaveData(bulletSave);
        bullet.setOwner(turret);
        bullet.setPos(start);
        bullet.setDeltaMovement(0.0D, 0.0D, 5.0D);
        bullet.tick();
        return bullet;
    }

    private static void near(GameTestHelper test, double actual, double expected, String description) {
        test.assertTrue(Math.abs(actual - expected) < 0.001D, description + " expected " + expected + " but was " + actual);
    }

    @GameTest(template = "empty", batch = "turret_compensation")
    @SuppressWarnings("removal")
    public static void missileDamageSurvivesAnonymousAttribution(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        var turret = new PortableTurret(PortableTurretMod.TURRET.get(), level);
        var data = new CompoundTag();
        data.putUUID("Owner", owner.getUUID());
        turret.readAdditionalSaveData(data);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        var field = ConstructDamageTiming.class.getDeclaredField("WINDOW");
        field.setAccessible(true);
        var window = (ConstructTickWindow) field.get(null);
        window.reset();
        try {
            for (int i = 0; i < 20; i++) window.sample(100_000_000L);
            var missile = new TurretMissileEntity(level, turret, target, 2, 2);
            missile.setPos(target.position().add(0, 0.9, 0));
            missile.tick();
            test.assertTrue(missile.isRemoved(), "Missile should hit");
            near(test, target.getMaxHealth() - target.getHealth(), 4, "Missile at 10 TPS");
            target.invulnerableTime = 0;
            target.hurt(level.damageSources().playerAttack(owner), 2);
            near(test, target.getMaxHealth() - target.getHealth(), 6, "Ordinary player attack");
        } finally {
            window.reset();
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "turret_weighted_compensation")
    public static void bulletsKeepHitTiming(GameTestHelper test) throws ReflectiveOperationException {
        var turret = new PortableTurret(PortableTurretMod.TURRET.get(), test.getLevel());
        var target = test.spawn(EntityType.CREEPER, 2, 1, 4);
        target.setNoAi(true);
        var origin = target.position().add(0, 1, -2);
        var field = ConstructDamageTiming.class.getDeclaredField("WINDOW");
        field.setAccessible(true);
        var window = (ConstructTickWindow) field.get(null);
        window.reset();
        try {
            fireTestBullet(test, turret, origin, 1);
            for (int i = 0; i < 20; i++) window.sample(100_000_000);
            fireTestBullet(test, turret, origin, 2);
        } finally {
            window.reset();
        }
        test.runAfterDelay(14, () -> {
            near(test, target.getMaxHealth() - target.getHealth(), 5, "One normal hit plus two damage at 10 TPS");
            test.succeed();
        });
    }
}
