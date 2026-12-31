package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.blocks.ModBlocks;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.util.FastColor;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class GoldenLeavesColor {
    private GoldenLeavesColor() {}

    @SubscribeEvent
    public static void register(RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, index) -> {
            if (pos == null) return 0xFFBE32;
            int shade = (int) (pos.asLong() ^ pos.getX() * 79L ^ pos.getZ() * 31L) & 7;
            return shade < 2 ? 0xFFAD26 : shade < 5 ? 0xFFD644 : 0xFFF385;
        }, ModBlocks.GOLDEN_LEAVES.get());
        // 高层积云偏冷，谷底漫反射偏暖。底面单独调色，避免原版半亮度的黑色方格。
        cloud(event, ModBlocks.CLOUD_PEARL.get(), 0xFFE4B3, 0xFFD69F);
        cloud(event, ModBlocks.CLOUD_SILVER.get(), 0xFFF8F3, 0xF7E9DD);
        cloud(event, ModBlocks.CLOUD_LILAC.get(), 0xE3E2F5, 0xBEC7E4);
        cloud(event, ModBlocks.CLOUD_SHADOW.get(), 0xC6CDEA, 0x8D9DC3);
        cloud(event, ModBlocks.CLOUD_WISP.get(), 0xF0EBFA, 0xD8DDF1);
    }

    private static void cloud(RegisterColorHandlersEvent.Block event, Block cloud, int low, int high) {
        event.register((state, level, pos, index) ->
                shade(pos != null && pos.getY() > 80 ? high : low, index), cloud);
    }

    // 方块会水平随机旋转，四个侧面共用一档亮度。只改颜色，透明度由像素稿控制。
    private static int shade(int rgb, int index) {
        int tint = switch (index) {
            case 1 -> 0xFFF2F2F6;
            case 2 -> 0xFFC8C8D2;
            default -> 0xFFFFFFFF;
        };
        return FastColor.ARGB32.multiply(0xFF000000 | rgb, tint);
    }

    @SubscribeEvent
    public static void items(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> shade(0xFFD69F, index), ModBlocks.CLOUD_PEARL.get());
        event.register((stack, index) -> shade(0xFFF8F3, index), ModBlocks.CLOUD_SILVER.get());
        event.register((stack, index) -> shade(0xBEC7E4, index), ModBlocks.CLOUD_LILAC.get());
        event.register((stack, index) -> shade(0x8D9DC3, index), ModBlocks.CLOUD_SHADOW.get());
        event.register((stack, index) -> shade(0xF0EBFA, index), ModBlocks.CLOUD_WISP.get());
    }
}
