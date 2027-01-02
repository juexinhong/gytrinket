package com.gytrinket.gytrinket.core.world;

import com.gytrinket.gytrinket.blocks.ModBlocks;
import com.gytrinket.gytrinket.core.world.terrain.HashNoise;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;

import static java.lang.Math.*;

/**
 * 云中城西塔的缩小残段。以海面第一格空气为零，保留两层淹水拱廊、
 * 一层干厅和破损的塔冠。只在首次放置时建一次，与孤岛的整城缓存相互独立。
 */
public final class CloudCityRuinLayout {
    public static final int RADIUS = 28, BOTTOM = -32, TOP = 42;
    private static final int SIZE = 2 * RADIUS + 1;
    private static final Block PALE = Blocks.SMOOTH_STONE, TRIM = Blocks.POLISHED_ANDESITE;
    private static final Block CARVED = Blocks.CHISELED_STONE_BRICKS, DARK = Blocks.POLISHED_DEEPSLATE;
    private static final Block INLAY = ModBlocks.INLAID_SLATE.get(), LAMP = ModBlocks.GILDED_LAMP.get();
    public static final CloudCityRuinLayout LAYOUT = new CloudCityRuinLayout();

    // 空位保持原地形。Y 连续，分区块写入时只遍历相交的列。
    private final BlockState[] blocks = new BlockState[SIZE * SIZE * (TOP - BOTTOM + 1)];
    private final HashNoise wear = new HashNoise(7632);

    private CloudCityRuinLayout() {
        storey(BOTTOM, 16);
        storey(-16, 14);
        storey(0, 12);
        crown();
        causeway();
        eastArcade();
        deadTree();
        compass();
    }

    private static int index(int x, int y, int z) {
        return ((z + RADIUS) * SIZE + x + RADIUS) * (TOP - BOTTOM + 1) + y - BOTTOM;
    }

    public BlockState at(int x, int y, int z) {
        return blocks[index(x, y, z)];
    }

    private void put(int x, int y, int z, Block block) {
        put(x, y, z, block.defaultBlockState());
    }

