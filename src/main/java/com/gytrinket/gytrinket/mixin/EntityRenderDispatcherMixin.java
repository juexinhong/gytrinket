package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.client.projectile.ClientProjectileScaleCache;
import com.gytrinket.gytrinket.core.entity.construct.OwnedMobScale;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;

/**
 * 弹射物和归属生物模型缩放
 * <p>
 * 在 EntityRenderDispatcher.render 内部、vanilla 已完成 pushPose + translate
 * （平移到实体渲染位置）之后、具体渲染器绘制之前注入：
 * 再 push 一层并缩放，缩放中心为实体位置本身。
 * <p>
 * 不能在方法 HEAD（世界原点）处缩放：vanilla 的 translate 发生在缩放之后，
 * 平移向量会被一起放大/缩小，模型会被甩离真实位置（视觉上"消失"）。
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    private static final String RENDER_METHOD =
        "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String RENDERER_RENDER_TARGET =
        "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Unique
    private final ArrayDeque<Entity> gytrinket$scaledEntities = new ArrayDeque<>();

    @Inject(method = RENDER_METHOD, at = @At(value = "INVOKE", target = RENDERER_RENDER_TARGET))
    private void gytrinket$pushEntityScale(Entity entity, double x, double y, double z, float rotationYaw, float partialTicks, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo ci) {
        float scale;
        if (entity instanceof Projectile projectile) {
            scale = ClientProjectileScaleCache.getRenderScale(projectile);
        } else if (entity instanceof LivingEntity living) {
            scale = OwnedMobScale.get(living);
        } else {
            return;
        }
        if (scale == 1.0F) {
            return;
        }

        gytrinket$scaledEntities.push(entity);
        poseStack.pushPose();
        poseStack.scale(scale, scale, scale);
    }

    @Inject(method = RENDER_METHOD, at = @At(value = "INVOKE", target = RENDERER_RENDER_TARGET, shift = At.Shift.AFTER))
    private void gytrinket$popEntityScale(Entity entity, double x, double y, double z, float rotationYaw, float partialTicks, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo ci) {
        if (gytrinket$scaledEntities.peek() == entity) {
            gytrinket$scaledEntities.pop();
            poseStack.popPose();
        }
    }
}
