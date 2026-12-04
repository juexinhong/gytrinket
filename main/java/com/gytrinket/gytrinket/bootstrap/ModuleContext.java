package com.gytrinket.gytrinket.bootstrap;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;

/** Loader registration surface used only during startup. */
public final class ModuleContext {
    private final IEventBus modBus;
    private final ModContainer configRegistrar;

    public ModuleContext(IEventBus modBus, ModContainer configRegistrar) {
        this.modBus = modBus;
        this.configRegistrar = configRegistrar;
    }

    public IEventBus modBus() {
        return modBus;
    }

    public void registerGame(Object listener) {
        NeoForge.EVENT_BUS.register(listener);
    }

    public void registerConfig(ModConfig.Type type, ModConfigSpec spec, String file) {
        configRegistrar.registerConfig(type, spec, file);
    }
}
