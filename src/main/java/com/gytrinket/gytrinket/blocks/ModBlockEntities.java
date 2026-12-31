package com.gytrinket.gytrinket.blocks;

import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 模组方块实体注册类
 * 负责注册所有的方块实体
 */
public class ModBlockEntities {
    // 延迟注册器，用于注册方块实体
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, com.gytrinket.gytrinket.gytrinket.MODID);

    // 注册光点核心方块实体
    public static final RegistryObject<BlockEntityType<LightPointCoreBlockEntity>> LIGHT_POINT_CORE = BLOCK_ENTITIES.register("light_point_core",
            () -> BlockEntityType.Builder.of(LightPointCoreBlockEntity::new, ModBlocks.LIGHT_POINT_CORE.get()).build(null));
    // 注册蓝龙召唤信标方块实体
    public static final RegistryObject<BlockEntityType<GlaucusSummonBeaconBlockEntity>> GLAUCUS_SUMMON_BEACON = BLOCK_ENTITIES.register("glaucus_summon_beacon",
            () -> BlockEntityType.Builder.of(GlaucusSummonBeaconBlockEntity::new, ModBlocks.GLAUCUS_SUMMON_BEACON.get()).build(null));

}