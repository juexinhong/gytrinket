package com.gytrinket.gytrinket.items;

import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.shared.display.DisplayOrder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Comparator;

public class ModCreativeModeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, gytrinket.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> gytrinket_TAB = CREATIVE_MODE_TABS.register("gytrinket_tab",
            () -> CreativeModeTab.builder()
                    .icon(() -> new ItemStack(ModItems.LIGHT_POINT_CORE.get()))
                    .title(Component.translatable("creative_tab.gytrinket"))
                    .displayItems((parameters, output) -> ModItems.ITEMS.getEntries().stream()
                            .sorted(Comparator.comparing(entry -> entry.getId().toString(), DisplayOrder.ITEMS))
                            .forEachOrdered(entry -> output.accept(entry.get())))
                    .build()
    );

    public static void register(IEventBus eventBus) {
        CREATIVE_MODE_TABS.register(eventBus);
    }
}
