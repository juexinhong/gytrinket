package com.gytrinket.gytrinket.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;

import com.gytrinket.gytrinket.network.NetworkHandler;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Optional;

/**
 * 升级目标选择界面（统一蓝色系 · 双物品图标 + 流动进度条 + 内嵌底栏，无左侧高亮竖线）。
 */
public class UpgradeTargetScreen extends AbstractPanelScreen {

    private static final int ROW_HEIGHT = 36;
    private static final int ROW_GAP = 4;

    private final ListTag upgradeTargets;
    private final ScrollBarComponent scrollBar = new ScrollBarComponent(3, 10);

    private int hoveredTargetIndex = -1;

    public UpgradeTargetScreen(Screen parentScreen, ListTag upgradeTargets) {
        super(Component.translatable("screen.gytrinket.upgrade_target"), parentScreen, SolidUIRenderer.forCurrentMode());
        this.upgradeTargets = upgradeTargets != null ? upgradeTargets : new ListTag();
    }

    @Override
    protected void init() {
        super.init();
        this.renderer = SolidUIRenderer.forCurrentMode();
        initPanelSize(280, 232, 20, 20);

        int btnW = 72;
        int btnX = panelX + panelWidth - 10 - btnW;
        int btnY = panelY + panelHeight - 22;
        this.addRenderableWidget(SciFiButton.create(
                Component.translatable("screen.gytrinket.back"),
                button -> Minecraft.getInstance().setScreen(parentScreen)
        ).bounds(btnX, btnY, btnW, 15).renderer(renderer).build());
    }

    private int contentTop() {
        return panelY + 34;
    }

    private int contentBottom() {
        return panelY + panelHeight - 28;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return scrollBar.mouseScrolled(delta);
    }

    @Override
    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        GuiCanvas g = GuiCanvas.of(poseStack, this);
        this.renderer = SolidUIRenderer.forCurrentMode();
        this.renderBackground(poseStack);
        renderPanelBackground(g, mouseX, mouseY, partialTick);

        int accent = renderer.getAccentColor();

        Component boldTitle = Component.translatable("screen.gytrinket.upgrade_target_title").withStyle(ChatFormatting.BOLD);
        g.drawString(font, boldTitle, panelX + 10, panelY + 7, 0xFF3EE0C8, false);
        drawFittedText(g, Component.translatable("screen.gytrinket.upgrade_target_hint").getString(),
                panelX + 10, panelY + 19, panelWidth - 20, renderer.getHintColor());
        ScreenUtils.flowingHLine(g, panelX + 8, panelY + 30, panelWidth - 16,
                ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY, System.currentTimeMillis());

        int topY = contentTop();
        int bottomY = contentBottom();
        int step = ROW_HEIGHT + ROW_GAP;
        int totalHeight = Math.max(0, upgradeTargets.size() * step - ROW_GAP);
        int visibleHeight = Math.max(1, bottomY - topY);
        scrollBar.updateMaxScroll(totalHeight, visibleHeight);
        int scrollOffset = scrollBar.getScrollOffset();

        hoveredTargetIndex = -1;
        List<Component> hoveredDetails = List.of();
        int rowX = panelX + 10;
        int rowW = panelWidth - (scrollBar.needsScrollbar() ? 25 : 20);

