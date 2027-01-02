package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.damage.DamageSourcesCompat;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.damage.ConstructDamageTiming;
import com.gytrinket.shared.combat.ConstructTickWindow;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.attribute.PanelStatSummary;
import com.gytrinket.gytrinket.core.burn.BurnManager;
import com.gytrinket.gytrinket.core.damage.DamageAttributionWindow;
import com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.damage.OutgoingDamage;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.explosion.EnergyWaveExplosion;
import com.gytrinket.gytrinket.core.explosion.SimulatedExplosion;
import com.gytrinket.gytrinket.core.ignite.IIgniteSource.DefaultIgniteSource;
import com.gytrinket.gytrinket.core.ignite.IgniteManager;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.items.ModItems;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class DamageAttributeTests {
    private static void set(ServerPlayer player, String name, double value) {
        AttributeManager.setDynamicAttribute(player.getUUID(), "damage_test", name, value);
    }

    private static void near(double expected, double actual, String label) {
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 0.0001) {
            throw new IllegalStateException(label + " expected " + expected + ", got " + actual);
        }
    }

    private static void hit(LivingEntity target, DamageSource source, float raw, float expected, String label) {
        target.invulnerableTime = 0;
        target.setHealth(target.getMaxHealth());
        target.hurt(source, raw);
        near(expected, target.getMaxHealth() - target.getHealth(), label);
    }

    private static void finish(GameTestHelper test, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            AttributeManager.clearPlayerDynamicAttributes(player.getUUID());
            ProjectileSplashTests.onlinePlayers(player).remove(player.getUUID());
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void groupsAndInvalidation(GameTestHelper test) {
        var owner = ProjectileSplashTests.newPlayer(test);
        var id = owner.getUUID();
        if (AttributeManager.isAttributeRegistered("global_damage")) {
            throw new IllegalStateException("Global damage may not have a base");
        }
        near(1, AttributeManager.getDamageModifiers(id).globalMultiplier(), "Default global");
        set(owner, "melee_damage", 2);
        set(owner, "melee_damage_percent", 0.2);
        AttributeManager.setDynamicAttribute(id, "other", "melee_damage_percent", 0.3);
        set(owner, "melee_damage_independent", 0.5);
        AttributeManager.setDynamicAttribute(id, "other", "melee_damage_independent", 0.2);
        set(owner, "global_damage_percent", 0.2);
        set(owner, "global_damage_independent", 0.25);
        var snapshot = AttributeManager.getDamageModifiers(id);
        near(10.8, snapshot.melee(2), "Independent factors multiply");
        near(2, snapshot.ranged(2), "No cross-application");
        near(1.5, snapshot.globalMultiplier(), "Global factors");
        var panel = PanelStatSummary.build(owner);
        near(2, panel.get(PanelStatSummary.MELEE_DAMAGE_BASE), "Panel base");
        near(170, panel.get(PanelStatSummary.MELEE_DAMAGE_BONUS), "Panel combined percentage");
        near(50, panel.get(PanelStatSummary.GLOBAL_DAMAGE_BONUS), "Panel global");
        AttributeManager.removeDynamicAttribute(id, "other", "melee_damage_independent");
        near(9, AttributeManager.getDamageModifiers(id).melee(2), "Immediate invalidation");
        AttributeManager.clearPlayerDynamicAttributes(id);
        near(2, AttributeManager.getDamageModifiers(id).melee(2), "No stale data");
        finish(test, owner);
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void meleeRangedAndPlayerExclusion(GameTestHelper test) {
        var level = test.getLevel();
        var owner = ProjectileSplashTests.newPlayer(test);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        set(owner, "melee_damage", 2);
        set(owner, "melee_damage_percent", 0.5);
        set(owner, "ranged_damage", 1);
        set(owner, "ranged_damage_percent", 0.25);
        set(owner, "ranged_damage_independent", 0.2);
        set(owner, "global_damage_percent", 0.5);
        var melee = DamageSource.playerAttack(owner);
        hit(target, melee, 2, 9, "Melee + global");
        near(6, OutgoingDamage.resolve(owner, melee, 2), "Player target excludes global");
        var shot = EntityType.SNOWBALL.create(level);
        shot.setOwner(owner);
        var indirect = DamageSource.indirectMobAttack(shot, owner);
        hit(target, indirect, 2, 6.75F, "Ranged + global");
        set(owner, "attack_damage", 1);
        set(owner, "attack_damage_percent", 0.5);
        hit(target, indirect, 2, 12.375F, "Attack then ranged then global");
        hit(target, DamageSource.explosion(owner), 2, 3, "Explosions only use global");
        hit(target, ModDamageTypes.getFinalDamageSource(level, shot, owner), 2, 2, "Forwarded hit");
        hit(target, DamageSource.MAGIC, 2, 2, "Unowned magic");
        finish(test, owner);
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void arrowUsesLaunchBonusesOnce(GameTestHelper test) {
        var level = test.getLevel();
        var owner = ProjectileSplashTests.newPlayer(test);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        set(owner, "attack_damage", 1);
        set(owner, "attack_damage_percent", 0.5);
        set(owner, "ranged_damage", 1);
        set(owner, "ranged_damage_independent", 0.5);
        set(owner, "melee_damage", 10);
        set(owner, "global_damage_percent", 1);
        var arrow = new Arrow(EntityType.ARROW, level);
        arrow.setBaseDamage(2);
        arrow.setOwner(owner);
        arrow.setPos(target.position());
        level.addFreshEntity(arrow);
        near(8.25, arrow.getBaseDamage(), "Ranged snapshot without global");
        var trident = EntityType.TRIDENT.create(level);
        trident.setOwner(owner);
        trident.setPos(target.position());
        level.addFreshEntity(trident);
        set(owner, "ranged_damage", 20);
        set(owner, "global_damage_percent", 0.5);
        hit(target, DamageSource.arrow(arrow, owner), 2, 3, "Arrow only gets global at impact");
        hit(target, DamageSource.trident(trident, owner), 2, 6.75F, "Trident uses launch-time ranged stats");
        arrow.discard();
        trident.discard();
        finish(test, owner);
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void constructAndSimulatedBlast(GameTestHelper test) {
        var level = test.getLevel();
        var owner = ProjectileSplashTests.newPlayer(test);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        var drone = ModEntities.DRONE_CONSTRUCT.get().create(level);
        drone.setOwnerUUID(owner.getUUID());
        set(owner, "melee_damage", 10);
        set(owner, "ranged_damage", 10);
        set(owner, "global_damage_independent", 1);
        hit(target, DamageSource.mobAttack(drone), 2, 4, "Construct melee");
        var source = ModDamageTypes.getDroneBulletDamageSource(level, drone, drone);
        hit(target, source, 2, 4, "Construct projectile");
        near(2, OutgoingDamage.resolve(owner, source, 2), "Construct cannot amplify player intake");
        set(owner, "explosion_damage_percent", 0.5);
        target.setHealth(target.getMaxHealth());
        SimulatedExplosion.execute(level, target.position(), 2.0, 2, DamageSource.explosion((LivingEntity) null),
                entity -> entity == target, true, owner, 0);
        near(6, target.getMaxHealth() - target.getHealth(), "Anonymous simulated explosion");
        target.setHealth(target.getMaxHealth());
        EnergyWaveExplosion.execute(level, target.getBoundingBox().getCenter(),
                new net.minecraft.world.phys.Vec3(1, 0, 0), 2, 2, DamageSource.explosion(owner), entity -> entity == target, true, owner);
        near(6, target.getMaxHealth() - target.getHealth(), "Energy wave scales once");
        finish(test, owner);
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void burnAndIgniteCredit(GameTestHelper test) {
        var first = ProjectileSplashTests.newPlayer(test);
        var second = ProjectileSplashTests.newPlayer(test);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        var ignited = test.spawn(EntityType.CREEPER, 3, 1, 2);
        var control = test.spawn(EntityType.CREEPER, 4, 1, 2);
        target.setNoAi(true);
        ignited.setNoAi(true);
        control.setNoAi(true);
        set(first, "global_damage_percent", 1);
        set(second, "global_damage_percent", 2);
        BurnManager.applyBurnChargeImmediate(target, 2, () -> first);
        BurnManager.applyBurnChargeImmediate(target, 1, () -> second);
        IgniteManager.applyIgniteTicks(ignited, "test", 1, new DefaultIgniteSource(first), 21, false);
        IgniteManager.applyIgniteTicks(control, "test", 1, new DefaultIgniteSource(null), 21, false);
        test.runAfterDelay(23, () -> {
            near(7, target.getMaxHealth() - target.getHealth(), "Two owners share a burn");
            double normal = control.getMaxHealth() - control.getHealth();
            if (normal <= 0) throw new IllegalStateException("No ignite tick");
            near(2 * normal, ignited.getMaxHealth() - ignited.getHealth(), "Ignite attribution");
            finish(test, first, second);
        });
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void splashDoesNotSquareGlobal(GameTestHelper test) {
        var level = test.getLevel();
        var owner = ProjectileSplashTests.newPlayer(test);
        ProjectileSplashTests.equip(owner, ModItems.EXPLOSION_RADIUS_MODULE.get());
        set(owner, "global_damage_percent", 1);
        var target = test.spawn(EntityType.CREEPER, 1, 1, 1);
        var nearby = test.spawn(EntityType.CREEPER, 2, 1, 1);
        target.setNoAi(true);
        nearby.setNoAi(true);
        var arrow = new Arrow(EntityType.ARROW, level);
        arrow.setOwner(owner);
        arrow.setPos(target.position());
        level.addFreshEntity(arrow);
        hit(target, DamageSource.arrow(arrow, owner), 4, 8, "Direct hit");
        arrow.discard();
        test.runAfterDelay(1, () -> {
            near(1.2, nearby.getMaxHealth() - nearby.getHealth(), "15% of four times two");
            finish(test, owner);
        });
    }

    static void linkShield(ServerPlayer victim, LivingEntity mob) {
        var saved = new CompoundTag();
        var transfers = new ListTag();
        var data = new CompoundTag();
        data.putUUID("ownerUUID", victim.getUUID());
        data.putUUID("playerUUID", victim.getUUID());
        data.putUUID("protectedEntityUUID", mob.getUUID());
        transfers.add(data);
        saved.put("gytrinket.shield_transfers", transfers);
        ShieldTransferManager.loadTransfersFromNBT(saved);
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void playersAndTransferredShield(GameTestHelper test) {
        var level = test.getLevel();
        var attacker = ProjectileSplashTests.newPlayer(test);
        var victim = ProjectileSplashTests.newPlayer(test);
        victim.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        victim.getAbilities().invulnerable = false;
        set(attacker, "global_damage_percent", 1);
        set(victim, "global_damage_percent", 2);
        // 刚登录的模拟玩家仍有出生保护。只绕过出生保护，保留真实受伤事件及护盾链。
        var source = DamageSource.OUT_OF_WORLD;
        DamageAttributionWindow.mark(victim, attacker, source);
        try {
            hit(victim, source, 2, 2, "Player receives neither global multiplier");
            ProjectileSplashTests.equip(victim, ModItems.SHIELD_GY.get());
            ShieldManager.getInstances(victim.getUUID()).get(0).completeCooldown();
            near(8, ShieldManager.getCurrentShield(victim.getUUID()), "Basic shield");
            hit(victim, source, 2, 0, "Protected player");
            near(6, ShieldManager.getCurrentShield(victim.getUUID()), "Player shield excludes global");
        } finally {
            DamageAttributionWindow.unmark(victim);
            InvincibilityMarkerManager.removeMarker(victim);
        }

        var mob = test.spawn(EntityType.CREEPER, 2, 1, 2);
        // 两次无主伤害在同一实体上嵌套时，内层结束后归属应恢复。
        var inner = DamageSource.MAGIC;
        DamageAttributionWindow.mark(mob, attacker, source);
        try {
            DamageAttributionWindow.mark(mob, victim, inner);
            try {
                near(3, OutgoingDamage.global(mob, inner, 1), "Nested owner");
                near(1, OutgoingDamage.global(mob, source, 1), "Other source must not inherit ownership");
            } finally {
                DamageAttributionWindow.unmark(mob);
            }
            near(2, OutgoingDamage.global(mob, source, 1), "Restore outer owner");
        } finally {
            DamageAttributionWindow.unmark(mob);
        }
        near(1, OutgoingDamage.global(mob, source, 1), "Closed attribution");
        linkShield(victim, mob);
        try {
            var melee = DamageSource.playerAttack(attacker);
            hit(mob, melee, 2, 0, "Transferred shield absorbs global");
            near(2, ShieldManager.getCurrentShield(victim.getUUID()), "Only attacker global applies");
            InvincibilityMarkerManager.removeMarker(mob);
            hit(mob, melee, 2, 0, "Non-piercing shield blocks overflow");
            near(0, ShieldManager.getCurrentShield(victim.getUUID()), "Transferred shield depleted");
        } finally {
            InvincibilityMarkerManager.removeMarker(mob);
            ShieldTransferManager.clearTransferForEntity(mob.getUUID());
        }
        finish(test, attacker, victim);
    }

    @GameTest(template = "verify_empty", batch = "outgoing_damage")
    public static void compensationIsAppliedOncePerConstructHit(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var owner = ProjectileSplashTests.newPlayer(test);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        var attacker = ModEntities.SWARM_CONSTRUCT.get().create(level);
        attacker.setOwnerUUID(owner.getUUID());
        set(owner, "global_damage_percent", 0.5);
        var field = ConstructDamageTiming.class.getDeclaredField("WINDOW");
        field.setAccessible(true);
        var window = (ConstructTickWindow) field.get(null);
        window.reset();
        try {
            for (int i = 0; i < 20; i++) window.sample(100_000_000L);
            var swarm = ModDamageTypes.getSwarmDamageSource(level, attacker);
            hit(target, swarm, 2, 6, "Global plus construct lag compensation");
            near(2, OutgoingDamage.global(owner, swarm, 2), "Players are excluded");
            near(3, OutgoingDamage.global(target, DamageSource.playerAttack(owner), 2), "No player compensation");
            target.setHealth(target.getMaxHealth());
            SimulatedExplosion.execute(level, target.position(), 2, 2, DamageSource.explosion(attacker),
                    entity -> entity == target, true, owner);
            near(6, target.getMaxHealth() - target.getHealth(), "Hidden explosion source");
        } finally {
            window.reset();
            AttributeManager.clearPlayerDynamicAttributes(owner.getUUID());
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "weighted_compensation")
    public static void mixedTimingUsesHitWeights(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var owner = ProjectileSplashTests.newPlayer(test);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        var blast = test.spawn(EntityType.CREEPER, 2, 1, 4);
        var recovery = test.spawn(EntityType.CREEPER, 4, 1, 2);
        recovery.setNoAi(true);
        target.setNoAi(true);
        blast.setNoAi(true);
        var attacker = ModEntities.SWARM_CONSTRUCT.get().create(level);
        attacker.setOwnerUUID(owner.getUUID());
        set(owner, "global_damage_percent", 0.5);
        var field = ConstructDamageTiming.class.getDeclaredField("WINDOW");
        field.setAccessible(true);
        var window = (ConstructTickWindow) field.get(null);
        SecondaryDamageMerger.HitApplier apply = (victim, amount) -> {
            near(3, amount, "Preserve raw batch total");
            var source = ModDamageTypes.getSwarmDamageSource(level, attacker);
            victim.invulnerableTime = 0;
            SecondaryDamageMerger.hurt(victim, source, amount);
            var other = ModDamageTypes.getSwarmDamageSource(level, attacker);
            near(1.5 * window.multiplier(), OutgoingDamage.global(victim, other, 1), "Nested hit source");
            near(1, OutgoingDamage.global(owner, source, 1), "Players excluded");
        };
        window.reset();
        try {
            SecondaryDamageMerger.accumulate(target, "weighted_arc", 1, owner, apply);
            // A player-owned blast applies immediately, then collects subsequent hits.
            for (int i = 0; i < 2; i++) {
                SimulatedExplosion.execute(level, blast.position(), 2, 1, DamageSource.explosion(attacker),
                        entity -> entity == blast, true, owner, 0, "weighted_blast");
            }
            near(1.5, blast.getMaxHealth() - blast.getHealth(), "Immediate blast");
            for (int i = 0; i < 20; i++) window.sample(100_000_000L);
            SecondaryDamageMerger.accumulate(target, "weighted_arc", 2, owner, apply);
            SimulatedExplosion.execute(level, blast.position(), 2, 2, DamageSource.explosion(attacker),
                    entity -> entity == blast, true, owner, 0, "weighted_blast");
            window.reset();
            long stamp = 1;
            for (int i = 0; i < 36; i++) {
                long duration = i < 32 ? 60_000_000L : 45_000_000L;
                window.begin(stamp);
                window.sample(duration);
                stamp += duration;
            }
            window.begin(stamp);
            near(0.6, window.multiplier(), "Four catch-up ticks");
            SecondaryDamageMerger.accumulate(recovery, "weighted_recovery", 3, owner, apply);
        } finally {
            window.reset();
        }
        test.runAfterDelay(14, () -> {
            near(7.5, target.getMaxHealth() - target.getHealth(), "1.5 * (1 + 2 * 2)");
            near(9, blast.getMaxHealth() - blast.getHealth(), "Immediate + weighted anonymous blast");
            near(2.7, recovery.getMaxHealth() - recovery.getHealth(), "Discount survives merging and reset");
            finish(test, owner);
        });
    }

    @GameTest(template = "verify_empty", batch = "missile_compensation")
    public static void missileScaleSurvivesImpactAndFlush(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var owner = ProjectileSplashTests.newPlayer(test);
        var target = test.spawn(EntityType.CREEPER, 2, 1, 2);
        target.setNoAi(true);
        set(owner, "global_damage_percent", 0.5);
        var missile = ModEntities.TURRET_MISSILE.get().create(level);
        // 导弹在发射炮台消失后命中，仍应保留原始直接伤害实体。
        var source = DamageSourcesCompat.explosion(missile, null);
        var field = ConstructDamageTiming.class.getDeclaredField("WINDOW");
        field.setAccessible(true);
        var window = (ConstructTickWindow) field.get(null);
        var merge = Config.SECONDARY_DAMAGE_MERGE_ENABLED;
        // Forge 的 ConfigValue.set 会在每次切换时写盘，文件监听器可能读到半份 TOML。
        // 测试只覆盖此项的内存缓存，退出时恢复原值（包括尚未读取的 null）。
        var cached = net.minecraftforge.common.ForgeConfigSpec.ConfigValue.class.getDeclaredField("cachedValue");
        cached.setAccessible(true);
        Object saved = cached.get(merge);
        window.reset();
        try {
            for (int j = 0; j < 20; j++) window.sample(100_000_000L);
            cached.set(merge, false);
            if (merge.get()) throw new AssertionError("Merge override failed");
            SimulatedExplosion.execute(level, target.position(), 2, 2, source, e -> e == target, true,
                    owner, 0, "turret_missile_blast", java.util.Set.of(), null, 0.5);
            near(1.5, target.getMaxHealth() - target.getHealth(), "Unmerged catch-up shot");
            cached.set(merge, true);
            if (!merge.get()) throw new AssertionError("Merge restore failed");
            SimulatedExplosion.execute(level, target.position(), 2, 2, source, e -> e == target, true,
                    owner, 0, "turret_missile_blast", java.util.Set.of(), null, 1.25);
            near(5.25, target.getMaxHealth() - target.getHealth(), "First impact has its own launch rate");
            SimulatedExplosion.execute(level, target.position(), 2, 1, source, e -> e == target, true,
                    owner, 0, "turret_missile_blast", java.util.Set.of(), null, 2);
            SimulatedExplosion.execute(level, target.position(), 2, 2, source, e -> e == target, true,
                    owner, 0, "turret_missile_blast", java.util.Set.of(), null, 0.5);
            near(5.25, target.getMaxHealth() - target.getHealth(), "Delayed impacts must wait");
        } finally {
            cached.set(merge, saved);
            window.reset();
        }
        test.runAfterDelay(14, () -> {
            near(9.75, target.getMaxHealth() - target.getHealth(), "Two different launch rates in one batch");
            finish(test, owner);
        });
    }
}
