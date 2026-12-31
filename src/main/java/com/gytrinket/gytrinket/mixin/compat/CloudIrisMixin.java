package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.client.world.CloudShader;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Map;

/**
 * Iris 1.8 按渲染阶段编译转换后的源码。以实际使用的半透明阶段为准，
 * 避免光影回退共用地形文件时污染实体层、阴影层或 Iris 的源码缓存。
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.programs.SodiumPrograms", remap = false)
public abstract class CloudIrisMixin {
    @ModifyArg(method = "<init>", index = 1, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/irisshaders/iris/pipeline/programs/SodiumPrograms;createGlShaders(Ljava/lang/String;Ljava/util/Map;)Ljava/util/Map;"))
    private Map<Enum<?>, String> gytrinket$addClouds(String pass, Map<Enum<?>, String> sources) {
        if (!"translucent".equals(pass)) return sources;
        var patched = CloudShader.extendTranslucentStages(sources);
        LoggerFactory.getLogger(CloudShader.class).debug("Iris translucent stages {}, cloud filter active={}",
                sources.keySet(), patched != sources);
        return patched;
    }
}
