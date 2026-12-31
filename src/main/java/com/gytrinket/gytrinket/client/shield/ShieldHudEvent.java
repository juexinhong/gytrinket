package com.gytrinket.gytrinket.client.shield;



import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class ShieldHudEvent {

    @SubscribeEvent
    public static void onRenderGameOverlay(RenderGuiOverlayEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null || mc.player == null || mc.player.isSpectator()) return;
        var overlay = event.getOverlay().id();
        var layer = mc.gameMode != null && mc.gameMode.canHurtPlayer() && mc.getCameraEntity() == mc.player
                ? VanillaGuiOverlay.PLAYER_HEALTH : VanillaGuiOverlay.HOTBAR;
        if (overlay.equals(layer.type().id())) {
            ShieldHudRenderer.getInstance().render(event.getPoseStack());
        }
    }
}
