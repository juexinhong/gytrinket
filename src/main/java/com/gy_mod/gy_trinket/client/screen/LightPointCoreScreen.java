package com.gy_mod.gy_trinket.client.screen;

import com.gy_mod.gy_trinket.client.datacenter.ClientDataCenter;
import com.gy_mod.gy_trinket.menu.LightPointCoreMenu;
import com.gy_mod.gy_trinket.network.NetworkHandler;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 光点核心容器界面（统一蓝色系 · 动态蓝青流光切角边框，无顶栏整理按钮与容量计数）。
 */
public class LightPointCoreScreen extends AbstractContainerScreen<LightPointCoreMenu> {

    private UITheme theme;

    public LightPointCoreScreen(LightPointCoreMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 196;
        this.imageHeight = 180 + menu.extraHeight();
        this.theme = UITheme.currentMode();
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        this.theme = UITheme.currentMode();
        int x = this.leftPos;
        int y = this.topPos;

        ScreenUtils.fillChamferRect(g, x, y, this.imageWidth, this.imageHeight, 4, theme.bgTop, theme.bgBottom);
        ScreenUtils.drawChamferRect(g, x, y, this.imageWidth, this.imageHeight, 4,
                ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);

        GuiBatch batch = new GuiBatch(g);
        int dividerY = y + 77 + this.menu.extraHeight();
        batch.fill(x + 8, dividerY, x + this.imageWidth - 8, dividerY + 1, ScreenUtils.withAlpha(theme.dividerColor, 185));

        int border = ScreenUtils.flowingColor(ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY,
                System.currentTimeMillis(), 0.5f, 2.0f);
        for (Slot slot : this.menu.slots) {
            int sx = x + slot.x - 1;
            int sy = y + slot.y - 1;
            boolean isCore = slot.index < this.menu.coreSlotCount();
            batch.fill(sx, sy, sx + 18, sy + 18, theme.slotFill);
            batch.chamfer(sx, sy, 18, 18, 2, ScreenUtils.withAlpha(border, isCore ? 105 : 70));
        }
        batch.flush();
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        Component boldHeader = Component.literal(this.title.getString())
                .withStyle(ChatFormatting.BOLD);
        ScreenUtils.drawFittedLabel(g, this.font, boldHeader, 8, 5, this.imageWidth - 16, 0xFF3EE0C8);
        ScreenUtils.drawFittedLabel(g, this.font, Component.translatable("container.gytrinket.player_inventory"),
                8, 79 + this.menu.extraHeight(), this.imageWidth - 16, theme.accent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.flush();

        // 自绘悬停高亮（原版白色高亮已通过 getSlotColor 置透明取消）
        Slot hovered = this.hoveredSlot;
        if (hovered != null && hovered.isActive()) {
            int hx = this.leftPos + hovered.x - 1;
            int hy = this.topPos + hovered.y - 1;
            g.fill(hx + 1, hy + 1, hx + 17, hy + 17, ScreenUtils.withAlpha(theme.accent, 63));
            ScreenUtils.drawChamferRect(g, hx, hy, 18, 18, 2,
                    ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
        }

        if (ClientDataCenter.isCoreContainerSynced()) {
            // 对齐原版 renderSlot 的 Z 偏移，使禁用标记位于槽内物品上方、鼠标携带物品下方。
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 100.0F);
            String[] reasons = ClientDataCenter.getDisabledReasons();
            for (Slot slot : this.menu.slots) {
                if (slot.index >= 0 && slot.index < this.menu.coreSlotCount() && slot.index < reasons.length) {
                    String reason = reasons[slot.index];
                    if (reason != null && !reason.isEmpty()) {
                        int sx = this.leftPos + slot.x - 1;
                        int sy = this.topPos + slot.y - 1;
                        ScreenUtils.drawDisabledOverlay(g, sx, sy, 18);
                    }
                }
            }
            g.pose().popPose();
        }
        g.flush();

        this.renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public int getSlotColor(int index) {
        return 0x00000000;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 2 && this.menu.getCarried().isEmpty() && isMouseOverContainerArea(mouseX, mouseY)) {
            NetworkHandler.sendSortLightPointCore();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean isMouseOverContainerArea(double mouseX, double mouseY) {
        double x = mouseX - this.leftPos;
        double y = mouseY - this.topPos;
        return x >= 8 && x < 188 && y >= 18 && y < 78 + this.menu.extraHeight();
    }
}
