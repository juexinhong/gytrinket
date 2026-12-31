package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.compat.CuriosCompat;
import com.gy_mod.gy_trinket.compat.FtbQuestsCompat;
import com.gy_mod.gy_trinket.compat.TaczCompat;

import java.util.Set;

/**
 * 兼容模块：Curios / FTB Quests 未安装时静默降级。
 */
public final class CompatModule implements GyModule {

    @Override
    public String id() {
        return "core.compat";
    }

    @Override
    public Set<String> requires() {
        return Set.of("core.registry");
    }

    @Override
    public void register(ModuleContext context) {
        CuriosCompat.init();
        TaczCompat.init();
        // FTB 任务：任务奖励的经验计入光点经验（未安装 FTB Quests 时静默跳过）
        FtbQuestsCompat.init();
    }
}
