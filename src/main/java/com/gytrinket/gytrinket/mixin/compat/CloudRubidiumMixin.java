package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.client.world.CloudShader;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** 不启用外部光影时，Rubidium 的半透明层也使用 block_layer_opaque。 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.gl.shader.GlShader", remap = false)
public abstract class CloudRubidiumMixin {
    @Shadow @Final private ResourceLocation name;

    @ModifyArg(method = "<init>", index = 1, require = 0, at = @At(value = "INVOKE",
            target = "Lme/jellysquid/mods/sodium/client/gl/shader/ShaderWorkarounds;safeShaderSource(ILjava/lang/CharSequence;)V"))
    private CharSequence gytrinket$addClouds(CharSequence shader) {
        if (!name.getNamespace().equals("sodium") || !name.getPath().contains("blocks/block_layer_opaque"))
            return shader;
        return CloudShader.extend(shader.toString(), name.getPath().endsWith(".vsh"), true);
    }
}
