package com.gytrinket.gytrinket.core.world;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * 读取 tools/golden_island 生成的古城。高程与建筑共享区块索引，按 Z、X 排列。
 * 类初始化一次性发布只读数据，地形线程不接触方块注册表。
 */
public final class TownTemplatePlacer {
    private static final String RESOURCE = "/data/gytrinket/structure/golden_island.bin";
    private static final int RADIUS = 18;
    private static final int WIDTH = RADIUS * 2;
    private static final int LAYERS = 384;
    private static final int STATE_MASK = 0x7FFF;
    static final int OUTSIDE = 255;
    private static final Tile[] TILES = new Tile[WIDTH * WIDTH];
    private static final String[] NAMES;
    private static volatile BlockState[] palette;

    private record Tile(byte[] heights, int[] blocks) {}

    static {
        try (InputStream raw = TownTemplatePlacer.class.getResourceAsStream(RESOURCE)) {
            if (raw == null) throw new IOException("Missing " + RESOURCE);
            try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
                if (in.readInt() != 0x47495332 || in.readUnsignedShort() != WIDTH) {
                    throw new IOException("Invalid city header");
                }
                NAMES = new String[in.readUnsignedShort()];
                if (NAMES.length == 0 || NAMES.length > STATE_MASK + 1) throw new IOException("Invalid palette size");
                for (int i = 0; i < NAMES.length; i++) NAMES[i] = in.readUTF();
                for (int i = 0; i < TILES.length; i++) {
                    byte[] heights = new byte[256];
                    in.readFully(heights);
                    int count = in.readInt();
                    if (count < 0 || count > 256 * LAYERS) throw new IOException("Invalid tile size");
                    int[] blocks = new int[count];
                    for (int j = 0; j < count; j++) {
                        int b = in.readInt();
                        if ((b >>> 23) >= LAYERS || (b & STATE_MASK) >= NAMES.length) {
                            throw new IOException("Invalid city block in tile " + i);
                        }
                        blocks[j] = b;
                    }
                    TILES[i] = new Tile(heights, blocks);
                }
                if (in.read() != -1) throw new IOException("Trailing city data");
            }
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private TownTemplatePlacer() {}

    private static Tile tile(int cx, int cz) {
        if (cx < -RADIUS || cx >= RADIUS || cz < -RADIUS || cz >= RADIUS) return null;
        return TILES[(cz + RADIUS) * WIDTH + cx + RADIUS];
    }

    static boolean hasBlocks(int cx, int cz) {
        Tile t = tile(cx, cz);
        return t != null && t.blocks.length > 0;
    }

    static int ground(int x, int z) {
        Tile t = tile(x >> 4, z >> 4);
        if (t == null) return OUTSIDE;
        int h = t.heights[(z & 15) * 16 + (x & 15)] & 255;
        return h == OUTSIDE ? OUTSIDE : h - 64;
    }

    @FunctionalInterface
    interface BlockVisitor {
        void visit(int x, int y, int z, int state);
    }

    static String stateName(int id) {
        return NAMES[id];
    }

    // GIS2 的 Y 偏移占 9 位。使用无符号右移，避免 Y192 以上的塔冠被解释为负数。
    static void visitChunk(int cx, int cz, BlockVisitor visitor) {
        Tile t = tile(cx, cz);
        if (t == null) return;
        int x = cx << 4;
        int z = cz << 4;
        for (int b : t.blocks) {
            visitor.visit(x + ((b >>> 15) & 15), (b >>> 23) - 64, z + ((b >>> 19) & 15), b & STATE_MASK);
        }
    }

    public static void placeChunk(WorldGenLevel level, ChunkPos chunk) {
        if (!hasBlocks(chunk.x, chunk.z)) return;
        BlockState[] states = palette(level);
        var pos = new BlockPos.MutableBlockPos();
        visitChunk(chunk.x, chunk.z, (x, y, z, state) -> level.setBlock(pos.set(x, y, z), states[state], 2));
    }

    static boolean matches(WorldGenLevel level, int id, BlockState actual) {
        return palette(level)[id] == actual;
    }

    private static BlockState[] palette(WorldGenLevel level) {
        BlockState[] cached = palette;
        return cached != null ? cached : resolvePalette(level);
    }

    private static synchronized BlockState[] resolvePalette(WorldGenLevel level) {
        if (palette != null) return palette;
        var lookup = level.registryAccess().registryOrThrow(Registry.BLOCK_REGISTRY);
        BlockState[] states = new BlockState[NAMES.length];
        for (int i = 0; i < states.length; i++) {
            try {
                states[i] = BlockStateParser.parseForBlock(lookup, NAMES[i], false).blockState();
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
                throw new IllegalStateException("Invalid city block: " + NAMES[i], ex);
            }
        }
        palette = states;
        return states;
    }
}
