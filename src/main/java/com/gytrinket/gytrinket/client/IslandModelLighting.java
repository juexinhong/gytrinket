package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.IQuadTransformer;
import net.minecraftforge.client.model.QuadTransformers;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Forge 43 不读取模型元素的 forge_data。仅补足孤岛模型无方向阴影部分的烘焙光。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class IslandModelLighting {
    private IslandModelLighting() {}

    @SubscribeEvent
    public static void bake(ModelEvent.BakingCompleted event) {
        RandomSource random = RandomSource.create(0L);
        event.getModels().forEach((key, model) -> {
            if (!key.getNamespace().equals(gytrinket.MODID) || !(model instanceof SimpleBakedModel baked)) return;
            // 与金叶、灯罩和织旗金线在共享模型里的 block_light / sky_light 保持一致。
            IQuadTransformer light = switch (key.getPath()) {
                case "golden_leaves", "gilded_lamp" -> QuadTransformers.settingMaxEmissivity();
                case "archive_standard" -> QuadTransformers.applyingLightmap(LightTexture.pack(12, 13));
                default -> null;
            };
            if (light == null) return;
            illuminate(baked, random, null, light);
            for (Direction side : Direction.values()) illuminate(baked, random, side, light);
        });
    }

    private static void illuminate(SimpleBakedModel model, RandomSource random, Direction side, IQuadTransformer light) {
        for (var face : model.getQuads(null, side, random)) {
            if (!face.isShade()) light.processInPlace(face);
        }
    }
}
