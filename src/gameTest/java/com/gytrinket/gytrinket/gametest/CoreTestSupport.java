package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.storage.datacenter.PlayerDataCenter;
import com.gytrinket.gytrinket.storage.datacenter.PlayerDataStorage;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

public final class CoreTestSupport {
    private CoreTestSupport() {}

    // GameTestHelper in 1.19.2 does not have assertTrue.
    public static void check(GameTestHelper test, boolean condition, String message) {
        if (!condition) test.fail(message);
    }

    static void releasePlayer(ServerPlayer player) {
        ProjectileSplashTests.onlinePlayers(player).remove(player.getUUID());
        PlayerDataCenter.clearPlayerData(player.getUUID());
        PlayerDataStorage.get(player.getServer()).removePlayerData(player.getUUID());
    }
}
