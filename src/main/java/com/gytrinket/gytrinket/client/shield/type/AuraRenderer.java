package com.gytrinket.gytrinket.client.shield.type;

import com.gytrinket.gytrinket.gytrinket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.client.event.RenderLevelStageEvent;

@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class AuraRenderer {
    private AuraRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        ShieldGroundRenderer.render(event, ShieldGroundRenderer.Style.AURA);
    }
}
