package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.core.attribute.AttributeManager;

/**
 * 属性模块：属性定义表与属性重算事件的总线入口。
 */
public final class AttributeModule implements GyModule {

    @Override
    public String id() {
        return "core.attribute";
    }

    @Override
    public void register(ModuleContext context) {
        context.registerGame(AttributeManager.class);
    }
}
