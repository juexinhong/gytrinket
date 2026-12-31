package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.event.PlayerUpdateManager;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class ProjectileSplashTests {
    static ServerPlayer newPlayer(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var profile = new GameProfile(UUID.randomUUID(), "SplashTest");
        var player = new ServerPlayer(server, level, profile, null);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        // The 1.19.2 GameTestServer has no profile cache for placeNewPlayer.
        // Only the server-side lookup by UUID is needed by the projectile and equipment handlers.
        new ServerGamePacketListenerImpl(server, connection, player);
        onlinePlayers(player).put(player.getUUID(), player);
        return player;
    }

    @SuppressWarnings("unchecked")
    static Map<UUID, ServerPlayer> onlinePlayers(ServerPlayer owner) {
        try {
            var field = PlayerList.class.getDeclaredField("playersByUUID");
            field.setAccessible(true);
            return (Map<UUID, ServerPlayer>) field.get(owner.getServer().getPlayerList());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    static void equip(ServerPlayer owner, Item module) {
        var slots = PlayerStoreManager.getOrCreatePlayerStore(owner).getItemHandler();
        slots.setStackInSlot(0, new ItemStack(module));
        PlayerUpdateManager.triggerPlayerUpdate(owner);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    private static void near(double expected, double actual, String message) {
        check(Math.abs(expected - actual) < 1.0E-5, message + " expected " + expected + ", got " + actual);
    }

    @GameTest(template = "verify_empty", batch = "projectile_splash")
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
        check(pierced.hurt(DamageSource.arrow(arrow, owner), 8), "Earlier, stronger hit");
        check(direct.hurt(DamageSource.arrow(arrow, owner), 4), "Arrow deals direct damage");
        arrow.discard();
        test.runAfterDelay(1, () -> {
            near(16, direct.getHealth(), "Direct hit is excluded even when marked hostile");
            near(12, pierced.getHealth(), "Pierced targets do not take a second hit");
            near(19.4, nearby.getHealth(), "15% splash within (2 + 0.5 * sqrt(4)) * 1.1 blocks");
            near(neutral.getMaxHealth(), neutral.getHealth(), "Unmarked passive mob is protected");
            near(20, outside.getHealth(), "Outside the scaled radius");
            onlinePlayers(owner).remove(owner.getUUID());
            test.succeed();
        });
    }

    @GameTest(template = "verify_empty", batch = "projectile_suppression")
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
            check(direct.hurt(DamageSource.indirectMobAttack(projectile, owner), 1), "Projectile hits");
        }
        direct.invulnerableTime = 0;
        check(direct.hurt(DamageSource.arrow(damageOnly, owner).setExplosion(), 1),
                "Custom explosive deals tagged damage without a level explosion");
        damageOnly.discard();
        unloading.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
        MinecraftForge.EVENT_BUS.post(new ProjectileImpactEvent(wallHit, new BlockHitResult(
                wallHit.position(), net.minecraft.core.Direction.UP, wallHit.blockPosition(), false)));
        wallHit.discard();
        tagged.discard();
        explosive.discard();
        // Some mods remove the round before creating its own explosion.
        MinecraftForge.EVENT_BUS.post(new ExplosionEvent.Start(level, new Explosion(level, explosive,
                0, 0, 0, 2, false, Explosion.BlockInteraction.NONE)));
        test.runAfterDelay(1, () -> {
            near(20, nearby.getHealth(), "No secondary hit for an explosive or surviving projectile");
            piercing.discard();
            test.runAfterDelay(1, () -> {
                near(20, nearby.getHealth(), "Discard on a later tick cannot replay an old hit");
                onlinePlayers(owner).remove(owner.getUUID());
                test.succeed();
            });
        });
    }
}
