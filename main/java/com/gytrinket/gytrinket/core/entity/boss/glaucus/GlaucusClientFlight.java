package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Shared client-side flight interpolation for Glaucus projectiles and non-projectile effect entities,
 * sampling motion on client ticks so network packets cannot move a rendered effect mid-frame.
 */
final class GlaucusClientFlight {
    private static final int CORRECTION_TICKS = 3;
    private static final double TELEPORT_DISTANCE_SQR = 8.0D * 8.0D;

    @Nullable
    private Vec3 networkPosition;
    private boolean positionPending;
    private Vec3 correction = Vec3.ZERO;
    private int correctionTicks;
    @Nullable
    private Vec3 velocity;
    private Vec3 previousVelocity = Vec3.ZERO;
    private float size;
    private float previousSize;

    void onLerpTo(double x, double y, double z) {
        this.networkPosition = new Vec3(x, y, z);
        this.positionPending = true;
    }

    @Nullable
    Vec3 networkPosition() {
        return this.networkPosition;
    }

    void tick(Entity entity, float syncedSize, boolean moving, Runnable updateRotation) {
        if (this.positionPending && this.networkPosition != null) {
            this.positionPending = false;
            Vec3 error = this.networkPosition.subtract(entity.position());
            if (error.lengthSqr() > TELEPORT_DISTANCE_SQR) {
                entity.setPos(this.networkPosition);
                entity.setOldPosAndRot();
                this.correction = Vec3.ZERO;
                this.correctionTicks = 0;
            } else {
                this.correction = error;
                this.correctionTicks = CORRECTION_TICKS;
            }
        }

        Vec3 vel = moving ? entity.getDeltaMovement() : Vec3.ZERO;
        this.previousVelocity = this.velocity != null ? this.velocity : vel;
        this.velocity = vel;
        this.previousSize = this.size > 0.0F ? this.size : syncedSize;
        this.size = Mth.lerp(0.5F, this.previousSize, syncedSize);

        Vec3 correctionStep = Vec3.ZERO;
        if (this.correctionTicks > 0) {
            correctionStep = this.correction.scale(1.0D / this.correctionTicks);
            this.correction = this.correction.subtract(correctionStep);
            this.correctionTicks--;
        }
        entity.setPos(entity.getX() + vel.x + correctionStep.x,
                entity.getY() + vel.y + correctionStep.y, entity.getZ() + vel.z + correctionStep.z);
        if (moving) {
            updateRotation.run();
        }
    }

    Vec3 getRenderVelocity(Entity entity, float partialTick) {
        return this.velocity != null
                ? this.previousVelocity.lerp(this.velocity, partialTick) : entity.getDeltaMovement();
    }

    float interpolateVisualSize(float partialTick, float syncedSize) {
        return this.size > 0.0F ? Mth.lerp(partialTick, this.previousSize, this.size) : syncedSize;
    }

    static void updateRotationFromVelocity(Entity entity) {
        Vec3 movement = entity.getDeltaMovement();
        double horizontal = movement.horizontalDistance();
        entity.setXRot(lerpRotation(entity.xRotO, (float) (Mth.atan2(movement.y, horizontal) * (180.0F / (float) Math.PI))));
        entity.setYRot(lerpRotation(entity.yRotO, (float) (Mth.atan2(movement.x, movement.z) * (180.0F / (float) Math.PI))));
    }

    private static float lerpRotation(float currentRotation, float targetRotation) {
        while (targetRotation - currentRotation < -180.0F) {
            currentRotation -= 360.0F;
        }
        while (targetRotation - currentRotation >= 180.0F) {
            currentRotation += 360.0F;
        }
        return Mth.lerp(0.2F, currentRotation, targetRotation);
    }
}
