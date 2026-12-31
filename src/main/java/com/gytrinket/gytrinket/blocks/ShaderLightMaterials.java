package com.gytrinket.gytrinket.blocks;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import static com.gytrinket.gytrinket.blocks.ModBlocks.*;

/**
 * 光影包各自定义材质编号。沿用当前包的相似原版光源，保留包作者对本模组
 * 的显式映射。这里只处理光源，云团的天光补色不能当成成千上万盏灯。
 * 本类不依赖客户端或 Oculus，专用服务器始终使用方块实体动画。
 */
public final class ShaderLightMaterials {
    private static volatile boolean coreMarker;
    private static volatile boolean beaconMarker;

    private ShaderLightMaterials() {}

    public static RenderShape coreShape() {
        return coreMarker ? RenderShape.MODEL : RenderShape.ENTITYBLOCK_ANIMATED;
    }

    public static RenderShape beaconShape() {
        return beaconMarker ? RenderShape.MODEL : RenderShape.ENTITYBLOCK_ANIMATED;
    }

    public static void clear() {
        coreMarker = false;
        beaconMarker = false;
    }

    public static void apply(Object2IntMap<BlockState> ids) {
        clear();
        if (ids == null || ids.isEmpty() || !GILDED_LAMP.isPresent()) return;
        assign(ids, GILDED_LAMP.get(), Blocks.LANTERN, Blocks.GLOWSTONE, Blocks.TORCH);
        assign(ids, AMBER_GLASS.get(), Blocks.TORCH, Blocks.LANTERN, Blocks.SHROOMLIGHT);
        assign(ids, AMBER_GLASS_PANE.get(), Blocks.TORCH, Blocks.LANTERN, Blocks.SHROOMLIGHT);
        assign(ids, STAR_GLASS.get(), Blocks.LANTERN, Blocks.OCHRE_FROGLIGHT, Blocks.GLOWSTONE);
        assign(ids, STAR_GLASS_PANE.get(), Blocks.LANTERN, Blocks.OCHRE_FROGLIGHT, Blocks.GLOWSTONE);
        assign(ids, GOLDEN_LEAVES.get(), Blocks.OCHRE_FROGLIGHT, Blocks.GLOWSTONE, Blocks.LANTERN);
        assignStandard(ids);
        // 动画由方块实体继续正常绘制。部分光影只将区块网格写进光源体素，
        // 对应方块内部另发出一个小的材质标记，不在世界中放置任何额外方块。
        coreMarker = assign(ids, LIGHT_POINT_CORE.get(), Blocks.SEA_LANTERN, Blocks.END_ROD, Blocks.GLOWSTONE);
        BlockState off = GLAUCUS_SUMMON_BEACON.get().defaultBlockState();
        boolean idle = assign(ids, off, Blocks.SOUL_LANTERN, Blocks.SOUL_TORCH, Blocks.SEA_LANTERN);
        boolean active = assign(ids, off.setValue(GlaucusSummonBeaconBlock.ACTIVE, true),
                Blocks.SEA_LANTERN, Blocks.END_ROD, Blocks.SOUL_LANTERN);
        beaconMarker = idle || active;
    }

    private static void assignStandard(Object2IntMap<BlockState> ids) {
        // 书院长旗只有 6 级暖光。有些光影将所有燃烧的蜡烛视为一盏灯笼。
        // 能区分烛数、点燃状态时使用双烛，否则使用低亮度的发光地衣。
        BlockState flag = ARCHIVE_STANDARD.get().defaultBlockState();
        if (ids.containsKey(flag)) return;
        BlockState candles = Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.CANDLES, 2);
        BlockState lit = candles.setValue(BlockStateProperties.LIT, true);
        BlockState four = lit.setValue(BlockStateProperties.CANDLES, 4);
        if (ids.containsKey(lit) && ids.containsKey(four) && ids.getInt(lit) != ids.getInt(four)
                && (!ids.containsKey(candles) || ids.getInt(candles) != ids.getInt(lit))) {
            ids.put(flag, ids.getInt(lit));
        } else {
            assign(ids, flag, Blocks.GLOW_LICHEN, Blocks.TORCH);
        }
    }

    private static boolean assign(Object2IntMap<BlockState> ids, Block block, Block... references) {
        boolean found = false;
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            found |= assign(ids, state, references);
        }
        return found;
    }

    private static boolean assign(Object2IntMap<BlockState> ids, BlockState state, Block... references) {
        if (ids.containsKey(state)) return true;
        for (Block reference : references) {
            BlockState vanilla = reference.defaultBlockState();
            if (ids.containsKey(vanilla)) {
                ids.put(state, ids.getInt(vanilla));
                return true;
            }
        }
        return false;
    }
}
