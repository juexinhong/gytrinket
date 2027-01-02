package com.gytrinket.gytrinket.core.world;

import com.gytrinket.gytrinket.blocks.ModBlocks;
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
 * 读取 tools/golden_island 生成的云城。GIS3 只保存各区块内的建筑和云，
 * 不再携带任何覆盖维度地表的高程。类初始化一次性发布只读数据。
 */
public final class TownTemplatePlacer {
    private static final String RESOURCE = "/data/gytrinket/structure/golden_island.bin";
    private static final int RADIUS = 18;
    private static final int WIDTH = RADIUS * 2;
    private static final int LAYERS = 384;
    private static final int STATE_MASK = 0x7FFF;
    /** 模板使用建筑局部标高。放置、流光和云色共用同一偏移。 */
    public static final int LIFT = 56;
    private static final int[][] TILES = new int[WIDTH * WIDTH][];
    private static final String[] NAMES;
    private static volatile BlockState[] palette;

    static {
        try (InputStream raw = TownTemplatePlacer.class.getResourceAsStream(RESOURCE)) {
            if (raw == null) throw new IOException("Missing " + RESOURCE);
            try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
                if (in.readInt() != 0x47495333 || in.readUnsignedShort() != WIDTH) {
                    throw new IOException("Invalid city header");
                }
                NAMES = new String[in.readUnsignedShort()];
                if (NAMES.length == 0 || NAMES.length > STATE_MASK + 1) throw new IOException("Invalid palette size");
                for (int i = 0; i < NAMES.length; i++) NAMES[i] = in.readUTF();
                for (int i = 0; i < TILES.length; i++) {
                    int count = in.readInt();
                    if (count < 0 || count > 256 * LAYERS) throw new IOException("Invalid tile size");
                    int[] blocks = new int[count];
                    for (int j = 0; j < count; j++) {
                        int b = in.readInt();
                        if ((b >>> 23) + LIFT >= LAYERS || (b & STATE_MASK) >= NAMES.length) {
                            throw new IOException("Invalid city block in tile " + i);
                        }
                        blocks[j] = b;
                    }
                    TILES[i] = blocks;
                }
                if (in.read() != -1) throw new IOException("Trailing city data");
            }
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private TownTemplatePlacer() {}

    private static int[] tile(int cx, int cz) {
        if (cx < -RADIUS || cx >= RADIUS || cz < -RADIUS || cz >= RADIUS) return null;
        return TILES[(cz + RADIUS) * WIDTH + cx + RADIUS];
    }

    static boolean hasBlocks(int cx, int cz) {
        int[] t = tile(cx, cz);
        return t != null && t.length > 0;
    }

    @FunctionalInterface
    interface BlockVisitor {
        void visit(int x, int y, int z, int state);
    }

    static String stateName(int id) {
        return NAMES[id];
    }

    // 局部 Y 偏移占 9 位。无符号右移后再平移，避免塔冠的符号位溢出。
    static void visitChunk(int cx, int cz, BlockVisitor visitor) {
        int[] t = tile(cx, cz);
        if (t == null) return;
        int x = cx << 4;
        int z = cz << 4;
        for (int b : t) {
            visitor.visit(x + ((b >>> 15) & 15), (b >>> 23) - 64 + LIFT, z + ((b >>> 19) & 15), b & STATE_MASK);
        }
    }

    public static void placeChunk(WorldGenLevel level, ChunkPos chunk) {
        if (!hasBlocks(chunk.x, chunk.z)) return;
        BlockState[] states = palette(level);
        var pos = new BlockPos.MutableBlockPos();
        visitChunk(chunk.x, chunk.z, (x, y, z, state) -> level.setBlock(pos.set(x, y, z), states[state], 2));
        // 只在塔心所在区块生成一次，保留原来的玻璃台座。
        BlockPos core = IslandTeleporter.TOWER_CORE;
        if (chunk.x == core.getX() >> 4 && chunk.z == core.getZ() >> 4) {
            level.setBlock(core, ModBlocks.LIGHT_POINT_CORE.get().defaultBlockState(), 2);
        }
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
