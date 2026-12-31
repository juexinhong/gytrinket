package com.gytrinket.gytrinket;

import com.gytrinket.gytrinket.bootstrap.ModRuntime;
import com.gytrinket.gytrinket.bootstrap.ModuleContext;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

@Mod(gytrinket.MODID)
public class gytrinket {
    public static final String MODID = "gytrinket";
    public static final Logger LOGGER = LogUtils.getLogger();

    public gytrinket(IEventBus modBus, ModContainer container) {
        ModuleContext modules = new ModuleContext(modBus, container);
        ModRuntime runtime = new ModRuntime(modules);
        runtime.registerAll();
        modules.modBus().addListener((FMLCommonSetupEvent event) -> runtime.setupAll());
    }
}
