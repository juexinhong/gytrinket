package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.attack_mode.ExecuteToggleManager;
import com.gytrinket.gytrinket.core.damage.DamageAttributionWindow;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class ExecutionLootTests {
    private static void siphon(LivingEntity target, Player owner, float damage) {
        DamageSource source = ModDamageTypes.getSiphonDamageSource(target.level(), null);
        DamageAttributionWindow.mark(target, owner, source);
        try {
            target.hurt(source, damage);
        } finally {
            DamageAttributionWindow.unmark(target);
        }
    }

    public static final class Probe {
        final LivingEntity target;
        final List<DamageSource> deaths = new ArrayList<>();
        final List<LivingDropsEvent> drops = new ArrayList<>();
        boolean preventDeath;

        Probe(LivingEntity target) {
            this.target = target;
        }

        @SubscribeEvent(receiveCanceled = true)
        public void onDeath(LivingDeathEvent event) {
            if (event.getEntity() != target) return;
            deaths.add(event.getSource());
            if (preventDeath) {
                event.setCanceled(true);
                target.setHealth(2);
            }
        }

        @SubscribeEvent
        public void onDrops(LivingDropsEvent event) {
            if (event.getEntity() == target) drops.add(event);
        }

        void verify(GameTestHelper test, Player owner) {
            test.assertTrue(deaths.size() == 1 && drops.size() == 1, "Expected one death and one drop event");
            DamageSource source = deaths.get(0);
            test.assertTrue(source.is(ModDamageTypes.EXECUTE_DAMAGE) && source.getEntity() == owner
                    && source.getDirectEntity() == owner, "Wrong death source");
            LivingDropsEvent loot = drops.get(0);
            test.assertTrue(loot.getSource() == source && loot.isRecentlyHit() && target.getKillCredit() == owner,
                    "Loot and kill credit must belong to the same player");
            test.assertTrue(loot.getDrops().stream().anyMatch(item -> item.getItem().is(Items.BEEF)),
                    "Missing guaranteed drop");
        }
    }

    @GameTest(template = "empty", batch = "execute_loot")
    public static void directDeathWithIndependentHealth(GameTestHelper test) {
        var owner = test.makeMockPlayer(GameType.SURVIVAL);
        // 堕落圣骑在 LivingHurtEvent 内先调用 die，随后外层 hurt 再调用一次。
        var target = new Cow(EntityType.COW, test.getLevel()) {
            @Override public float getHealth() { return 0; }
        };
        target.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        var probe = new Probe(target);
        NeoForge.EVENT_BUS.register(probe);
        var source = ModDamageTypes.getSiphonDamageSource(test.getLevel(), null);
        DamageAttributionWindow.mark(target, owner, source);
        try {
            target.die(source);
            target.die(source);
            probe.verify(test, owner);
        } finally {
            DamageAttributionWindow.unmark(target);
            NeoForge.EVENT_BUS.unregister(probe);
        }
        test.succeed();
    }

    // 世界吞噬者只允许第一次最终死亡结算本体掉落。
    private static final class SingleDeath extends Cow {
        int calls;

        SingleDeath(Level level) {
            super(EntityType.COW, level);
        }

        @Override
        public void die(DamageSource source) {
            if (++calls == 1) super.die(source);
        }
    }

    @GameTest(template = "empty", batch = "execute_loot")
    public static void oneShotDeathRetainsLoot(GameTestHelper test) {
        var owner = test.makeMockPlayer(GameType.SURVIVAL);
        var target = new SingleDeath(test.getLevel());
        target.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        var drone = new DroneConstructEntity(ModEntities.DRONE_CONSTRUCT.get(), test.getLevel()) {
            @Override public LivingEntity getOwner() { return owner; }
        };
        var probe = new Probe(target);
        NeoForge.EVENT_BUS.register(probe);
        try {
            siphon(target, owner, 1);
            test.assertTrue(target.getKillCredit() == null && probe.deaths.isEmpty(), "Premature player credit");
            target.hurt(ModDamageTypes.getDroneBulletDamageSource(test.getLevel(), null, drone), 100);
            test.assertTrue(target.calls == 1, "Re-entered boss death");
            probe.verify(test, owner);
        } finally {
            NeoForge.EVENT_BUS.unregister(probe);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "execute_loot")
    public static void unrelatedHitKeepsItsSource(GameTestHelper test) {
        var owner = test.makeMockPlayer(GameType.SURVIVAL);
        var target = test.spawn(EntityType.COW, 2, 1, 2);
        var cause = test.getLevel().damageSources().magic();
        var probe = new Probe(target);
        NeoForge.EVENT_BUS.register(probe);
        DamageAttributionWindow.mark(target, owner, test.getLevel().damageSources().explosion(null));
        try {
            target.hurt(cause, 100);
            test.assertTrue(probe.deaths.equals(List.of(cause)) && target.getKillCredit() == null,
                    "An unrelated hit inherited the active damage window");
        } finally {
            DamageAttributionWindow.unmark(target);
            NeoForge.EVENT_BUS.unregister(probe);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "execute_loot")
    public static void honorDeathProtectionAndToggle(GameTestHelper test) {
        var owner = test.makeMockPlayer(GameType.SURVIVAL);
        var target = test.spawn(EntityType.COW, 2, 1, 2);
        var probe = new Probe(target);
        NeoForge.EVENT_BUS.register(probe);
        try {
            target.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            siphon(target, owner, 100);
            test.assertTrue(target.isAlive() && probe.deaths.isEmpty(), "Bypassed totem");
            probe.preventDeath = true;
            siphon(target, owner, 100);
            test.assertTrue(target.getHealth() == 2 && probe.deaths.size() == 1 && probe.drops.isEmpty()
                    && target.getKillCredit() == null, "Canceled death leaked player credit or loot");
            probe.preventDeath = false;
            ExecuteToggleManager.toggle(owner.getUUID());
            siphon(target, owner, 100);
            test.assertTrue(probe.deaths.size() == 2 && probe.deaths.get(1).is(ModDamageTypes.SIPHON_DAMAGE)
                    && probe.drops.size() == 1 && !probe.drops.get(0).isRecentlyHit(), "Disabled execution credited player");
        } finally {
            ExecuteToggleManager.removePlayer(owner.getUUID());
            NeoForge.EVENT_BUS.unregister(probe);
        }
        test.succeed();
    }
}
