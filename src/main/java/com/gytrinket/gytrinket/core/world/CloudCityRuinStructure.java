package com.gytrinket.gytrinket.core.world;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

import java.util.Optional;

/** 海面决定塔厅标高。检查实际水柱，排除海滩、浅滩和只有海洋群系的旱地。 */
public final class CloudCityRuinStructure extends Structure {
    public static final MapCodec<CloudCityRuinStructure> CODEC = simpleCodec(CloudCityRuinStructure::new);

    public CloudCityRuinStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    public StructureType<?> type() {
        return ModWorldgen.CLOUD_CITY_RUIN.get();
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        int sea = context.chunkGenerator().getSeaLevel();
        BlockPos center = context.chunkPos().getMiddleBlockPosition(sea);
        if (sea + CloudCityRuinLayout.TOP >= context.heightAccessor().getMaxBuildHeight()
                || sea - CloudCityRuinPiece.DEPTH < context.heightAccessor().getMinBuildHeight()) {
            return Optional.empty();
        }
        // 先筛群系，避免 /locate 穿越陆地时反复采样地形。
        var biome = context.biomeSource().getNoiseBiome(QuartPos.fromBlock(center.getX()),
                QuartPos.fromBlock(sea), QuartPos.fromBlock(center.getZ()), context.randomState().sampler());
        if (!context.validBiome().test(biome) || !hasWater(context, center, 16)) return Optional.empty();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (!hasWater(context, center.relative(side, 24), 6)) return Optional.empty();
        }
        return Optional.of(new GenerationStub(center, builder -> builder.addPiece(new CloudCityRuinPiece(center))));
    }

    private static boolean hasWater(GenerationContext context, BlockPos pos, int depth) {
        var column = context.chunkGenerator().getBaseColumn(pos.getX(), pos.getZ(),
                context.heightAccessor(), context.randomState());
        for (int i = 1; i <= depth; i++) {
            if (!column.getBlock(pos.getY() - i).getFluidState().is(FluidTags.WATER)) return false;
        }
        return true;
    }
}
