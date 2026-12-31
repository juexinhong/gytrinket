package com.gytrinket.gytrinket.mixin;

import com.gytrinket.shared.client.ConstructGeometry;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** 只为构造体提供成组追加。不会拦截其他模型的顶点方法。 */
@Mixin(BufferBuilder.class)
abstract class ConstructBufferMixin implements ConstructGeometry.Sink {
    @Shadow @Final private ByteBufferBuilder buffer;
    @Shadow @Final private VertexFormat format;
    @Shadow @Final private VertexFormat.Mode mode;
    @Shadow @Final private int vertexSize;
    @Shadow private int vertices;
    @Shadow private int elementsToFill;
    @Shadow private long vertexPointer;
    @Shadow private boolean building;

    @Override
    public boolean gytrinket$appendQuads(ConstructGeometry mesh, int rgba, int overlay, int light) {
        if (!building || elementsToFill != 0 || (vertices & 3) != 0
                || mode != VertexFormat.Mode.QUADS || format != DefaultVertexFormat.NEW_ENTITY
                || vertexSize != ConstructGeometry.STRIDE) return false;
        int count = mesh.vertexCount();
        int bytes = Math.multiplyExact(count, ConstructGeometry.STRIDE);
        if (count == 0 || vertices > Integer.MAX_VALUE / ConstructGeometry.STRIDE - count) return false;
        // reserve 可能移动缓冲，取得地址后必须在下次 reserve 前写完。
        long start = buffer.reserve(bytes);
        mesh.write(start, bytes, rgba, overlay, light);
        vertices += count;
        vertexPointer = start + bytes - ConstructGeometry.STRIDE;
        return true;
    }
}
