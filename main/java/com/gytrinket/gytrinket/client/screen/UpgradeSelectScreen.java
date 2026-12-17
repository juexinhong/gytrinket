package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.gytrinket.network.packet.UpgradeConsumePayload;
import com.gytrinket.gytrinket.network.packet.UpgradeReturnPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashSet;
import java.util.Set;

/**
 * 升级材料投入界面（统一蓝色系 · 双图标预览 + 背包可投入材料青白流光高亮 + 内嵌底栏）。
 */
public class UpgradeSelectScreen extends AbstractPanelScreen {

    private static final int INGREDIENT_ROW_HEIGHT = 12;
    private static final int SLOT_STEP = 20;
    private static final Component INVENTORY_HINT = Component.translatable("screen.gytrinket.upgrade_select_hint");

    private final String baseItemKey;
    private final String upgradedItemKey;
    private final ListTag ingredients;
    private final ScrollBarComponent ingredientScroll = new ScrollBarComponent(3, 8);

    private ItemStack hoveredItem = ItemStack.EMPTY;
    private int hoveredSlotIndex = -1;

    public UpgradeSelectScreen(Screen parentScreen, String baseItemKey, String upgradedItemKey, ListTag ingredients) {
        super(Component.translatable("screen.gytrinket.upgrade_select"), parentScreen, SolidUIRenderer.forCurrentMode());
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
        this.renderer = SolidUIRenderer.forCurrentMode();
        initPanelSize(210, 246, 16, 16);

        int btnY = panelY + panelHeight - 21;
        int btnWidth = Math.min(86, (panelWidth - 26) / 2);
        this.addRenderableWidget(SciFiButton.create(
                Component.translatable("screen.gytrinket.return_materials"),
                button -> {
                    PacketDistributor.sendToServer(new UpgradeReturnPayload(baseItemKey, upgradedItemKey));
                    Minecraft.getInstance().setScreen(parentScreen);
                }
        ).bounds(panelX + 10, btnY, btnWidth, 15).renderer(renderer).build());

        this.addRenderableWidget(SciFiButton.create(
                Component.translatable("screen.gytrinket.back"),
                button -> Minecraft.getInstance().setScreen(parentScreen)
        ).bounds(panelX + panelWidth - 10 - btnWidth, btnY, btnWidth, 15).renderer(renderer).build());
    }

    private int ingredientsTop() { return panelY + 34; }

    private int ingredientsHeight(int hintLines) {
        int available = panelY + panelHeight - 28 - 4 * SLOT_STEP - 10 - 10 * hintLines - ingredientsTop();
        return Math.max(0, Math.min(ingredients.size(), available / INGREDIENT_ROW_HEIGHT)) * INGREDIENT_ROW_HEIGHT;
    }

    private Set<ResourceLocation> remainingIngredientIds() {
        Set<ResourceLocation> needed = new HashSet<>();
        for (int i = 0; i < ingredients.size(); i++) {
            CompoundTag ing = ingredients.getCompound(i);
            if (ing.getInt("collected") < ing.getInt("required")) {
                try {
                    needed.add(ResourceLocation.parse(ing.getString("itemKey")));
                } catch (Exception ignored) {
                }
            }
        }
        return needed;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderer = SolidUIRenderer.forCurrentMode();
        this.renderBackground(g, mouseX, mouseY, partialTick);
        renderPanelBackground(g, mouseX, mouseY, partialTick);

        int accent = renderer.getAccentColor();

        Item baseItem = BuiltInRegistries.ITEM.get(ResourceLocation.parse(baseItemKey));
        Item upgItem = BuiltInRegistries.ITEM.get(ResourceLocation.parse(upgradedItemKey));
        if (baseItem != null && upgItem != null && baseItem != Items.AIR && upgItem != Items.AIR) {
            g.renderItem(new ItemStack(baseItem), panelX + 10, panelY + 7);
            ScreenUtils.drawArrowRight(g, panelX + 29, panelY + 15, panelX + 41, accent);
            g.renderItem(new ItemStack(upgItem), panelX + 44, panelY + 7);
            int titleX = panelX + 64;
            Component boldName = Component.literal(ScreenUtils.fitText(font,
                    new ItemStack(upgItem).getHoverName().getString(),
                    panelWidth - (titleX - panelX) - 10)).withStyle(ChatFormatting.BOLD);
            g.drawString(font, boldName, titleX, panelY + 7, 0xFF3EE0C8, false);
            drawFittedText(g, Component.translatable("screen.gytrinket.upgrade_select_title").getString(),
                    titleX, panelY + 17, panelWidth - (titleX - panelX) - 10, renderer.getHintColor());
        } else {
            Component boldTitle = Component.translatable("screen.gytrinket.upgrade_select_title").withStyle(ChatFormatting.BOLD);
            g.drawString(font, boldTitle, panelX + 10, panelY + 8, 0xFF3EE0C8, false);
        }
        ScreenUtils.flowingHLine(g, panelX + 8, panelY + 29, panelWidth - 16,
                ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY, System.currentTimeMillis());

        var hintLines = font.split(INVENTORY_HINT, panelWidth - 20);
        int top = ingredientsTop();
        int listHeight = ingredientsHeight(hintLines.size());
        int totalHeight = ingredients.size() * INGREDIENT_ROW_HEIGHT;
        ingredientScroll.updateMaxScroll(totalHeight, Math.max(1, listHeight));
        int y = top - ingredientScroll.getScrollOffset();
        Component hoveredIngredient = null;

        g.enableScissor(panelX + 2, top, panelX + panelWidth - 2, top + listHeight);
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
            boolean done = collected >= required;

            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(itemKey));
            String itemName = item != null && item != Items.AIR ? new ItemStack(item).getHoverName().getString() : itemKey;
            String count = collected + "/" + required + (done ? " ✓" : "");
            int countW = font.width(count);
            int maxNameW = panelWidth - 28 - countW;
            String shownName = ScreenUtils.fitText(font, itemName, maxNameW);
            drawText(g, shownName, panelX + 12, y + 2, done ? renderer.getHintColor() : renderer.getTextColor());
            drawText(g, count, panelX + panelWidth - 14 - countW, y + 2,
                    done ? ThemeColors.UPGRADE_READY_COLOR : accent);

