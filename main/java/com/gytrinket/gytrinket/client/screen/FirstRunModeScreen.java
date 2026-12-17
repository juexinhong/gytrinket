package com.gytrinket.gytrinket.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;

import com.gytrinket.gytrinket.network.NetworkHandler;

import com.gytrinket.gytrinket.config.PlayModeManager;
import com.gytrinket.gytrinket.core.random_build.RandomBuildManager;
import com.gytrinket.gytrinket.network.packet.SelectPlayModeMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 首次运行游玩模式选择界面（统一蓝色系 · 4 列竖向选项卡 + 确认栏）。
 * <p>
 * 每列竖向选项卡上半区展示模式标题与自然段简介，下半区对齐展示核心规则对比，
 * 玩家点击切换预览时整体蓝青流光色相联动，点击「确认并启用 »」、双击选项卡或按 Enter 提交。
 */
public class FirstRunModeScreen extends AbstractPanelScreen {

    private static final int[] MODES = {
            PlayModeManager.MODE_BUILD_POOL,
            PlayModeManager.MODE_CRAFTING_LIGHT,
            PlayModeManager.MODE_CRAFTING_HEAVY,
            PlayModeManager.MODE_BUILD_POOL_AND_CRAFTING
    };

    private static final int TAB_GAP = 6;

    private int selectedMode = PlayModeManager.MODE_BUILD_POOL;
    private int hoveredTabIndex = -1;
    private long lastClickTime = 0L;
    private int lastClickedMode = -1;
    private SciFiButton confirmButton;

    public FirstRunModeScreen() {
        super(Component.translatable("screen.gytrinket.first_run.title"), null, UITheme.BUILD_POOL.renderer());
    }

    @Override
    protected void init() {
        super.init();
        initPanelSize(460, 250, 16, 14);
        syncThemeToSelection();

        int btnW = Math.min(126, Math.max(92, panelWidth / 4));
        int btnH = 18;
        int btnX = panelX + panelWidth - 10 - btnW;
        int btnY = panelY + panelHeight - 24;
        this.confirmButton = SciFiButton.create(
                Component.translatable("screen.gytrinket.first_run.confirm"),
                button -> submitSelectedMode()
        ).bounds(btnX, btnY, btnW, btnH)
                .renderer(renderer)
                .accent(UITheme.forPlayMode(selectedMode).accent)
                .primary(true)
                .build();
        this.addRenderableWidget(confirmButton);
    }

    private void syncThemeToSelection() {
        UITheme theme = UITheme.forPlayMode(selectedMode);
        this.renderer = theme.renderer();
        if (confirmButton != null) {
            confirmButton.setAccentOverride(theme.accent);
        }
    }

    private void submitSelectedMode() {
        NetworkHandler.INSTANCE.sendToServer(new SelectPlayModeMessage(selectedMode));
    }

    // ===== 4 列竖向选项卡几何 =====
    private int tabsTop() { return panelY + 36; }
    private int tabHeight() { return Math.max(120, panelHeight - 36 - 33); }
    private int tabWidth() { return (panelWidth - 20 - TAB_GAP * (MODES.length - 1)) / MODES.length; }

    private int tabsStartX() {
        int totalW = tabWidth() * MODES.length + TAB_GAP * (MODES.length - 1);
        return panelX + (panelWidth - totalW) / 2;
    }

    private int tabX(int idx) {
        return tabsStartX() + idx * (tabWidth() + TAB_GAP);
    }

