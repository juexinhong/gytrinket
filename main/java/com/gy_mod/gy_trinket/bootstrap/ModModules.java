package com.gy_mod.gy_trinket.bootstrap;

import com.gy_mod.gy_trinket.bootstrap.modules.AttributeModule;
import com.gy_mod.gy_trinket.bootstrap.modules.CompatModule;
import com.gy_mod.gy_trinket.bootstrap.modules.ConfigModule;
import com.gy_mod.gy_trinket.bootstrap.modules.ConstructModule;
import com.gy_mod.gy_trinket.bootstrap.modules.DamageModule;
import com.gy_mod.gy_trinket.bootstrap.modules.NetworkModule;
import com.gy_mod.gy_trinket.bootstrap.modules.RegistryModule;
import com.gy_mod.gy_trinket.bootstrap.modules.ShieldModule;
import com.gy_mod.gy_trinket.bootstrap.modules.StorageModule;
import com.gy_mod.gy_trinket.bootstrap.modules.TickModule;

import java.util.List;

public final class ModModules {
    private ModModules() {}

    public static List<GyModule> all() {
        return List.of(
                new RegistryModule(),
                new NetworkModule(),
                new TickModule(),
                new StorageModule(),
                new AttributeModule(),
                new DamageModule(),
                new ShieldModule(),
                new ConstructModule(),
                new ConfigModule(),
                new CompatModule()
        );
    }
}