        g.enableScissor(panelX + 2, topY, panelX + panelWidth - 2, bottomY);
        for (int i = 0; i < upgradeTargets.size(); i++) {
            CompoundTag targetTag = upgradeTargets.getCompound(i);
            Item baseItem = Registry.ITEM.get(new ResourceLocation(targetTag.getString("baseItemKey")));
            Item upgradedItem = Registry.ITEM.get(new ResourceLocation(targetTag.getString("upgradedItemKey")));
            if (baseItem == null || upgradedItem == null || baseItem == Items.AIR || upgradedItem == Items.AIR) continue;

            int rowY = topY + i * step - scrollOffset;
            if (rowY + ROW_HEIGHT < topY || rowY > bottomY) continue;

            boolean hovered = mouseX >= rowX && mouseX < rowX + rowW
                    && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT
                    && mouseY >= topY && mouseY < bottomY;
            if (hovered) {
                hoveredTargetIndex = i;
            }

            ListTag ingredients = targetTag.getList("ingredients", 10);
            int totalReq = 0, totalCol = 0;
            for (int j = 0; j < ingredients.size(); j++) {
                CompoundTag ing = ingredients.getCompound(j);
                totalReq += ing.getInt("required");
                totalCol += ing.getInt("collected");
            }
            boolean ready = totalReq > 0 && totalCol >= totalReq;
            int rowAccent = ready ? ThemeColors.UPGRADE_READY_COLOR : accent;

            ScreenUtils.fillChamferRect(g, rowX, rowY, rowW, ROW_HEIGHT, 3,
                    hovered ? ThemeColors.SLOT_HOVER_COLOR : ThemeColors.SLOT_COLOR);
            if (hovered || ready) {
                ScreenUtils.drawChamferRect(g, rowX, rowY, rowW, ROW_HEIGHT, 3,
                        ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
            } else {
                ScreenUtils.drawChamferRectUniform(g, rowX, rowY, rowW, ROW_HEIGHT, 3,
                        ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, 110), ScreenUtils.FLOW_SECONDARY);
            }

            g.renderItem(new ItemStack(baseItem), rowX + 6, rowY + 6);
            ScreenUtils.drawArrowRight(g, rowX + 25, rowY + 14, rowX + 37, rowAccent);
            g.renderItem(new ItemStack(upgradedItem), rowX + 40, rowY + 6);

            String baseName = new ItemStack(baseItem).getHoverName().getString();
            String upgradedName = new ItemStack(upgradedItem).getHoverName().getString();
            String titleName = baseName + " → " + upgradedName;
            String progress = totalCol + "/" + totalReq;
            int pw = font.width(progress);
            int textX = rowX + 61;
            int textW = rowW - 68;
            String shownTitle = ScreenUtils.fitText(font, titleName, Math.max(20, textW - pw - 6));
            drawText(g, shownTitle, textX, rowY + 5, hovered ? 0xFFFFFFFF : renderer.getTextColor());
            drawText(g, progress, rowX + rowW - pw - 6, rowY + 5, rowAccent);

            StringBuilder summary = new StringBuilder();
            for (int j = 0; j < ingredients.size(); j++) {
                CompoundTag ing = ingredients.getCompound(j);
                Item ingItem = Registry.ITEM.get(new ResourceLocation(ing.getString("itemKey")));
                String ingName = ingItem != null && ingItem != Items.AIR
                        ? new ItemStack(ingItem).getHoverName().getString() : ing.getString("itemKey");
                if (j > 0) summary.append(" · ");
                summary.append(ingName).append(" ").append(ing.getInt("collected")).append("/").append(ing.getInt("required"));
            }
            String summaryStr = summary.toString();
            String shownSummary = ScreenUtils.fitText(font, summaryStr, textW);
            drawText(g, shownSummary, textX, rowY + 16, renderer.getHintColor());

            float ratio = totalReq > 0 ? (float) totalCol / totalReq : 0.0f;
            renderer.drawProgressBar(g, textX, rowY + 28, textW, 3, ratio, rowAccent);

            if (hovered && (!shownTitle.equals(titleName) || !shownSummary.equals(summaryStr))) {
                hoveredDetails = List.of(Component.literal(titleName + "  (" + progress + ")"), Component.literal(summaryStr));
            }
        }
        g.disableScissor();

        if (upgradeTargets.isEmpty()) {
            drawFittedText(g, Component.translatable("screen.gytrinket.no_upgrade_targets").getString(),
                    panelX + 14, topY + 6, panelWidth - 28, renderer.getHintColor());
        }

        if (scrollBar.needsScrollbar()) {
            scrollBar.render(g, renderer, panelX + panelWidth - 11, topY, visibleHeight, visibleHeight, totalHeight);
        }

        g.fill(panelX + 8, bottomY + 2, panelX + panelWidth - 8, bottomY + 3,
                ScreenUtils.withAlpha(renderer.getDividerColor(), 190));

        for (var renderable : this.renderables) {
            renderable.render(poseStack, mouseX, mouseY, partialTick);
        }
        if (!hoveredDetails.isEmpty()) {
            g.renderTooltip(font, hoveredDetails, Optional.empty(), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int topY = contentTop();
        int bottomY = contentBottom();
        int step = ROW_HEIGHT + ROW_GAP;
        int totalHeight = Math.max(0, upgradeTargets.size() * step - ROW_GAP);
        int visibleHeight = Math.max(1, bottomY - topY);

        if (button == 0 && scrollBar.needsScrollbar()
                && scrollBar.mouseClicked(mouseX, mouseY, panelX + panelWidth - 11, topY, visibleHeight, visibleHeight, totalHeight)) {
            return true;
        }

        if (button == 0 && hoveredTargetIndex >= 0 && hoveredTargetIndex < upgradeTargets.size()) {
            CompoundTag selectedTarget = upgradeTargets.getCompound(hoveredTargetIndex);
            String baseItemKey = selectedTarget.getString("baseItemKey");
            String upgradedItemKey = selectedTarget.getString("upgradedItemKey");
            ListTag ingredients = selectedTarget.getList("ingredients", 10);
            Minecraft.getInstance().setScreen(new UpgradeSelectScreen(parentScreen, baseItemKey, upgradedItemKey, ingredients));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        int topY = contentTop();
        int bottomY = contentBottom();
        int step = ROW_HEIGHT + ROW_GAP;
        int totalHeight = Math.max(0, upgradeTargets.size() * step - ROW_GAP);
        int visibleHeight = Math.max(1, bottomY - topY);
        if (scrollBar.mouseDragged(mouseY, topY, visibleHeight, visibleHeight, totalHeight)) {
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (scrollBar.mouseReleased()) return true;
        return super.mouseReleased(mouseX, mouseY, button);
    }
}
