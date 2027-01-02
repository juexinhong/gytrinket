package com.gytrinket.gytrinket.core.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import static com.gytrinket.gytrinket.core.world.CloudCityRuinLayout.*;

/** 包围盒随结构存档。按区块裁剪，塔基与桥墩在深水处继续下探到海床。 */
public final class CloudCityRuinPiece extends StructurePiece {
    static final int DEPTH = 52;

    CloudCityRuinPiece(BlockPos center) {
        super(ModWorldgen.CLOUD_CITY_RUIN_PIECE.get(), 0, BoundingBox.fromCorners(
                center.offset(-RADIUS, -DEPTH, -RADIUS), center.offset(RADIUS, TOP, RADIUS)));
    }

    CloudCityRuinPiece(CompoundTag tag) {
        super(ModWorldgen.CLOUD_CITY_RUIN_PIECE.get(), tag);
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        // 位置全部来自包围盒，不另存一份中心坐标。
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager manager, ChunkGenerator generator,
                            RandomSource random, BoundingBox clip, ChunkPos chunk, BlockPos pivot) {
        int cx = boundingBox.minX() + RADIUS;
        int cz = boundingBox.minZ() + RADIUS;
        int sea = boundingBox.maxY() - TOP;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = Math.max(clip.minX(), cx - RADIUS); x <= Math.min(clip.maxX(), cx + RADIUS); x++) {
            for (int z = Math.max(clip.minZ(), cz - RADIUS); z <= Math.min(clip.maxZ(), cz + RADIUS); z++) {
                for (int y = Math.max(BOTTOM, clip.minY() - sea); y <= Math.min(TOP, clip.maxY() - sea); y++) {
                    var state = LAYOUT.at(x - cx, y, z - cz);
                    if (state == null) continue;
                    pos.set(x, sea + y, z);
                    var old = level.getBlockState(pos);
                    if (old != state && !old.is(Blocks.BEDROCK) && !old.hasBlockEntity()) {
                        level.setBlock(pos, state, 2);
                    }
                }
                if (LAYOUT.at(x - cx, BOTTOM, z - cz) == null) continue;
                for (int y = Math.min(clip.maxY(), sea + BOTTOM - 1); y >= Math.max(clip.minY(), sea - DEPTH); y--) {
                    pos.set(x, y, z);
                    var old = level.getBlockState(pos);
                    if (old.isSolidRender(level, pos) || old.hasBlockEntity()) break;
                    level.setBlock(pos, Blocks.DEEPSLATE_BRICKS.defaultBlockState(), 2);
                }
            }
        }
    }
}
