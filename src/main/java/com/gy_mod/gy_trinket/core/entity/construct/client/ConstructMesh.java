package com.gy_mod.gy_trinket.core.entity.construct.client;

import com.gytrinket.shared.client.ConstructGeometry;
import com.gytrinket.shared.client.ConstructGeometry.Face;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraftforge.fml.ModList;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** 只用于姿态固定的远景机身。构造时保留原版输出的面序、UV、法线和关节变换。 */
public final class ConstructMesh {
    private final ConstructGeometry body;
    private final ConstructGeometry lights;
    // 每个渲染器独占，和 ModelPart 一样只在渲染线程使用。
    private final Vector3f point = new Vector3f();
    private final Vector3f normal = new Vector3f();

    private ConstructMesh(List<Face> body, List<Face> lights) {
        this.body = new ConstructGeometry(body);
        this.lights = new ConstructGeometry(lights);
    }

    public static ConstructMesh bake(ResourceManager resources, ResourceLocation texture, ModelPart root,
                                     Predicate<ModelPart.Cube> keep, Predicate<ModelPart.Cube> moves,
                                     Predicate<ModelPart.Cube> lit) {
        return bakeFaces(resources, texture, root, keep, moves, cube -> lit.test(cube) ? -1 : 0);
    }

    public static ConstructMesh bakeFaces(ResourceManager resources, ResourceLocation texture, ModelPart root,
                                           Predicate<ModelPart.Cube> keep, Predicate<ModelPart.Cube> moves,
                                           ToIntFunction<ModelPart.Cube> litFaces) {
        try (InputStream input = resources.open(texture); NativeImage image = NativeImage.read(input)) {
            Builder builder = new Builder(image);
            root.visit(new PoseStack(), (pose, path, index, cube) -> {
                if (keep.test(cube)) builder.add(cube, pose, moves.test(cube), litFaces.applyAsInt(cube));
            });
            return new ConstructMesh(builder.body, builder.lights);
        } catch (IOException | RuntimeException ex) {
            LogUtils.getLogger().warn("Using original model for {}", texture, ex);
            return null;
        }
    }

    /** 以关节原点烘焙两档几何体，共享保留的面。运行时只重算独立运动的关节。 */
    public static ConstructMesh[][] bakeJoints(ResourceManager resources, ResourceLocation texture,
                                                ModelPart[] joints, Predicate<String> fixedChild,
                                                Predicate<ModelPart.Cube> reduced, ToIntFunction<ModelPart.Cube> litFaces) {
        try (InputStream input = resources.open(texture); NativeImage image = NativeImage.read(input)) {
            ConstructMesh[][] meshes = new ConstructMesh[2][joints.length];
            for (int i = 0; i < joints.length; i++) {
                ModelPart joint = joints[i];
                PartPose rest = joint.storePose();
                Builder builder = new Builder(image);
                List<Face> distant = new ArrayList<>();
                try {
                    joint.loadPose(PartPose.ZERO);
                    joint.visit(new PoseStack(), (pose, path, index, cube) -> {
                        if (!fixedChild.test(path)) return;
                        int start = builder.body.size();
                        builder.add(cube, pose, false, litFaces.applyAsInt(cube));
                        if (reduced.test(cube)) distant.addAll(builder.body.subList(start, builder.body.size()));
                    });
                } finally {
                    joint.loadPose(rest);
                }
                meshes[0][i] = new ConstructMesh(builder.body, builder.lights);
                meshes[1][i] = new ConstructMesh(distant, builder.lights);
            }
            return meshes;
        } catch (IOException | RuntimeException ex) {
            LogUtils.getLogger().warn("Using original articulated model for {}", texture, ex);
            return null;
        }
    }

    private int transform(PoseStack.Pose pose, float recoil, ConstructGeometry mesh) {
        float[] p = mesh.positions();
        if (p.length == 0) return 0;
        var matrix = pose.pose();
        float[] xyz = mesh.transformed();
        for (int i = 0; i < p.length; i += 4) {
            float z = p[i + 2] + (p[i + 3] != 0 ? recoil : 0);
            matrix.transformPosition(p[i], p[i + 1], z, point);
            xyz[i] = point.x();
            xyz[i + 1] = point.y();
            xyz[i + 2] = point.z();
        }
        float[] n = mesh.normals(), d = mesh.directions();
        for (int i = 0; i < n.length; i += 4) {
            normal.set(n[i], n[i + 1], n[i + 2]);
            pose.normal().transform(normal);
            d[i] = normal.x();
            d[i + 1] = normal.y();
            d[i + 2] = normal.z();
        }

        return mesh.selectVisible();
    }

    /** 仅在可整批提交时使用缓存模型，否则让原 ModelPart 走渲染模组自己的实现。 */
    public boolean renderRigid(PoseStack.Pose pose, VertexConsumer out, boolean glow, int light, int overlay, int color) {
        if (!ConstructGeometry.LITTLE_ENDIAN) return false;
        ConstructGeometry mesh = glow ? lights : body;
        int rgba = (color & 0xff00ff00) | ((color >>> 16) & 255) | ((color & 255) << 16);
        if (Batch.ENABLED && out.getClass() == BufferBuilder.class && out instanceof ConstructGeometry.Sink sink) {
            return transform(pose, 0, mesh) == 0 || sink.gytrinket$appendQuads(mesh, rgba, overlay, light);
        }
        if (!Batch.ENABLED && SodiumModelWriter.supports(out)) {
            if (transform(pose, 0, mesh) != 0) SodiumModelWriter.push(out, mesh, rgba, overlay, light);
            return true;
        }
        return false;
    }

