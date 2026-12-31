package com.gy_mod.gy_trinket.bootstrap;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/** Loader registration surface used only during startup. */
public final class ModuleContext {
    private final IEventBus modBus;
    private final FMLJavaModLoadingContext configRegistrar;

    public ModuleContext(IEventBus modBus, FMLJavaModLoadingContext configRegistrar) {
        this.modBus = modBus;
        this.configRegistrar = configRegistrar;
    }

    public IEventBus modBus() {
        return modBus;
    }

    public void registerGame(Object listener) {
        MinecraftForge.EVENT_BUS.register(listener);
    }

    public void registerConfig(ModConfig.Type type, ForgeConfigSpec spec, String file) {
        configRegistrar.registerConfig(type, spec, file);
    }
}
