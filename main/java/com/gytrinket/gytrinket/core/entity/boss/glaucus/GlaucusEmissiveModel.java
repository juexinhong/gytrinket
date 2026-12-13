package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 资源重载时裁掉发光贴图上六面均透明的方块。保留原层级和旋转顺序，使两遍绘制的深度一致。 */
final class GlaucusEmissiveModel {
    private final List<ModelPart.Cube> cubes = new ArrayList<>();
    private final Map<String, GlaucusEmissiveModel> children = new LinkedHashMap<>();

    static ModelPart bake(ResourceManager resources, ResourceLocation texture, ModelPart source) {
        try (InputStream input = resources.open(texture); NativeImage image = NativeImage.read(input)) {
            GlaucusEmissiveModel root = new GlaucusEmissiveModel();
            MaskProbe probe = new MaskProbe(image);
            source.visit(new PoseStack(), (pose, path, index, cube) -> {
                if (!probe.hasEmission(cube, pose)) return;
                GlaucusEmissiveModel node = root;
                if (!path.isEmpty()) {
                    for (String child : path.substring(1).split("/")) {
                        node = node.children.computeIfAbsent(child, key -> new GlaucusEmissiveModel());
                    }
                }
                node.cubes.add(cube);
            });
            return root.build(source);
        } catch (IOException | RuntimeException e) {
            gytrinket.LOGGER.warn("Cannot filter Glaucus emissive geometry for {}, using full model", texture, e);
            return source;
        }
    }

    private ModelPart build(ModelPart source) {
        Map<String, ModelPart> parts = new LinkedHashMap<>();
        children.forEach((name, child) -> parts.put(name, child.build(source.getChild(name))));
        ModelPart result = new ModelPart(cubes, parts);
        result.copyFrom(source);
        return result;
    }

    /** 从原版 Cube 的输出读取每个四边形的 UV，兼容资源包替换贴图和镜像面。 */
    private static final class MaskProbe implements VertexConsumer {
        private final NativeImage image;
        private int vertices;
        private boolean visible;
        private float minU, maxU, minV, maxV;

        MaskProbe(NativeImage image) {
            this.image = image;
        }

        boolean hasEmission(ModelPart.Cube cube, PoseStack.Pose pose) {
            vertices = 0;
            visible = false;
            cube.compile(pose, this, 0, 0, 1.0F, 1.0F, 1.0F, 1.0F);
            return visible || vertices == 0 || vertices % 4 != 0;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            if (visible) return this;
            if (vertices % 4 == 0) {
                minU = maxU = u;
                minV = maxV = v;
            }
            minU = Math.min(minU, u);
            maxU = Math.max(maxU, u);
            minV = Math.min(minV, v);
            maxV = Math.max(maxV, v);
            if (++vertices % 4 == 0) visible = hasAlpha();
            return this;
        }

        private boolean hasAlpha() {
            if (minU < 0 || maxU > 1 || minV < 0 || maxV > 1 || minU == maxU || minV == maxV) return true;
            int x0 = (int) (minU * image.getWidth());
            int x1 = (int) Math.ceil(maxU * image.getWidth());
            int y0 = (int) (minV * image.getHeight());
            int y1 = (int) Math.ceil(maxV * image.getHeight());
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    if ((image.getPixelRGBA(x, y) >>> 24) != 0) return true;
                }
            }
            return false;
        }

        @Override public VertexConsumer vertex(double x, double y, double z) { return this; }
        @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
        @Override public void endVertex() {}
        @Override public void defaultColor(int r, int g, int b, int a) {}
        @Override public void unsetDefaultColor() {}
    }
}
