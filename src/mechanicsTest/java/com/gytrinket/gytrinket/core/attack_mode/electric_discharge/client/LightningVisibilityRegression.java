package com.gytrinket.gytrinket.core.attack_mode.electric_discharge.client;

import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.LightningSegment;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.LightningRenderData;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class LightningVisibilityRegression {
    private LightningVisibilityRegression() {}

    public static void run() {
        Matrix4f projection = Matrix4f.perspective(90, 1, 0.05f, 512);
        Matrix4f view = new Matrix4f();
        view.setIdentity();
        Frustum forward = new Frustum(view, projection);
        view.multiply(Vector3f.YP.rotationDegrees(180));
        Frustum backward = new Frustum(view, projection);
        for (Vec3 camera : List.of(Vec3.ZERO, new Vec3(29_900_000.75, 200.5, -29_900_000.75))) {
            forward.prepare(camera.x, camera.y, camera.z);
            backward.prepare(camera.x, camera.y, camera.z);
            Vec3 start = camera.add(-1, 0, -10);
            Vec3 end = camera.add(1, 0, -10);
            LightningBolt front = bolt(-1, new LightningSegment(start, end));
            if (!front.visible(forward)) throw new AssertionError("Front bolt missing");
            if (front.visible(backward)) {
                throw new AssertionError("Camera rotation must cull the bolt behind the viewer");
            }
            // All endpoints are outside the image, but the path crosses it.
            var across = new LightningSegment(camera.add(-20, 0, -10), camera.add(20, 0, -10));
            var side = new LightningSegment(camera.add(25, 0, -10), camera.add(28, 0, -10));
            var fork = new LightningSegment(side.start(), end);
            if (!bolt(0.03f, across).visible(forward)
                    || bolt(0.03f, side).visible(forward)
                    || !bolt(0.03f, side, fork).visible(forward)) {
                throw new AssertionError("Branches and crossing segments must contribute to the bounds");
            }
            var edge = new LightningSegment(camera.add(10.5, 0, -10), camera.add(11, 0, -10));
            var wide = new LightningSegment(camera.add(14, 0, -10), camera.add(15, 0, -10));
            if (!bolt(0.03f, edge).visible(forward)
                    || !bolt(4, wide).visible(forward)) {
                throw new AssertionError("Clipped a visible glow or a wide return stroke");
            }
        }
    }

    private static LightningBolt bolt(float width, LightningSegment... segments) {
        return new LightningBolt(new LightningRenderData(List.of(segments), 42, 8, 16, width));
    }
}
