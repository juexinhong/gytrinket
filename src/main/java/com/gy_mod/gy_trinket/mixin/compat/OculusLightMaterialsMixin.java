package com.gy_mod.gy_trinket.mixin.compat;

import com.gy_mod.gy_trinket.blocks.ShaderLightMaterials;
import com.gy_mod.gy_trinket.client.compat.ShaderModCompat;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings", remap = false)
public abstract class OculusLightMaterialsMixin {
    @Inject(method = "setBlockStateIds", at = @At("HEAD"), require = 0)
    private void gytrinket$lightMaterials(Object2IntMap<BlockState> ids, CallbackInfo ci) {
        ShaderLightMaterials.apply(ids);
    }

    // Oculus 关闭光影时不会重设 blockStateIds，但会清空方块渲染层映射。
    @Inject(method = "setBlockTypeIds", at = @At("HEAD"), require = 0)
    private void gytrinket$clearLightMaterials(Map<?, ?> layers, CallbackInfo ci) {
        if (layers == null) {
            ShaderLightMaterials.clear();
            ShaderModCompat.updateDepthViewport("");
        }
    }
}
