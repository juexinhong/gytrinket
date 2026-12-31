package com.gytrinket.gytrinket.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * 简洁科幻切角按钮（蓝色系动态滚动色相边框，无额外加亮边角）。
 */
public class SciFiButton extends Button {

    private final UIRenderer renderer;
    private int accentOverride;
    private boolean primary;
    private Component tooltipLabel;

    private SciFiButton(int x, int y, int width, int height, Component message, OnPress onPress,
                        UIRenderer renderer, int accentOverride, boolean primary) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.renderer = renderer;
        this.accentOverride = accentOverride;
        this.primary = primary;
    }

    public void setAccentOverride(int accentOverride) {
        this.accentOverride = accentOverride;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();
        int cut = Math.min(4, h / 3);
        int accent = accentOverride != 0 ? accentOverride : renderer.getAccentColor();

        boolean hovered = this.isHoveredOrFocused();
        if (!this.active) {
            ScreenUtils.fillChamferRect(g, x, y, w, h, cut, ThemeColors.BUTTON_DISABLED_COLOR);
            ScreenUtils.drawChamferRectStatic(g, x, y, w, h, cut, ThemeColors.BUTTON_DISABLED_BORDER);
        } else if (primary) {
            int fill = hovered ? ScreenUtils.withAlpha(accent, 95) : ScreenUtils.withAlpha(accent, 52);
            ScreenUtils.fillChamferRect(g, x, y, w, h, cut, fill, ScreenUtils.withAlpha(accent, hovered ? 65 : 30));
            ScreenUtils.drawChamferRect(g, x, y, w, h, cut, ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
        } else {
            int base = hovered ? ThemeColors.BUTTON_HOVER_COLOR : ThemeColors.BUTTON_COLOR;
            ScreenUtils.fillChamferRect(g, x, y, w, h, cut, base);
            ScreenUtils.drawChamferRect(g, x, y, w, h, cut, ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
        }

        Component message = this.getMessage();
        Minecraft mc = Minecraft.getInstance();
        int textSpace = Math.max(0, w - 8);
        int fullWidth = mc.font.width(message);
        boolean clipped = fullWidth > textSpace;
        Component fullLabel = clipped ? message : null;
        if (fullLabel != tooltipLabel) {
            tooltipLabel = fullLabel;
            this.setTooltip(clipped ? Tooltip.create(message) : null);
        }
        Component display = clipped ? Component.literal(ScreenUtils.fitText(mc.font, message.getString(), textSpace)) : message;
        int textWidth = clipped ? mc.font.width(display) : fullWidth;
        int textX = x + (w - textWidth) / 2;
        int textY = y + (h - 8) / 2;
        int textColor = !this.active
                ? ScreenUtils.withAlpha(ThemeColors.BUTTON_TEXT_COLOR, 115)
                : ((primary || hovered) ? 0xFFFFFFFF : ThemeColors.BUTTON_TEXT_COLOR);
        g.drawString(mc.font, display, textX, textY, textColor, false);
    }

    public static Builder create(Component message, OnPress onPress) {
        return new Builder(message, onPress);
    }

    public static final class Builder {
        private final Component message;
        private final OnPress onPress;
        private int x;
        private int y;
        private int width;
        private int height;
        private UIRenderer renderer = SolidUIRenderer.CONFIG;
        private int accentOverride = 0;
        private boolean primary = false;

        private Builder(Component message, OnPress onPress) {
            this.message = message;
            this.onPress = onPress;
        }

        public Builder bounds(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder pos(int x, int y) {
            this.x = x;
            this.y = y;
            return this;
        }

        public Builder size(int width, int height) {
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder renderer(UIRenderer renderer) {
            this.renderer = renderer;
            return this;
        }

        public Builder accent(int color) {
            this.accentOverride = color;
            return this;
        }

        public Builder primary(boolean primary) {
            this.primary = primary;
            return this;
        }

        public SciFiButton build() {
            return new SciFiButton(x, y, width, height, message, onPress, renderer, accentOverride, primary);
        }
    }
}