    private int tabIndexAt(double mouseX, double mouseY) {
        int tw = tabWidth();
        int th = tabHeight();
        int ty = tabsTop();
        if (mouseY < ty || mouseY >= ty + th) return -1;
        for (int i = 0; i < MODES.length; i++) {
            int tx = tabX(i);
            if (mouseX >= tx && mouseX < tx + tw) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int idx = tabIndexAt(mouseX, mouseY);
            if (idx >= 0) {
                int mode = MODES[idx];
                long now = System.currentTimeMillis();
                boolean doubleClick = (mode == lastClickedMode && now - lastClickTime <= 350L);
                selectedMode = mode;
                lastClickedMode = mode;
                lastClickTime = now;
                syncThemeToSelection();
                if (doubleClick) {
                    submitSelectedMode();
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            submitSelectedMode();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT) {
            shiftSelection(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT) {
            shiftSelection(1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void shiftSelection(int delta) {
        int cur = 0;
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i] == selectedMode) {
                cur = i;
                break;
            }
        }
        selectedMode = MODES[(cur + delta + MODES.length) % MODES.length];
        syncThemeToSelection();
    }

    @Override
    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        GuiCanvas g = GuiCanvas.of(poseStack, this);
        this.renderBackground(poseStack);
        renderPanelBackground(g, mouseX, mouseY, partialTick);

        UITheme activeTheme = UITheme.forPlayMode(selectedMode);

        // 青色加粗标题（无左侧高亮条）
        Component boldTitle = Component.literal(title.getString()).withStyle(ChatFormatting.BOLD);
        g.drawString(font, boldTitle, panelX + 10, panelY + 7, 0xFF3EE0C8, false);
        drawFittedText(g,
                Component.translatable("screen.gytrinket.first_run.prompt").getString(),
                panelX + 10, panelY + 19, panelWidth - 20, renderer.getHintColor());
        ScreenUtils.flowingHLine(g, panelX + 8, panelY + 30, panelWidth - 16,
                ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY, System.currentTimeMillis());

        // 4 列竖向选项卡
        hoveredTabIndex = tabIndexAt(mouseX, mouseY);
        int tw = tabWidth();
        int th = tabHeight();
        int ty = tabsTop();
        int cost = RandomBuildManager.getEquipUpgradePointCost();
        for (int i = 0; i < MODES.length; i++) {
            renderVerticalTab(g, i, MODES[i], tabX(i), ty, tw, th, cost);
        }

        // 底部确认栏
        int footerDivY = panelY + panelHeight - 29;
        ScreenUtils.flowingHLine(g, panelX + 8, footerDivY, panelWidth - 16,
                ScreenUtils.withAlpha(ThemeColors.DIVIDER_COLOR, 200), ScreenUtils.FLOW_SECONDARY, System.currentTimeMillis());
        String selPrefix = Component.translatable("screen.gytrinket.first_run.selected_prefix").getString();
        String selName = Component.translatable("screen.gytrinket.first_run.card." + selectedMode + ".title").getString();
        int footerTextY = panelY + panelHeight - 19;
        int availW = (confirmButton != null ? confirmButton.getX() - (panelX + 14) : panelWidth - 140);
        drawText(g, selPrefix, panelX + 10, footerTextY, renderer.getHintColor());
        int px = panelX + 10 + font.width(selPrefix);
        drawFittedText(g, selName, px, footerTextY, Math.max(20, availW - font.width(selPrefix)), activeTheme.valueColor);

        for (var renderable : this.renderables) {
            renderable.render(poseStack, mouseX, mouseY, partialTick);
        }
    }

    private void renderVerticalTab(GuiCanvas g, int idx, int mode, int x, int y, int w, int h, int quickEquipCost) {
        UITheme theme = UITheme.forPlayMode(mode);
        boolean selected = (mode == selectedMode);
        boolean hovered = (idx == hoveredTabIndex);
        int cut = 4;

        int fillTop = selected
                ? ScreenUtils.mix(theme.slotHoverFill, theme.accent, 0.16f)
                : (hovered ? theme.slotHoverFill : theme.slotFill);
        int fillBot = selected
                ? ScreenUtils.darken(fillTop, 0.14f)
                : ScreenUtils.darken(fillTop, 0.18f);
        ScreenUtils.fillChamferRect(g, x, y, w, h, cut, fillTop, fillBot);

        if (selected || hovered) {
            ScreenUtils.drawChamferRect(g, x, y, w, h, cut, ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
        } else {
            ScreenUtils.drawChamferRectUniform(g, x, y, w, h, cut,
                    ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, 110), ScreenUtils.FLOW_SECONDARY);
        }

        int padX = 7;
        int tx = x + padX;
        int innerW = w - padX * 2;

        // 顶部序号 + 推荐标记（无多余图腾）
        String indexStr = "0" + (idx + 1);
        drawText(g, indexStr, tx, y + 7, selected ? theme.valueColor : renderer.getHintColor());
        if (mode == PlayModeManager.MODE_BUILD_POOL) {
            String rec = Component.translatable("screen.gytrinket.first_run.recommended").getString();
            int recW = font.width(rec) + 6;
            int rx = x + w - cut - recW - 4;
            int ry = y + 5;
            ScreenUtils.fillChamferRect(g, rx, ry, recW, 11, 2, ScreenUtils.withAlpha(theme.accent, 52));
            ScreenUtils.drawChamferRectUniform(g, rx, ry, recW, 11, 2,
                    ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, 190), ScreenUtils.FLOW_SECONDARY);
            drawText(g, rec, rx + 3, ry + 2, 0xFFEAF6FF);
        }

        // 模式标题
        String cardTitle = Component.translatable("screen.gytrinket.first_run.card." + mode + ".title").getString();
        Component titleComp = selected
                ? Component.literal(ScreenUtils.fitText(font, cardTitle, innerW)).withStyle(ChatFormatting.BOLD)
                : Component.literal(ScreenUtils.fitText(font, cardTitle, innerW));
        g.drawString(font, titleComp, tx, y + 20, selected ? 0xFFFFFFFF : ThemeColors.TEXT_COLOR, false);

        // 标题下方动态细线
        ScreenUtils.flowingHLine(g, tx, y + 32, innerW,
                ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, selected ? 190 : 85), ScreenUtils.FLOW_SECONDARY, System.currentTimeMillis());

        // 底部 3 行对齐的简明规则对比区（固定贴底，四列横向齐平）
        int specHeight = 46;
        int specDivY = y + h - specHeight - 4;

        // 中部自然段简介（自动换行）
        int descTop = y + 39;
        int maxDescLines = Math.max(2, (specDivY - descTop - 4) / 11);
        List<FormattedCharSequence> descLines = font.split(
                Component.translatable("screen.gytrinket.first_run.card." + mode + ".summary"), innerW);
        int descColor = selected ? ThemeColors.TEXT_COLOR : renderer.getHintColor();
        for (int line = 0; line < descLines.size() && line < maxDescLines; line++) {
            g.drawString(font, descLines.get(line), tx, descTop + line * 11, descColor, false);
        }

        // 规则区分隔线
        g.fill(tx, specDivY, tx + innerW, specDivY + 1, ScreenUtils.withAlpha(theme.dividerColor, 190));

        // 3 行对齐规则摘要：构建池 / 合成配方 / 快速装备
        int r1Y = specDivY + 6;
        int rStep = 13;
        String kPool = Component.translatable("screen.gytrinket.first_run.spec.pool").getString();
        String kCraft = Component.translatable("screen.gytrinket.first_run.spec.craft").getString();
        String kQuick = Component.translatable("screen.gytrinket.first_run.spec.quick").getString();

        switch (mode) {
            case PlayModeManager.MODE_BUILD_POOL -> {
                drawSpecRow(g, tx, r1Y, innerW, kPool,
                        Component.translatable("screen.gytrinket.first_run.spec.on").getString(), ThemeColors.POSITIVE_COLOR);
                drawSpecRow(g, tx, r1Y + rStep, innerW, kCraft,
                        Component.translatable("screen.gytrinket.first_run.spec.disabled").getString(), ThemeColors.NEGATIVE_COLOR);
                drawSpecRow(g, tx, r1Y + rStep * 2, innerW, kQuick,
                        Component.translatable("screen.gytrinket.first_run.spec.cost_pts", quickEquipCost).getString(), theme.accent);
            }
            case PlayModeManager.MODE_CRAFTING_LIGHT -> {
                drawSpecRow(g, tx, r1Y, innerW, kPool,
                        Component.translatable("screen.gytrinket.first_run.spec.off").getString(), ThemeColors.NEGATIVE_COLOR);
                drawSpecRow(g, tx, r1Y + rStep, innerW, kCraft,
                        Component.translatable("screen.gytrinket.first_run.spec.standard").getString(), ThemeColors.POSITIVE_COLOR);
                drawSpecRow(g, tx, r1Y + rStep * 2, innerW, kQuick,
                        Component.translatable("screen.gytrinket.first_run.spec.cost_pts", quickEquipCost).getString(), theme.accent);
            }
            case PlayModeManager.MODE_CRAFTING_HEAVY -> {
                drawSpecRow(g, tx, r1Y, innerW, kPool,
                        Component.translatable("screen.gytrinket.first_run.spec.off").getString(), ThemeColors.NEGATIVE_COLOR);
                drawSpecRow(g, tx, r1Y + rStep, innerW, kCraft,
                        Component.translatable("screen.gytrinket.first_run.spec.expensive").getString(), ThemeColors.WARNING_COLOR);
                drawSpecRow(g, tx, r1Y + rStep * 2, innerW, kQuick,
                        Component.translatable("screen.gytrinket.first_run.spec.free").getString(), ThemeColors.POSITIVE_COLOR);
            }
            case PlayModeManager.MODE_BUILD_POOL_AND_CRAFTING -> {
                drawSpecRow(g, tx, r1Y, innerW, kPool,
                        Component.translatable("screen.gytrinket.first_run.spec.on").getString(), ThemeColors.POSITIVE_COLOR);
                drawSpecRow(g, tx, r1Y + rStep, innerW, kCraft,
                        Component.translatable("screen.gytrinket.first_run.spec.expensive").getString(), ThemeColors.WARNING_COLOR);
                drawSpecRow(g, tx, r1Y + rStep * 2, innerW, kQuick,
                        Component.translatable("screen.gytrinket.first_run.spec.cost_pts", quickEquipCost).getString(), theme.accent);
            }
            default -> {}
        }
    }

    private void drawSpecRow(GuiCanvas g, int x, int y, int w, String label, String value, int valueColor) {
        String shownVal = ScreenUtils.fitText(font, value, w / 2 + 6);
        int vx = x + w - font.width(shownVal);
        drawFittedText(g, label, x, y, Math.max(16, vx - x - 3), renderer.getHintColor());
        drawText(g, shownVal, vx, y, valueColor);
    }
}
