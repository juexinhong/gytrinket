package com.gytrinket.gytrinket.client.effect;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Shared geometry for the original volumetric effects. */
public final class VolumetricRenderGeometry {
    private VolumetricRenderGeometry() {}

    public static boolean isVisible(Frustum frustum, AABB bounds) {
        return frustum == null || frustum.isVisible(bounds);
    }

    public static float detailScale(AABB bounds, Vec3 camera) {
        double distance = Math.sqrt(bounds.distanceToSqr(camera));
        return (float) Mth.clamp((64.0 - distance) / 24.0, 0.0, 1.0);
    }

    /**
     * 发出严格右手系外向 CCW 绕序的 6 面包围盒（供 {@code GL_FRONT} 背面步进使用）。
     */
    public static void emitRightHandedBox(Matrix4f matrix, BufferBuilder buffer,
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
        quad(matrix, buffer, v001, v101, v111, v011);
        // -Z (forward-)
        quad(matrix, buffer, v100, v000, v010, v110);
        // +X (right+)
        quad(matrix, buffer, v101, v100, v110, v111);
        // -X (right-)
        quad(matrix, buffer, v000, v001, v011, v010);
        // +Y (up+)
        quad(matrix, buffer, v011, v111, v110, v010);
        // -Y (up-)
        quad(matrix, buffer, v000, v100, v101, v001);
    }

    private static void quad(Matrix4f matrix, BufferBuilder buffer, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        vtx(matrix, buffer, a, 0, 0);
        vtx(matrix, buffer, b, 1, 0);
        vtx(matrix, buffer, c, 1, 1);
        vtx(matrix, buffer, a, 0, 0);
        vtx(matrix, buffer, c, 1, 1);
        vtx(matrix, buffer, d, 0, 1);
    }

    private static void vtx(Matrix4f matrix, BufferBuilder buffer, Vec3 p, float u, float v) {
        buffer.addVertex(matrix, (float) p.x, (float) p.y, (float) p.z).setUv(u, v);
    }
}
