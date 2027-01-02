package com.gy_mod.gy_trinket.blocks;

import com.gy_mod.gy_trinket.storage.PlayerStoreManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.common.TierSortingRegistry;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.gy_mod.gy_trinket.core.world.IslandTeleporter;
import org.jetbrains.annotations.Nullable;

/**
 * 光点核心方块类
 * 实现发光、打开存储菜单等功能
 */
public class LightPointCoreBlock extends BaseEntityBlock {
    // 方块碰撞箱形状，完整方块大小
    private static final VoxelShape SHAPE = Shapes.box(0, 0, 0, 1, 1, 1);

    /**
     * 构造函数
     * @param properties 方块属性
     */
    public LightPointCoreBlock(Properties properties) {
        super(properties
            .noOcclusion() // 不遮挡光照
            .isSuffocating((state, level, pos) -> false) // 不是固体
            .isRedstoneConductor((state, level, pos) -> false) // 不导电红石
            .lightLevel(state -> 15) // 设置光照强度为 15 级（最亮）
        );
    }

    /**
     * 获取方块碰撞箱形状
     * @param state 方块状态
     * @param level 方块访问器
     * @param pos 方块位置
     * @param context 碰撞上下文
     * @return 方块的体素形状
     */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public boolean canHarvestBlock(BlockState state, BlockGetter level, BlockPos pos, Player player) {
        if (!super.canHarvestBlock(state, level, pos, player)) return false;
        // 未注册进 Forge 等级表的旧式工具只检查到钻石标签，需单独核对其数值等级。
        if (player.getMainHandItem().getItem() instanceof TieredItem tool
                && !TierSortingRegistry.isTierSorted(tool.getTier())) {
            return tool.getTier().getLevel() >= Tiers.NETHERITE.getLevel();
        }
        return true;
    }

    @Override
    public void attack(BlockState state, Level level, BlockPos pos, Player player) {
        if (!level.isClientSide && !player.isCreative() && !state.canHarvestBlock(level, pos, player)) {
            player.displayClientMessage(Component.translatable("message.gytrinket.light_point_core.requires_netherite"), true);
        }
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (!player.isCreative() && !state.canHarvestBlock(level, pos, player)) return 0.0F;
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                       boolean willHarvest, FluidState fluid) {
        // 服务端已在消耗耐久前判定能否采收。防止中途换工具误毁，也允许用完最后一点耐久。
        if (!level.isClientSide && !willHarvest && player != null && !player.isCreative()) return false;
        return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        // 底座与灯带随区块烘焙，方块实体只绘制旋转金芯与透明舱壁。
        return RenderShape.MODEL;
    }

    /**
     * 创建新的方块实体
     * @param pos 方块位置
     * @param state 方块状态
     * @return 新的光点核心方块实体
     */
    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LightPointCoreBlockEntity(pos, state);
    }

    /**
     * 方块右键交互事件
     * 当玩家右键点击方块时，打开存储菜单
     * @param state 方块状态
     * @param level 世界
     * @param pos 方块位置
     * @param player 玩家
     * @param hand 手持物品的手
     * @param hit 点击结果
     * @return 交互结果
     */
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        // 潜行右键：在主世界与孤岛维度之间往返传送（不走存储菜单）
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                IslandTeleporter.toggleDimension(player);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        // 只在服务端打开菜单
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof MenuProvider provider) {
            // 打开包先传实际容量，确保双方从第一帧起使用同一套槽号。
            int slots = PlayerStoreManager.getOrCreatePlayerStore(serverPlayer).getItemHandler().getSlots();
            net.minecraftforge.network.NetworkHooks.openScreen(serverPlayer, provider, buf -> buf.writeVarInt(slots));
            return InteractionResult.SUCCESS;
        }
        // 客户端显示成功交互
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}

