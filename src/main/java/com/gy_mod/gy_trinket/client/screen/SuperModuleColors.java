package com.gy_mod.gy_trinket.client.screen;

import com.gy_mod.gy_trinket.gytrinket;
import com.gy_mod.gy_trinket.items.ModItems;
import com.gytrinket.shared.display.SuperModulePalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.IdentityHashMap;
import java.util.Map;

/** 原版生成物品模型的第 0 层是灰度图，颜色只在客户端提交物品顶点时应用。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SuperModuleColors {
    private static final long START = System.nanoTime();
    private static final Map<ItemStack, Integer> SLOTS = new IdentityHashMap<>();
    private static boolean indexed;
    private static long frameNanos;
    private static ItemStack drawing;
    private static int drawingOffset;

    private SuperModuleColors() {}

    @SubscribeEvent
    public static void register(RegisterColorHandlersEvent.Item event) {
        event.register(SuperModuleColors::tint, ModItems.CHARGED_SHIELD_MODULE.get(), ModItems.GRUDGE_MODULE.get(),
                ModItems.APEX_APPARATUS_MODULE.get(), ModItems.FURNACE_CORE_MODULE.get(), ModItems.INFUSE_MODULE.get());
    }

    public static void beginFrame() {
        frameNanos = System.nanoTime() - START;
        SLOTS.clear();
        indexed = false;
    }

    private static int tint(ItemStack stack, int layer) {
        if (layer != 0) return -1;
        if (drawing == stack) return SuperModulePalette.argb(frameNanos, drawingOffset);
        if (!indexed) indexSlots();
        return SuperModulePalette.argb(frameNanos, SLOTS.getOrDefault(stack, 0) * 12);
    }

    // ItemColor 不提供槽号。仅在这一帧确实画到超越模块时建立索引，同一物品的各个面共用。
    private static void indexSlots() {
        indexed = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AbstractContainerScreen<?> screen) {
            for (Slot slot : screen.getMenu().slots) {
                if (!slot.isActive()) continue;
                ItemStack stack = slot.getItem();
                if (!stack.isEmpty()) SLOTS.put(stack, slot.index);
            }
        } else if (mc.player != null) {
            for (int i = 0; i < 9; i++) {
                ItemStack stack = mc.player.getInventory().getItem(i);
                if (!stack.isEmpty()) SLOTS.put(stack, i);
            }
        }
    }

    static void listItem(GuiGraphics g, ItemStack stack, int x, int y, int slot) {
        render(g, stack, x, y, slot * 12);
    }

    static void choice(GuiGraphics g, ItemStack stack, int x, int y, int slot) {
        render(g, stack, x, y, slot * 24);
    }

    // 面板可能在不同位置复用同一个 ItemStack。按逻辑槽位指定色相，滚动和拖拽都不改变它。
    private static void render(GuiGraphics g, ItemStack stack, int x, int y, int offset) {
        ItemStack previous = drawing;
        int previousOffset = drawingOffset;
        drawing = stack;
        drawingOffset = offset;
        try {
            g.renderItem(stack, x, y);
        } finally {
            drawing = previous;
            drawingOffset = previousOffset;
        }
    }
}
