package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.client.MixinBridge;
import com.gytrinket.gytrinket.client.shield.ShieldHudRenderer;
import com.gytrinket.gytrinket.client.shield.type.SiphonClientData;
import com.gytrinket.gytrinket.client.world.IslandSky;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GameRenderer.class, priority = 500)
public class GameRendererMixin {

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void gytrinket$onBobHurt(PoseStack poseStack, float partialTicks, CallbackInfo ci) {
        // 护盾>0时取消镜头摇晃
        double currentShield = ShieldHudRenderer.getInstance().getCurrentShield();
        if (currentShield > 0) {
            int[] protectedIds = SiphonClientData.getProtectedEntityIds();
            if (protectedIds == null || protectedIds.length == 0) {
                ci.cancel();
                return;
            }
        }

        // no_hurt_effect 伤害直接取消镜头摇晃
        if (MixinBridge.isSuppressBobHurt()) {
            ci.cancel();
        }
    }

    /**
     * Shader packs finalize their composite at the TAIL of GameRenderer.renderLevel.
     * Draw the island sky after that with a low mixin priority so it is not
     * overwritten by the pack's final pass.
     */
    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void gytrinket$afterLevel(DeltaTracker deltaTracker, CallbackInfo ci) {
        IslandSky.onGameRendererTail();
        // 天空是最后补画的，会盖掉 AFTER_LEVEL 阶段的护盾地面特效、粒子、蓝龙体积光与信标光束 —— 在它之后补画
        com.gytrinket.gytrinket.client.shield.type.ShieldGroundRenderer.renderAfterSky();
        com.gytrinket.gytrinket.client.effect.particle.ShieldParticleRenderEvent.renderAfterSky();
        com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusVfxVolumetricRenderer.renderAfterSky();
        com.gytrinket.gytrinket.client.GlaucusBeaconRenderer.renderAfterSky();
    }
}
