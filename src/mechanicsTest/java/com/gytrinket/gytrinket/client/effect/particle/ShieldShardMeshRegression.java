package com.gytrinket.gytrinket.client.effect.particle;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;

import java.nio.ByteBuffer;

/** Exercise the real Forge vertex buffers without a GL context. */
public final class ShieldShardMeshRegression {
    private ShieldShardMeshRegression() {}

    public static void run() {
        BufferBuilder source = new BufferBuilder(8192);
        // The second group may grow both builders while the first highlight is still pending.
        for (int count : new int[]{1, 359, 7}) {
            var normal = capture(source, 1, 1.0F);
            var broken = capture(source, count, -1.0F);
            try {
                normal.verify();
                broken.verify();
            } finally {
                normal.highlight.release();
                broken.highlight.release();
            }
        }
    }

    private static Batch capture(BufferBuilder source, int count, float viewZ) {
        source.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        var pose = Matrix4f.createTranslateMatrix(-2.0F, -64.0F, 1.0F);
        var right = new Vector3f(1, 0, 0);
        var up = new Vector3f(0, 1, 0);
        var dir = new Vector3f(0, 0, 1);
        for (int i = 0; i < count; i++) {
            ShieldShardMesh.buildShard(source, pose, i * 0.125F, 64.0F, viewZ, right, up, dir,
                    0.16F, 0.75F, 0.3F, 0.7F, 0.5F, 0, 0, viewZ);
        }
        var body = source.end();
        try {
            // Six visible bevel quads and six cap triangles per front- or back-facing crystal.
            if (body.drawState().vertexCount() != count * 54) throw new AssertionError("Shield facet count");
            byte[] vertices = new byte[body.drawState().vertexBufferSize()];
            body.vertexBuffer().get(vertices);
            return new Batch(body.drawState(), vertices, ShieldShardMesh.copyForHighlight(body));
        } finally {
            body.release();
        }
    }

    private record Batch(BufferBuilder.DrawState state, byte[] vertices, BufferBuilder.RenderedBuffer highlight) {
        void verify() {
            if (!state.equals(highlight.drawState()) || !ByteBuffer.wrap(vertices).equals(highlight.vertexBuffer())) {
                throw new AssertionError("Shield highlight must retain all body vertices after buffer reuse");
            }
        }
    }
}
