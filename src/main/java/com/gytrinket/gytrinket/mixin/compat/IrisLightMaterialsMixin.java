package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.blocks.ShaderLightMaterials;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings", remap = false)
public abstract class IrisLightMaterialsMixin {
    @Inject(method = "setBlockStateIds", at = @At("HEAD"), require = 0)
    private void gytrinket$lightMaterials(Object2IntMap<BlockState> ids, CallbackInfo ci) {
        ShaderLightMaterials.apply(ids);
    }
}
