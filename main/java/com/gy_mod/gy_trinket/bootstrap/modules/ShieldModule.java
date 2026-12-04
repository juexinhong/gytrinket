package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.core.shield.type.ReflectShieldType;
import com.gy_mod.gy_trinket.core.shield.type.ShieldTypeManager;

import java.util.Set;

/**
 * 护盾模块：护盾类型注册与初始化。
 */
public final class ShieldModule implements GyModule {

    @Override
    public String id() {
        return "core.shield";
    }

    @Override
    public Set<String> requires() {
        return Set.of("core.attribute");
    }

    @Override
    public void register(ModuleContext context) {
        context.registerGame(ShieldTypeManager.class);
        context.registerGame(ReflectShieldType.class);
    }

    @Override
    public void setup(ModuleContext context) {
        ShieldTypeManager.init();
    }
}
