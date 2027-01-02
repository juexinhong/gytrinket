package com.gytrinket.gytrinket.client.world;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.core.world.IslandTeleporter;
import com.gytrinket.gytrinket.mixin.IslandVertexBufferAccess;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.ModList;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL43;

/**
 * 云城同时可见上千个区段。原版方块的顶点布局完全相同，每层绑定一次布局，
 * 逐段只切换实际数据。沿用原版剔除、光照、区块偏移、透明排序和绘制顺序。
 */
public final class IslandTerrainBindings {
    private int vao;
    private boolean enabled;
    private boolean bound;
    private RenderSystem.AutoStorageIndexBuffer sequential;

    private static final class Support {
        static final boolean AVAILABLE = !Boolean.getBoolean("gytrinket.disableIslandBindings")
                && (GL.getCapabilities().OpenGL43 || GL.getCapabilities().GL_ARB_vertex_attrib_binding)
                && !ShaderModCompat.isShaderModLoaded() && !ModList.get().isLoaded("embeddium")
                && !ModList.get().isLoaded("rubidium") && !ModList.get().isLoaded("sodium");
    }

    public void begin() {
        var level = Minecraft.getInstance().level;
        enabled = level != null && level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION) && Support.AVAILABLE;
        bound = false;
    }

    public void bind(VertexBuffer buffer) {
        if (!enabled || buffer.getFormat() != DefaultVertexFormat.BLOCK || buffer.isInvalid()) {
            bound = false;
            buffer.bind();
            return;
        }
        if (!bound) {
            BufferUploader.invalidate();
            if (vao == 0) createLayout();
            else GlStateManager._glBindVertexArray(vao);
            bound = true;
            sequential = null;
        }
        var access = (IslandVertexBufferAccess) buffer;
        GL43.glBindVertexBuffer(0, access.gytrinket$vertexBuffer(), 0, DefaultVertexFormat.BLOCK.getVertexSize());
        var indices = access.gytrinket$sequentialIndices();
        if (indices == null) {
            GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, access.gytrinket$indexBuffer());
        } else if (indices != sequential) {
            // VertexBuffer.upload 已为整批共享索引预留空间。
            indices.bind(0);
        }
        sequential = indices;
    }

    private void createLayout() {
        vao = GlStateManager._glGenVertexArrays();
        GlStateManager._glBindVertexArray(vao);
        var format = DefaultVertexFormat.BLOCK;
        for (int i = 0; i < format.getElements().size(); i++) {
            var e = format.getElements().get(i);
            var usage = e.getUsage();
            if (usage == VertexFormatElement.Usage.PADDING) continue;
            GL20.glEnableVertexAttribArray(i);
            GL43.glVertexAttribBinding(i, 0);
            int type = e.getType().getGlType();
            if (usage == VertexFormatElement.Usage.UV && e.getType() != VertexFormatElement.Type.FLOAT) {
                GL43.glVertexAttribIFormat(i, e.getCount(), type, format.getOffset(i));
            } else {
                boolean normalize = usage == VertexFormatElement.Usage.COLOR || usage == VertexFormatElement.Usage.NORMAL;
                GL43.glVertexAttribFormat(i, e.getCount(), type, normalize, format.getOffset(i));
            }
        }
    }

    public void close() {
        if (vao != 0) RenderSystem.glDeleteVertexArrays(vao);
        vao = 0;
        enabled = bound = false;
        sequential = null;
    }
}