    public void render(PoseStack.Pose pose, VertexConsumer out, float recoil, boolean glow,
                       int light, int overlay, float red, float green, float blue, float alpha) {
        ConstructGeometry mesh = glow ? lights : body;
        int count = transform(pose, recoil, mesh);
        float[] xyz = mesh.transformed(), d = mesh.directions();
        if (count == 0) return;
        if (out.getClass() == BufferBuilder.class && out instanceof ConstructGeometry.Sink sink && Batch.ENABLED) {
            int rgba = ((int) (red * 255) & 255) | ((int) (green * 255) & 255) << 8
                    | ((int) (blue * 255) & 255) << 16 | (int) (alpha * 255) << 24;
            if (sink.gytrinket$appendQuads(mesh, rgba, overlay, light)) return;
        }

        // 轮廓、包装消费者和自定义格式依旧使用逐顶点接口。
        for (int i = 0; i < count; i++) {
            int f = mesh.face(i);
            int axis = mesh.normal(f);
            for (int j = f + 1; j < f + 13; j += 3) {
                int vertex = mesh.point(j);
                out.vertex(xyz[vertex], xyz[vertex + 1], xyz[vertex + 2], red, green, blue, alpha,
                        mesh.uv(j + 1), mesh.uv(j + 2), overlay, light, d[axis], d[axis + 1], d[axis + 2]);
            }
        }
    }

    private static final class Batch {
        // 替换原版缓冲实现的渲染模组可能另有计数或布局。
        static final boolean ENABLED = ConstructGeometry.LITTLE_ENDIAN
                && !ModList.get().isLoaded("sodium") && !ModList.get().isLoaded("embeddium")
                && !ModList.get().isLoaded("rubidium");
    }

    private static final class Builder implements VertexConsumer {
        private final NativeImage image;
        private final List<Face> body = new ArrayList<>();
        private final List<Face> lights = new ArrayList<>();
        private final float[] vertices = new float[6 * 20];
        private final float[] normals = new float[6 * 3];
        private int count;

        Builder(NativeImage image) {
            this.image = image;
        }

        void add(ModelPart.Cube cube, PoseStack.Pose pose, boolean moving, int litFaces) {
            count = 0;
            cube.compile(pose, this, 0, 0, 1, 1, 1, 1);
            if (count == 0 || (count & 3) != 0) throw new IllegalArgumentException("Invalid cube vertices");
            boolean solid = count == 24 && cube.maxX > cube.minX && cube.maxY > cube.minY && cube.maxZ > cube.minZ;
            for (int j = 0; solid && j < count; j += 4) solid = opaque(j * 5);
            for (int j = 0; j < count; j += 4) {
                float[] data = new float[20];
                System.arraycopy(vertices, j * 5, data, 0, 20);
                int n = (j / 4) * 3;
                Face face = new Face(data, normals[n], normals[n + 1], normals[n + 2], moving, solid);
                body.add(face);
                if ((litFaces & (1 << (j / 4))) != 0) lights.add(face);
            }
        }

        // 逐面检查当前资源包中实际采样的像素，透明、缺面和越界的盒子仍双面绘制。
        private boolean opaque(int first) {
            float u0 = 1, v0 = 1, u1 = 0, v1 = 0;
            for (int j = first; j < first + 20; j += 5) {
                u0 = Math.min(u0, vertices[j + 3]);
                u1 = Math.max(u1, vertices[j + 3]);
                v0 = Math.min(v0, vertices[j + 4]);
                v1 = Math.max(v1, vertices[j + 4]);
            }
            if (u0 < 0 || v0 < 0 || u1 > 1 || v1 > 1 || u0 >= u1 || v0 >= v1) return false;
            for (int y = (int) (v0 * image.getHeight()); y < v1 * image.getHeight(); y++) {
                for (int x = (int) (u0 * image.getWidth()); x < u1 * image.getWidth(); x++) {
                    if ((image.getPixelRGBA(x, y) >>> 24) != 255) return false;
                }
            }
            return true;
        }

        @Override public VertexConsumer vertex(double x, double y, double z) {
            int i = count * 5;
            vertices[i] = (float) x;
            vertices[i + 1] = (float) y;
            vertices[i + 2] = (float) z;
            return this;
        }

        @Override public VertexConsumer uv(float u, float v) {
            vertices[count * 5 + 3] = u;
            vertices[count * 5 + 4] = v;
            return this;
        }

        @Override public VertexConsumer normal(float x, float y, float z) {
            int i = (count / 4) * 3;
            normals[i] = x;
            normals[i + 1] = y;
            normals[i + 2] = z;
            return this;
        }

        @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public void endVertex() { count++; }
        @Override public void defaultColor(int r, int g, int b, int a) {}
        @Override public void unsetDefaultColor() {}
    }
}
