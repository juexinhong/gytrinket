package com.gytrinket.gytrinket.bootstrap;

import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.shared.bootstrap.ModuleOrder;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 模块运行时：校验 id/依赖、拓扑排序、按顺序跑 register/setup。
 * <p>
 * 排序规则：只依赖真实依赖；同层模块保持 {@link ModModules#all()} 里的声明顺序，保证行为可预测。
 */
public final class ModRuntime {

    private final ModuleContext context;
    private final List<GyModule> modules;

    public ModRuntime(FMLJavaModLoadingContext loadingContext) {
        this.context = new ModuleContext(loadingContext);
        this.modules = ModuleOrder.resolve(ModModules.all(), GyModule::id, GyModule::requires);
        List<String> ids = new ArrayList<>(modules.size());
        for (GyModule module : modules) {
            ids.add(module.id());
        }
        gytrinket.LOGGER.info("[gytrinket] modules ({}) : {}", modules.size(), String.join(" -> ", ids));
    }

    public void registerAll() {
        for (GyModule module : modules) {
            gytrinket.LOGGER.debug("[gytrinket] register {}", module.id());
            module.register(context);
        }
    }

    public void setupAll() {
        for (GyModule module : modules) {
            gytrinket.LOGGER.debug("[gytrinket] setup {}", module.id());
            module.setup(context);
        }
    }

    public List<String> moduleIds() {
        List<String> ids = new ArrayList<>(modules.size());
        for (GyModule module : modules) {
            ids.add(module.id());
        }
        return List.copyOf(ids);
    }

}
