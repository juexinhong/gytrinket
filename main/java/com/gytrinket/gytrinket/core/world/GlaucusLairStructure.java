package com.gytrinket.gytrinket.core.world;

import com.gytrinket.gytrinket.core.world.terrain.GlaucusLairLayout;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

import java.util.Optional;

/**
 * 蓝龙巢穴（孤岛维度专属科幻风格大面积战场结构，战斗平台半径 100 格）。
 * <p>
 * 生成于孤岛维度的环带/外围战场（距离原点至少 {@link GlaucusLairLayout#MIN_DISTANCE_FROM_ORIGIN} 格，
 * 确保绝不与中心孤岛的城镇 1 重叠）。中央祭坛放置 {@code gytrinket:glaucus_summon_beacon}，
 * 玩家进入战场后右键激活即可从视野外召唤蓝龙入场。
 */
public class GlaucusLairStructure extends Structure {

    public static final MapCodec<GlaucusLairStructure> CODEC = simpleCodec(GlaucusLairStructure::new);

    public GlaucusLairStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    public StructureType<?> type() {
        return ModWorldgen.GLAUCUS_LAIR.get();
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        ChunkPos chunkPos = context.chunkPos();
        int cx = chunkPos.getMiddleBlockX();
        int cz = chunkPos.getMiddleBlockZ();
        if (!GlaucusLairLayout.isValidSite(cx, cz)) {
            return Optional.empty();
        }

        int sampleOffset = 75;
        int hCenter = sampleSurface(context, cx, cz);
        int hEast = sampleSurface(context, cx + sampleOffset, cz);
        int hWest = sampleSurface(context, cx - sampleOffset, cz);
        int hSouth = sampleSurface(context, cx, cz + sampleOffset);
        int hNorth = sampleSurface(context, cx, cz - sampleOffset);
        int maxGround = Math.max(hCenter, Math.max(Math.max(hEast, hWest), Math.max(hSouth, hNorth)));
        int deckY = Mth.clamp(maxGround + 4, -8, 64);

        BlockPos origin = new BlockPos(cx, deckY, cz);
        return Optional.of(new GenerationStub(origin,
                builder -> builder.addPiece(new GlaucusLairPiece(cx, deckY, cz))));
    }

    private static int sampleSurface(GenerationContext context, int x, int z) {
        return context.chunkGenerator().getFirstOccupiedHeight(
                x, z, Heightmap.Types.WORLD_SURFACE_WG, context.heightAccessor(), context.randomState());
    }
}
