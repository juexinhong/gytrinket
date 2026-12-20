package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.gytrinket.key.KeyInputHandler;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public abstract class AbstractPanelScreen extends Screen {

    private final Map<String, ItemStack> icons = new HashMap<>();
    private final Map<String, String> labels = new HashMap<>();
    private final Map<String, List<FormattedCharSequence>> paragraphs = new HashMap<>();
    private Language language;
    private int paragraphWidth;
    protected UIRenderer renderer;
    protected final Screen parentScreen;
    protected int panelX;
    protected int panelY;
    protected int panelWidth;
    protected int panelHeight;

    protected AbstractPanelScreen(Component title, Screen parentScreen, UIRenderer renderer) {
        super(title);
        this.parentScreen = parentScreen;
        this.renderer = renderer;
    }

    public Screen getParentScreen() {
        return parentScreen;
    }

    /** 仅缓存本界面只读的默认物品图标，名称、提示和模型仍由当前帧解析。 */
    protected ItemStack itemIcon(String itemId) {
        return icons.computeIfAbsent(itemId, key -> {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(key));
            return item == null ? ItemStack.EMPTY : new ItemStack(item);
        });
    }

    private void checkLanguage() {
        Language current = Language.getInstance();
        if (language != current) {
            language = current;
            labels.clear();
            paragraphs.clear();
        }
    }

    /** 只用于无参数的翻译键。切换语言或重载资源后重新解析。 */
    protected String translated(String key) {
        checkLanguage();
        return labels.computeIfAbsent(key, k -> Component.translatable(k).getString());
    }

    protected List<FormattedCharSequence> wrappedLabel(String key, int width) {
        checkLanguage();
        if (width != paragraphWidth) {
            paragraphs.clear();
            paragraphWidth = width;
        }
        return paragraphs.computeIfAbsent(key, k -> font.split(Component.translatable(k), width));
    }

    protected void initPanelSize(int maxWidth, int maxHeight, int marginX, int marginY) {
        icons.clear();
        paragraphs.clear();
        this.panelWidth = Math.min(maxWidth, this.width - marginX);
        this.panelHeight = Math.min(maxHeight, this.height - marginY);
        this.panelX = (this.width - panelWidth) / 2;
        this.panelY = (this.height - panelHeight) / 2;
    }

    protected void renderPanelBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderer.drawPanelBackground(g, panelX, panelY, panelWidth, panelHeight);
        renderer.drawPanelBorder(g, panelX, panelY, panelWidth, panelHeight);
    }

    /** 绘制无阴影文字 */
    protected void drawText(GuiGraphics g, String text, int x, int y, int color) {
        g.drawString(font, text, x, y, color, false);
    }

    protected void drawFittedText(GuiGraphics g, String text, int x, int y, int width, int color) {
        ScreenUtils.drawFittedText(g, font, text, x, y, width, color);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (KeyInputHandler.getAttributeKey().isActiveAndMatches(InputConstants.getKey(keyCode, scanCode))) {
            Minecraft.getInstance().setScreen(null);
            return true;
        }
        // 按 E（打开背包键）时退出面板：主面板回到游戏，子面板回到父面板
        if (Minecraft.getInstance().options.keyInventory.isActiveAndMatches(InputConstants.getKey(keyCode, scanCode))) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parentScreen);
    }
}
