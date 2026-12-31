package com.gytrinket.gytrinket.blocks;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 蓝龙召唤信标方块：位于孤岛维度蓝龙战场中央祭坛，玩家右键触发后激活信标，
 * 从视野外高空召唤蓝龙切入战场。
 */
public class GlaucusSummonBeaconBlock extends BaseEntityBlock {

    public static final MapCodec<GlaucusSummonBeaconBlock> CODEC = simpleCodec(GlaucusSummonBeaconBlock::new);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    private static final VoxelShape HOUSING = Shapes.or(Block.box(0, 0, 0, 16, 2, 16),
            Block.box(1, 2, 1, 15, 10, 15), Block.box(2, 10, 2, 14, 22, 14));
    private static final VoxelShape EXTENDED = Shapes.or(HOUSING, Block.box(1, 10, 1, 15, 24, 15));

    public GlaucusSummonBeaconBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(ACTIVE, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return ShaderLightMaterials.beaconShape();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(ACTIVE) ? EXTENDED : HOUSING;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GlaucusSummonBeaconBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return createTickerHelper(type, ModBlockEntities.GLAUCUS_SUMMON_BEACON.get(), GlaucusSummonBeaconBlockEntity::serverTick);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof GlaucusSummonBeaconBlockEntity beacon) {
            beacon.tryTrigger(serverLevel, player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
