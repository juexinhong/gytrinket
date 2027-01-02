package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.client.datacenter.ClientDataSnapshot;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.core.projectile.ConstructShot;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.event.LightPointStoreSyncHandler;
import com.gytrinket.gytrinket.event.PlayerUpdateManager;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.gytrinket.gytrinket.storage.datacenter.PlayerDataCenter;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("gytrinket")
@PrefixGameTestTemplate(false)
public final class WingmanSplashTests {
    @GameTest(template = "verify_empty", batch = "wingman_splash")
    public static void wingmanSplashMatchesSnapshot(GameTestHelper test) {
        var pilot = ProjectileSplashTests.newPlayer(test);
        try {
            var snapshot = new ClientDataSnapshot();
            var wingman = ModItems.WINGMAN_MODULE.get();
            var shockwave = ModItems.SHOCKWAVE_MODULE.get();
            var radius = ModItems.EXPLOSION_RADIUS_MODULE.get();
            double boosted = 1.5 * Config.getWingmanShockwaveSplashLengthMultiplier();
            check(test, pilot, snapshot, 1.5, wingman);
            check(test, pilot, snapshot, boosted, wingman, shockwave);
            check(test, pilot, snapshot, boosted * 1.1, wingman, shockwave, radius);
            var modes = new CompoundTag();
            modes.putBoolean("assaultEnabled", true);
            snapshot.loadFromNBT(modes);
            if (Math.abs(snapshot.wingmanSplashLength() - boosted * 1.1) > 1.0E-6) {
                throw new IllegalStateException("Partial snapshot lost wingman bonuses");
            }
            snapshot.reset();
            if (snapshot.wingmanSplashLength() != 1.5) {
                throw new IllegalStateException("Wingman bonuses persisted across sessions");
            }
            check(test, pilot, snapshot, 1.65, wingman, radius);
            check(test, pilot, snapshot, 1.5, shockwave); // 缺少僚机前置时，震撼弹已装备但不生效。
        } finally {
            ConstructManager.getInstance().clearPlayerData(pilot);
            ProjectileSplashTests.onlinePlayers(pilot).remove(pilot.getUUID());
            AttributeManager.clearPlayerCache(pilot);
            DisableSystem.clearPlayerData(pilot.getUUID());
            PlayerDataCenter.clearPlayerData(pilot.getUUID());
        }
        test.succeed();
    }

    private static void check(GameTestHelper test, ServerPlayer pilot, ClientDataSnapshot snapshot,
                              double expected, Item... equipment) {
        var slots = PlayerStoreManager.getOrCreatePlayerStore(pilot).getItemHandler();
        for (int i = 0; i < 3; i++) {
            slots.setStackInSlot(i, i < equipment.length ? new ItemStack(equipment[i]) : ItemStack.EMPTY);
        }
        PlayerUpdateManager.triggerPlayerUpdate(pilot);
        snapshot.loadFromNBT(LightPointStoreSyncHandler.wingmanSplashSnapshot(pilot));
        double tooltip = snapshot.wingmanSplashLength();

        // 未入世界的批量弹在结算时记录最终波长，在测试区上空引爆以免命中其他实体。
        var level = test.getLevel();
        var center = test.absoluteVec(new Vec3(2.5, 1, 2.5));
        var shot = new ExplosiveProjectile(level, pilot, 1.0F);
        shot.setPos(center.x, level.getMaxBuildHeight() - 8, center.z);
        shot.setDeltaMovement(1, 0, 0);
        shot.finishFlight();
        try {
            var getter = ConstructShot.class.getDeclaredMethod("waveLength");
            getter.setAccessible(true);
            double actual = (float) getter.invoke(shot);
            if (!(Math.abs(actual - expected) < 1.0E-6 && Math.abs(tooltip - actual) < 1.0E-6)) {
                throw new IllegalStateException("Expected " + expected + ", wave " + actual + ", tooltip " + tooltip);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
