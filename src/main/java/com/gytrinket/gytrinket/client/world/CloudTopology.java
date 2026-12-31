package com.gytrinket.gytrinket.client.world;

import java.util.Arrays;
import java.util.Collection;

/**
 * 按六面相邻划分云团。区段内部只在方块发生变化时重新标记，区段之间
 * 每次从实际边界重新合并，因此挖掉一格、卸载连接处也能把云团拆开。
 * 数据仅描述云，空格、玻璃、水和其他方块均为零。
 */
public final class CloudTopology {
    private CloudTopology() {}

    private static final int[] DELTA = {1, -1, 16, -16, 256, -256};

    // 与 cloud_visibility.glsl 的 texelFetch 地址对应。按整行分配，上传时不再复制整张表。
    static final int TEXTURE_WIDTH = 1 << 11;

    /** 采用原版区段顺序 x + z*16 + y*256。 */
    public static final class Section {
        private final int x, y, z;
        private final short[] labels = new short[4096];
        private int count;
        private int base;
        private final int[] tiles;

        public Section(int x, int y, int z, int[] rows) {
            this.x = x;
            this.y = y;
            this.z = z;
            int[] queue = new int[4096];
            for (int i = 0; i < 4096; i++) {
                if (labels[i] != 0 || (rows[i >> 4] & (1 << (i & 15))) == 0) continue;
                short label = (short) ++count;
                labels[i] = label;
                queue[0] = i;
                int end = 1;
                for (int k = 0; k < end; k++) {
                    int pos = queue[k];
                    for (int step : DELTA) {
                        int n = pos + step;
                        // 进位跨越一行或一层时，必须由相邻区段决定是否相连。
                        int axisMask = Math.abs(step) * 15;
                        if (((pos ^ n) & ~axisMask) != 0
                                || labels[n] != 0 || (rows[n >> 4] & (1 << (n & 15))) == 0) continue;
                        labels[n] = label;
                        queue[end++] = n;
                    }
                }
            }
            tiles = pack();
        }

        // 4³ 粗格若全空或属于同一团云只存一个编号，射线可一次跨过整格。
        // 混合格追加 64 个精确体素，负地址在拼接总表时转成绝对地址。
        private int[] pack() {
            int[] result = new int[64 + 4096];
            int size = 64;
            for (int tile = 0; tile < 64; tile++) {
                int origin = index(tile) << 2;
                int first = labels[origin];
                boolean mixed = false;
                for (int i = 0; i < 64; i++) {
                    int value = labels[origin + index(i)];
                    result[size + i] = value;
                    if (value != first) mixed = true;
                }
                result[tile] = mixed ? -size : first;
                if (mixed) size += 64;
            }
            return Arrays.copyOf(result, size);
        }

        private static int index(int i) {
            return (i & 3) | ((i & 12) << 2) | ((i & 48) << 4);
        }

        private void connect(Section neighbor, int step, int[] roots) {
            if (neighbor == null) return;
            int u = step == 1 ? 16 : 1, v = step == 256 ? 16 : 256;
            int prevA = -1, prevB = -1;
            for (int j = 0; j < 16; j++) for (int i = 0; i < 16; i++) {
                int index = i * u + j * v;
                int a = labels[index + step * 15], b = neighbor.labels[index];
                if (a == 0 || b == 0 || (a == prevA && b == prevB)) continue;
                prevA = a;
                prevB = b;
                int left = root(roots, base + a), right = root(roots, neighbor.base + b);
                if (left != right) roots[Math.max(left, right)] = Math.min(left, right);
            }
        }
    }

    private static int root(int[] roots, int i) {
        while (roots[i] != i) {
            roots[i] = roots[roots[i]];
            i = roots[i];
        }
        return i;
    }

