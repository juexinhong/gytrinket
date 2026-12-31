package com.gytrinket.shared.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.IdentityHashMap;
import java.util.Map;

/** 每次创建渲染器时按实际发光贴图裁剪模型，保留原关节层级和绘制顺序。 */
public final class EmissiveModel {
    private final ResourceLocation texture;
    private final ModelPartSubset geometry;
    // 只记录部分面发光的方块。位序与 Cube.compile 的四边形顺序相同。
    private final Map<ModelPart.Cube, Integer> partialFaces;

    private EmissiveModel(ResourceLocation texture, ModelPartSubset geometry, Map<ModelPart.Cube, Integer> partialFaces) {
        this.partialFaces = partialFaces;
        this.texture = texture;
        this.geometry = geometry;
    }

    public ResourceLocation texture() {
        return texture;
    }

    public boolean includes(ModelPart.Cube cube) {
        return geometry.includes(cube);
    }

    /** 贴图不可用、未知几何或未逐面探测时，已保留的方块沿用全量绘制。 */
    public int faceMask(ModelPart.Cube cube) {
        return includes(cube) ? partialFaces.getOrDefault(cube, -1) : 0;
    }

    public ModelPart posedRoot() {
        return geometry.posedRoot();
    }

    public static EmissiveModel bake(ResourceManager resources, ResourceLocation texture, ModelPart source) {
        return bake(resources, texture, source, 1);
    }

    public static ModelPart bakeStatic(ResourceManager resources, ResourceLocation texture, ModelPart source) {
        return bakeStaticMask(resources, texture, source).posedRoot();
    }

    /** 固定 UV、最近邻采样的模型可直接使用逐面掩码。 */
    public static EmissiveModel bakeStaticMask(ResourceManager resources, ResourceLocation texture, ModelPart source) {
        return bake(resources, texture, source, 0);
    }

    private static EmissiveModel bake(ResourceManager resources, ResourceLocation texture, ModelPart source, int padding) {
        try (InputStream input = resources.open(texture); NativeImage image = NativeImage.read(input)) {
            return filter(image, texture, source, padding);
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Cannot filter emissive geometry for {}, using full model", texture, e);
            return new EmissiveModel(texture, ModelPartSubset.full(source), Map.of());
        }
    }

    static EmissiveModel filter(NativeImage image, ResourceLocation texture, ModelPart source, int padding) {
        MaskProbe probe = new MaskProbe(image, padding);
        var geometry = ModelPartSubset.select(source, probe::hasEmission);
        return new EmissiveModel(texture, geometry, probe.partialFaces);
    }

    /** 从原版 Cube 的输出读取每个四边形的 UV，兼容资源包替换贴图和镜像面。 */
    private static final class MaskProbe implements VertexConsumer {
        private final NativeImage image;
        private final int padding;
        private int vertices;
        private final Map<ModelPart.Cube, Integer> partialFaces = new IdentityHashMap<>();
        private int faces;
        private float minU, maxU, minV, maxV;

        MaskProbe(NativeImage image, int padding) {
            this.padding = padding;
            this.image = image;
        }

        boolean hasEmission(ModelPart.Cube cube, PoseStack.Pose pose) {
            vertices = 0;
            faces = 0;
            cube.compile(pose, this, 0, 0, 1.0F, 1.0F, 1.0F, 1.0F);
            if (vertices == 0 || vertices > 24 || vertices % 4 != 0) return true;
            if (faces == 0) return false;
            if (faces != (1 << (vertices / 4)) - 1) partialFaces.put(cube, faces);
            return true;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            if (vertices % 4 == 0) {
                minU = maxU = u;
                minV = maxV = v;
            }
            minU = Math.min(minU, u);
            maxU = Math.max(maxU, u);
            minV = Math.min(minV, v);
            maxV = Math.max(maxV, v);
            if (++vertices % 4 == 0 && hasAlpha()) faces |= 1 << (vertices / 4 - 1);
            return this;
        }

        private boolean hasAlpha() {
            if (minU < 0 || maxU > 1 || minV < 0 || maxV > 1 || minU == maxU || minV == maxV) return true;
            // 预留一个像素的线性采样边界。边缘处兼容纹理环绕。
            int x0 = (int) (minU * image.getWidth()) - padding;
            int x1 = (int) Math.ceil(maxU * image.getWidth()) + padding;
            int y0 = (int) (minV * image.getHeight()) - padding;
            int y1 = (int) Math.ceil(maxV * image.getHeight()) + padding;
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    int pixel = image.getPixelRGBA(Math.floorMod(x, image.getWidth()), Math.floorMod(y, image.getHeight()));
                    if (padding == 0 ? (pixel >>> 24) != 0 : pixel != 0) return true;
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
