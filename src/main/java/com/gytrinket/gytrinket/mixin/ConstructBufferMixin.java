package com.gytrinket.gytrinket.mixin;

import com.gytrinket.shared.client.ConstructGeometry;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.DefaultedVertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.nio.ByteBuffer;

/** 与 Forge putBulkData 相同的游标和扩容规则，直接写入，避免中间复制。 */
@Mixin(BufferBuilder.class)
abstract class ConstructBufferMixin extends DefaultedVertexConsumer implements ConstructGeometry.Sink {
    @Shadow private ByteBuffer buffer;
    @Shadow private VertexFormat format;
    @Shadow private VertexFormat.Mode mode;
    @Shadow private int vertices;
    @Shadow private int nextElementByte;
    @Shadow private int elementIndex;
    @Shadow private boolean building;
    @Shadow private boolean indexOnly;
    @Shadow private void ensureCapacity(int bytes) { throw new AssertionError(); }

    @Override
    public boolean gytrinket$appendQuads(ConstructGeometry mesh, int rgba, int overlay, int light) {
        if (!building || indexOnly || super.defaultColorSet || elementIndex != 0 || (vertices & 3) != 0
                || mode != VertexFormat.Mode.QUADS || format != DefaultVertexFormat.NEW_ENTITY
                || format.getVertexSize() != ConstructGeometry.STRIDE || !buffer.isDirect()) return false;
        int count = mesh.vertexCount();
        int bytes = Math.multiplyExact(count, ConstructGeometry.STRIDE);
        if (count == 0 || nextElementByte < 0 || nextElementByte > Integer.MAX_VALUE - bytes - ConstructGeometry.STRIDE) return false;
        ensureCapacity(bytes + ConstructGeometry.STRIDE);
        if (nextElementByte + bytes > buffer.limit()) return false;
        mesh.write(MemoryUtil.memAddress(buffer, nextElementByte), bytes, rgba, overlay, light);
        vertices += count;
        nextElementByte += bytes;
        return true;
    }
}
