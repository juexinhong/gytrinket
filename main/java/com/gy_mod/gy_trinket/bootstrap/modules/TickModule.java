package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.core.TickScheduler;

/**
 * tick 模块：服务端任务调度器。
 */
public final class TickModule implements GyModule {

    @Override
    public String id() {
        return "core.tick";
    }

    @Override
    public void register(ModuleContext context) {
        context.registerGame(TickScheduler.class);
    }
}
