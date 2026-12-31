package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.client.world.CloudVisibility;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import com.mojang.math.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 优先检查原版调用点。Rubidium 完全替换此方法时只保留入口，绑定改由其区块绘制器完成。
@Mixin(value = LevelRenderer.class, priority = 1100)
public abstract class CloudLayerMixin {
    @Inject(method = "renderChunkLayer", at = @At("HEAD"))
    private void gytrinket$cloudLayer(RenderType layer, PoseStack pose, double x, double y, double z,
                                      Matrix4f projection, CallbackInfo ci) {
        if (layer == RenderType.translucent()) CloudVisibility.begin(x, y, z);
    }

    // Rubidium 替换了原版区块绘制，由单独的可选挂钩处理。
    @Inject(method = "renderChunkLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V", shift = At.Shift.AFTER))
    private void gytrinket$cloudBind(CallbackInfo ci) {
        CloudVisibility.bind();
    }

    @Inject(method = "renderChunkLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
    private void gytrinket$cloudEnd(CallbackInfo ci) {
        CloudVisibility.end();
    }
}
