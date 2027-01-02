package com.gytrinket.gytrinket.blocks;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.GlassBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Material;
import net.minecraft.world.level.material.MaterialColor;

/** 凝云保留玻璃的透光和完整选框。无碰撞使陆地和飞行寻路都能穿过云层。 */
public final class CloudBlock extends GlassBlock {
    public CloudBlock(int light) {
        super(BlockBehaviour.Properties.of(Material.GLASS, MaterialColor.SNOW)
                .sound(SoundType.WOOL).strength(0.3F).noCollission().noLootTable()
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
