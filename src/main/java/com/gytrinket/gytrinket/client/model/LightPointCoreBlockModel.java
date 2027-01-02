package com.gytrinket.gytrinket.client.model;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** 方块和物品共用同一套 OBJ，坐标原点在方块底角。 */
public final class LightPointCoreBlockModel {
    private static final ModelResourceLocation FRAME = part("frame");
    private static final ModelResourceLocation CIRCUITS = part("circuits");
    private static final ModelResourceLocation CELL = part("cell");
    private static final ModelResourceLocation GLASS = part("glass");
    private static final RandomSource RANDOM = RandomSource.create();
    private static final int PERIOD = 80;
    private static final float CELL_Y = 11.55F / 16;
    private static final float LIFT = 0.28F / 16;
    private static final float[] WHITE = {1, 1, 1, 1};
    private static final int[] FULL_LIGHT = vertexLight(LightTexture.FULL_BRIGHT);

    private LightPointCoreBlockModel() {}

    private static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(gytrinket.MODID,
                "block/light_point_core/" + name));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(FRAME);
        event.register(CIRCUITS);
        event.register(CELL);
        event.register(GLASS);
    }

    // 物品没有区块网格，需要补画方块模型中已有的固定部件。
    public static void renderItem(PoseStack poses, MultiBufferSource buffers, int light, int overlay,
                                  Level level, float partialTick) {
        draw(FRAME, poses, buffers.getBuffer(Sheets.cutoutBlockSheet()), light, overlay);
        draw(CIRCUITS, poses, emissive(buffers), LightTexture.FULL_BRIGHT, overlay);
        render(poses, buffers, light, overlay, level, partialTick);
    }

    private static VertexConsumer emissive(MultiBufferSource buffers) {
        // 部分光影包跳过 NeoForge 无漫反射层，启用光影时改用带深度的实体层。
        return buffers.getBuffer(ShaderModCompat.isShaderPackInUse()
                ? Sheets.cutoutBlockSheet() : NeoForgeRenderTypes.ITEM_UNSORTED_UNLIT_TRANSLUCENT.get());
    }

    // 世界中仅提交金芯的六个面和玻璃的五个面，保持透明层在金芯之后绘制。
    public static void render(PoseStack poses, MultiBufferSource buffers, int light, int overlay,
                              Level level, float partialTick) {
        // 先取余再换成浮点数，避免长时间运行后金芯抖动。无世界的物品预览改用本地时钟。
        float ticks = level == null ? Util.getMillis() % (PERIOD * 50L) / 50.0F
                : Math.floorMod(level.getGameTime(), PERIOD) + partialTick;
        float phase = ticks * Mth.TWO_PI / PERIOD;
        // 围绕金芯自身中心缓慢转动。计入外接球半径后，最低点仍高于柱冠 0.56 像素。
        poses.pushPose();
        poses.translate(0.5, CELL_Y + LIFT * Mth.sin(phase), 0.5);
        poses.mulPose(Axis.YP.rotation(-phase - 0.08F * Mth.sin(2 * phase)));
        poses.mulPose(Axis.ZP.rotationDegrees(3.0F * Mth.cos(phase)));
        poses.translate(-0.5, -CELL_Y, -0.5);
        draw(CELL, poses, emissive(buffers), LightTexture.FULL_BRIGHT, overlay);
        poses.popPose();

        // 透明舱壁只画朝外的一面，避免背面透过前面再次着色。
        draw(GLASS, poses, buffers.getBuffer(Sheets.translucentCullBlockSheet()), light, overlay);
    }

    private static int[] vertexLight(int light) {
        return new int[] {light, light, light, light};
    }

    private static void draw(ModelResourceLocation part, PoseStack poses, VertexConsumer out, int light, int overlay) {
        // 每次从模型管理器取已烘焙的模型，资源重载后不再引用旧图集的 UV。
        var model = Minecraft.getInstance().getModelManager().getModel(part);
        var pose = poses.last();
        // 共用四个顶点的光照值，避免物品渲染时为每一个面创建两组数组。
        int[] lights = light == LightTexture.FULL_BRIGHT ? FULL_LIGHT : vertexLight(light);
        for (var quad : model.getQuads(null, null, RANDOM, ModelData.EMPTY, null)) {
            out.putBulkData(pose, quad, WHITE, 1, 1, 1, 1, lights, overlay, true);
        }
    }
}
