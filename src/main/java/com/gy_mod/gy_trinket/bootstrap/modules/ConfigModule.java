package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.config.ClientConfig;
import com.gy_mod.gy_trinket.config.Config;
import net.minecraftforge.fml.config.ModConfig;

/**
 * 配置模块：两份 ForgeConfigSpec 的注册点。
 */
public final class ConfigModule implements GyModule {

    @Override
    public String id() {
        return "core.config";
    }

    @Override
    public void register(ModuleContext context) {
        context.registerConfig(ModConfig.Type.COMMON, Config.SPEC, "gytrinket/gytrinket-common.toml");
        context.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC, "gytrinket/gytrinket-client.toml");
    }
}
