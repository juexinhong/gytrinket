package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.network.packet.*;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

public class UpgradeSelectScreen extends AbstractPanelScreen {

    private static final int INGREDIENT_ROW_HEIGHT = 10;
    private static final int SLOT_STEP = 20;
    private static final Component INVENTORY_HINT = Component.translatable("screen.gytrinket.upgrade_select_hint");
    private final String baseItemKey;
    private final String upgradedItemKey;
    private final ListTag ingredients;
    private final ScrollBarComponent ingredientScroll = new ScrollBarComponent(2, 6);

    private ItemStack hoveredItem = ItemStack.EMPTY;
    private int hoveredSlotIndex = -1;

    public UpgradeSelectScreen(Screen parentScreen, String baseItemKey, String upgradedItemKey, ListTag ingredients) {
        super(Component.translatable("screen.gytrinket.upgrade_select"), parentScreen, SolidUIRenderer.UPGRADE);
        this.baseItemKey = baseItemKey;
        this.upgradedItemKey = upgradedItemKey;
        this.ingredients = ingredients != null ? ingredients : new ListTag();
    }

    public String getBaseItemKey() {
        return baseItemKey;
    }

    public String getUpgradedItemKey() {
        return upgradedItemKey;
    }

    public void updateIngredients(ListTag newIngredients) {
        if (newIngredients != null) {
            ingredients.clear();
            for (int i = 0; i < newIngredients.size(); i++) {
                ingredients.add(newIngredients.getCompound(i));
            }
        }
    }

    @Override
    protected void init() {
        super.init();
        initPanelSize(200, 260, 20, 46);

        int btnY = panelY + panelHeight + 5;
        int btnWidth = Math.min(90, (panelWidth - 15) / 2);
        this.addRenderableWidget(SciFiButton.create(
                Component.translatable("screen.gytrinket.return_materials"),
                button -> {
                    PacketDistributor.sendToServer(new UpgradeReturnPayload(baseItemKey, upgradedItemKey));
                    Minecraft.getInstance().setScreen(parentScreen);
                }
        ).bounds(panelX + 5, btnY, btnWidth, 16).renderer(renderer).build());

        this.addRenderableWidget(SciFiButton.create(
                Component.translatable("screen.gytrinket.back"),
                button -> Minecraft.getInstance().setScreen(parentScreen)
        ).bounds(panelX + panelWidth - 5 - btnWidth, btnY, btnWidth, 16).renderer(renderer).build());
    }

    private int ingredientsTop() { return panelY + 18; }
    private int ingredientsHeight(int hintLines) {
        int available = panelY + panelHeight - 4 * SLOT_STEP - 12 - 10 * hintLines - ingredientsTop();
        return Math.max(0, Math.min(ingredients.size(), available / INGREDIENT_ROW_HEIGHT)) * INGREDIENT_ROW_HEIGHT;
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
        renderPanelBackground(guiGraphics, mouseX, mouseY, partialTick);

        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.upgrade_select_title").getString(),
                panelX + 8, panelY + 6, panelWidth - 16, renderer.getAccentColor());

        var hintLines = font.split(INVENTORY_HINT, panelWidth - 16);
        int top = ingredientsTop();
        int listHeight = ingredientsHeight(hintLines.size());
        int totalHeight = ingredients.size() * INGREDIENT_ROW_HEIGHT;
        ingredientScroll.updateMaxScroll(totalHeight, listHeight);
        int y = top - ingredientScroll.getScrollOffset();
        Component hoveredIngredient = null;
        guiGraphics.enableScissor(panelX + 1, top, panelX + panelWidth - 1, top + listHeight);
        for (int i = 0; i < ingredients.size(); i++) {
            if (y >= top + listHeight) break;
            if (y + INGREDIENT_ROW_HEIGHT <= top) {
                y += INGREDIENT_ROW_HEIGHT;
                continue;
            }
            CompoundTag ing = ingredients.getCompound(i);
            String itemKey = ing.getString("itemKey");
            int required = ing.getInt("required");
            int collected = ing.getInt("collected");

            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(itemKey));
            String itemName = item != null ? new ItemStack(item).getHoverName().getString() : itemKey;