    private void put(int x, int y, int z, BlockState state) {
        if (y < 0 && state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, true);
        }
        blocks[index(x, y, z)] = state;
    }

    private Block stone(int x, int y, int z) {
        double n = wear.hash3(x, y, z, 1);
        double moss = (y < 4 ? .38 : .1) + .24 * wear.noise2((x + y) * .18, (z - y) * .2);
        if (n < moss) return Blocks.MOSSY_STONE_BRICKS;
        if (n > .76) return Blocks.CRACKED_STONE_BRICKS;
        return n > .63 ? Blocks.ANDESITE : Blocks.STONE_BRICKS;
    }

    private static BlockState stair(Direction toward, Half half) {
        return Blocks.STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, toward)
                .setValue(BlockStateProperties.HALF, half);
    }

    // 八角墙的斜窗只留石梃。干厅南门上方两扇平顶窗是整座遗迹唯一的玻璃。
    private void storey(int base, int r) {
        int bevel = r + round(r * .43f);
        for (int x = -r - 1; x <= r + 1; x++) for (int z = -r - 1; z <= r + 1; z++) {
            int u = max(abs(x), abs(z)), v = min(abs(x), abs(z));
            int edge = max(u - r, u + v - bevel);
            if (edge > 1) continue;
            int d = abs(x) + abs(z);
            boolean shaft = base == -16 && d <= 4;
            put(x, base, z, shaft ? Blocks.WATER : edge == 1 ? TRIM : stone(x, base, z));
            if (base == 0 && d > 4 && x + z < 15) {
                put(x, 16, z, edge == 1 ? PALE : d == 5 ? INLAY : stone(x, 16, z));
            }
            for (int h = 1; h < 16; h++) {
                int y = base + h;
                if (base < 0 && edge <= 0) put(x, y, z, Blocks.WATER);
                if (edge > 0 || edge < -1) continue;
                // 东南角自上而下塌陷，让屋顶缺口延至潮线。
                if (base == 0 && x > 0 && z > 0 && h > 3 + abs(x - z) + wear.hash01(x, z, 2) * 3) continue;
                boolean diagonal = u + v - bevel > u - r;
                int s = diagonal ? u - v : v;
                int arch = 13 - s;
                if (base == 0 && z == r - 1 && s <= 3 && h >= 6) {
                    if (h == 6 || h == 10 || s == 0) put(x, y, z, TRIM);
                    else if (h < 10) put(x, y, z, Blocks.GLASS);
                    else put(x, y, z, stone(x, y, z));
                    continue;
                }
                if (s <= 3 && h < arch && (!diagonal || h >= 3)) {
                    if (diagonal && edge == -1 && s <= 1) put(x, y, z, TRIM);
                    continue;
                }
                put(x, y, z, s <= 4 && h == arch ? PALE : h == 15 || h == 1 ? TRIM : stone(x, y, z));
            }
        }
        for (Direction face : Direction.Plane.HORIZONTAL) {
            for (int sign : new int[]{-1, 1}) {
                for (int s : new int[]{4, 6}) {
                    int x = face.getStepX() * r - face.getStepZ() * sign * s;
                    int z = face.getStepZ() * r + face.getStepX() * sign * s;
                    if (base == 0 && x > 0 && z > 0 && s == 6) continue;
                    for (int h = 0; h <= 16; h++) {
                        int y = base + h;
                        put(x, y, z, h == 2 || h == 12 ? CARVED : TRIM);
                        int dx = face.getStepX(), dz = face.getStepZ();
                        put(x + dx, y, z + dz, h == 3 || h == 14 ? CARVED : PALE);
                        if (h == 0 || h == 15) {
                            put(x + dx * 2, y, z + dz * 2, stair(face.getOpposite(), h == 0 ? Half.BOTTOM : Half.TOP));
                        }
                    }
                }
                // 拱廊内柱与内侧斜撑，留出中心十字形通道。
                int a = 5 * sign;
                for (int y = base + 1; y < base + 16; y++) {
                    int x = face.getStepX() * 5 - face.getStepZ() * a;
                    int z = face.getStepZ() * 5 + face.getStepX() * a;
                    int h = min(y - base, base + 16 - y);
                    put(x, y, z, h == 1 ? CARVED : TRIM);
                    if (h < 3) put(x + face.getStepX(), y, z + face.getStepZ(), stone(x, y, z));
                }
                for (int k = 1; k <= 4; k++) {
                    int x = face.getStepX() * 5 - face.getStepZ() * sign * k;
                    int z = face.getStepZ() * 5 + face.getStepX() * sign * k;
                    Direction toward = sign > 0 ? face.getClockWise() : face.getCounterClockWise();
                    put(x, base + 13 - k, z, stair(toward, Half.TOP));
                    for (int h = 14 - k; h <= 15; h++) put(x, base + h, z, h == 14 - k ? PALE : stone(x, base + h, z));
                }
            }
            for (int h = 13; h <= 15; h++) {
                put(face.getStepX() * 5, base + h, face.getStepZ() * 5, h == 13 ? CARVED : TRIM);
            }
        }
    }

    // 北面尚存一座尖拱。东南高低错落的尖顶，西侧只剩断柱和枯枝。
    private void crown() {
        for (int sign : new int[]{-1, 1}) {
            // 残缺的女儿墙和檐下倒阶。
            for (int x = 0; x <= 5; x++) {
                int height = x == 5 ? 3 : x < 2 ? 0 : x == 4 ? 2 : 1;
                for (int h = 1; h <= height; h++) put(sign * x, 16 + h, -13, h == 2 ? CARVED : TRIM);
                if (x % 2 == 0) put(sign * x, 15, -13, stair(Direction.SOUTH, Half.TOP));
                if (x > 0) put(sign * x, 17, -12, x == 5 ? TRIM : Blocks.STONE_BRICK_SLAB);
            }
            for (int x = 0; x <= 5; x++) {
                int h = 31 - round(1.4f * x);
                for (int y = x == 5 ? 17 : h; y <= h + 2; y++) {
                    put(sign * x, y, -11, y == 20 || y == 26 ? CARVED : PALE);
                    put(sign * x, y, -10, stone(sign * x, y, -10));
                }
                put(sign * x, h + 1, -12, TRIM);
                if (x > 0) put(sign * x, h, -12, stair(sign > 0 ? Direction.EAST : Direction.WEST, Half.TOP));
            }
            for (int y = 17; y <= 24; y++) put(6 * sign, y, -11, TRIM);
        }
        for (int y = 27; y < 31; y++) put(0, y, -10, Blocks.CHAIN);
        put(0, 26, -10, LAMP);
        spire(6, 6, 3, TOP);
        spire(10, 2, 2, 37);
        spire(4, 10, 1, 33);
        spire(10, -4, 1, 30);
        spire(8, -7, 1, 24);
        spire(3, 4, 1, 34);
        spire(-4, 10, 2, 30);
        spire(-10, 4, 1, 23);
        spire(-8, -8, 1, 26);
        for (int x = -5; x <= 5; x++) {
            int end = x < -2 ? 26 + x : x > 1 ? 24 - x : 17;
            for (int y = 17; y <= end; y++) put(x, y, 11, y == end ? CARVED : stone(x, y, 11));
        }
    }

    private void spire(int cx, int cz, int radius, int tip) {
        for (int y = 16; y <= tip; y++) {
            int left = tip - y;
            int r = min(radius, left / 4);
            for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
                if (abs(x) + abs(z) > r + 1) continue;
                boolean rib = x == 0 || z == 0;
                Block material = left == 3 ? CARVED : rib ? PALE : stone(cx + x, y, cz + z);
                put(cx + x, y, cz + z, material);
            }
        }
    }

    // 北侧残桥，两侧保留断拱桥墩。
    private void causeway() {
        for (int d = 12; d <= 24; d++) {
            for (int x = -4; x <= 4; x++) {
                if (abs(x) > 2 && d > 21 && d + x > 24) continue;
                put(x, -1, -d, stone(x, -1, -d));
                if (d == 24) put(x, 0, -d, stair(Direction.SOUTH, Half.BOTTOM));
                else put(x, 0, -d, abs(x) == 3 ? TRIM : stone(x, 0, -d));
            }
        }
        for (int side : new int[]{-1, 1}) {
            for (int d : new int[]{16, 21}) {
                int x = side * 4;
                for (int y = BOTTOM; y <= 1; y++) {
                    put(x, y, -d, y == 1 ? CARVED : stone(x, y, -d));
                    put(x - side, y, -d, y == 1 ? LAMP : TRIM);
                }
                for (int y = 2; y <= (d == 21 ? side < 0 ? 7 : 4 : 9); y++) {
                    put(x, y, -d, y == 3 ? CARVED : stone(x, y, -d));
                }
                if (d == 16) {
                    put(x, 8, -17, TRIM);
                    put(x, 9, -17, PALE);
                    put(x, 9, -18, CARVED);
                    put(x, 7, -17, stair(Direction.SOUTH, Half.TOP));
                    put(x, 8, -18, stair(Direction.SOUTH, Half.TOP));
                    put(x, 8, -15, TRIM);
                    put(x, 9, -15, CARVED);
                } else {
                    put(x, 2, -22, TRIM);
                    put(x, 3, -22, stair(Direction.SOUTH, Half.BOTTOM));
                }
            }
            for (int d = 14; d <= 22; d++) {
                int base = -1 - abs(18 - d);
                for (int y = base; y < 0; y++) put(side * 3, y, -d, stone(side * 3, y, -d));
            }
        }
        for (int x = -2; x <= 2; x++) {
            put(x, -1, -25, stair(Direction.SOUTH, Half.BOTTOM));
        }
    }

    // 东廊断在水中。只剩两排券拱和斜落的几截桥面，主塔轮廓留空。
    private void eastArcade() {
        for (int x = 13; x <= 27; x++) {
            int dx = x - 20;
            for (int z = -3; z <= 3; z++) {
                int y = x < 16 ? 0 : x < 21 ? -1 : -3;
                if (x + z < 25 || z == -3) put(x, y, z, stone(x, y, z));
                if (abs(z) != 3) continue;
                int side = z < 0 ? -1 : 1;
                if (dx == -5 || dx == 5) {
                    int height = z < 0 ? 7 : dx < 0 ? 5 : 2;
                    for (int h = BOTTOM; h <= height; h++) {
                        put(x, h, z, h == 0 || h == 6 ? CARVED : stone(x, h, z));
                        if (h <= height - 1) put(x, h, z + side, TRIM);
                    }
                    put(x, height + 1, z, dx < 0 ? Blocks.STONE_BRICK_SLAB : CARVED);
                }
                if (abs(dx) < 5 && (z < 0 || dx < -2)) {
                    int top = 11 - abs(dx) - (z < 0 ? 0 : 2);
                    put(x, top, z, stone(x, top, z));
                    put(x, top - 1, z, TRIM);
                    put(x, top - 2, z, dx == 0 ? CARVED.defaultBlockState()
                            : stair(dx > 0 ? Direction.EAST : Direction.WEST, Half.TOP));
                }
                if (abs(dx) < 5) {
                    for (int h = -5 - abs(dx); h <= -3; h++) put(x, h, z, stone(x, h, z));
                }
            }
        }
    }

    private void compass() {
        for (int x = -11; x <= 11; x++) for (int z = -11; z <= 11; z++) {
            int d = abs(x) + abs(z), axis = min(abs(x), abs(z));
            if (d <= 5) {
                put(x, 0, z, switch (d) {
                    case 0 -> INLAY;
                    case 1 -> PALE;
                    case 2 -> CARVED;
                    case 4 -> DARK;
                    default -> TRIM;
                });
            } else if (axis <= 2) {
                put(x, 0, z, axis == 2 ? TRIM : DARK);
            }
        }
        put(0, 1, 0, ModBlocks.LIGHT_POINT_CORE.get());
    }

    private void deadTree() {
        // 树根绕过西门，越过北拱一侧后向海上分叉。
        limb(2, -14,-23,4, -16,-9,5, -14,1,6, -13,8,2, -12,12,-5, -9,18,-8);
        limb(1, -18,-16,-6, -16,-1,-8, -13,8,-5, -10,16,-7, -10,22,-9, -14,25,-10, -19,24,-12);
        limb(1, -10,16,-7, -14,18,-8, -16,16,-13, -19,15,-16);
        limb(1, -14,6,4, -14,12,10, -16,15,14);
        limb(0, -19,24,-12, -23,26,-14, -25,30,-14, -25,32,-13);
        limb(0, -23,26,-14, -26,25,-17, -28,25,-17);
        limb(0, -15,25,-10, -16,29,-10, -14,32,-11);
        limb(0, -16,28,-10, -19,30,-8, -19,31,-7);
        limb(0, -19,15,-16, -23,16,-18, -25,19,-20);
        limb(0, -22,16,-18, -24,14,-21, -24,11,-23);
        limb(0, -16,16,-13, -15,19,-16, -17,21,-18);
        limb(0, -16,15,14, -21,20,16, -23,20,19, -25,23,19);
        limb(0, -21,20,16, -20,24,14);
        limb(0, -13,3,6, -17,1,9, -21,0,10, -24,-5,10);
    }

    private void limb(int radius, int... knots) {
        for (int i = 3; i < knots.length; i += 3) {
            int x = knots[i-3], y = knots[i-2], z = knots[i-1];
            int dx = knots[i]-x, dy = knots[i+1]-y, dz = knots[i+2]-z;
            int steps = max(abs(dx), max(abs(dy), abs(dz)));
            Direction.Axis axis = abs(dx) == steps ? Direction.Axis.X : abs(dy) == steps ? Direction.Axis.Y : Direction.Axis.Z;
            for (int j = 1; j <= steps; j++) {
                float t = (float) j / steps;
                // 依次走各轴，最细的斜枝也有面相连。
                for (int k = 0; k < 3; k++) {
                    if (k == 0) x = knots[i-3] + round(dx * t);
                    if (k == 1) y = knots[i-2] + round(dy * t);
                    if (k == 2) z = knots[i-1] + round(dz * t);
                    for (int a = -radius; a <= radius; a++) for (int b = -radius; b <= radius; b++) {
                        for (int c = -radius; c <= radius; c++) {
                            if (a*a + b*b + c*c > radius * radius) continue;
                            Block wood = a + c == radius ? Blocks.STRIPPED_SPRUCE_WOOD : Blocks.DARK_OAK_WOOD;
                            put(x+a, y+b, z+c, wood.defaultBlockState().setValue(BlockStateProperties.AXIS, axis));
                        }
                    }
                }
            }
        }
    }
}
