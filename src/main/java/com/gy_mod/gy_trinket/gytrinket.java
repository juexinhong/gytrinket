package com.gy_mod.gy_trinket;

import com.gy_mod.gy_trinket.bootstrap.ModRuntime;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

@Mod(gytrinket.MODID)
public class gytrinket {
    public static final String MODID = "gytrinket";
    public static final Logger LOGGER = LogUtils.getLogger();

    public gytrinket(FMLJavaModLoadingContext context) {
        ModuleContext modules = new ModuleContext(context.getModEventBus(), context);
        ModRuntime runtime = new ModRuntime(modules);
        runtime.registerAll();
        modules.modBus().addListener((FMLCommonSetupEvent event) -> runtime.setupAll());
    }
}
