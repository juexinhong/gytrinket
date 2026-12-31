package com.gytrinket.gytrinket.client.shield;

import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class ShieldHudEvent {

    @SubscribeEvent
    public static void onRenderGameOverlay(RenderGuiLayerEvent.Post event) {
        // NeoForge posts the layer event in both survival and creative, even when vanilla skips its hearts.
        if (!event.getName().equals(VanillaGuiLayers.PLAYER_HEALTH)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null || mc.player == null || mc.player.isSpectator()) return;
        ShieldHudRenderer.getInstance().render(event.getGuiGraphics());
    }
}
