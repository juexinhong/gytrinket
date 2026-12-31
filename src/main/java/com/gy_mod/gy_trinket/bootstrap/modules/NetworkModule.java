package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.network.NetworkHandler;

/**
 * 网络模块：加载器的数据包注册入口。
 */
public final class NetworkModule implements GyModule {

    @Override
    public String id() {
        return "core.network";
    }

    @Override
    public void setup(ModuleContext context) {
        NetworkHandler.registerMessages();
    }
}
