package com.gy_mod.gy_trinket.items;

import com.gy_mod.gy_trinket.gytrinket;
import com.gytrinket.shared.display.DisplayOrder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.Comparator;

public class ModCreativeModeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, gytrinket.MODID);

    public static final RegistryObject<CreativeModeTab> GY_TRINKET_TAB = CREATIVE_MODE_TABS.register("gy_trinket_tab",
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