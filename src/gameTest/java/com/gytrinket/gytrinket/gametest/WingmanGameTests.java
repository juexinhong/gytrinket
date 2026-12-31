package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class WingmanGameTests {
    @GameTest(template = "empty")
    public static void sharedScanPreservesLocalRange(GameTestHelper test) {
        var level = test.getLevel();
        var owner = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "wing-owner"));
        var origin = test.absoluteVec(new Vec3(3, 50, 3));
        owner.setPos(origin);
        owner.setYRot(0);
        level.addNewPlayer(owner);
        var cache = ConstructGroupCache.getInstance();
        var first = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        var second = ModEntities.WINGMAN_CONSTRUCT.get().create(level);
        var enemy = EntityType.HUSK.create(level);
        try {
            first.setPos(origin);
            second.setPos(origin.add(3, 0, 0));
            for (var wing : List.of(first, second)) {
                wing.setOwnerUUID(owner.getUUID());
                wing.setAttackCooldown(100);
                wing.setNoGravity(true);
                wing.setYRot(0);
                level.addFreshEntity(wing);
            }
            enemy.setNoAi(true);
            enemy.setPos(origin.add(22, 0, 0));
            level.addFreshEntity(enemy);
            var scan = cache.wingmanScan(owner, origin, 20);
            test.assertTrue(scan == cache.wingmanScan(owner, second.position(), 20), "Nearby scans not shared");
            test.assertTrue(scan.allies().containsAll(List.of(first, second)) && scan.targets().contains(enemy)
                    && !scan.targets().contains(first), "Wingman allies and targets mixed");
            first.tick();
            second.tick();
            test.assertTrue(first.getYRot() == 0 && second.getYRot() < 0, "Shared scan changed local targeting");
            enemy.setPos(origin.add(26, 0, 0));
            second.setYRot(0);
            second.tick();
            test.assertTrue(second.getYRot() < 0, "Live target lost on leaving scan range");
            enemy.discard();
            second.setYRot(0);
            second.tick();
            test.assertTrue(second.getYRot() == 0, "Removed target retained by scan or memory");
            var wider = cache.wingmanScan(owner, origin.add(6, 0, 0), 20);
            test.assertTrue(scan != wider, "Incomplete scan reused");
            test.assertTrue(wider == cache.wingmanScan(owner, origin.add(-3, 0, 0), 20),
                    "Opposite flank evicted within the same tick");
            var distant = cache.wingmanScan(owner, origin.add(100, 0, 0), 20);
            test.assertTrue(distant != wider && !distant.allies().contains(first),
                    "Distant group extended the scan without a bound");
        } finally {
            first.discard();
            second.discard();
            enemy.discard();
            cache.clearPlayerCache(owner.getUUID());
            owner.discard();
        }
        test.succeed();
    }
}
