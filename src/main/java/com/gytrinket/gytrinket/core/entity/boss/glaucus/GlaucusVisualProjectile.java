package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Glaucus projectile base sharing smooth client-tick flight interpolation with effect entities. */
abstract class GlaucusVisualProjectile extends Projectile {
    @Nullable
    private final GlaucusClientFlight visualFlight;

    protected GlaucusVisualProjectile(EntityType<? extends Projectile> type, Level level) {
        super(type, level);
        this.visualFlight = level.isClientSide ? new GlaucusClientFlight() : null;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        if (this.visualFlight == null) {
            super.lerpTo(x, y, z, yaw, pitch, steps);
            return;
        }
        this.visualFlight.onLerpTo(x, y, z);
    }

    @Override
    public double lerpTargetX() {
        Vec3 pos = this.visualFlight != null ? this.visualFlight.networkPosition() : null;
        return pos != null ? pos.x : super.lerpTargetX();
    }

    @Override
    public double lerpTargetY() {
        Vec3 pos = this.visualFlight != null ? this.visualFlight.networkPosition() : null;
        return pos != null ? pos.y : super.lerpTargetY();
    }

    @Override
    public double lerpTargetZ() {
        Vec3 pos = this.visualFlight != null ? this.visualFlight.networkPosition() : null;
        return pos != null ? pos.z : super.lerpTargetZ();
    }

    protected final void tickClientFlight(float syncedSize, boolean moving) {
        if (this.visualFlight != null) {
            this.visualFlight.tick(this, syncedSize, moving, this::updateRotation);
        }
    }

    final Vec3 getRenderVelocity(float partialTick) {
        return this.visualFlight != null
                ? this.visualFlight.getRenderVelocity(this, partialTick) : this.getDeltaMovement();
    }

    protected final float interpolateVisualSize(float partialTick, float syncedSize) {
        return this.visualFlight != null
                ? this.visualFlight.interpolateVisualSize(partialTick, syncedSize) : syncedSize;
    }
}
