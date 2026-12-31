package com.gytrinket.gytrinket.blocks;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.GlassBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Material;
import net.minecraft.world.level.material.MaterialColor;

/** 实体凝云。沿用玻璃的天光传播与完整碰撞，跨颜色也只画外壳。 */
public final class CloudBlock extends GlassBlock {
    public CloudBlock(int light) {
        super(BlockBehaviour.Properties.of(Material.GLASS, MaterialColor.SNOW)
                .sound(SoundType.WOOL).strength(0.3F).noOcclusion()
                .isSuffocating((state, level, pos) -> false)
                .isViewBlocking((state, level, pos) -> false)
                .isValidSpawn((state, level, pos, type) -> false)
                .lightLevel(state -> light));
    }

    @Override
    public boolean skipRendering(BlockState state, BlockState neighbor, Direction side) {
        return neighbor.getBlock() instanceof CloudBlock || super.skipRendering(state, neighbor, side);
    }
}
