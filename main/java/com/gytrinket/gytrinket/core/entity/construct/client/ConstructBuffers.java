package com.gytrinket.gytrinket.core.entity.construct.client;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 相同材质的僚机、炮台或无人机共用灯带缓冲。机身仍使用原版主缓冲。
 * 仅在正常世界实体阶段使用，轮廓、光影、自定义缓冲和物品预览保持原来的提交顺序。
 */
public final class ConstructBuffers implements MultiBufferSource {
    private static final int BATCH_SIZE = 128;
    private static final ConstructBuffers INSTANCE = new ConstructBuffers();

    private MultiBufferSource.BufferSource main;
    private MultiBufferSource.BufferSource glow;
    private RenderType body;
    private RenderType lights;
    private int count;

    private ConstructBuffers() {}

    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            if (!ShaderModCompat.isShaderModLoaded()) {
                INSTANCE.main = Minecraft.getInstance().renderBuffers().bufferSource();
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            INSTANCE.flush();
            INSTANCE.main = null;
        }
    }

    public static boolean isWorldBuffer(MultiBufferSource buffers) {
        return INSTANCE.main == buffers;
    }

    public static MultiBufferSource forEntity(MultiBufferSource buffers, ResourceLocation texture,
                                              ResourceLocation emissive) {
        return forEntity(buffers, texture, RenderType.eyes(emissive));
    }

    public static MultiBufferSource forEntity(MultiBufferSource buffers, ResourceLocation texture, RenderType lights) {
        if (INSTANCE.main != buffers) return buffers;
        RenderType body = RenderType.entityCutoutNoCull(texture);
        if (INSTANCE.body != body || INSTANCE.lights != lights || INSTANCE.count == BATCH_SIZE) {
            INSTANCE.flush();
            INSTANCE.body = body;
            INSTANCE.lights = lights;
        }
        INSTANCE.count++;
        return INSTANCE;
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        if (type != lights) return main.getBuffer(type);
        if (glow == null) glow = MultiBufferSource.immediate(new ByteBufferBuilder(256 * 1024));
        return glow.getBuffer(type);
    }

    private void flush() {
        if (count == 0) return;
        count = 0;
        main.endBatch(body);
        if (glow != null) glow.endBatch();
    }
}
