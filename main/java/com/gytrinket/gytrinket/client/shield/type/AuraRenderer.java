package com.gytrinket.gytrinket.client.shield.type;

import com.gytrinket.gytrinket.gytrinket;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class AuraRenderer {
    private AuraRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        ShieldGroundRenderer.render(event, ShieldGroundRenderer.Style.AURA);
    }
}
