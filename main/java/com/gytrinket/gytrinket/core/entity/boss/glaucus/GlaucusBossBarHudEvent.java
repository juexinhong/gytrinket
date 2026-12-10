package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;

import java.util.UUID;

/**
 * 蓝龙专属极简血条渲染：以纯色白色实心条显示，无任何边框、刻度、贴图或装饰。
 */
public final class GlaucusBossBarHudEvent {

    public static final int BAR_WIDTH = 182;
    public static final int BAR_HEIGHT = 5;
    public static final int BAR_COLOR_ARGB = 0xFFFFFFFF;
    private static final String GLAUCUS_NAME_KEY = "entity.gytrinket.glaucus";

    private GlaucusBossBarHudEvent() {
    }

    public static void onCustomizeBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        Minecraft mc = Minecraft.getInstance();
        LerpingBossEvent bossEvent = event.getBossEvent();
        if (!isGlaucusBossEvent(mc, bossEvent)) {
            return;
        }

        event.setCanceled(true);

        GuiGraphics guiGraphics = event.getGuiGraphics();
        int x = event.getX();
        int y = event.getY();
        float progress = Mth.clamp(bossEvent.getProgress(), 0.0F, 1.0F);
        int fillWidth = progress > 0.0F ? Math.max(1, Math.round(progress * BAR_WIDTH)) : 0;
        if (fillWidth > 0) {
            guiGraphics.fill(x, y, x + fillWidth, y + BAR_HEIGHT, BAR_COLOR_ARGB);
        }

        Component name = bossEvent.getName();
        Font font = mc.font;
        int nameX = guiGraphics.guiWidth() / 2 - font.width(name) / 2;
        int nameY = y - 9;
        guiGraphics.drawString(font, name, nameX, nameY, 0xFFFFFF);
    }

    private static boolean isGlaucusBossEvent(Minecraft mc, LerpingBossEvent bossEvent) {
        UUID eventId = bossEvent.getId();
        if (mc.level != null) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (entity instanceof GlaucusBossEntity boss
                        && boss.getBossBarId().filter(eventId::equals).isPresent()) {
                    return true;
                }
            }
        }
        return bossEvent.getColor() == BossEvent.BossBarColor.WHITE
                && bossEvent.getOverlay() == BossEvent.BossBarOverlay.PROGRESS
                && bossEvent.getName().getContents() instanceof TranslatableContents translatable
                && GLAUCUS_NAME_KEY.equals(translatable.getKey());
    }
}