            String count = " " + collected + "/" + required;
            String shownName = ScreenUtils.fitText(font, itemName, panelWidth - 20 - font.width(count));
            int color = collected >= required ? renderer.getValueColor() : renderer.getTextColor();
            drawText(guiGraphics, shownName + count, panelX + 10, y, color);
            if (!shownName.equals(itemName) && mouseX >= panelX + 10 && mouseX < panelX + panelWidth - 10
                    && mouseY >= top && mouseY < top + listHeight && mouseY >= y && mouseY < y + INGREDIENT_ROW_HEIGHT) {
                hoveredIngredient = Component.literal(itemName + count);
            }
            y += INGREDIENT_ROW_HEIGHT;
        }
        guiGraphics.disableScissor();
        if (listHeight > 0) {
            ingredientScroll.render(guiGraphics, renderer, panelX + panelWidth - 5, top, listHeight, listHeight, totalHeight);
        }

        y = top + listHeight + 4;
        for (var line : hintLines) {
            guiGraphics.drawString(font, line, panelX + 8, y, renderer.getHintColor(), false);
            y += 10;
        }
        y += 2;

        Player player = Minecraft.getInstance().player;
        if (player == null) return;

        Inventory inventory = player.getInventory();
        int cols = 9;
        int slotSize = SLOT_STEP;
        int startX = panelX + (panelWidth - cols * slotSize) / 2;
        int startY = y;

        hoveredItem = ItemStack.EMPTY;
        hoveredSlotIndex = -1;

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < cols; col++) {
                int slot = 9 + row * cols + col;
                int x = startX + col * slotSize;
                int iy = startY + row * slotSize;

                boolean hovered = mouseX >= x && mouseX < x + slotSize && mouseY >= iy && mouseY < iy + slotSize;
                renderer.drawSlot(guiGraphics, x, iy, slotSize - 2, slotSize - 2, hovered);

                ItemStack stack = inventory.getItem(slot);
                if (!stack.isEmpty()) {
                    guiGraphics.renderItem(stack, x + 1, iy + 1);
                    guiGraphics.renderItemDecorations(font, stack, x + 1, iy + 1);
                    if (hovered) {
                        hoveredItem = stack;
                        hoveredSlotIndex = slot;
                    }
                }
            }
        }

        int hotbarY = startY + 3 * slotSize + 4;
        for (int col = 0; col < cols; col++) {
            int slot = col;
            int x = startX + col * slotSize;

            boolean hovered = mouseX >= x && mouseX < x + slotSize && mouseY >= hotbarY && mouseY < hotbarY + slotSize;
            renderer.drawSlot(guiGraphics, x, hotbarY, slotSize - 2, slotSize - 2, hovered);

            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                guiGraphics.renderItem(stack, x + 1, hotbarY + 1);
                guiGraphics.renderItemDecorations(font, stack, x + 1, hotbarY + 1);
                if (hovered) {
                    hoveredItem = stack;
                    hoveredSlotIndex = slot;
                }
            }
        }

        for (var renderable : this.renderables) {
            renderable.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        if (!hoveredItem.isEmpty()) {
            guiGraphics.renderTooltip(font, hoveredItem, mouseX, mouseY);
        } else if (hoveredIngredient != null) {
            guiGraphics.renderTooltip(font, hoveredIngredient, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int listHeight = ingredientsHeight(font.split(INVENTORY_HINT, panelWidth - 16).size());
        if (button == 0 && listHeight > 0 && ingredientScroll.mouseClicked(mouseX, mouseY, panelX + panelWidth - 5,
                ingredientsTop(), listHeight, listHeight, ingredients.size() * INGREDIENT_ROW_HEIGHT)) {
            return true;
        }
        if (button == 0 && hoveredSlotIndex >= 0 && !hoveredItem.isEmpty()) {
            PacketDistributor.sendToServer(new UpgradeConsumePayload(hoveredSlotIndex, baseItemKey, upgradedItemKey));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalScroll, double verticalScroll) {
        int listHeight = ingredientsHeight(font.split(INVENTORY_HINT, panelWidth - 16).size());
        if (mouseY >= ingredientsTop() && mouseY < ingredientsTop() + listHeight && ingredientScroll.mouseScrolled(verticalScroll)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalScroll, verticalScroll);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        int listHeight = ingredientsHeight(font.split(INVENTORY_HINT, panelWidth - 16).size());
        return ingredientScroll.mouseDragged(mouseY, ingredientsTop(), listHeight, listHeight,
                ingredients.size() * INGREDIENT_ROW_HEIGHT) || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return ingredientScroll.mouseReleased() || super.mouseReleased(mouseX, mouseY, button);
    }
}