            if (!shownName.equals(itemName) && mouseX >= panelX + 10 && mouseX < panelX + panelWidth - 10
                    && mouseY >= top && mouseY < top + listHeight && mouseY >= y && mouseY < y + INGREDIENT_ROW_HEIGHT) {
                hoveredIngredient = Component.literal(itemName + "  " + count);
            }
            y += INGREDIENT_ROW_HEIGHT;
        }
        g.disableScissor();
        if (listHeight > 0 && ingredientScroll.needsScrollbar()) {
            ingredientScroll.render(g, renderer, panelX + panelWidth - 9, top, listHeight, listHeight, totalHeight);
        }

        y = top + listHeight + 4;
        for (var line : hintLines) {
            g.drawString(font, line, panelX + 10, y, renderer.getHintColor(), false);
            y += 10;
        }
        y += 2;

        Player player = Minecraft.getInstance().player;
        if (player == null) return;

        Set<ResourceLocation> neededIds = remainingIngredientIds();
        Inventory inventory = player.getInventory();
        int cols = 9;
        int startX = panelX + (panelWidth - cols * SLOT_STEP) / 2;
        int startY = y;

        hoveredItem = ItemStack.EMPTY;
        hoveredSlotIndex = -1;

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < cols; col++) {
                int slot = 9 + row * cols + col;
                renderInvSlot(g, inventory, slot, startX + col * SLOT_STEP, startY + row * SLOT_STEP, neededIds, mouseX, mouseY);
            }
        }

        int hotbarY = startY + 3 * SLOT_STEP + 4;
        for (int col = 0; col < cols; col++) {
            renderInvSlot(g, inventory, col, startX + col * SLOT_STEP, hotbarY, neededIds, mouseX, mouseY);
        }

        g.fill(panelX + 8, panelY + panelHeight - 25, panelX + panelWidth - 8, panelY + panelHeight - 24,
                ScreenUtils.withAlpha(renderer.getDividerColor(), 190));

        for (var renderable : this.renderables) {
            renderable.render(g, mouseX, mouseY, partialTick);
        }

        if (!hoveredItem.isEmpty()) {
            g.renderTooltip(font, hoveredItem, mouseX, mouseY);
        } else if (hoveredIngredient != null) {
            g.renderTooltip(font, hoveredIngredient, mouseX, mouseY);
        }
    }

    private void renderInvSlot(GuiGraphics g, Inventory inv, int slot, int x, int y,
                               Set<ResourceLocation> neededIds, int mouseX, int mouseY) {
        int size = SLOT_STEP - 2;
        boolean hovered = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        ItemStack stack = inv.getItem(slot);
        boolean matchesNeeded = !stack.isEmpty() && neededIds.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));

        if (matchesNeeded) {
            g.fill(x, y, x + size, y + size,
                    hovered ? ScreenUtils.withAlpha(ThemeColors.UPGRADE_READY_COLOR, 75)
                            : ScreenUtils.withAlpha(ThemeColors.UPGRADE_READY_COLOR, 38));
            ScreenUtils.drawChamferRect(g, x, y, size, size, 2,
                    ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
        } else {
            renderer.drawSlot(g, x, y, size, size, hovered);
        }

        if (!stack.isEmpty()) {
            g.renderItem(stack, x + 1, y + 1);
            g.renderItemDecorations(font, stack, x + 1, y + 1);
            if (hovered) {
                hoveredItem = stack;
                hoveredSlotIndex = slot;
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int listHeight = ingredientsHeight(font.split(INVENTORY_HINT, panelWidth - 20).size());
        if (button == 0 && listHeight > 0 && ingredientScroll.needsScrollbar()
                && ingredientScroll.mouseClicked(mouseX, mouseY, panelX + panelWidth - 9,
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
        int listHeight = ingredientsHeight(font.split(INVENTORY_HINT, panelWidth - 20).size());
        if (mouseY >= ingredientsTop() && mouseY < ingredientsTop() + listHeight && ingredientScroll.mouseScrolled(verticalScroll)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalScroll, verticalScroll);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        int listHeight = ingredientsHeight(font.split(INVENTORY_HINT, panelWidth - 20).size());
        return ingredientScroll.mouseDragged(mouseY, ingredientsTop(), listHeight, listHeight,
                ingredients.size() * INGREDIENT_ROW_HEIGHT) || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return ingredientScroll.mouseReleased() || super.mouseReleased(mouseX, mouseY, button);
    }
}
