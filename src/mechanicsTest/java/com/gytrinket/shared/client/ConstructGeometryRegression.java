package com.gytrinket.shared.client;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

final class ConstructGeometryRegression {
    private ConstructGeometryRegression() {}

    static void run() {
        float[] quad = {0, 0, 1, 0, 0, 1, 0, 1, 1, 0, 1, 1, 1, 1, 1, 0, 1, 1, 0, 1};
        var front = new ConstructGeometry.Face(quad, 0, 0, -1, false, true);
        var back = new ConstructGeometry.Face(quad, 0, 0, 1, false, true);
        var moving = new ConstructGeometry.Face(quad, 0, 0, 1, true, false);
        var mesh = new ConstructGeometry(List.of(front, back, moving));
        if (mesh.positions().length != 8 * 4 || mesh.normals().length != 2 * 4)
            throw new AssertionError("Rigid and moving positions must not alias");
        float[] xyz = mesh.transformed(), n = mesh.directions();
        System.arraycopy(mesh.positions(), 0, xyz, 0, xyz.length);
        System.arraycopy(mesh.normals(), 0, n, 0, n.length);
        for (int i = 0; i < xyz.length; i += 4) xyz[i + 2] += xyz[i + 3] * .5F;
        if (mesh.selectVisible() != 2 || mesh.vertexCount() != 8)
            throw new AssertionError("Opaque back face or two-sided face selected incorrectly");
        if (ConstructGeometry.LITTLE_ENDIAN) {
            int bytes = 8 * ConstructGeometry.STRIDE;
            ByteBuffer data = ByteBuffer.allocateDirect(bytes + 8).order(ByteOrder.nativeOrder());
            data.putInt(0, -1).putInt(bytes + 4, -1);
            mesh.write(MemoryUtil.memAddress(data, 4), bytes, 0xF1D3B597, 0x000A0004, 0x00F00070);
            for (int i = 0; i < 8; i++) {
                int p = 4 + i * 36, v = (i & 3) * 5;
                if (data.getFloat(p) != quad[v] || data.getFloat(p + 4) != quad[v + 1]
                        || data.getFloat(p + 8) != (i < 4 ? 1 : 1.5F) || data.getInt(p + 12) != 0xF1D3B597
                        || data.getFloat(p + 16) != quad[v + 3] || data.getFloat(p + 20) != quad[v + 4]
                        || data.getInt(p + 24) != 0x000A0004 || data.getInt(p + 28) != 0x00F00070
                        || data.getInt(p + 32) != (i < 4 ? 0x810000 : 0x7F0000))
                    throw new AssertionError("Invalid entity vertex " + i);
            }
            if (data.getInt(0) != -1 || data.getInt(bytes + 4) != -1)
                throw new AssertionError("Write crossed batch boundary");
        }
        java.util.Arrays.fill(xyz, 0);
        if (mesh.selectVisible() != 3) throw new AssertionError("Faces on camera plane must survive");
        if (new ConstructGeometry(List.of()).selectVisible() != 0) throw new AssertionError("Empty mesh");
    }
}
