package com.gytrinket.gytrinket.client.world;

import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.core.world.TownTemplatePlacer;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** 金枝与悬街间的流光。控制点使用世界坐标，地形深度负责遮挡。 */
final class IslandLightThreads {
    private static final int SEGMENTS = 48;
    private static VertexBuffer ribbons;

    private IslandLightThreads() {}

    static void draw(Matrix4f view, Matrix4f projection, Vec3 eye, int depth, float seconds,
                     float dx, float dy, float distance) {
        ShaderInstance shader = ModShaders.getIslandThreadShader();
        if (shader == null || eye.horizontalDistanceSqr() > 265 * 265) return;
        if (ribbons == null) {
            BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            // Path through the individual leaf blocks in tower_tree.js.
            strand(builder, new Vec3(-53, 164, -15), new Vec3(17, 132, -38), 13, 0.77F);
            // Two edges of the fracture and the fine thread below the western span.
            strand(builder, new Vec3(-6, 64, -69), new Vec3(13, 51, -100), 1.4, 0.91F);
            strand(builder, new Vec3(-46, 57, -72), new Vec3(4, 35, -91), 2.3, 0.76F);
            strand(builder, new Vec3(-60, 57, -72), new Vec3(-105, 39, -57), 2.5, 0.71F);
            ribbons = new VertexBuffer(VertexBuffer.Usage.STATIC);
            ribbons.bind();
            ribbons.upload(builder.buildOrThrow());
        } else {
            ribbons.bind();
        }
        shader.setSampler("TerrainDepth", depth);
        shader.safeGetUniform("Eye").set((float) eye.x, (float) eye.y, (float) eye.z);
        shader.safeGetUniform("Viewport").set(dx, dy, distance);
        shader.safeGetUniform("Seconds").set(seconds);
        ribbons.drawWithShader(view, projection, shader);
    }

    private static void strand(BufferBuilder builder, Vec3 a, Vec3 b, double sag, float brightness) {
        Vec3 delta = b.subtract(a);
        Vec3 last = a;
        Vec3 tangent = delta.add(0, -Math.PI * sag, 0).normalize();
        for (int i = 1; i <= SEGMENTS; i++) {
            float t = (float) i / SEGMENTS;
            Vec3 p = a.lerp(b, t).add(0, -sag * Math.sin(t * Math.PI), 0);
            Vec3 next = delta.add(0, -Math.PI * sag * Math.cos(t * Math.PI), 0).normalize();
            float prev = (float) (i - 1) / SEGMENTS;
            edge(builder, last, tangent, prev, -1, brightness);
            edge(builder, last, tangent, prev,  1, brightness);
            edge(builder, p, next, t,  1, brightness);
            edge(builder, p, next, t, -1, brightness);
            last = p;
            tangent = next;
        }
    }

    // Reuse the colour bytes for the signed tangent and intensity.
    private static void edge(BufferBuilder builder, Vec3 p, Vec3 tangent, float t, float side, float alpha) {
        builder.addVertex((float) p.x, (float) (p.y + TownTemplatePlacer.LIFT), (float) p.z).setUv(t, side)
                .setColor((float) (0.5 + 0.5 * tangent.x), (float) (0.5 + 0.5 * tangent.y),
                       (float) (0.5 + 0.5 * tangent.z), alpha);
    }
}
