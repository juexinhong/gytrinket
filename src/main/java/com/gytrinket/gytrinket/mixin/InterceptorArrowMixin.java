package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.projectile.ConstructFlightBoundary;
import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在原版水流修正后只缩短射线。速度仍按整段计算，保留边界前命中的伤害。 */
@Mixin(AbstractArrow.class)
public abstract class InterceptorArrowMixin implements ConstructShotBatch.InterceptorArrow {
    @Unique private boolean gytrinket$interceptor;

    @Override
    public void gytrinket$markInterceptor() {
        gytrinket$interceptor = true;
    }

    @ModifyArg(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;add(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"),
            index = 0)
    private Vec3 gytrinket$clipInterceptor(Vec3 movement) {
        if (!gytrinket$interceptor) return movement;
        AbstractArrow arrow = (AbstractArrow) (Object) this;
        if (!(arrow.getLevel() instanceof ServerLevel world)) return movement;
        double fraction = ConstructFlightBoundary.limit(world, arrow.position(), movement);
        return fraction == 1 ? movement : movement.scale(fraction);
    }

    // 第二次取速度位于命中回调（可能反弹）后、原版位移之前。
    @Inject(method = "tick", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"),
            cancellable = true)
    private void gytrinket$stopInterceptor(CallbackInfo ci) {
        if (!gytrinket$interceptor) return;
        AbstractArrow arrow = (AbstractArrow) (Object) this;
        if (arrow.getLevel() instanceof ServerLevel world
                && ConstructFlightBoundary.limit(world, arrow.position(), arrow.getDeltaMovement()) < 1) {
            arrow.discard();
            ci.cancel();
        }
    }
}
