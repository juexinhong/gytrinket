package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.client.world.CloudShader;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.shaders.Program;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.io.InputStream;

@Mixin(Program.class)
public abstract class CloudProgramMixin {
    @ModifyVariable(method = "compileShaderInternal", at = @At("STORE"), index = 5, require = 0)
    private static String gytrinket$translucent(String source, Program.Type type, String name, InputStream input,
                                               String origin, GlslPreprocessor preprocessor) {
        if (!"rendertype_translucent".equals(name) && !"minecraft:rendertype_translucent".equals(name)) return source;
        return CloudShader.extend(source, type == Program.Type.VERTEX, false);
    }
}
