package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.client.world.CloudShader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** 光影的天空云单独生成用于遮挡半透明地形的深度。仅处理已知的生成通道。 */
@Pseudo
@Mixin(targets = "net.coderbot.iris.postprocess.CompositeRenderer", remap = false)
public abstract class IslandCompositeMixin {
    @ModifyArg(method = "createProgram", index = 3, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/coderbot/iris/gl/program/ProgramBuilder;begin(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Lcom/google/common/collect/ImmutableSet;)Lnet/coderbot/iris/gl/program/ProgramBuilder;"))
    private String gytrinket$physicalClouds(String fragment) {
        return CloudShader.guardSkyClouds(fragment);
    }
}