    // 紧密排列的区段索引、云团边界、4³ 粗格和混合格明细。使用 R32F 精确保存 24 位整数。
    public record Grid(int x, int y, int z, int width, int height, int depth, int groups, float[] data) {
        /** 与片元着色器相同的解码，供离线回归逐格核对。 */
        public int groupAt(int wx, int wy, int wz) {
            int dx = wx - x, dy = wy - y, dz = wz - z;
            if ((dx | dy | dz) < 0 || dx >= width * 16 || dz >= depth * 16 || dy >= height * 16) return 0;
            int section = (int) data[(dx >> 4) + width * ((dz >> 4) + depth * (dy >> 4))];
            if (section == 0) return 0;
            int tile = (int) data[section + sub(dx >> 2, dy >> 2, dz >> 2)];
            return tile < 0 ? (int) data[sub(dx, dy, dz) - tile] : tile;
        }

        private static int sub(int dx, int dy, int dz) {
            return (dx & 3) | ((dz & 3) << 2) | ((dy & 3) << 4);
        }
    }

    public static Grid build(Collection<Section> sections) {
        if (sections.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, minY = minX, minZ = minX;
        int maxX = Integer.MIN_VALUE, maxY = maxX, maxZ = maxX;
        int nodes = 1;
        long cells = 0;
        for (var s : sections) {
            minX = Math.min(minX, s.x);
            maxX = Math.max(maxX, s.x);
            minY = Math.min(minY, s.y);
            maxY = Math.max(maxY, s.y);
            minZ = Math.min(minZ, s.z);
            maxZ = Math.max(maxZ, s.z);
            s.base = nodes - 1;
            nodes += s.count;
            cells += s.tiles.length;
        }
        int w = maxX - minX + 1, h = maxY - minY + 1, d = maxZ - minZ + 1;
        // 维度切换或其他模组同时展示相隔很远的区块时，宁可临时保留原始半透明。
        long volume = (long) w * h * d;
        if (volume + cells + 6L * nodes > 1 << 24) return null;
        Section[] grid = new Section[(int) volume];
        int[] roots = new int[nodes];
        Arrays.setAll(roots, i -> i);
        for (var s : sections) {
            int k = s.x - minX + w * (s.z - minZ + d * (s.y - minY));
            grid[k] = s;
        }
        for (var s : sections) {
            int k = s.x - minX + w * (s.z - minZ + d * (s.y - minY));
            if (s.x < maxX) s.connect(grid[k + 1], 1, roots);
            if (s.z < maxZ) s.connect(grid[k + w], 16, roots);
            if (s.y < maxY) s.connect(grid[k + w * d], 256, roots);
        }

        int groups = 0;
        int[] address = new int[nodes];
        for (int i = 1; i < nodes; i++) {
            int root = root(roots, i);
            // 合并时总是指向较小编号，根的地址此时已经确定。
            address[i] = root == i ? grid.length + 6 * groups++ : address[root];
        }
        int cursor = grid.length + 6 * groups;
        int length = cursor + (int) cells;
        float[] data = new float[(length + TEXTURE_WIDTH - 1) & -TEXTURE_WIDTH];
        for (int i = 0; i < groups; i++) {
            int k = grid.length + 6 * i;
            data[k] = w * 16;
            data[k + 1] = h * 16;
            data[k + 2] = d * 16;
        }
        for (int k = 0; k < grid.length; k++) {
            Section s = grid[k];
            if (s == null) continue;
            int ox = (s.x - minX) * 16, oy = (s.y - minY) * 16, oz = (s.z - minZ) * 16;
            for (int n = 1; n <= s.count; n++) {
                int g = address[s.base + n];
                data[g] = Math.min(data[g], ox);
                data[g + 1] = Math.min(data[g + 1], oy);
                data[g + 2] = Math.min(data[g + 2], oz);
                data[g + 3] = Math.max(data[g + 3], ox + 16);
                data[g + 4] = Math.max(data[g + 4], oy + 16);
                data[g + 5] = Math.max(data[g + 5], oz + 16);
            }
            data[k] = cursor;
            int offset = cursor;
            for (int value : s.tiles) {
                data[cursor++] = value == 0 ? 0 : value < 0 ? value - offset : address[s.base + value];
            }
        }
        return new Grid(minX * 16, minY * 16, minZ * 16, w, h, d, groups, data);
    }
}
