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
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class ExecutionLootTests {
    private static void check(boolean condition, String message) {
        if (!condition) throw new net.minecraft.gametest.framework.GameTestAssertException(message);
    }

    private static void siphon(LivingEntity target, Player owner, float damage) {
        DamageSource source = ModDamageTypes.getSiphonDamageSource(target.getLevel(), null);
        DamageAttributionWindow.mark(target, owner, source);
        try {
            // 与 SiphonShieldType 的施加方式一致，1.19.2 会拒绝无敌帧内的等额伤害。
            target.invulnerableTime = 0;
            target.hurt(source, damage);
            target.invulnerableTime = 0;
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

        void verify(Player owner) {
            check(deaths.size() == 1 && drops.size() == 1, "Expected one death and one drop event");
            DamageSource source = deaths.get(0);
            check(ModDamageTypes.is(source, ModDamageTypes.EXECUTE_DAMAGE) && source.getEntity() == owner
                    && source.getDirectEntity() == owner, "Wrong death source");
            LivingDropsEvent loot = drops.get(0);
            check(loot.getSource() == source && loot.isRecentlyHit() && target.getKillCredit() == owner,
                    "Loot and kill credit must belong to the same player");
            check(loot.getDrops().stream().anyMatch(item -> item.getItem().is(Items.BEEF)),
                    "Missing guaranteed drop");
        }
    }

    @GameTest(template = "verify_empty", batch = "execute_loot")
    public static void directDeathWithIndependentHealth(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        // 堕落圣骑在 LivingHurtEvent 内先调用 die，随后外层 hurt 再调用一次。
        var target = new Cow(EntityType.COW, test.getLevel()) {
            @Override public float getHealth() { return 0; }
        };
        target.setPos(Vec3.atCenterOf(test.absolutePos(new BlockPos(2, 1, 2))));
        var probe = new Probe(target);
        MinecraftForge.EVENT_BUS.register(probe);
        var source = ModDamageTypes.getSiphonDamageSource(test.getLevel(), null);
        DamageAttributionWindow.mark(target, owner, source);
        try {
            target.die(source);
            target.die(source);
            probe.verify(owner);
        } finally {
            DamageAttributionWindow.unmark(target);
            MinecraftForge.EVENT_BUS.unregister(probe);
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

    @GameTest(template = "verify_empty", batch = "execute_loot")
    public static void oneShotDeathRetainsLoot(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        var target = new SingleDeath(test.getLevel());
        target.setPos(Vec3.atCenterOf(test.absolutePos(new BlockPos(2, 1, 2))));
        var drone = new DroneConstructEntity(ModEntities.DRONE_CONSTRUCT.get(), test.getLevel()) {
            @Override public LivingEntity getOwner() { return owner; }
        };
        var probe = new Probe(target);
        MinecraftForge.EVENT_BUS.register(probe);
        try {
            siphon(target, owner, 1);
            check(target.getKillCredit() == null && probe.deaths.isEmpty(), "Premature player credit");
            target.hurt(ModDamageTypes.getDroneBulletDamageSource(test.getLevel(), null, drone), 100);
            check(target.calls == 1, "Re-entered boss death");
            probe.verify(owner);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(probe);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "execute_loot")
    public static void unrelatedHitKeepsItsSource(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        var target = test.spawn(EntityType.COW, 2, 1, 2);
        var cause = DamageSource.MAGIC;
        var probe = new Probe(target);
        MinecraftForge.EVENT_BUS.register(probe);
        DamageAttributionWindow.mark(target, owner, DamageSource.explosion((LivingEntity) null));
        try {
            target.hurt(cause, 100);
            check(probe.deaths.equals(List.of(cause)) && target.getKillCredit() == null,
                    "An unrelated hit inherited the active damage window");
        } finally {
            DamageAttributionWindow.unmark(target);
            MinecraftForge.EVENT_BUS.unregister(probe);
        }
        test.succeed();
    }

    @GameTest(template = "verify_empty", batch = "execute_loot")
    public static void honorDeathProtectionAndToggle(GameTestHelper test) {
        var owner = test.makeMockPlayer();
        var target = test.spawn(EntityType.COW, 2, 1, 2);
        var probe = new Probe(target);
        MinecraftForge.EVENT_BUS.register(probe);
        try {
            target.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            siphon(target, owner, 100);
            check(target.getHealth() == 1 && probe.deaths.isEmpty(), "Expected totem protection");
            probe.preventDeath = true;
            siphon(target, owner, 100);
            check(target.getHealth() == 2 && probe.deaths.size() == 1, "Expected one prevented death");
            check(probe.drops.isEmpty()
                    && target.getKillCredit() == null, "Canceled death leaked player credit or loot");
            probe.preventDeath = false;
            ExecuteToggleManager.toggle(owner.getUUID());
            siphon(target, owner, 100);
            check(probe.deaths.size() == 2 && ModDamageTypes.is(probe.deaths.get(1), ModDamageTypes.SIPHON_DAMAGE)
                    && probe.drops.size() == 1 && !probe.drops.get(0).isRecentlyHit(), "Disabled execution credited player");
        } finally {
            ExecuteToggleManager.removePlayer(owner.getUUID());
            MinecraftForge.EVENT_BUS.unregister(probe);
        }
        test.succeed();
    }
}
