package com.gytrinket.gytrinket.blocks;

import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.material.Material;
import net.minecraft.world.level.material.MaterialColor;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 模组方块注册类
 * 负责注册所有的方块
 */
public class ModBlocks {
    // 延迟注册器，用于注册方块
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, com.gytrinket.gytrinket.gytrinket.MODID);

    // 云城建材由工作台制作，破坏时均不掉落。
    public static final RegistryObject<Block> INLAID_SLATE = BLOCKS.register("inlaid_slate",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.POLISHED_DEEPSLATE).noLootTable()));

    // 树冠是古塔的永久结构，无距离衰减、随机刻和树苗掉落。
    public static final RegistryObject<Block> GOLDEN_LEAVES = BLOCKS.register("golden_leaves",
            () -> new Block(BlockBehaviour.Properties.of(Material.LEAVES, MaterialColor.GOLD)
                    .strength(0.3F).sound(SoundType.AZALEA_LEAVES).noOcclusion().noLootTable()
                    .isSuffocating((state, level, pos) -> false)
                    .isViewBlocking((state, level, pos) -> false)
                    .lightLevel(state -> 14)));

    // 保留旧云团的注册名。晨光、薄霭分别用于朝阳的轮廓和稀薄的云边。
    public static final RegistryObject<Block> CLOUD_SILVER = cloud("cloud_silver", 11);
    public static final RegistryObject<Block> CLOUD_LILAC = cloud("cloud_lilac", 10);
    public static final RegistryObject<Block> CLOUD_SHADOW = cloud("cloud_shadow", 9);
    public static final RegistryObject<Block> CLOUD_PEARL = cloud("cloud_pearl", 12);
    public static final RegistryObject<Block> CLOUD_WISP = cloud("cloud_wisp", 10);

    public static final RegistryObject<Block> AMBER_GLASS = BLOCKS.register("amber_glass",
            () -> new StainedGlassBlock(DyeColor.ORANGE, glazing(Blocks.ORANGE_STAINED_GLASS, 12)));
    public static final RegistryObject<Block> AMBER_GLASS_PANE = BLOCKS.register("amber_glass_pane",
            () -> new StainedGlassPaneBlock(DyeColor.ORANGE, glazing(Blocks.ORANGE_STAINED_GLASS_PANE, 12)));
    public static final RegistryObject<Block> STAR_GLASS = BLOCKS.register("star_glass",
            () -> new StainedGlassBlock(DyeColor.YELLOW, glazing(Blocks.YELLOW_STAINED_GLASS, 14)));
    public static final RegistryObject<Block> STAR_GLASS_PANE = BLOCKS.register("star_glass_pane",
            () -> new StainedGlassPaneBlock(DyeColor.YELLOW, glazing(Blocks.YELLOW_STAINED_GLASS_PANE, 14)));
    public static final RegistryObject<Block> GILDED_LAMP = BLOCKS.register("gilded_lamp",
            () -> new Block(BlockBehaviour.Properties.of(Material.METAL, MaterialColor.GOLD)
                    .sound(SoundType.LANTERN).strength(0.6F).noLootTable().lightLevel(state -> 15)));

    // 北岸书商行会的窄幅织旗。整面旗只有一个锚点，不阻塞街道。
    public static final RegistryObject<Block> ARCHIVE_STANDARD = BLOCKS.register("archive_standard",
            () -> new Block(BlockBehaviour.Properties.of(Material.WOOL, MaterialColor.COLOR_BLUE)
                    .strength(0.3F).sound(SoundType.WOOL).noCollission().noOcclusion().noLootTable()
                    .lightLevel(state -> 6)));

    private static RegistryObject<Block> cloud(String name, int light) {
        return BLOCKS.register(name, () -> new CloudBlock(light));
    }

    private static BlockBehaviour.Properties glazing(Block original, int light) {
        return BlockBehaviour.Properties.copy(original).noOcclusion().noLootTable()
                .lightLevel(state -> light).emissiveRendering((state, level, pos) -> true);
    }

    // 注册光点核心方块
    public static final RegistryObject<Block> LIGHT_POINT_CORE = BLOCKS.register("light_point_core",
            () -> new LightPointCoreBlock(BlockBehaviour.Properties.of(Material.METAL)
                    .strength(3.0f, 1200.0f)       // 保留挖掘硬度，避免爆炸损毁出口或绕开工具要求
                    .requiresCorrectToolForDrops()  // 镐类与下界合金等级由方块标签指定
                    .noOcclusion()
                    .lightLevel(state -> 15)));

    // 注册蓝龙召唤信标方块（孤岛维度蓝龙巢穴战场中央触发方块）
    public static final RegistryObject<Block> GLAUCUS_SUMMON_BEACON = BLOCKS.register("glaucus_summon_beacon",
            () -> new GlaucusSummonBeaconBlock(BlockBehaviour.Properties.of(net.minecraft.world.level.material.Material.METAL)
                    .strength(50.0f, 1200.0f)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()
                    .lightLevel(state -> state.getValue(GlaucusSummonBeaconBlock.ACTIVE) ? 15 : 10)));

}