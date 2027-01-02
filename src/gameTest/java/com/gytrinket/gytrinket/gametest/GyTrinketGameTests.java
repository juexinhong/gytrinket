package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.attribute.PanelStatSummary;
import com.gytrinket.gytrinket.core.crafting.CraftingDisableHandler;
import com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.core.shield.ShieldInstance;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield.ShieldNaturalRecoveryHandler;
import com.gytrinket.gytrinket.core.shield.type.AmplificationShieldType;
import com.gytrinket.gytrinket.core.shield.type.SiphonShieldType;
import com.gytrinket.gytrinket.core.special_effect.weaponized_shield.WeaponizedShieldManager;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityManager;
import com.gytrinket.gytrinket.core.upgrade.UpgradeManager;
import com.gytrinket.gytrinket.event.PlayerUpdateManager;
import com.gytrinket.gytrinket.event.QuickEquipEvent;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.AdvancedOpenScreenPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Headless dedicated-server GameTests for the main GyTrinket mod.
 * Run with {@code gradlew.bat runMainGameTest}.
 */
@Mod(GyTrinketGameTests.MODID)
@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class GyTrinketGameTests {
    static final String MODID = "gytrinket_gametest";

    @GameTest(template = "empty")
    public static void definitionsAndRegistriesLoad(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        int definitionCount = 0;
        var definitions = server.registryAccess().registryOrThrow(DefsManager.ITEM_DEFINITIONS_KEY);
        for (DefsManager.ItemDefinitionsFile file : definitions) {
            for (String itemId : file.items().keySet()) {
                definitionCount++;
                ResourceLocation location = ResourceLocation.tryParse(itemId);
                test.assertTrue(location != null && BuiltInRegistries.ITEM.containsKey(location),
                        "Item definition references an unregistered item: " + itemId);
            }
        }
        test.assertTrue(definitionCount >= 90, "Expected at least 90 item definitions, got " + definitionCount);
        test.assertTrue(DefsManager.getAttributeDefs().size() >= 100,
                "Expected at least 100 attribute definitions, got " + DefsManager.getAttributeDefs().size());
        test.assertTrue(DefsManager.getShieldTypes().keySet()
                        .containsAll(Set.of("none", "aura", "siphon", "reflect", "amplification", "warp")),
                "Missing shield type definitions: " + DefsManager.getShieldTypes().keySet());
        test.assertTrue(DefsManager.getItemShieldTypes().getOrDefault("gytrinket:shield_gy", List.of())
                        .equals(List.of("none")),
                "shield_gy must keep its none shield type");
        near(test, DefsManager.resolveShieldParam(server, "gytrinket:shield_gy", "none", "shield_base", -1.0),
                8.0D, "shield_gy base shield from definitions");
        near(test, DefsManager.resolveShieldParam(server, "gytrinket:shield_gy", "none", "shield_cooldown_time", -1.0),
                6.5D, "shield_gy cooldown from definitions");
        var aerodynamic = DefsManager.getEffectiveItemAttributes("gytrinket:aerodynamic_framework_module");
        test.assertTrue(aerodynamic != null && aerodynamic.containsKey("movement_speed_percent")
                        && Math.abs(aerodynamic.get("movement_speed_percent").value() - 0.25D) < 1.0E-9,
                "aerodynamic_framework_module attributes load from definitions");

        test.assertTrue(BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse("gytrinket:light_point_core")),
                "light_point_core block is registered");
        test.assertTrue(BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("gytrinket:light_point_core")),
                "light_point_core item is registered");
        for (String entityId : List.of("glaucus", "drone_construct", "wingman_construct", "swarm_construct",
                "turret_construct", "turret_missile")) {
            test.assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(
                            ResourceLocation.parse("gytrinket:" + entityId)),
                    "Missing entity type: " + entityId);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void itemAttributesDrivePlayerStats(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        // Dependencies are included so the whole set stays active under the dependency system.
        equip(player,
                ModItems.THRUST_BOOST_MODULE.get(),
                ModItems.AERODYNAMIC_FRAMEWORK_MODULE.get(),
                ModItems.HEALTH_BOOST_MODULE.get(),
                ModItems.COLOSSUS_MODULE.get(),
                ModItems.REGEN_MODULE.get(),
                ModItems.SHIELD_AMPLIFIER_MODULE.get(),
                ModItems.SHIELD_COOLDOWN_REDUCTION_MODULE.get(),
                ModItems.SHIELD_QUICK_CHARGE_MODULE.get(),
                // Same item id twice must only count once.
                ModItems.THRUST_BOOST_MODULE.get());
        var uuid = player.getUUID();

        near(test, 1.50D, AttributeManager.getPlayerAttribute(uuid, "movement_speed_percent"),
                "percent attributes pool +0.25 from two items onto the neutral 1 baseline");
        near(test, 0.75D, AttributeManager.getPlayerAttribute(uuid, "movement_speed_independent"),
                "independent multiplier is stored as 1 + value");
        near(test, 1.125D, AttributeManager.getGroupMultiplier(uuid, "movement_speed"),
                "percent and independent multipliers combine: (1+0.50)*(1-0.25)");
        near(test, 1.45D, AttributeManager.getPlayerAttribute(uuid, "player_health_percent"),
                "health percent attributes pool +0.20 and +0.25");
        near(test, 0.90D, AttributeManager.getPlayerAttribute(uuid, "player_health_independent"),
                "health independent attribute");
        near(test, 1.20D, AttributeManager.getPlayerAttribute(uuid, "player_knockback_percent"),
                "knockback percent pools +0.4 and -0.2");
        near(test, 0.0D, AttributeManager.getPlayerAttribute(uuid, "knockback_resistance"),
                "knockback resistance pools +0.2 and -0.2");
        near(test, 1.40D, AttributeManager.getGroupAttribute(uuid, "recovery_efficiency"),
                "recovery_efficiency percent +0.4 becomes x1.4");
        near(test, 1.20D, AttributeManager.getPlayerAttribute(uuid, "shield_percent"),
                "shield percent attribute");
        near(test, 0.75D, AttributeManager.getPlayerAttribute(uuid, "shield_independent"),
                "shield independent attribute");
        near(test, 0.90D, AttributeManager.getGroupMultiplier(uuid, "shield"),
                "shield multiplier = (1+0.20)*(1-0.25)");
        near(test, 1.45D, AttributeManager.getGroupAttribute(uuid, "shield_cooldown_reduction"),
                "cooldown reduction percent pools +0.20 and +0.25");
        near(test, 1.0D, AttributeManager.getPlayerAttribute(uuid, "shield_damage_reduction"),
                "unmodified reduction multiplier remains neutral");
        near(test, 1.0D, AttributeManager.getGroupMultiplier(uuid, "missing_group"),
                "missing multiplier group is neutral");
        near(test, 26.1D, player.getMaxHealth(),
                "player max health = 20 * 1.45 * 0.9");

        AttributeManager.setDynamicAttribute(uuid, "gametest", "attack_damage_percent", 0.5D);
        near(test, 1.5D, AttributeManager.getGroupMultiplier(uuid, "attack_damage"),
                "dynamic percent attribute applies to its group");
        near(test, 1.5D, AttributeManager.getPlayerAttribute(uuid, "attack_damage_percent"),
                "dynamic percent value adds to the neutral baseline");
        AttributeManager.removeDynamicAttribute(uuid, "gametest", "attack_damage_percent");
        near(test, 1.0D, AttributeManager.getGroupMultiplier(uuid, "attack_damage"),
                "removing the dynamic attribute restores the baseline");

        Map<String, Double> summary = PanelStatSummary.build(player);
        test.assertTrue(summary.containsKey(PanelStatSummary.PLAYER_HEALTH), "panel summary exposes player health");
        near(test, player.getMaxHealth(), summary.get(PanelStatSummary.PLAYER_HEALTH),
                "panel health matches vanilla max health");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void constructAttributesUseEquippedModules(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        ConstructManager manager = ConstructManager.getInstance();
        ConstructType turret = manager.getConstructType("turret");
        ConstructType drone = manager.getConstructType("drone");
        test.assertTrue(turret != null && drone != null
                        && manager.getConstructType("wingman") != null
                        && manager.getConstructType("swarm") != null,
                "construct types must register at runtime");
        equip(player, ModItems.PRECISION_CONSTRUCT_MODULE.get());
        var uuid = player.getUUID();
        near(test, 1.1D, ConstructAttributeApplier.getEffectiveBuildSpeed(uuid, turret),
                "precision_construct_module gives generic +10% build speed");
        near(test, 1.1D, ConstructAttributeApplier.getEffectiveBuildSpeed(uuid, drone),
                "generic construct build speed applies to every construct type");
        var stats = ConstructAttributeApplier.computeConstructStats("turret", turret, Set.of(),
                30.0D, 0.35D, AttributeManager.getPlayerAttributes(uuid));
        near(test, 37.5D, stats.finalMaxHealth(),
                "precision +25% health scales the 30 base turret health to 37.5");
        near(test, 0.35D, stats.finalAttackDamage(), "unmodified turret damage stays at its base value");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void ownedWolfInheritsOnlyGenericConstructAttributes(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        equip(player, ModItems.PRECISION_CONSTRUCT_MODULE.get());
        UUID id = player.getUUID();
        AttributeManager.setDynamicAttribute(id, "gametest", "construct_damage_base", 2.0);
        AttributeManager.setDynamicAttribute(id, "gametest", "construct_damage_percent", 0.5);
        AttributeManager.setDynamicAttribute(id, "gametest", "construct_move_speed_percent", 0.25);
        AttributeManager.setDynamicAttribute(id, "gametest", "construct_size_independent", 0.5);
        AttributeManager.setDynamicAttribute(id, "gametest", "construct_drone_health_percent", 2.0);
        AttributeManager.setDynamicAttribute(id, "gametest", "construct_commander_damage_base", 99.0);
        ConstructAttributeApplier.refreshForPlayer(id, player);

        Wolf wolf = new Wolf(EntityType.WOLF, test.getLevel());
        wolf.tame(player);
        wolf.setHealth(20.0F);
        double speed = wolf.getAttributeValue(Attributes.MOVEMENT_SPEED);
        for (int i = 0; i < 2; ++i) {
            NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(wolf));
            near(test, 40, wolf.getAttributeBaseValue(Attributes.MAX_HEALTH), "tamed base remains intact");
            near(test, 50, wolf.getMaxHealth(), "only generic health applies once");
            near(test, 25, wolf.getHealth(), "half health stays half");
            near(test, 9, wolf.getAttributeValue(Attributes.ATTACK_DAMAGE), "generic damage = (4+2)*1.5");
            near(test, speed * 1.25, wolf.getAttributeValue(Attributes.MOVEMENT_SPEED), "owned movement speed");
            near(test, 1.5, wolf.getAttributeValue(Attributes.SCALE), "owned size");
        }
        wolf.setHealth(45.0F);
        Wolf loaded = new Wolf(EntityType.WOLF, test.getLevel());
        loaded.load(wolf.saveWithoutId(new CompoundTag()));
        NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(loaded));
        near(test, 45, loaded.getHealth(), "loading preserves health above the unmodified maximum");
        near(test, 50, loaded.getMaxHealth(), "loading does not double the bonus");

        wolf.setOwnerUUID(null);
        NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(wolf));
        near(test, 4, wolf.getAttributeValue(Attributes.ATTACK_DAMAGE), "lost ownership clears damage");
        near(test, speed, wolf.getAttributeValue(Attributes.MOVEMENT_SPEED), "lost ownership clears speed");
        near(test, 1, wolf.getAttributeValue(Attributes.SCALE), "lost ownership clears size");
        equip(player);
        NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(loaded));
        near(test, 40, loaded.getMaxHealth(), "unequipping removes generic health");
        near(test, 36, loaded.getHealth(), "health ratio restored");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void pointDefenseRecipe(GameTestHelper test) {
        var level = test.getLevel();
        var recipe = UpgradeManager.getUpgradeRecipe(level.getRecipeManager(), level.registryAccess(),
                ModItems.TURRET_POINT_DEFENSE_MODULE.get());
        var input = CraftingInput.of(3, 3, List.of(
                ItemStack.EMPTY, new ItemStack(ModItems.CONSTRUCT_FRAME.get()), ItemStack.EMPTY,
                new ItemStack(Items.STRING), new ItemStack(ModItems.TURRET_POINT_DEFENSE_PART.get()), new ItemStack(Items.STRING),
                ItemStack.EMPTY, new ItemStack(Items.BLUE_WOOL), ItemStack.EMPTY));
        test.assertTrue(recipe instanceof ShapedRecipe shaped && shaped.matches(input, level),
                "point defense module should use its own part, frame, two strings and blue wool");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void ammunitionRecipes(GameTestHelper test) {
        roundRecipe(test, ModItems.EXPLOSIVE_ROUND.get(), Items.GUNPOWDER, Items.IRON_NUGGET);
        roundRecipe(test, ModItems.IMPLOSION_ROUND.get(), ModItems.EXPLOSIVE_ROUND.get(), Items.SLIME_BALL);
        roundRecipe(test, ModItems.HIGH_EXPLOSIVE_ROUND.get(), ModItems.EXPLOSIVE_ROUND.get(), Items.TNT);
        roundRecipe(test, ModItems.GIANT_STAR_ROUND.get(), Items.IRON_INGOT, Items.GUNPOWDER);
        roundRecipe(test, ModItems.OVERCHARGE_ROUND.get(), Items.IRON_BLOCK, ModItems.GIANT_STAR_ROUND.get());

        Item frame = ModItems.ATTACK_FRAME.get();
        moduleRecipe(test, ModItems.EXPLOSION_RADIUS_MODULE.get(), frame, ModItems.EXPLOSIVE_ROUND.get());
        moduleRecipe(test, ModItems.IMPLOSION_MODULE.get(), frame, ModItems.IMPLOSION_ROUND.get());
        moduleRecipe(test, ModItems.HIGH_EXPLOSIVE_MODULE.get(), frame, ModItems.HIGH_EXPLOSIVE_ROUND.get());
        moduleRecipe(test, ModItems.GIANT_STAR_MODULE.get(), frame, ModItems.GIANT_STAR_ROUND.get());
        moduleRecipe(test, ModItems.OVERCHARGE_MODULE.get(), frame, ModItems.OVERCHARGE_ROUND.get());
        moduleRecipe(test, ModItems.TURRET_COUNTER_ARTILLERY_MODULE.get(),
                ModItems.CONSTRUCT_FRAME.get(), ModItems.TURRET_COUNTER_ARTILLERY_PART.get());
        test.succeed();
    }

    private static void roundRecipe(GameTestHelper test, Item output, Item rim, Item core) {
        crossRecipe(test, output, rim, rim, core, rim);
    }

    private static void moduleRecipe(GameTestHelper test, Item output, Item frame, Item core) {
        crossRecipe(test, output, frame, Items.STRING, core, Items.BLUE_WOOL);
    }

    private static void crossRecipe(GameTestHelper test, Item output, Item top, Item side, Item core, Item bottom) {
        var level = test.getLevel();
        var recipe = UpgradeManager.getUpgradeRecipe(level.getRecipeManager(), level.registryAccess(), output);
        var input = CraftingInput.of(3, 3, List.of(
                ItemStack.EMPTY, new ItemStack(top), ItemStack.EMPTY,
                new ItemStack(side), new ItemStack(core), new ItemStack(side),
                ItemStack.EMPTY, new ItemStack(bottom), ItemStack.EMPTY));
        test.assertTrue(recipe instanceof ShapedRecipe shaped && shaped.matches(input, level)
                && shaped.assemble(input, level.registryAccess()).is(output), "Wrong recipe for " + output);
    }

    @GameTest(template = "empty")
    public static void constructFireOverlay(GameTestHelper test) {
        for (var type : List.of(ModEntities.DRONE_CONSTRUCT.get(), ModEntities.TURRET_CONSTRUCT.get(),
                ModEntities.WINGMAN_CONSTRUCT.get(), ModEntities.SWARM_CONSTRUCT.get())) {
            var construct = type.create(test.getLevel());
            construct.setRemainingFireTicks(80);
            test.assertTrue(construct.isOnFire() && !construct.displayFireAnimation(),
                    "Burning construct should hide only the fire overlay: " + type);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void droneBulletPath(GameTestHelper test) {
        var level = test.getLevel();
        var start = test.absoluteVec(new Vec3(1, 2, 1));
        var end = start.add(6, 0, 0);
        var far = test.spawn(EntityType.COW, 5, 2, 1);
        var near = test.spawn(EntityType.COW, 3, 2, 1);
        var hit = MultipartHitScan.findFirstOnPath(level, start, end, 0.3, e -> e == near || e == far);
        test.assertTrue(hit != null && hit.target() == near, "Sweep should select the nearest target");
        var filtered = MultipartHitScan.findFirstOnPath(level, start, end, 0.3, e -> e == far);
        test.assertTrue(filtered != null && filtered.target() == far, "Rejected target must not block a later hit");

        var bullet = new DroneBullet(level, near, 3.25F);
        var saved = bullet.saveWithoutId(new CompoundTag());
        var loaded = new DroneBullet(ModEntities.DRONE_BULLET.get(), level);
        loaded.load(saved);
        near(test, 3.25, loaded.getDamage(), "Stored bullet damage");
        test.assertTrue(!bullet.tryImmediateSpawnHit(near.position(), near.position()),
                "Shooter cannot hit itself");
        bullet.setPos(start);
        bullet.setDeltaMovement(end.subtract(start));
        bullet.tick();
        test.assertTrue(bullet.isRemoved() && bullet.position().distanceToSqr(filtered.position()) < 1.0E-8,
                "Fast bullet must pass its shooter and stop on the next target");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "projectile_splash")
    public static void projectileSplashFiltersDirectAndNeutralTargets(GameTestHelper test) {
        var level = test.getLevel();
        var owner = newPlayer(test);
        equip(owner, ModItems.EXPLOSION_RADIUS_MODULE.get());
        var direct = test.spawn(EntityType.CREEPER, 1, 1, 1);
        var pierced = test.spawn(EntityType.CREEPER, 2, 1, 1);
        var nearby = test.spawn(EntityType.CREEPER, 4, 1, 1);
        var neutral = test.spawn(EntityType.COW, 1, 1, 2);
        var outside = test.spawn(EntityType.CREEPER, 1, 1, 5);
        for (var mob : List.of(direct, pierced, nearby, neutral, outside)) mob.setNoAi(true);
        var arrow = new Arrow(EntityType.ARROW, level);
        arrow.setOwner(owner);
        arrow.setPos(direct.position());
        level.addFreshEntity(arrow);
        test.assertTrue(pierced.hurt(level.damageSources().arrow(arrow, owner), 8), "Earlier, stronger hit");
        test.assertTrue(direct.hurt(level.damageSources().arrow(arrow, owner), 4), "Arrow deals direct damage");
        arrow.discard();
        test.runAfterDelay(1, () -> {
            near(test, 16, direct.getHealth(), "Direct hit is excluded even when marked hostile");
            near(test, 12, pierced.getHealth(), "Pierced targets do not take a second hit");
            near(test, 19.4, nearby.getHealth(), "15% splash within (2 + 0.5 * sqrt(4)) * 1.1 blocks");
            near(test, neutral.getMaxHealth(), neutral.getHealth(), "Unmarked passive mob is protected");
            near(test, 20, outside.getHealth(), "Outside the scaled radius");
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "projectile_suppression")
    public static void projectileSplashSkipsNativeExplosionsAndLateDiscards(GameTestHelper test) {
        var level = test.getLevel();
        var owner = newPlayer(test);
        equip(owner, ModItems.EXPLOSION_RADIUS_MODULE.get());
        var direct = test.spawn(EntityType.CREEPER, 1, 1, 1);
        var nearby = test.spawn(EntityType.CREEPER, 2, 1, 1);
        direct.setNoAi(true);
        nearby.setNoAi(true);
        var explosive = new Arrow(EntityType.ARROW, level);
        var piercing = new Arrow(EntityType.ARROW, level);
        var damageOnly = new Arrow(EntityType.ARROW, level);
        var unloading = new Arrow(EntityType.ARROW, level);
        var wallHit = new Arrow(EntityType.ARROW, level);
        var tagged = EntityType.FIREBALL.create(level);
        for (var projectile : List.of(explosive, piercing, damageOnly, unloading, wallHit, tagged)) {
            projectile.setOwner(owner);
            projectile.setPos(test.absoluteVec(new Vec3(3, 4, 3)));
            level.addFreshEntity(projectile);
            direct.invulnerableTime = 0;
            test.assertTrue(direct.hurt(level.damageSources().mobProjectile(projectile, owner), 1), "Projectile hits");
        }
        direct.invulnerableTime = 0;
        test.assertTrue(direct.hurt(level.damageSources().explosion(damageOnly, owner), 1),
                "Custom explosive deals tagged damage without a level explosion");
        damageOnly.discard();
        unloading.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
        NeoForge.EVENT_BUS.post(new ProjectileImpactEvent(wallHit, new BlockHitResult(
                wallHit.position(), net.minecraft.core.Direction.UP, wallHit.blockPosition(), false)));
        wallHit.discard();
        tagged.discard();
        explosive.discard();
        // Some mods remove the round before creating its own explosion.
        NeoForge.EVENT_BUS.post(new ExplosionEvent.Start(level, new Explosion(level, explosive,
                0, 0, 0, 2, false, Explosion.BlockInteraction.KEEP)));
        test.runAfterDelay(1, () -> {
            near(test, 20, nearby.getHealth(), "No secondary hit for an explosive or surviving projectile");
            piercing.discard();
            test.runAfterDelay(1, () -> {
                near(test, 20, nearby.getHealth(), "Discard on a later tick cannot replay an old hit");
                test.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "turret_impact")
    public static void turretBulletSendsImpactBeforeRemoval(GameTestHelper test) {
        var level = test.getLevel();
        var viewer = newPlayer(test);
        var start = test.absoluteVec(new Vec3(2, 2, 2));
        viewer.setPos(start.add(0, 0, 3));
        var channel = (EmbeddedChannel) viewer.connection.getConnection().channel();
        // The embedded viewer has no client to acknowledge chunk batches.
        viewer.setChunkTrackingView(ChunkTrackingView.of(viewer.chunkPosition(), 3));
        var turret = test.spawn(ModEntities.TURRET_CONSTRUCT.get(), 1, 1, 2);
        var target = test.spawn(EntityType.HUSK, 3, 1, 2);
        target.setPos(start.add(0.85, -0.75, 0));
        var bullet = new DroneBullet(level, turret, 1.0F);
        bullet.setPos(start);
        bullet.setDeltaMovement(1.8, 0, 0);
        if (viewer.connection.chunkSender.isPending(bullet.chunkPosition().toLong())) {
            viewer.connection.chunkSender.dropChunk(viewer, bullet.chunkPosition());
        }
        test.assertTrue(level.getChunkSource().chunkMap.getPlayers(bullet.chunkPosition(), false).contains(viewer),
                "Viewer tracks the bullet chunk");
        level.addFreshEntity(bullet);
        bullet.tick();
        channel.flushOutbound();
        double expectedX = target.getBoundingBox().minX - MultipartHitScan.DEFAULT_HITBOX_INFLATE;
        test.assertTrue(bullet.isRemoved(), "The first flight segment hits the nearby target");
        boolean sent = false;
        for (Object packet : channel.outboundMessages()) {
            if (packet instanceof ClientboundTeleportEntityPacket move && move.getId() == bullet.getId()) {
                near(test, expectedX, move.getX(), "The tracker receives the actual hitbox intersection");
                sent = true;
            }
            if (packet instanceof ClientboundRemoveEntitiesPacket removal && removal.getEntityIds().contains(bullet.getId())) {
                test.assertTrue(sent, "Impact position must arrive before removal");
                test.succeed();
                return;
            }
        }
        test.fail("The nearby viewer did not receive bullet removal");
    }

    @GameTest(template = "empty")
    public static void bulletHitsRemotePart(GameTestHelper test) {
        var level = test.getLevel();
        var boss = test.spawn(ModEntities.GLAUCUS.get(), 2, 2, 2);
        try {
            var part = boss.getParts()[0];
            var point = boss.position().add(0, 24, 0);
            part.setPos(point);
            var region = part.getBoundingBox().inflate(0.1);
            var shieldHits = MultipartHitScan.collectShieldHits(level, region, point, e -> e == boss, region::intersects);
            test.assertTrue(shieldHits.size() == 1 && shieldHits.getFirst().target() == boss,
                    "Shield filter must retain distant body parts and count the parent once");
            var hit = MultipartHitScan.findFirstOnPath(level, point, point, 0.3, e -> e == boss);
            test.assertTrue(hit != null && hit.target() == boss && hit.hitbox() == part,
                    "Registered part outside the parent search area must resolve to the correct hitbox");
            test.assertTrue(MultipartHitScan.findFirstOnPath(level, point, point, 0.3, e -> false) == null,
                    "Rejected parents must also exclude their parts");
        } finally {
            boss.discard();
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void dependencyRulesDisableAndReenableModules(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        var uuid = player.getUUID();
        equip(player, ModItems.AERODYNAMIC_FRAMEWORK_MODULE.get());
        test.assertTrue(DisableSystem.isItemDisabled(uuid, "gytrinket:aerodynamic_framework_module"),
                "a module with a missing dependency is disabled");
        near(test, 1.0D, AttributeManager.getPlayerAttribute(uuid, "movement_speed_percent"),
                "disabled module contributes no attribute");
        equip(player, ModItems.THRUST_BOOST_MODULE.get(), ModItems.AERODYNAMIC_FRAMEWORK_MODULE.get());
        test.assertTrue(!DisableSystem.isItemDisabled(uuid, "gytrinket:thrust_boost_module")
                        && !DisableSystem.isItemDisabled(uuid, "gytrinket:aerodynamic_framework_module"),
                "equipping the dependency enables both modules");
        near(test, 1.5D, AttributeManager.getPlayerAttribute(uuid, "movement_speed_percent"),
                "enabled modules contribute +0.25 each");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void shieldInstancesMatchDefinitions(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        MinecraftServer server = test.getLevel().getServer();
        Map<Item, String> samples = new LinkedHashMap<>();
        samples.put(ModItems.SHIELD_GY.get(), "none");
        samples.put(ModItems.SHIELD_AURA_RING.get(), "aura");
        samples.put(ModItems.SHIELD_SIPHON.get(), "siphon");
        samples.put(ModItems.SHIELD_REFLECT.get(), "reflect");
        samples.put(ModItems.SHIELD_AMPLIFIER.get(), "amplification");
        samples.put(ModItems.SHIELD_WARP.get(), "warp");
        for (var entry : samples.entrySet()) {
            equip(player, entry.getKey());
            String itemId = BuiltInRegistries.ITEM.getKey(entry.getKey()).toString();
            List<ShieldInstance> instances = ShieldManager.getInstances(player.getUUID());
            test.assertTrue(instances.size() == 1,
                    itemId + " should create exactly one shield instance, got " + instances.size());
            ShieldInstance instance = instances.get(0);
            test.assertTrue(entry.getValue().equals(instance.getShieldTypeName()),
                    itemId + " instance type should be " + entry.getValue() + ", got " + instance.getShieldTypeName());
            double base = DefsManager.resolveShieldParam(server, itemId, entry.getValue(), "shield_base", -1.0);
            near(test, base, instance.getMaxShield(), itemId + " max shield comes from definitions");
            near(test, base, ShieldManager.getMaxShield(player.getUUID()), itemId + " aggregate max shield");
            test.assertTrue(instance.getCurrentShield() == 0.0D && instance.isBroken(),
                    itemId + " starts broken at zero shield while charging");
            test.assertTrue(instance.getMaxCooldown() == ShieldManager.computeMaxCooldown(player.getUUID(), itemId,
                            entry.getValue()),
                    itemId + " cooldown matches computed definition value");
            test.assertTrue(instance.isCoolingDown(), itemId + " starts its cooldown immediately");
        }
        equip(player, ModItems.SHIELD_GY.get(), ModItems.SHIELD_GY.get());
        test.assertTrue(ShieldManager.getInstances(player.getUUID()).size() == 1,
                "duplicate copies of the same shield item id create only one instance");
        near(test, 8.0D, ShieldManager.getMaxShield(player.getUUID()),
                "duplicate shield copies do not double the maximum shield");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void islandSurfaceMatchesRecomputedSamples(GameTestHelper test) {
        var level = test.getLevel();
        var biomes = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        var generator = new com.gytrinket.gytrinket.core.world.IslandChunkGenerator(source);
        var uncached = new com.gytrinket.gytrinket.core.world.IslandChunkGenerator(source);
        var random = level.getChunkSource().randomState();
        var height = net.minecraft.world.level.LevelHeightAccessor.create(-64, 384);
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int cx : new int[]{0, -23, 67}) {
            var chunkPos = new net.minecraft.world.level.ChunkPos(cx, -3);
            var a = new net.minecraft.world.level.chunk.ProtoChunk(chunkPos,
                    net.minecraft.world.level.chunk.UpgradeData.EMPTY, height, biomes, null);
            var b = new net.minecraft.world.level.chunk.ProtoChunk(chunkPos,
                    net.minecraft.world.level.chunk.UpgradeData.EMPTY, height, biomes, null);
            generator.fillFromNoise(null, random, level.structureManager(), a).join();
            generator.buildSurface(null, level.structureManager(), random, a);
            generator.fillFromNoise(null, random, level.structureManager(), b).join();
            uncached.buildSurface(null, level.structureManager(), random, b);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = -64; y < 320; y++) {
                        pos.set(chunkPos.getMinBlockX() + x, y, chunkPos.getMinBlockZ() + z);
                        if (a.getBlockState(pos) != b.getBlockState(pos)) test.fail("Terrain changed at " + pos);
                    }
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void weaponizedShieldTracksEachOwner(GameTestHelper test) {
        var zombie = test.spawn(EntityType.ZOMBIE, 2, 2, 2);
        ServerPlayer first = newPlayer(test);
        ServerPlayer second = newPlayer(test);
        try {
            for (ServerPlayer player : List.of(first, second)) {
                player.setPos(zombie.position().add(1, 0, 0));
                equip(player, ModItems.SHIELD_GY.get(), ModItems.SHIELD_EFFECT_BOOST_MODULE.get(),
                        ModItems.DIVERGENT_SHIELD_MODULE.get(),
                        ModItems.WEAPONIZED_SHIELD_MODULE.get());
                ShieldManager.getInstances(player.getUUID()).getFirst().completeCooldown();
                for (int i = 0; i < 5; i++) WeaponizedShieldManager.onPlayerTick(new PlayerTickEvent.Post(player));
            }
            var data = VulnerabilityManager.getVulnerabilityData(zombie);
            test.assertTrue(data != null && data.hasVulnerability("weaponized_shield"), "Missing shield vulnerability");
            data.addVulnerability("other", 0.3F, false, test.getLevel().getGameTime());
            WeaponizedShieldManager.clearPlayerData(second.getUUID());
            test.assertTrue(data.hasVulnerability("weaponized_shield"), "One remaining owner should still apply");
            first.setPos(zombie.position().add(20, 0, 0));
            for (int i = 0; i < 5; i++) WeaponizedShieldManager.onPlayerTick(new PlayerTickEvent.Post(first));
            test.assertTrue(!data.hasVulnerability("weaponized_shield") && data.hasVulnerability("other"),
                    "Leaving range should remove only the weaponized shield effect");
        } finally {
            WeaponizedShieldManager.clearPlayerData(first.getUUID());
            WeaponizedShieldManager.clearPlayerData(second.getUUID());
            equip(first);
            equip(second);
            VulnerabilityManager.clearAllVulnerabilities(zombie);
            zombie.discard();
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void shieldStateIsScopedToOwner(GameTestHelper test) {
        var zombie = test.spawn(EntityType.ZOMBIE, 2, 2, 2);
        ServerPlayer first = newPlayer(test);
        ServerPlayer second = newPlayer(test);
        try {
            var amplifier = new AmplificationShieldType();
            for (ServerPlayer player : List.of(first, second)) {
                player.setPos(zombie.position().add(1, 0, 0));
                equip(player, ModItems.SHIELD_AMPLIFIER.get());
                ShieldManager.getInstances(player.getUUID()).getFirst().completeCooldown();
                for (int i = 0; i < 5; i++) amplifier.onTick(player, ModItems.SHIELD_AMPLIFIER.get().getDefaultInstance());
                test.assertTrue(AmplificationShieldType.getProgress(player.getUUID()) > 0, "Threat activates amplifier");
            }
            ShieldManager.setCurrentShield(first.getUUID(), 0);
            for (int i = 0; i < 2; i++) amplifier.onTick(first, ModItems.SHIELD_AMPLIFIER.get().getDefaultInstance());
            test.assertTrue(AmplificationShieldType.getProgress(first.getUUID()) == 0
                    && AmplificationShieldType.getProgress(second.getUUID()) > 0, "Breaking one player's shield is local");
            var siphon = new SiphonShieldType();
            for (ServerPlayer player : List.of(first, second)) {
                equip(player, ModItems.SHIELD_SIPHON.get());
                ShieldManager.getInstances(player.getUUID()).getFirst().completeCooldown();
                for (int i = 0; i < 10; i++) siphon.onTick(player, ModItems.SHIELD_SIPHON.get().getDefaultInstance());
            }
            int stacks = SiphonShieldType.getSiphonStacks(second.getUUID());
            test.assertTrue(stacks > 0 && SiphonShieldType.getSiphonStacks(first.getUUID()) > 0, "Both siphons gain stacks");
            siphon.onRemoved(first);
            test.assertTrue(SiphonShieldType.getSiphonStacks(first.getUUID()) == 0
                    && SiphonShieldType.getSiphonStacks(second.getUUID()) == stacks, "Siphon removal is local");
        } finally {
            equip(first);
            equip(second);
            zombie.discard();
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void shieldAbsorbsBlocksOverflowAndBreaks(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        equip(player, ModItems.SHIELD_GY.get());
        List<ShieldInstance> instances = ShieldManager.getInstances(player.getUUID());
        test.assertTrue(instances.size() == 1, "expected one shield instance");
        ShieldInstance instance = instances.get(0);
        instance.completeCooldown();
        near(test, 8.0D, instance.getCurrentShield(), "full basic shield");

        float healthBefore = player.getHealth();
        // A freshly joined ServerPlayer is protected by spawnInvulnerableTime for 60 ticks and the
        // mock connection does not run ServerPlayer.tick(); use a damage type tagged to bypass
        // invulnerability so it still reaches the normal GyTrinket shield damage chain.
        var source = test.getLevel().damageSources().genericKill();
        test.assertTrue(!player.isInvulnerableTo(source) && !player.isDeadOrDying()
                        && !InvincibilityMarkerManager.hasMarker(player),
                "player can take damage: invulnerable=" + player.isInvulnerable()
                        + ", ability=" + player.getAbilities().invulnerable
                        + ", removed=" + player.isRemoved() + ", dead=" + player.isDeadOrDying()
                        + ", creative=" + player.isCreative() + ", marker="
                        + InvincibilityMarkerManager.hasMarker(player));
        near(test, 1.0D, AttributeManager.getPlayerAttribute(player.getUUID(), "shield_damage_reduction"),
                "unmodified shield damage reduction multiplier");
        player.hurt(source, 3.0F);
        near(test, healthBefore, player.getHealth(), "shield absorbs damage without losing health");
        near(test, 5.0D, ShieldManager.getCurrentShield(player.getUUID()), "shield loses exactly the absorbed damage");
        test.assertTrue(instance.isCoolingDown(), "damaged shield restarts cooldown");

        InvincibilityMarkerManager.removeMarker(player);
        player.invulnerableTime = 0;
        player.hurt(source, 10.0F);
        near(test, healthBefore, player.getHealth(), "non-piercing overflow is fully blocked by the shield");
        near(test, 0.0D, ShieldManager.getCurrentShield(player.getUUID()), "shield is depleted");
        test.assertTrue(instance.isBroken() && instance.isCoolingDown(), "depleted shield enters broken cooldown");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void shieldRechargesThroughPlayerTicks(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        equip(player, ModItems.SHIELD_GY.get());
        ShieldInstance instance = ShieldManager.getInstances(player.getUUID()).get(0);
        int cooldown = instance.getMaxCooldown();
        test.assertTrue(cooldown == 130, "basic shield cooldown should be 6.5s = 130 ticks, got " + cooldown);
        test.assertTrue(instance.getCurrentShield() == 0.0D && instance.isBroken(), "shield starts empty");
        // Mock players use an embedded connection that the server connection ticker does not own,
        // so drive the real player/connection tick path explicitly for each cooldown tick.
        for (int tick = 0; tick < cooldown + 2; tick++) {
            player.connection.tick();
        }
        near(test, 8.0D, ShieldManager.getCurrentShield(player.getUUID()),
                "shield recharges to full after its cooldown");
        test.assertTrue(!instance.isBroken() && !instance.isCoolingDown(),
                "shield exits broken state after cooldown");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void naturalRecoveryAndPanelSummary(GameTestHelper test) {
        ServerPlayer player = newPlayer(test);
        equip(player, ModItems.REGEN_MODULE.get(), ModItems.REGEN_SHIELD_MODULE.get());
        var uuid = player.getUUID();
        test.assertTrue(ShieldNaturalRecoveryHandler.hasShieldNaturalRecovery(uuid),
                "regen_shield_module enables shield natural recovery");
        near(test, 0.02D, ShieldNaturalRecoveryHandler.getShieldRegenPerSecond(uuid), "default regen per second");
        near(test, 0.5D, ShieldNaturalRecoveryHandler.getShieldPresentHealthModifier(uuid),
                "present health modifier");
        near(test, 0.75D, ShieldNaturalRecoveryHandler.getShieldPresentShieldModifier(uuid),
                "present shield modifier");
        near(test, 1.0D, ShieldNaturalRecoveryHandler.getNoShieldHealthModifier(uuid),
                "no shield health modifier");
        near(test, 1.5D, AttributeManager.getPlayerAttribute(uuid, "recovery_efficiency_percent"),
                "regen + regen_shield modules pool +0.4 and +0.1 recovery efficiency");
        Map<String, Double> summary = PanelStatSummary.build(player);
        test.assertTrue(summary.containsKey(PanelStatSummary.SHIELD_REGEN),
                "panel summary exposes shield regeneration");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void craftingAndConfigDefaults(GameTestHelper test) {
        var server = test.getLevel().getServer();
        test.assertTrue(Config.FIRST_RUN_ENABLED.get(), "first_run.enabled default");
        test.assertTrue(Config.RANDOM_BUILD_ENABLED.get(), "random_build.enabled default");
        test.assertTrue(!Config.RANDOM_BUILD_TOKEN_ENABLED.get(), "random_build.tokenEnabled default");
        test.assertTrue(Config.getRandomBuildUpgradePointsMultiplier() == 8, "upgrade points multiplier default");
        test.assertTrue(Config.DISABLE_CRAFTING_MODE.get() == 1, "crafting disable mode default");
        test.assertTrue(!Config.areExpensiveRecipesEnabled(), "expensive recipes default off");
        test.assertTrue(!Config.CURIOS_SHIELD_SLOT_ONLY.get(), "dedicated shield slot default off");

        var recipeManager = server.getRecipeManager();
        test.assertTrue(recipeManager.getRecipes().size() > 100,
                "recipes should load, got " + recipeManager.getRecipes().size());
        // The complete catalogue is synchronized, but crafting must only see active entries.
        var active = recipeManager.getAllRecipesFor(RecipeType.CRAFTING);
        for (String path : List.of("shield_gy", "shield_gy_expensive", "modular_framework", "pool_refund")) {
            var id = ResourceLocation.fromNamespaceAndPath("gytrinket", path);
            var recipe = recipeManager.byKey(id).orElseThrow();
            boolean allowed = path.equals("modular_framework") || path.equals("pool_refund");
            test.assertTrue(CraftingDisableHandler.isServerRecipeActive(recipe) == allowed,
                    "Default last-recipe filter for " + path);
            test.assertTrue(active.stream().anyMatch(holder -> holder.id().equals(id)) == allowed,
                    "Default crafting lookup for " + path);
        }

        test.assertTrue(QuickEquipEvent.isQuickEquipItem("gytrinket:shield_gy", ModItems.SHIELD_GY.get()),
                "shield_gy is a quick-equip item");
        test.assertTrue(!QuickEquipEvent.isQuickEquipItem("gytrinket:modular_framework",
                        ModItems.MODULAR_FRAMEWORK.get()),
                "modular_framework is a plain material");
        test.assertTrue(CraftingDisableHandler.requiresRecipeReload("crafting_disable.disableCraftingMode"),
                "crafting mode change requires recipe reload");
        test.assertTrue(CraftingDisableHandler.requiresRecipeReload("crafting_disable.expensiveRecipes"),
                "expensive recipe option change requires recipe reload");
        test.assertTrue(!CraftingDisableHandler.requiresRecipeReload("random_build.enabled"),
                "unrelated config does not trigger recipe reload");
        test.succeed();
    }

    /**
     * Payload ids the main mod can send while login, item sync, attribute recalculation and shield
     * updates run. A headless mock connection never completes NeoForge channel negotiation, so the
     * channels are declared ad-hoc on the fresh connection before the player joins the level.
     */
    private static final List<String> PAYLOAD_CHANNELS = List.of(
            "amplifier_links", "architect_self_destruct", "assault_attack", "attack_state", "aura_particle",
            "charged_attack", "charged_sweep_particle", "client_sync_request", "construct_shots", "config_add_item",
            "config_defs_sync", "config_delete_item", "config_mechanic_values", "config_remove_attr",
            "config_reset", "config_shield_types", "config_shield_values", "config_special_mechanic",
            "config_update", "config_value_update", "config_values_request", "config_values_sync",
            "drone_beam_fx", "electric_discharge", "energy_wave_explosion", "explosive_shield_flash",
            "first_run_mode_required", "ghost_fuselage_attack", "item_use_charge", "lightning_render",
            "projectile_scale", "random_build_equip", "reflect_particle", "reflect_shield_wave",
            "request_attributes", "request_config_data", "request_panel_data", "request_random_build",
            "request_refresh_random_pool", "request_shield_cooldown", "response_attributes",
            "response_config_data", "response_panel_data", "response_random_build", "select_play_mode",
            "set_interceptor_ammo", "set_interceptor_attack_mode", "set_interceptor_weapon",
            "shield_break_burst", "shield_decals", "shield_particle", "shield_ring",
            "simulated_explosion_fx", "siphon_infall", "siphon_particle", "sort_light_point_core",
            "swarm_energy_wave", "switch_drone_array", "sync_attack_strength", "sync_burst_firing",
            "sync_charged_attack", "sync_combo_cooldown", "sync_disabled_reasons", "sync_ghost_move_speed",
            "sync_ghost_stealth", "sync_interceptor_attack_mode", "sync_interceptor_weapon",
            "sync_light_point_core", "sync_mod_level", "sync_movement_speed_multiplier",
            "sync_player_data_snapshot", "sync_shield", "sync_token_count", "toggle_execute",
            "upgrade_consume", "upgrade_return");

    static ServerPlayer newPlayer(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(
                new GameProfile(UUID.randomUUID(), "test-mock-player"), false);
        ServerPlayer player = new ServerPlayer(server, test.getLevel(), cookie.gameProfile(),
                cookie.clientInformation()) {
            @Override
            public boolean isSpectator() {
                return false;
            }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        Set<ResourceLocation> channels = ChannelAttributes.getOrCreateAdHocChannels(connection);
        channels.add(AdvancedOpenScreenPayload.TYPE.id());
        for (String id : PAYLOAD_CHANNELS) {
            channels.add(ResourceLocation.fromNamespaceAndPath("gytrinket", id));
        }
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        test.assertTrue(player.setGameMode(GameType.SURVIVAL), "mock player switches to survival");
        player.getAbilities().invulnerable = false;
        player.onUpdateAbilities();
        player.setHealth(20.0F);
        return player;
    }

    static void equip(ServerPlayer player, Item... items) {
        var store = PlayerStoreManager.getOrCreatePlayerStore(player);
        var handler = store.getItemHandler();
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) {
                handler.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
        for (int i = 0; i < items.length; i++) {
            handler.setStackInSlot(i, new ItemStack(items[i]));
        }
        PlayerUpdateManager.triggerPlayerUpdate(player);
    }

    private static void equipSlots(ServerPlayer player, int firstSlot, Item... items) {
        var store = PlayerStoreManager.getOrCreatePlayerStore(player);
        var handler = store.getItemHandler();
        for (int i = 0; i < items.length; i++) {
            handler.setStackInSlot(firstSlot + i, new ItemStack(items[i]));
        }
        PlayerUpdateManager.triggerPlayerUpdate(player);
    }

    private static void near(GameTestHelper test, double expected, double actual, String description) {
        test.assertTrue(Math.abs(expected - actual) < 1.0E-6D,
                description + " expected " + expected + " but was " + actual);
    }
}
