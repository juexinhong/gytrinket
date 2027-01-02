package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.gytrinket.client.datacenter.ClientDataCenter;
import com.gytrinket.gytrinket.menu.LightPointCoreMenu;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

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
    protected void renderBg(PoseStack poseStack, float partialTick, int mouseX, int mouseY) {
        GuiCanvas g = GuiCanvas.of(poseStack, this);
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
    protected void renderLabels(PoseStack poseStack, int mouseX, int mouseY) {
        GuiCanvas g = GuiCanvas.of(poseStack, this);
        Component boldHeader = Component.literal(this.title.getString())
                .withStyle(ChatFormatting.BOLD);
        ScreenUtils.drawFittedLabel(g, this.font, boldHeader, 8, 5, this.imageWidth - 16, 0xFF3EE0C8);
        ScreenUtils.drawFittedLabel(g, this.font, Component.translatable("container.gytrinket.player_inventory"),
                8, 79 + this.menu.extraHeight(), this.imageWidth - 16, theme.accent);
    }

    @Override
    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        GuiCanvas g = GuiCanvas.of(poseStack, this);
        super.render(poseStack, mouseX, mouseY, partialTick);

        // 自绘悬停高亮（原版白色高亮已通过 getSlotColor 置透明取消）
        Slot hovered = this.hoveredSlot;
        if (hovered != null && hovered.isActive()) {
            int hx = this.leftPos + hovered.x - 1;
            int hy = this.topPos + hovered.y - 1;
            RenderSystem.disableDepthTest();
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 400.0F);
            g.fill(hx + 1, hy + 1, hx + 17, hy + 17, ScreenUtils.withAlpha(theme.accent, 63));
            ScreenUtils.drawChamferRect(g, hx, hy, 18, 18, 2,
                    ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
            g.pose().popPose();
            RenderSystem.enableDepthTest();
        }

        // 禁用槽位：遮罩覆盖在物品图标上方
        if (ClientDataCenter.isCoreContainerSynced()) {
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
        }

        this.renderTooltip(poseStack, mouseX, mouseY);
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
