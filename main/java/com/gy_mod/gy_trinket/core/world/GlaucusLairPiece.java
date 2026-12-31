package com.gy_mod.gy_trinket.core.world;

import com.gy_mod.gy_trinket.core.world.terrain.GlaucusLairLayout;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * 蓝龙巢穴。甲板、浮晶、光弧和召唤方块均来自 Blockbench 静态模板。
 * 模板导出见 src/tools/export_glaucus_lair.py。仅在桥墩和承重柱下方延伸地基。
 */
public class GlaucusLairPiece extends StructurePiece {
    private static final String RESOURCE = "/data/gytrinket/structure/glaucus_lair.bin";
    private static final int MAGIC_GLA1 = 0x474C4131;
    private static final int MAGIC_GLA2 = 0x474C4132;
    private static final int EXTENT = GlaucusLairLayout.OUTER_EXTENT;
    private static final int WIDTH = EXTENT * 2 + 1;
    private static final int BOTTOM = -5;
    private static final int TOP = 64;
    private static final int HEIGHT = TOP - BOTTOM + 1;
    private static final int SUPPORT_DEPTH = 48;
    private static final int SKIP_GLA1 = 255;
    private static final int SKIP = 0xFFFF;
    private static volatile Template cached;

    private final int centerX;
    private final int deckY;
    private final int centerZ;

    public GlaucusLairPiece(int centerX, int deckY, int centerZ) {
        super(ModWorldgen.GLAUCUS_LAIR_PIECE.get(), 0, new BoundingBox(
                centerX - EXTENT, deckY - SUPPORT_DEPTH, centerZ - EXTENT,
                centerX + EXTENT, deckY + TOP, centerZ + EXTENT));
        this.centerX = centerX;
        this.deckY = deckY;
        this.centerZ = centerZ;
    }

    public GlaucusLairPiece(CompoundTag tag) {
        super(ModWorldgen.GLAUCUS_LAIR_PIECE.get(), tag);
        this.centerX = tag.getInt("CX");
        this.deckY = tag.getInt("CY");
        this.centerZ = tag.getInt("CZ");
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("CX", centerX);
        tag.putInt("CY", deckY);
        tag.putInt("CZ", centerZ);
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager manager, ChunkGenerator generator,
                            RandomSource random, BoundingBox box, ChunkPos chunkPos, BlockPos pos) {
        Template template = cached;
        if (template == null) {
            template = load(level);
        }
        int minY = Math.max(box.minY(), level.getMinBuildHeight() + 1);
        int maxY = Math.min(box.maxY(), level.getMaxBuildHeight() - 1);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = Math.max(box.minX(), centerX - EXTENT); x <= Math.min(box.maxX(), centerX + EXTENT); x++) {
            for (int z = Math.max(box.minZ(), centerZ - EXTENT); z <= Math.min(box.maxZ(), centerZ + EXTENT); z++) {
                int base = ((x - centerX + EXTENT) * WIDTH + z - centerZ + EXTENT) * HEIGHT;
                int first = 0;
                while (first < HEIGHT && (template.data[base + first] & 0xFFFF) == SKIP) {
                    first++;
                }
                if (first == HEIGHT) {
                    continue;
                }
                int bottomY = deckY + BOTTOM + first;
                if (BOTTOM + first < -3) {
                    for (int y = Math.min(bottomY - 1, maxY); y >= Math.max(minY, deckY - SUPPORT_DEPTH); y--) {
                        cursor.set(x, y, z);
                        BlockState old = level.getBlockState(cursor);
                        if (old.is(Blocks.BEDROCK) || old.isSolidRender(level, cursor)) {
                            break;
                        }
                        level.setBlock(cursor, Blocks.DEEPSLATE_BRICKS.defaultBlockState(), 2);
                    }
                }
                for (int y = Math.max(minY, bottomY); y <= Math.min(maxY, deckY + TOP); y++) {
                    int material = template.data[base + y - deckY - BOTTOM] & 0xFFFF;
                    BlockState state = template.palette[material];
                    cursor.set(x, y, z);
                    BlockState old = level.getBlockState(cursor);
                    if (old != state && !old.is(Blocks.BEDROCK) && !(state.isAir() && old.isAir())) {
                        level.setBlock(cursor, state, 2);
                    }
                }
            }
        }
    }

    private record Template(BlockState[] palette, char[] data) {}

    private static synchronized Template load(WorldGenLevel level) {
        if (cached != null) {
            return cached;
        }
        try (InputStream raw = GlaucusLairPiece.class.getResourceAsStream(RESOURCE)) {
            if (raw == null) {
                throw new IOException("Missing " + RESOURCE);
            }
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(raw))) {
                int magic = in.readInt();
                if ((magic != MAGIC_GLA1 && magic != MAGIC_GLA2)
                        || in.readUnsignedByte() != EXTENT
                        || in.readByte() != BOTTOM
                        || in.readByte() != TOP) {
                    throw new IOException("Invalid GLA1/GLA2 header or arena dimensions");
                }
                var lookup = level.holderLookup(Registries.BLOCK);
                int paletteSize = magic == MAGIC_GLA1 ? in.readUnsignedByte() : in.readUnsignedShort();
                BlockState[] palette = new BlockState[paletteSize];
                for (int i = 0; i < palette.length; i++) {
                    // The imported arena uses three 1.21 copper decorations. Match only
                    // those exact states so other invalid template entries still fail.
                    String original = in.readUTF();
                    String state = switch (original) {
                        case "minecraft:oxidized_copper_grate[waterlogged=false]" -> "minecraft:cyan_stained_glass";
                        case "minecraft:oxidized_chiseled_copper" -> "minecraft:oxidized_cut_copper";
                        case "minecraft:oxidized_copper_bulb[lit=false,powered=false]" -> "minecraft:oxidized_copper";
                        default -> original;
                    };
                    palette[i] = BlockStateParser.parseForBlock(lookup, state, false).blockState();
                }
                int cellCount = WIDTH * WIDTH * HEIGHT;
                char[] data = new char[cellCount];
                if (magic == MAGIC_GLA1) {
                    byte[] rawBytes = new byte[cellCount];
                    in.readFully(rawBytes);
                    for (int i = 0; i < cellCount; i++) {
                        int v = rawBytes[i] & 0xFF;
                        data[i] = (char) (v == SKIP_GLA1 ? SKIP : v);
                    }
                } else {
                    byte[] rawBytes = new byte[cellCount * 2];
                    in.readFully(rawBytes);
                    for (int i = 0; i < cellCount; i++) {
                        data[i] = (char) (((rawBytes[i * 2] & 0xFF) << 8) | (rawBytes[i * 2 + 1] & 0xFF));
                    }
                }
                if (in.read() != -1 || palette.length == 0 || !palette[0].isAir()) {
                    throw new IOException("Invalid arena palette or size");
                }
                boolean started = false;
                for (int i = 0; i < data.length; i++) {
                    if (i % HEIGHT == 0) {
                        started = false;
                    }
                    int value = data[i] & 0xFFFF;
                    if (value == SKIP && !started) {
                        continue;
                    }
                    if (value >= palette.length) {
                        throw new IOException("Invalid arena material at " + i);
                    }
                    started = true;
                }
                cached = new Template(palette, data);
                return cached;
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load " + RESOURCE, e);
        }
    }
}
