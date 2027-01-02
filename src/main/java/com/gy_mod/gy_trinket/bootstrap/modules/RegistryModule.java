package com.gy_mod.gy_trinket.bootstrap.modules;

import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusBossEntity;
import com.gy_mod.gy_trinket.blocks.ModBlockEntities;
import com.gy_mod.gy_trinket.blocks.ModBlocks;
import com.gy_mod.gy_trinket.bootstrap.GyModule;
import com.gy_mod.gy_trinket.bootstrap.ModuleContext;
import com.gy_mod.gy_trinket.core.entity.construct.OwnedMobScale;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.drone.ModEntities;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanConstructEntity;
import com.gy_mod.gy_trinket.core.entity.meteor.MeteorEntities;
import com.gy_mod.gy_trinket.core.sound.ModSounds;
import com.gy_mod.gy_trinket.core.world.ModChunkGenerators;
import com.gy_mod.gy_trinket.core.world.ModWorldgen;
import com.gy_mod.gy_trinket.items.ModCreativeModeTabs;
import com.gy_mod.gy_trinket.items.ModItems;
import com.gy_mod.gy_trinket.items.ModMenus;
import com.gy_mod.gy_trinket.particle.ModParticles;
import com.gy_mod.gy_trinket.registry.ModRecipes;
import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretConstructEntity;
import com.gy_mod.gy_trinket.gytrinket;
import net.minecraft.core.registries.Registries;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.MissingMappingsEvent;

/**
 * 注册表模块：所有 DeferredRegister 与实体属性注册都在这里，主类不再逐个接线。
 */
public final class RegistryModule implements GyModule {

    @Override
    public String id() {
        return "core.registry";
    }

    @Override
    public void register(ModuleContext context) {
        ModBlocks.BLOCKS.register(context.modBus());
        ModBlockEntities.BLOCK_ENTITIES.register(context.modBus());
        ModItems.ITEMS.register(context.modBus());
        ModRecipes.SERIALIZERS.register(context.modBus());
        ModMenus.MENUS.register(context.modBus());
        ModCreativeModeTabs.register(context.modBus());
        ModParticles.PARTICLE_TYPES.register(context.modBus());
        ModSounds.SOUND_EVENTS.register(context.modBus());
        ModChunkGenerators.CHUNK_GENERATORS.register(context.modBus());
        ModWorldgen.register(context.modBus());
        ModEntities.register(context.modBus());
        OwnedMobScale.register(context.modBus());
        MeteorEntities.register(context.modBus());
        context.modBus().addListener(RegistryModule::registerEntityAttributes);
        context.registerGame(this);
    }

    // 凝光器只移除旧方块映射，背包和容器沿用原物品 ID。
    @SubscribeEvent
    public void retireLegacyMappings(MissingMappingsEvent event) {
        for (var mapping : event.getMappings(Registries.BLOCK, gytrinket.MODID)) {
            String path = mapping.getKey().getPath();
            if ("spire_finial".equals(path) || "light_condenser".equals(path)) mapping.ignore();
        }
        for (var mapping : event.getMappings(Registries.ITEM, gytrinket.MODID)) {
            if ("spire_finial".equals(mapping.getKey().getPath())) mapping.ignore();
        }
    }

    private static void registerEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.TURRET_CONSTRUCT.get(), TurretConstructEntity.createAttributes().build());
        event.put(ModEntities.GLAUCUS.get(), GlaucusBossEntity.createAttributes().build());
        event.put(ModEntities.DRONE_CONSTRUCT.get(), DroneConstructEntity.createAttributes().build());
        event.put(ModEntities.SWARM_CONSTRUCT.get(), SwarmConstructEntity.createAttributes().build());
        event.put(ModEntities.WINGMAN_CONSTRUCT.get(), WingmanConstructEntity.createAttributes().build());
    }
}
