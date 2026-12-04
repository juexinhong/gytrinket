package com.gytrinket.gytrinket.bootstrap;

import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.shared.bootstrap.ModuleOrder;

import java.util.List;

/** The resolved module list is used only for loader registration and common setup. */
public final class ModRuntime {
    private final ModuleContext context;
    private final List<GyModule> modules;

    public ModRuntime(ModuleContext context) {
        this.context = context;
        this.modules = ModuleOrder.resolve(ModModules.all(), GyModule::id, GyModule::requires);
        gytrinket.LOGGER.info("[gytrinket] modules ({}): {}", modules.size(),
                modules.stream().map(GyModule::id).toList());
    }

    public void registerAll() {
        for (GyModule module : modules) {
            module.register(context);
        }
    }

    public void setupAll() {
        for (GyModule module : modules) {
            module.setup(context);
        }
    }
}
