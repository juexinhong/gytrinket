package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmArc;
import com.gytrinket.gytrinket.network.packet.SwarmWaveBatchPayload;
import com.gytrinket.gytrinket.network.packet.SwarmWaveBatchPayload.Wave;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Random;

public final class SwarmWaveRegression {
    private static final Vec3 RIGHT = new Vec3(1, 0, 0);
    private static final Vec3 UP = new Vec3(0, 1, 0);

    public static void run() {
        arc();
        packet();
        mesh();
        ConstructShotRegression.run();
    }

    private static void arc() {
        AABB box = new AABB(5, -1.4, -1, 7, 0.6, 1);
        if (!SwarmArc.inRange(Vec3.ZERO, box, 4) || SwarmArc.inRange(Vec3.ZERO, box, 3.999)
                || !SwarmArc.isFacing(Vec3.ZERO, RIGHT, box, 6, 0, 0)
                || SwarmArc.isFacing(Vec3.ZERO, RIGHT.reverse(), box, 6, 0, 0)
                || !SwarmArc.isFacing(new Vec3(4.7, 0, 0), UP, box, 6, 0, 0)) {
            throw new AssertionError("Swarm range, direction or contact tolerance changed");
        }
        // Cross-check the scalar cone and projected-box tests against the original vector math.
        Random random = new Random(47);
        double threshold = Math.cos(Math.toRadians(20));
        for (int i = 0; i < 5000; i++) {
            Vec3 look = new Vec3(1, random.nextDouble() - 0.5, random.nextDouble() - 0.5).normalize();
            Vec3 aim = new Vec3(6, -0.6, 0);
            Vec3 ray = look.scale(box.getCenter().dot(look));
            Vec3 nearest = new Vec3(Math.clamp(ray.x, box.minX, box.maxX),
                    Math.clamp(ray.y, box.minY, box.maxY), Math.clamp(ray.z, box.minZ, box.maxZ));
            boolean expected = look.dot(aim.normalize()) >= threshold || look.dot(nearest.normalize()) >= threshold;
            if (SwarmArc.isFacing(Vec3.ZERO, look, box, aim.x, aim.y, aim.z) != expected) {
                throw new AssertionError("Swarm cone changed for " + look);
            }
        }
    }

    private static void packet() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var waves = new ArrayList<Wave>();
            for (int i = 0; i < 35; i++) {
                waves.add(new Wave(new Vec3(29999990.125, 70, -20.25 + i), new Vec3(i - 17, 3, -6).normalize()));
            }
            var batch = new SwarmWaveBatchPayload(waves);
            waves.clear();
            SwarmWaveBatchPayload.STREAM_CODEC.encode(buf, batch);
            if (buf.readableBytes() != 1 + 35 * 30) throw new AssertionError("Unexpected swarm payload size");
            var decoded = SwarmWaveBatchPayload.STREAM_CODEC.decode(buf);
            if (decoded.waves().size() != 35 || buf.isReadable()) throw new AssertionError("Incomplete volley");
            for (int i = 0; i < 35; i++) {
                Wave before = batch.waves().get(i), after = decoded.waves().get(i);
                if (!before.origin().equals(after.origin()) || before.direction().distanceTo(after.direction()) > 0.00003) {
                    throw new AssertionError("Wave position or direction drifted");
                }
            }
            buf.writeVarInt(SwarmWaveBatchPayload.MAX_WAVES + 1);
            try {
                SwarmWaveBatchPayload.STREAM_CODEC.decode(buf);
                throw new AssertionError("Oversized volley accepted");
            } catch (IllegalArgumentException expected) {}
        } finally {
            buf.release();
        }
    }

    private static void mesh() {
        var batch = new SwarmWaveBatch();
        Vec3 camera = new Vec3(29999990, 70, -100);
        Vec3 origin = camera.add(0, 0, 5);
        batch.add(origin, RIGHT, 10);
        batch.add(origin, new Vec3(0, 0, -1), 11);
        batch.prepare(14, 0.5F, null);
        try (var bytes = new ByteBufferBuilder(4096)) {
            var buffer = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            batch.appendVertices(buffer, camera, RIGHT, UP, new DroneBulletTrail.MeshScratch());
            try (var mesh = buffer.buildOrThrow()) {
                if (mesh.drawState().vertexCount() != 8) throw new AssertionError("Expected ribbon and axial flare");
                var data = mesh.vertexBuffer();
                for (int i = 0; i < data.limit(); i += DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()) {
                    for (int offset = 0; offset < 12; offset += 4) {
                        if (!(Math.abs(data.getFloat(i + offset)) < 6)) throw new AssertionError("Invalid camera-relative vertex");
                    }
                }
            }
        }
        batch.prepare(21, 0, null);
        if (!batch.hasVisible()) throw new AssertionError("Newer wave expired early");
        batch.prepare(22, 0, null);
        if (!batch.isEmpty() || batch.hasVisible()) throw new AssertionError("Expired waves retained");
    }
}
