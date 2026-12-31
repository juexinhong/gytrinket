package com.gytrinket.gytrinket.bootstrap;

import com.gytrinket.gytrinket.bootstrap.modules.AttributeModule;
import com.gytrinket.gytrinket.bootstrap.modules.CompatModule;
import com.gytrinket.gytrinket.bootstrap.modules.ConfigModule;
import com.gytrinket.gytrinket.bootstrap.modules.ConstructModule;
import com.gytrinket.gytrinket.bootstrap.modules.DamageModule;
import com.gytrinket.gytrinket.bootstrap.modules.NetworkModule;
import com.gytrinket.gytrinket.bootstrap.modules.RegistryModule;
import com.gytrinket.gytrinket.bootstrap.modules.ShieldModule;
import com.gytrinket.gytrinket.bootstrap.modules.StorageModule;
import com.gytrinket.gytrinket.bootstrap.modules.TickModule;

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
                new CompatModule(),
                new ConfigModule()
        );
    }
}
