package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 蓝龙专属血条与出场/生成 Boss 名横幅渲染：
 * <ul>
 *   <li>血条：贴屏幕顶边（多血条时贴上一个血条底边），无名称文本，暗蓝色最大生命底层 + 发光蓝色当前血量条；</li>
 *   <li>出场/生成横幅：在屏幕中上位置显示 Boss 名，白到红渐变、逐渐加强抖动、透明度渐入后渐出。</li>
 * </ul>
 */
public final class GlaucusBossBarHudEvent {

    public static final int BAR_WIDTH = 182;
    public static final int BAR_HEIGHT = 3;
    /** 蓝龙血条主色（纯蓝） */
    public static final int BAR_COLOR_ARGB = 0xFF2FA8FF;
    /** 蓝龙血条最大生命值底层（暗蓝色） */
    public static final int BAR_BG_COLOR_ARGB = 0xFF0A1D3D;

    /** 出场/生成 Boss 名横幅总时长（秒） */
    public static final float BANNER_DURATION_SEC = 2.4F;
    private static final int VANILLA_FIRST_BAR_Y = 12;
    private static final int VANILLA_BAR_INCREMENT = 19;
    private static final int VANILLA_BAR_HEIGHT = 5;

    private static final String GLAUCUS_NAME_KEY = "entity.gytrinket.glaucus";

    private static ClientLevel lastTrackedLevel = null;
    private static final List<GlaucusBossEntity> trackedBosses = new ArrayList<>();
    private static boolean bossesDirty;
    private static final Set<UUID> announcedBossIds = new HashSet<>();
    private static Component activeBannerTitle = null;
    private static long activeBannerStartNanos = 0L;

    // 单帧多血条紧贴布局追踪
    private static long lastBarFrameKey = Long.MIN_VALUE;
    private static int lastGlaucusBottomY = 0;
    private static int expectedNextYFromGlaucus = Integer.MIN_VALUE;

    private GlaucusBossBarHudEvent() {
    }

