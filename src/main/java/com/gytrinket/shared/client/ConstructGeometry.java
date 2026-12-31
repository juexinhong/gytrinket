package com.gytrinket.shared.client;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 一块刚体或关节的索引数据。位置按后坐组区分，法线独立去重，UV 和面序原样保留。
 * 变换与可见面暂存区由模型独占，仅在渲染线程复用，不跨实体缓存姿态。
 */
public final class ConstructGeometry {
    public record Face(float[] vertices, float nx, float ny, float nz, boolean moving, boolean solid) {}
    private record Point(float x, float y, float z, boolean moving) {}

    /** 仅由原版实体缓冲实现。格式或写入状态不匹配时退回普通 VertexConsumer。 */
    public interface Sink {
        boolean gytrinket$appendQuads(ConstructGeometry mesh, int rgba, int overlay, int light);
    }

    public static final int STRIDE = 36;
    public static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    // 一个法线偏移和四组 (位置偏移, u, v)。负的法线编码代表双面。
    private static final int QUAD = 13;
    private final int[] faces;
    private final int[] visible;
    private final int[] packedNormals;
    private int count;
    private final float[] positions;
    private final float[] normals;
    private final float[] xyz;
    private final float[] directions;

    public ConstructGeometry(List<Face> source) {
        Map<Point, Integer> points = new HashMap<>();
        Map<Point, Integer> axes = new HashMap<>();
        faces = new int[Math.multiplyExact(source.size(), QUAD)];
        visible = new int[source.size()];
        int cursor = 0;
        for (Face face : source) {
            int n = offset(axes, new Point(face.nx, face.ny, face.nz, false));
            faces[cursor++] = face.solid ? n : ~n;
            float[] v = face.vertices;
            for (int j = 0; j < 20; j += 5) {
                faces[cursor++] = offset(points, new Point(v[j], v[j + 1], v[j + 2], face.moving));
                faces[cursor++] = Float.floatToRawIntBits(v[j + 3]);
                faces[cursor++] = Float.floatToRawIntBits(v[j + 4]);
            }
        }
        positions = flatten(points);
        normals = flatten(axes);
        xyz = new float[positions.length];
        directions = new float[normals.length];
        packedNormals = new int[normals.length / 4];
    }

    private static int offset(Map<Point, Integer> map, Point point) {
        return map.computeIfAbsent(point, k -> map.size() * 4);
    }

    private static float[] flatten(Map<Point, Integer> map) {
        float[] data = new float[map.size() * 4];
        map.forEach((point, index) -> {
            data[index] = point.x;
            data[index + 1] = point.y;
            data[index + 2] = point.z;
            data[index + 3] = point.moving ? 1 : 0;
        });
        return data;
    }

    public float[] positions() { return positions; }
    public float[] normals() { return normals; }
    public float[] transformed() { return xyz; }
    public float[] directions() { return directions; }

    private static int normalByte(float n) {
        return (int) (Math.max(-1.0F, Math.min(1.0F, n)) * 127.0F) & 255;
    }

    /** 摄像机在观察空间原点，仅完整不透明盒子参与背面剔除。 */
    public int selectVisible() {
        float[] d = directions;
        for (int i = 0; i < d.length; i += 4) {
            packedNormals[i >> 2] = normalByte(d[i]) | normalByte(d[i + 1]) << 8 | normalByte(d[i + 2]) << 16;
        }
        int size = 0;
        for (int f = 0; f < faces.length; f += QUAD) {
            int n = faces[f];
            if (n >= 0) {
                int p = faces[f + 1];
                if (xyz[p] * d[n] + xyz[p + 1] * d[n + 1] + xyz[p + 2] * d[n + 2] > 0.001F) continue;
            }
            visible[size++] = f;
        }
        return count = size;
    }

    public int vertexCount() { return count * 4; }
    public int face(int index) { return visible[index]; }
    public int normal(int face) {
        int n = faces[face];
        return n < 0 ? ~n : n;
    }
    public int point(int corner) { return faces[corner]; }
    public float uv(int index) { return Float.intBitsToFloat(faces[index]); }

    /** NEW_ENTITY 的四边形连续写入，地址只在当前预留段内使用。 */
    public void write(long address, int bytes, int rgba, int overlay, int light) {
        if (address == 0 || bytes != Math.multiplyExact(vertexCount(), STRIDE) || !LITTLE_ENDIAN) {
            throw new IllegalArgumentException("Invalid entity vertex buffer");
        }
        for (int i = 0; i < count; i++) {
            int f = visible[i];
            int packed = packedNormals[normal(f) >> 2];
            for (int j = f + 1; j < f + QUAD; j += 3) {
                int p = faces[j];
                MemoryUtil.memPutFloat(address, xyz[p]);
                MemoryUtil.memPutFloat(address + 4, xyz[p + 1]);
                MemoryUtil.memPutFloat(address + 8, xyz[p + 2]);
                MemoryUtil.memPutInt(address + 12, rgba);
                MemoryUtil.memPutInt(address + 16, faces[j + 1]);
                MemoryUtil.memPutInt(address + 20, faces[j + 2]);
                MemoryUtil.memPutInt(address + 24, overlay);
                MemoryUtil.memPutInt(address + 28, light);
                MemoryUtil.memPutInt(address + 32, packed);
                address += STRIDE;
            }
        }
    }
}
