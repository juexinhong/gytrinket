package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.network.packet.ConstructShotPayload;
import com.gytrinket.gytrinket.network.packet.ConstructShotPayload.Kind;
import com.gytrinket.gytrinket.network.packet.ConstructShotPayload.Update;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;

final class ConstructShotRegression {
    private static final Vec3 CAMERA = new Vec3(29999990, 70, -100);
    private static final Vec3 ORIGIN = CAMERA.add(0, 0, 8);
    private static final Vec3 RIGHT = new Vec3(1, 0, 0);
    private static final Vec3 UP = new Vec3(0, 1, 0);

    private static void missileHistory() {
        // 逐点对照原先每次补样都后移整个数组的结果，包括短尾迹和一帧补九个点。
        for (int length : new int[]{2, 6, 10, 16}) {
            Vec3[] expected = new Vec3[length];
            java.util.Arrays.fill(expected, ORIGIN);
            Vec3[] actual = expected.clone();
            Vec3 from = ORIGIN;
            float cooldown = 0;
            for (int j = 0; j < 400; j++) {
                float elapsed = j % 7 == 0 ? 4.0F : j % 31 * 0.031F;
                Vec3 to = from.add(0.01 * j, -0.6, 0.04 * j);
                float result = DroneBulletTrail.sampleHistory(actual, from, to, cooldown, elapsed);
                float before = cooldown;
                cooldown += elapsed;
                while (cooldown >= DroneBulletTrail.SPAWN_INTERVAL) {
                    float t = (DroneBulletTrail.SPAWN_INTERVAL - before) / elapsed;
                    System.arraycopy(expected, 1, expected, 2, length - 2);
                    expected[1] = from.lerp(to, Math.min(1, Math.max(0, t)));
                    cooldown -= DroneBulletTrail.SPAWN_INTERVAL;
                    before -= DroneBulletTrail.SPAWN_INTERVAL;
                }
                expected[0] = to;
                if (cooldown != result || !java.util.Arrays.equals(expected, actual)) {
                    throw new AssertionError("Missile sample spacing at frame " + j + " length " + length);
                }
                from = to;
            }
        }
    }

    private static void missileGeometry() {
        missileHistory();
        var scratch = new DroneBulletTrail.MeshScratch();
        for (int i = 0; i < 16; i++) {
            scratch.points[i].set(i, i == 6 ? 1 : 0, 10);
            scratch.lengths[i] = i;
        }
        int count = DroneBulletTrail.compactCurve(scratch, 16, 0.034F);
        boolean turn = false;
        for (int i = 0; i < count; i++) {
            turn |= scratch.points[i].y == 1;
            if (scratch.lengths[i] != scratch.points[i].x) throw new AssertionError("Missile UV distance");
        }
        if (!turn || count >= 16 || scratch.lengths[1] != 1 || scratch.lengths[count - 1] != 15) {
            throw new AssertionError("Missile trail lost a corner or endpoint");
        }
        scratch.points[0].set(0, 0, 10);
        scratch.points[15].set(4, 0, 10);
        if (!DroneBulletTrail.straightMissile(scratch, 16, 4, 0.034F)
                || DroneBulletTrail.straightMissile(scratch, 16, 4.001F, 0.034F)) {
            throw new AssertionError("Missile turn tolerance changed");
        }
        scratch.points[15].set(0, 0, 14);
        if (DroneBulletTrail.straightMissile(scratch, 16, 4, 0.034F)) {
            throw new AssertionError("Head-on missile lost its fallback");
        }
    }

    static void run() {
        missileGeometry();
        var data = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var entries = new ArrayList<Update>();
            var dimension = ResourceLocation.parse("minecraft:overworld");
            for (int i = 0; i < ConstructShotPayload.MAX_COUNT; i++) {
                Kind kind = Kind.values()[i % Kind.values().length];
                entries.add(new Update(i + 300, kind, ORIGIN, kind == Kind.END ? Vec3.ZERO : RIGHT.scale(1.3)));
            }
            var batch = new ConstructShotPayload(dimension, entries);
            entries.clear();
            ConstructShotPayload.STREAM_CODEC.encode(data, batch);
            int bytes = data.readableBytes();
            var decoded = ConstructShotPayload.STREAM_CODEC.decode(data);
            if (data.isReadable() || !decoded.dimension().equals(dimension)
                    || decoded.updates().size() != ConstructShotPayload.MAX_COUNT) {
                throw new AssertionError("Incomplete shot batch");
            }
            for (int i = 0; i < decoded.updates().size(); i++) {
                Update before = batch.updates().get(i), after = decoded.updates().get(i);
                if (before.kind() != after.kind() || before.id() != after.id()
                        || !before.position().equals(after.position()) || before.vector().distanceTo(after.vector()) > 1e-6) {
                    throw new AssertionError("Shot packet drift");
                }
            }
            System.out.println("Construct volley codec " + decoded.updates().size() + " updates, " + bytes + " bytes");
            data.writeResourceLocation(dimension);
            data.writeVarInt(ConstructShotPayload.MAX_COUNT + 1);
            try {
                ConstructShotPayload.STREAM_CODEC.decode(data);
                throw new AssertionError("Oversize shot batch");
            } catch (IllegalArgumentException expected) {}
        } finally {
            data.release();
        }

        var trails = new ConstructShotTrails();
        trails.accept(new Update(1, Kind.CANNON, ORIGIN, RIGHT), 10);
        trails.accept(new Update(2, Kind.SHELL, ORIGIN, new Vec3(0, 0, -1)), 10);
        if (!trails.prepare(12, 0.5F, null, CAMERA)) throw new AssertionError("No volley");
        checkMesh(trails, 8, 2.6F);
        trails.accept(new Update(1, Kind.END, ORIGIN.add(1, 0, 0), Vec3.ZERO), 12);
        trails.accept(new Update(2, Kind.WAVE, ORIGIN.add(0, 0, -2), UP.scale(1.5)), 12);
        trails.prepare(12, 0.5F, null, CAMERA);
        checkMesh(trails, 12, 1.1F);
        if (trails.prepare(24, 0, null, CAMERA)) throw new AssertionError("Detached trail retained");
        trails.accept(new Update(3, Kind.BULLET, ORIGIN, RIGHT), 30);
        if (trails.prepare(96, 0, null, CAMERA)) throw new AssertionError("Lost stop never expired");
    }

    private static void checkMesh(ConstructShotTrails trails, int vertices, float maxX) {
        try (var bytes = new ByteBufferBuilder(4096)) {
            var buffer = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            trails.appendVertices(buffer, CAMERA, RIGHT, UP, new DroneBulletTrail.MeshScratch());
            try (var mesh = buffer.buildOrThrow()) {
                if (mesh.drawState().vertexCount() != vertices) {
                    throw new AssertionError("Unexpected shot vertices " + mesh.drawState().vertexCount());
                }
                var data = mesh.vertexBuffer();
                for (int i = 0; i < data.limit(); i += DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()) {
                    if (!(Math.abs(data.getFloat(i)) <= maxX && Math.abs(data.getFloat(i + 4)) < 3
                            && Math.abs(data.getFloat(i + 8)) < 10)) throw new AssertionError("Invalid shot vertex");
                }
            }
        }
    }
}
