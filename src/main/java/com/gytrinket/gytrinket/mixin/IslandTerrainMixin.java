package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.client.world.IslandTerrainBindings;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 与 CloudLayerMixin 一致。Sodium 覆写此方法时，Mixin 先检查优先级才会检查可选调用点。
@Mixin(value = LevelRenderer.class, priority = 1100)
public abstract class IslandTerrainMixin {
    @Unique private final IslandTerrainBindings gytrinket$terrain = new IslandTerrainBindings();

    @Inject(method = "renderSectionLayer", at = @At("HEAD"), require = 0)
    private void gytrinket$beginTerrain(CallbackInfo ci) {
        gytrinket$terrain.begin();
    }

    // Sodium 等替换区块绘制循环时无需绑定。原版仍在层末执行 VertexBuffer.unbind()。
    @Redirect(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;bind()V"))
    private void gytrinket$bindTerrain(VertexBuffer buffer) {
        gytrinket$terrain.bind(buffer);
    }

    @Inject(method = {"setLevel", "close"}, at = @At("HEAD"))
    private void gytrinket$releaseTerrain(CallbackInfo ci) {
        gytrinket$terrain.close();
    }
}
