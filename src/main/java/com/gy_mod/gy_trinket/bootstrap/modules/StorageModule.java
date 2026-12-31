package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.storage.datacenter.DataCenterLifecycleHandler;

/**
 * 玩家数据模块：数据槽位注册与登录/登出生命周期。
 */
public final class StorageModule implements GyModule {

    @Override
    public String id() {
        return "core.storage";
    }

    @Override
    public void register(ModuleContext context) {
        context.registerGame(DataCenterLifecycleHandler.class);
    }

    @Override
    public void setup(ModuleContext context) {
        DataCenterLifecycleHandler.init();
    }
}