    // 加入事件发生在实体正式插入之前。等到下一次 HUD 查询时再读取实际列表，兼容取消加入和同 ID 替换。
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof GlaucusBossEntity) bossesDirty = true;
    }

    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof GlaucusBossEntity) bossesDirty = true;
    }

    public static void onCustomizeBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        Minecraft mc = Minecraft.getInstance();
        LerpingBossEvent bossEvent = event.getBossEvent();
        syncLevelTracking(mc);
        if (!isGlaucusBossEvent(bossEvent)) {
            return;
        }

        event.setCanceled(true);
        if (announcedBossIds.add(bossEvent.getId())) startBanner(bossEvent.getName());

        GuiGraphics guiGraphics = event.getGuiGraphics();
        int x = (guiGraphics.guiWidth() - BAR_WIDTH) / 2;
        int eventY = event.getY();
        long frameKey = mc.level != null ? mc.level.getGameTime() : 0L;
        if (eventY <= VANILLA_FIRST_BAR_Y) {
            lastBarFrameKey = frameKey;
            expectedNextYFromGlaucus = Integer.MIN_VALUE;
        }

        int barY;
        if (eventY <= VANILLA_FIRST_BAR_Y) {
            // 仅蓝龙血条或首个血条：紧贴屏幕顶边
            barY = 0;
        } else if (lastBarFrameKey == frameKey && eventY == expectedNextYFromGlaucus) {
            // 上一条同样是蓝龙血条：紧贴其底边
            barY = lastGlaucusBottomY;
        } else {
            // 上一条为原版血条：原版每条增量为 19，上条底边位于 eventY - 19 + 5 = eventY - 14
            barY = Math.max(0, eventY - (VANILLA_BAR_INCREMENT - VANILLA_BAR_HEIGHT));
        }

        int barBottom = barY + BAR_HEIGHT;
        // 供下一条蓝龙血条紧贴底边，同时保证若下一条为原版血条（名称在 nextY - 9）不重叠
        int nextIncrement = Math.max(BAR_HEIGHT, (barBottom + 10) - eventY);
        event.setIncrement(nextIncrement);
        lastBarFrameKey = frameKey;
        lastGlaucusBottomY = barBottom;
        expectedNextYFromGlaucus = eventY + nextIncrement;

        float progress = Mth.clamp(bossEvent.getProgress(), 0.0F, 1.0F);
        int fillWidth = progress > 0.0F ? Math.max(1, Math.round(progress * BAR_WIDTH)) : 0;

        // 1. 暗蓝色最大生命值底层（无描边，完整宽度）
        guiGraphics.fill(x, barY, x + BAR_WIDTH, barBottom, BAR_BG_COLOR_ARGB);

        // 2. 纯蓝色实心当前血量条（无发光、无描边）
        if (fillWidth > 0) {
            guiGraphics.fill(x, barY, x + fillWidth, barBottom, BAR_COLOR_ARGB);
        }
    }

    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        syncLevelTracking(mc);
        if (mc.level == null) {
            return;
        }

        // 兼顾直接生成与信标入场：发现新的存活蓝龙即触发一次屏幕中上 Boss 名横幅
        for (GlaucusBossEntity boss : trackedBosses) {
            if (boss.isAlive() && boss.deathTime == 0) {
                UUID key = boss.getBossBarId().orElse(boss.getUUID());
                if (announcedBossIds.add(key)) startBanner(boss.getDisplayName());
            }
        }

        if (activeBannerTitle == null) {
            return;
        }
        float elapsedSec = (System.nanoTime() - activeBannerStartNanos) * 1.0E-9F;
        if (elapsedSec < 0.0F || elapsedSec >= BANNER_DURATION_SEC) {
            activeBannerTitle = null;
            return;
        }

        float t = elapsedSec / BANNER_DURATION_SEC;
        float alpha = computeBannerAlpha(t);
        int alphaByte = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        if (alphaByte <= 3) {
            return;
        }

        int rgb = computeBannerColorRgb(t);
        int argb = (alphaByte << 24) | (rgb & 0x00FFFFFF);
        float shakeAmp = computeBannerShakeAmplitude(t);
        float dx = Mth.sin(elapsedSec * 97.0F) * shakeAmp + Mth.cos(elapsedSec * 163.0F) * (shakeAmp * 0.45F);
        float dy = Mth.cos(elapsedSec * 113.0F) * shakeAmp + Mth.sin(elapsedSec * 179.0F) * (shakeAmp * 0.45F);

        GuiGraphics guiGraphics = event.getGuiGraphics();
        Font font = mc.font;
        int textWidth = font.width(activeBannerTitle);
        float scale = 2.6F;
        float centerX = guiGraphics.guiWidth() * 0.5F + dx;
        float centerY = guiGraphics.guiHeight() * 0.24F + dy;

        PoseStack pose = guiGraphics.pose();
        pose.pushPose();
        RenderSystem.enableBlend();
        pose.translate(centerX, centerY, 0.0F);
        pose.scale(scale, scale, 1.0F);
        int drawX = Math.round(-textWidth * 0.5F);
        int drawY = Math.round(-font.lineHeight * 0.5F);

        // 轻度暗红柔光投影增强层次感
        int shadowAlpha = Mth.clamp(Math.round(alpha * 110.0F), 0, 255);
        if (shadowAlpha > 3) {
            int shadowColor = (shadowAlpha << 24) | 0x450508;
            guiGraphics.drawString(font, activeBannerTitle, drawX + 1, drawY + 1, shadowColor, false);
        }
        guiGraphics.drawString(font, activeBannerTitle, drawX, drawY, argb, true);
        pose.popPose();
    }

    /** 横幅透明度曲线：渐入 [0, 0.22] -> 保持 [0.22, 0.72] -> 渐出 [0.72, 1.0] */
    public static float computeBannerAlpha(float progress) {
        float t = Mth.clamp(progress, 0.0F, 1.0F);
        if (t < 0.22F) {
            float u = t / 0.22F;
            return u * u * (3.0F - 2.0F * u);
        }
        if (t > 0.72F) {
            float u = (1.0F - t) / 0.28F;
            return u * u * (3.0F - 2.0F * u);
        }
        return 1.0F;
    }

    /** 横幅文字颜色：由纯白（0xFFFFFF）平滑渐变至鲜红（0xFF2020） */
    public static int computeBannerColorRgb(float progress) {
        float u = Mth.clamp((progress - 0.10F) / 0.75F, 0.0F, 1.0F);
        float s = u * u * (3.0F - 2.0F * u);
        int r = 255;
        int g = Math.round(Mth.lerp(s, 255.0F, 32.0F));
        int b = Math.round(Mth.lerp(s, 255.0F, 32.0F));
        return (r << 16) | (g << 8) | b;
    }

    /** 横幅抖动幅度（像素）：随进度逐渐加强 */
    public static float computeBannerShakeAmplitude(float progress) {
        float t = Mth.clamp(progress, 0.0F, 1.0F);
        return 3.6F * t * t;
    }

    private static void syncLevelTracking(Minecraft mc) {
        if (mc.level != lastTrackedLevel) {
            lastTrackedLevel = mc.level;
            bossesDirty = true;
            announcedBossIds.clear();
            activeBannerTitle = null;
            lastBarFrameKey = Long.MIN_VALUE;
            expectedNextYFromGlaucus = Integer.MIN_VALUE;
        }
        if (!bossesDirty) return;
        trackedBosses.clear();
        if (mc.level != null) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (entity instanceof GlaucusBossEntity boss) trackedBosses.add(boss);
            }
        }
        bossesDirty = false;
    }

    private static void startBanner(Component displayName) {
        activeBannerTitle = displayName != null ? displayName : Component.translatable(GLAUCUS_NAME_KEY);
        activeBannerStartNanos = System.nanoTime();
    }

    private static boolean isGlaucusBossEvent(LerpingBossEvent bossEvent) {
        UUID eventId = bossEvent.getId();
        for (GlaucusBossEntity boss : trackedBosses) {
            if (eventId.equals(boss.getBossBarId().orElse(null))) return true;
        }
        return bossEvent.getColor() == BossEvent.BossBarColor.WHITE
                && bossEvent.getOverlay() == BossEvent.BossBarOverlay.PROGRESS
                && bossEvent.getName().getContents() instanceof TranslatableContents translatable
                && GLAUCUS_NAME_KEY.equals(translatable.getKey());
    }
}
