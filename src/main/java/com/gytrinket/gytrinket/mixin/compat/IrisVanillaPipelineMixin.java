package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.blocks.ShaderLightMaterials;
import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Iris 1.8 关闭光影或编译失败时回退到这个管线。仅复位模组自己的标记，保留材质表。 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.VanillaRenderingPipeline", remap = false)
public abstract class IrisVanillaPipelineMixin {
    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void gytrinket$resetLightMarkers(CallbackInfo ci) {
        ShaderLightMaterials.clear();
        ShaderModCompat.updateDepthViewport("");
    }
}
