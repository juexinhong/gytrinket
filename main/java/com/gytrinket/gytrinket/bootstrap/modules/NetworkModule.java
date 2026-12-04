package com.gytrinket.gytrinket.bootstrap.modules;

import com.gytrinket.gytrinket.bootstrap.GyModule;
import com.gytrinket.gytrinket.bootstrap.ModuleContext;
import com.gytrinket.gytrinket.network.NetworkHandler;

/**
 * 网络模块：加载器的数据包注册入口。
 */
public final class NetworkModule implements GyModule {

    @Override
    public String id() {
        return "core.network";
    }

    @Override
    public void register(ModuleContext context) {
        context.modBus().addListener(NetworkHandler::registerMessages);
    }
}
