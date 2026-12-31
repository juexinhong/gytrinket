package com.gytrinket.gytrinket.core.entity.construct.client;

import com.gytrinket.shared.client.ConstructGeometry;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;

/** 可选的 Sodium 顶点接口。仅使用公开的 tryOf / push，让光影包装器自行扩展实体格式。 */
final class SodiumModelWriter {
    private static final Api API = load();
    private static ByteBuffer scratch;

    private record Api(MethodHandle tryOf, MethodHandle push) {}

    private static Api load() {
        try {
            var lookup = MethodHandles.lookup();
            String pkg = "net.caffeinemc.mods.sodium.api.vertex.";
            Class<?> writer = Class.forName(pkg + "buffer.VertexBufferWriter");
            Class<?> vertex = Class.forName(pkg + "format.common.EntityVertex");
            if (vertex.getField("STRIDE").getInt(null) != ConstructGeometry.STRIDE) return null;
            var format = vertex.getField("FORMAT");
            var tryOf = lookup.findStatic(writer, "tryOf", MethodType.methodType(writer, VertexConsumer.class));
            var push = lookup.findVirtual(writer, "push", MethodType.methodType(void.class,
                    MemoryStack.class, long.class, int.class, format.getType()));
            return new Api(tryOf, MethodHandles.insertArguments(push, 4, format.get(null)));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    static boolean supports(VertexConsumer out) {
        if (API == null) return false;
        try {
            return API.tryOf.invoke(out) == out;
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot query vertex writer", error);
        }
    }

    static void push(VertexConsumer out, ConstructGeometry mesh, int rgba, int overlay, int light) {
        // 渲染线程独占。限制单次提交量，避免包装器在 MemoryStack 内复制整条龙。
        int vertices = mesh.vertexCount();
        int size = Math.multiplyExact(vertices, ConstructGeometry.STRIDE);
        if (scratch == null || scratch.capacity() < size) scratch = BufferUtils.createByteBuffer(size);
        long start = MemoryUtil.memAddress(scratch);
        mesh.write(start, size, rgba, overlay, light);
        for (int first = 0; first < vertices; first += 128) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                API.push.invoke(out, stack, start + (long) first * ConstructGeometry.STRIDE, Math.min(128, vertices - first));
            } catch (Throwable error) {
                throw new IllegalStateException("Cannot submit entity vertices", error);
            }
        }
    }
}
