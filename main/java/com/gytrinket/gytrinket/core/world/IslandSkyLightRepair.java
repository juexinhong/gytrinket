package com.gytrinket.gytrinket.core.world;

import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.SkyLightEngine;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 1.19.2 的天光区段初始化可能在不透光墙体中留下整列非零天光。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public final class IslandSkyLightRepair {
    private IslandSkyLightRepair() {}

    @SubscribeEvent
    public static void onLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION)
                || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var pos = chunk.getPos();
        if (!TownTemplatePlacer.hasBlocks(pos.x, pos.z)) return;

        // Forge 的 Load 可能早于 FULL 完成。tell 始终排队，避免在加载回调里重入区块缓存。
        var server = level.getServer();
        server.tell(new TickTask(server.getTickCount(), () -> check(level, chunk)));
    }

    private static void check(ServerLevel level, LevelChunk chunk) {
        var source = level.getChunkSource();
        var pos = chunk.getPos();
        if (source.getChunkNow(pos.x, pos.z) != chunk || chunk.getStatus() != ChunkStatus.FULL
                || !chunk.isLightCorrect()) return;
        var engine = source.getLightEngine();
        var sky = engine.getLayerListener(LightLayer.SKY);
        if (!(sky instanceof SkyLightEngine)) return;

        // 只读当前区块已发布的天光数据。让原版检查邻格并通知存档、客户端。
        var layers = new DataLayer[chunk.getSectionsCount()];
        var cursor = new BlockPos.MutableBlockPos();
        TownTemplatePlacer.visitChunk(pos.x, pos.z, (x, y, z, id) -> {
            int i = chunk.getSectionIndex(y);
            if (i < 0 || i >= layers.length) return;
            DataLayer data = layers[i];
            if (data == null) {
                data = sky.getDataLayerData(SectionPos.of(pos.x, y >> 4, pos.z));
                if (data == null) return;
                layers[i] = data;
            }
            if (data.isEmpty() || data.get(x & 15, y & 15, z & 15) == 0) return;
            var state = chunk.getSection(i).getBlockState(x & 15, y & 15, z & 15);
            if (!state.isAir() && TownTemplatePlacer.matches(level, id, state)
                    && state.getLightBlock(chunk, cursor.set(x, y, z)) >= 15) {
                engine.checkBlock(cursor.immutable());
            }
        });
    }
}
