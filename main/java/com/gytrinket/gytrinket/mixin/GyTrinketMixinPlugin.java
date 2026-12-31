package com.gytrinket.gytrinket.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Mixin 条件加载插件：
 * 可选联动（TaCZ、Sodium、Iris）未安装时跳过对应 compat Mixin，避免启动期刷出 ClassNotFoundException 警告。
 */
public final class GyTrinketMixinPlugin implements IMixinConfigPlugin {

    private static final String TACZ_MIXIN_PREFIX = "com.gytrinket.gytrinket.mixin.compat.Tacz";
    private boolean taczLoaded;
    private boolean sodiumLoaded;
    private boolean irisLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        LoadingModList modList = LoadingModList.get();
        this.taczLoaded = modList != null && modList.getModFileById("tacz") != null;
        this.sodiumLoaded = modList != null && modList.getModFileById("sodium") != null;
        this.irisLoaded = modList != null && modList.getModFileById("iris") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.startsWith(TACZ_MIXIN_PREFIX)) {
            return this.taczLoaded;
        }
        if (targetClassName.startsWith("net.caffeinemc.mods.sodium.")) return sodiumLoaded;
        if (targetClassName.startsWith("net.irisshaders.iris.")) return irisLoaded;
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
