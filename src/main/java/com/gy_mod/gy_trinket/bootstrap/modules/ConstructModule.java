package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretRegistry;
import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.core.entity.construct.ConstructTypeRegistry;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneRegistry;
import com.gy_mod.gy_trinket.core.entity.construct.drone.behavior.CounterPulseBehavior;
import com.gy_mod.gy_trinket.core.entity.construct.drone.behavior.DroneSpecialBehaviorManager;
import com.gy_mod.gy_trinket.core.entity.construct.drone.behavior.NearDeathExplosionBehavior;
import com.gy_mod.gy_trinket.core.entity.construct.drone.behavior.NearDeathProtectionBehavior;
import com.gy_mod.gy_trinket.core.entity.construct.drone.behavior.ReshapingBehavior;
import com.gy_mod.gy_trinket.core.entity.construct.drone.behavior.SelfDestructBehavior;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmRegistry;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.NanoRegenManager;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanRegistry;

import java.util.Set;

/**
 * 构造体模块：三类构造体注册、无人机行为、僚机纳米回复。
 */
public final class ConstructModule implements GyModule {

    @Override
    public String id() {
        return "core.construct";
    }

    @Override
    public Set<String> requires() {
        return Set.of("core.registry", "core.attribute");
    }

    @Override
    public void setup(ModuleContext context) {
        NanoRegenManager.init();

        ConstructTypeRegistry.register(new DroneRegistry());
        ConstructTypeRegistry.register(new WingmanRegistry());
        ConstructTypeRegistry.register(new TurretRegistry());
        ConstructTypeRegistry.register(new SwarmRegistry());
        ConstructTypeRegistry.executeRegistries();

        DroneSpecialBehaviorManager.getInstance().registerBehavior(new NearDeathProtectionBehavior());
        DroneSpecialBehaviorManager.getInstance().registerBehavior(new NearDeathExplosionBehavior());
        DroneSpecialBehaviorManager.getInstance().registerBehavior(new ReshapingBehavior());
        DroneSpecialBehaviorManager.getInstance().registerBehavior(new CounterPulseBehavior());
        DroneSpecialBehaviorManager.getInstance().registerBehavior(new SelfDestructBehavior());
    }
}
