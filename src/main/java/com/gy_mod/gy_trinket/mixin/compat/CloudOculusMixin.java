package com.gy_mod.gy_trinket.mixin.compat;

import com.gy_mod.gy_trinket.client.world.CloudShader;
import com.gy_mod.gy_trinket.client.compat.ShaderModCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

/** 仅接入有直接顶点到片元通路的区块半透明程序，跳过自带几何或细分阶段的光影。 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.SodiumTerrainPipeline", remap = false)
public abstract class CloudOculusMixin {
    @Shadow Optional<String> translucentVertex;
    @Shadow Optional<String> translucentFragment;
    @Shadow Optional<String> translucentGeometry;
    @Shadow Optional<String> translucentTessControl;
    @Shadow Optional<String> translucentTessEval;

    @Inject(method = "patchShaders", at = @At("RETURN"), require = 0)
    private void gytrinket$addClouds(CallbackInfo ci) {
        ShaderModCompat.updateDepthViewport(translucentVertex.orElse(""));
        if (translucentGeometry.isPresent() || translucentTessControl.isPresent() || translucentTessEval.isPresent())
            return;
        if (CloudShader.supported(translucentVertex.orElse(""), translucentFragment.orElse(""))) {
            translucentVertex = translucentVertex.map(source -> CloudShader.extend(source, true, true));
            translucentFragment = translucentFragment.map(source -> CloudShader.extend(source, false, true));
        }
    }
}
