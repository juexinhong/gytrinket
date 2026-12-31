package com.gytrinket.gytrinket.client.effect;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Shared geometry for the original volumetric effects. */
public final class VolumetricRenderGeometry {
    private VolumetricRenderGeometry() {}

    public static boolean isVisible(Frustum frustum, AABB bounds) {
        return frustum == null || frustum.isVisible(bounds);
    }

    public static float detailScale(AABB bounds, Vec3 camera) {
        double dx = camera.x - Mth.clamp(camera.x, bounds.minX, bounds.maxX);
        double dy = camera.y - Mth.clamp(camera.y, bounds.minY, bounds.maxY);
        double dz = camera.z - Mth.clamp(camera.z, bounds.minZ, bounds.maxZ);
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return (float) Mth.clamp((64.0 - distance) / 24.0, 0.0, 1.0);
    }

    public static void emitRightHandedBox(BufferBuilder buffer,
                                          Vec3 center, Vec3 right, Vec3 up, Vec3 forward,
                                          float maxSpan, float maxBack, float maxForward) {
        Vec3 rP = right.scale(maxSpan);
        Vec3 rN = right.scale(-maxSpan);
        Vec3 uP = up.scale(maxSpan);
        Vec3 uN = up.scale(-maxSpan);
        Vec3 fP = forward.scale(maxForward);
        Vec3 fN = forward.scale(-maxBack);

        Vec3 v000 = center.add(rN).add(uN).add(fN);
        Vec3 v001 = center.add(rN).add(uN).add(fP);
        Vec3 v010 = center.add(rN).add(uP).add(fN);
        Vec3 v011 = center.add(rN).add(uP).add(fP);
        Vec3 v100 = center.add(rP).add(uN).add(fN);
        Vec3 v101 = center.add(rP).add(uN).add(fP);
        Vec3 v110 = center.add(rP).add(uP).add(fN);
        Vec3 v111 = center.add(rP).add(uP).add(fP);

        // +Z (forward+)
        quad(buffer, v001, v101, v111, v011);
        // -Z (forward-)
        quad(buffer, v100, v000, v010, v110);
        // +X (right+)
        quad(buffer, v101, v100, v110, v111);
        // -X (right-)
        quad(buffer, v000, v001, v011, v010);
        // +Y (up+)
        quad(buffer, v011, v111, v110, v010);
        // -Y (up-)
        quad(buffer, v000, v100, v101, v001);
    }

    private static void quad(BufferBuilder buffer, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        vtx(buffer, a, 0, 0);
        vtx(buffer, b, 1, 0);
        vtx(buffer, c, 1, 1);
        vtx(buffer, a, 0, 0);
        vtx(buffer, c, 1, 1);
        vtx(buffer, d, 0, 1);
    }

    private static void vtx(BufferBuilder buffer, Vec3 p, float u, float v) {
        buffer.vertex(p.x, p.y, p.z).uv(u, v).endVertex();
    }
}
