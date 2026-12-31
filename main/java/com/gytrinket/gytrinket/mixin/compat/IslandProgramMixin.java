package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.core.world.IslandTeleporter;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL20C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 主世界可能与孤岛共用已编译的光影程序，按当前维度设置开关。 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.gl.program.Program", remap = false)
public abstract class IslandProgramMixin {
    @Shadow public abstract int getProgramId();
    @Unique private int gytrinket$islandLocation = -2;

    @Inject(method = "use", at = @At("RETURN"), require = 0)
    private void gytrinket$selectSky(CallbackInfo ci) {
        if (gytrinket$islandLocation == -2) {
            gytrinket$islandLocation = GL20C.glGetUniformLocation(getProgramId(), "gyIslandBlockClouds");
        }
        if (gytrinket$islandLocation < 0) return;
        var level = Minecraft.getInstance().level;
        boolean island = level != null && IslandTeleporter.ISLAND_DIMENSION.equals(level.dimension());
        GL20C.glUniform1i(gytrinket$islandLocation, island ? 1 : 0);
    }
}
