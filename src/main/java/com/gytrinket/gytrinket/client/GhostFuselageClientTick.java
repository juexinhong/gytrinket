package com.gytrinket.gytrinket.client;

import com.gytrinket.shared.combat.GhostMovement;
import com.gytrinket.gytrinket.core.defs.DefsClientView;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.SyncGhostMoveSpeedMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;
import com.gytrinket.gytrinket.network.NetworkHandler;

// 位置由客户端逐刻采样。沿用 0/1 协议，只在状态切换或玩家实例改变时发送。
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class GhostFuselageClientTick {
    private static final GhostMovement MOVEMENT = new GhostMovement();
    private static LocalPlayer sampledPlayer;
    private static int lastTick;
    private static float lastSentState = -1;

    private GhostFuselageClientTick() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != sampledPlayer) {
            sampledPlayer = player;
            MOVEMENT.reset();
            lastSentState = -1;
            lastTick = -1;
        }
        if (player == null || mc.isPaused() || lastTick == player.tickCount) return;
        lastTick = player.tickCount;

        double dx = player.getX() - player.xOld;
        double dy = player.getY() - player.yOld;
        double dz = player.getZ() - player.zOld;
        double speedSquared = dx * dx + dy * dy + dz * dz;
        double threshold = GhostMovement.stationary(speedSquared) ? 0 : DefsClientView.clientResolveMechanicValue(player, "ghost_fuselage_items",
                "move_speed_threshold",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "ghost_fuselage_items", "move_speed_threshold", 0.275));
        float fastState = MOVEMENT.update(speedSquared, threshold) ? 1 : 0;
        if (fastState != lastSentState) {
            NetworkHandler.INSTANCE.sendToServer(new SyncGhostMoveSpeedMessage(fastState));
            lastSentState = fastState;
        }
    }
}
