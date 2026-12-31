package com.gy_mod.gy_trinket.core.entity.construct.turret;

import com.gy_mod.gy_trinket.core.entity.construct.ConstructTypeRegistry;

/**
 * 炮台构造体注册器
 */
public class TurretRegistry implements ConstructTypeRegistry.IConstructRegistry {
    @Override
    public void register() {
        TurretConstructTypes.register();
    }
}
