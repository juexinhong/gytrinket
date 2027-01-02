package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.blocks.ModBlocks;
import com.gytrinket.gytrinket.core.world.TownTemplatePlacer;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.util.FastColor;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class GoldenLeavesColor {
    private static final int LEAF_GOLD = 0xFFBE32;
    private static final int CLOUD_MID_Y = 80 + TownTemplatePlacer.LIFT;

    private GoldenLeavesColor() {}

    /** 谷底和高空用相近的暖、冷色，沿中间 32 层过渡。方块和物品共用色板。 */
    public enum CloudTint {
        PEARL(0xFFF0DB, 0xFFE8CC),
        SILVER(0xFFF9F4, 0xF9F0E9),
        LILAC(0xEBEAF6, 0xDDDFF1),
        SHADOW(0xDCE2F1, 0xCAD3E9),
        WISP(0xF3F0FA, 0xE8EAF6);

        private static final int RANGE = 16;
        private final int[] colors = new int[(2 * RANGE + 1) * 3];

        CloudTint(int low, int high) {
            // 水平旋转的四个侧面共用一档亮度。纹理独立控制透明度。
            for (int i = 0; i <= 2 * RANGE; i++) {
                int top = FastColor.ARGB32.color(255,
                        interpolate(low >> 16, high >> 16, i),
                        interpolate(low >> 8, high >> 8, i),
                        interpolate(low, high, i));
                colors[3 * i] = top;
                colors[3 * i + 1] = FastColor.ARGB32.multiply(top, 0xFFF6F6FA);
                colors[3 * i + 2] = FastColor.ARGB32.multiply(top, 0xFFE0E0EC);
            }
        }

        // 1.19.2 的 FastColor 缺少 lerp。对各通道分别向下取整，与新版色表一致。
        private static int interpolate(int low, int high, int row) {
            return ((low & 255) * (2 * RANGE - row) + (high & 255) * row) / (2 * RANGE);
        }

        public int color(int y, int face) {
            int row = Math.max(0, Math.min(2 * RANGE, y - CLOUD_MID_Y + RANGE));
            return colors[3 * row + (face == 1 || face == 2 ? face : 0)];
        }
    }

    @SubscribeEvent
    public static void register(RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, index) -> {
            if (pos == null) return LEAF_GOLD;
            int shade = (int) (pos.asLong() ^ pos.getX() * 79L ^ pos.getZ() * 31L) & 7;
            return shade < 2 ? 0xFFAD26 : shade < 5 ? 0xFFD644 : 0xFFF385;
        }, ModBlocks.GOLDEN_LEAVES.get());
        cloud(event, ModBlocks.CLOUD_PEARL.get(), CloudTint.PEARL);
        cloud(event, ModBlocks.CLOUD_SILVER.get(), CloudTint.SILVER);
        cloud(event, ModBlocks.CLOUD_LILAC.get(), CloudTint.LILAC);
        cloud(event, ModBlocks.CLOUD_SHADOW.get(), CloudTint.SHADOW);
        cloud(event, ModBlocks.CLOUD_WISP.get(), CloudTint.WISP);
    }

    private static void cloud(RegisterColorHandlersEvent.Block event, Block cloud, CloudTint tint) {
        event.register((state, level, pos, index) ->
                tint.color(pos == null ? CLOUD_MID_Y : pos.getY(), index), cloud);
    }

    @SubscribeEvent
    public static void items(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> LEAF_GOLD, ModBlocks.GOLDEN_LEAVES.get());
        event.register((stack, index) -> CloudTint.PEARL.color(CLOUD_MID_Y, index), ModBlocks.CLOUD_PEARL.get());
        event.register((stack, index) -> CloudTint.SILVER.color(CLOUD_MID_Y, index), ModBlocks.CLOUD_SILVER.get());
        event.register((stack, index) -> CloudTint.LILAC.color(CLOUD_MID_Y, index), ModBlocks.CLOUD_LILAC.get());
        event.register((stack, index) -> CloudTint.SHADOW.color(CLOUD_MID_Y, index), ModBlocks.CLOUD_SHADOW.get());
        event.register((stack, index) -> CloudTint.WISP.color(CLOUD_MID_Y, index), ModBlocks.CLOUD_WISP.get());
    }
}
