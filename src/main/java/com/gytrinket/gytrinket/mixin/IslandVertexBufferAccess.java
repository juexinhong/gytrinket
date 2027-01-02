package com.gytrinket.gytrinket.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read the live buffers, including the index buffer replaced by a translucent re-sort. */
@Mixin(VertexBuffer.class)
public interface IslandVertexBufferAccess {
    @Accessor("vertexBufferId") int gytrinket$vertexBuffer();
    @Accessor("indexBufferId") int gytrinket$indexBuffer();
    @Accessor("sequentialIndices") RenderSystem.AutoStorageIndexBuffer gytrinket$sequentialIndices();
}
