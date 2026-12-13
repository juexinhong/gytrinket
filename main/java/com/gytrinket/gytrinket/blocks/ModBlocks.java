package com.gytrinket.gytrinket.blocks;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 模组方块注册类
 * 负责注册所有的方块
 */
public class ModBlocks {
    // 延迟注册器，用于注册方块
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(com.gytrinket.gytrinket.gytrinket.MODID);

    // 注册光点核心方块
    public static final DeferredBlock<Block> LIGHT_POINT_CORE = BLOCKS.register("light_point_core",
            () -> new LightPointCoreBlock(BlockBehaviour.Properties.of()
                    .strength(3.0f, 6.0f)          // 深板岩级别：destroyTime=3.0, explosionResistance=6.0
                    .requiresCorrectToolForDrops()  // 需要正确工具（铁镐及以上）才掉落
                    .noOcclusion()
                    .lightLevel(state -> 15)));

    // 注册蓝龙召唤信标方块（孤岛维度蓝龙巢穴战场中央触发方块）
    public static final DeferredBlock<Block> GLAUCUS_SUMMON_BEACON = BLOCKS.register("glaucus_summon_beacon",
            () -> new GlaucusSummonBeaconBlock(BlockBehaviour.Properties.of()
                    .strength(50.0f, 1200.0f)
                    .noOcclusion()
                    .requiresCorrectToolForDrops()
                    .lightLevel(state -> state.getValue(GlaucusSummonBeaconBlock.ACTIVE) ? 15 : 10)));
}
