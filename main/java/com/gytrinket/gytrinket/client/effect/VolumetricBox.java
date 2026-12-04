package com.gytrinket.gytrinket.client.effect;

import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public record VolumetricBox(Vec3 origin, Vec3 forward, Vec3 right, Vec3 up,
                            float span, float back, float front, AABB bounds) {
    public static VolumetricBox along(Vec3 origin, Vec3 forward, float span, float back, float front) {
        Vec3 right = EnergyWaveVisualManager.findUp(forward).cross(forward).normalize();
        Vec3 up = forward.cross(right).normalize();
        AABB bounds = new AABB(origin.subtract(forward.scale(back)), origin.add(forward.scale(front)))
                .inflate((Math.abs(right.x) + Math.abs(up.x)) * span,
                        (Math.abs(right.y) + Math.abs(up.y)) * span,
                        (Math.abs(right.z) + Math.abs(up.z)) * span);
        return new VolumetricBox(origin, forward, right, up, span, back, front, bounds);
    }

    public static boolean isVisible(Frustum frustum, AABB bounds) {
        return frustum == null || frustum.isVisible(bounds);
    }

    public static float detailScale(AABB bounds, Vec3 camera) {
        // Use the nearest point of the effect so that large, nearby volumes keep their detail.
        double dx = Math.max(0, Math.max(bounds.minX - camera.x, camera.x - bounds.maxX));
        double dy = Math.max(0, Math.max(bounds.minY - camera.y, camera.y - bounds.maxY));
        double dz = Math.max(0, Math.max(bounds.minZ - camera.z, camera.z - bounds.maxZ));
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return (float) Mth.clamp((64.0 - distance) / 24.0, 0.0, 1.0);
    }
}
