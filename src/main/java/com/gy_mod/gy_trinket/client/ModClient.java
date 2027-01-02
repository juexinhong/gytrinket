package com.gy_mod.gy_trinket.client;

import com.gy_mod.gy_trinket.client.screen.SuperModuleColors;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusBossBarHudEvent;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusBossRenderer;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusFinEntityModel;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusFingerEntityModel;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusHeadEntityModel;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusMaelstromRenderer;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusProjectileRenderer;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusVfxVolumetricRenderer;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusSegmentEntityModel;
import com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusVenomSpitRenderer;
import com.gy_mod.gy_trinket.blocks.ModBlockEntities;
import com.gy_mod.gy_trinket.core.attack_mode.electric_discharge.client.LightningRenderManager;
import com.gy_mod.gy_trinket.client.effect.particle.ShieldParticleRenderEvent;
import com.gy_mod.gy_trinket.client.effect.particle.ShieldParticleTickEvent;
import com.gy_mod.gy_trinket.client.effect.WorldEffectRender;
import com.gy_mod.gy_trinket.client.shader.ModShaders;
import com.gy_mod.gy_trinket.client.world.IslandSky;
import com.gy_mod.gy_trinket.core.entity.construct.drone.ModEntities;
import com.gy_mod.gy_trinket.core.entity.meteor.MeteorEntities;
import com.gy_mod.gy_trinket.core.entity.meteor.client.MeteorRenderer;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneRenderer;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneBulletRenderer;
import com.gy_mod.gy_trinket.core.entity.construct.drone.ArmorFragmentEntityModel;
import com.gy_mod.gy_trinket.core.entity.construct.drone.AssaultDroneEntityModel;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DefenseDroneEntityModel;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneBeamEntityModel;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneEntityModel;
import com.gy_mod.gy_trinket.core.entity.construct.drone.client.renderer.DroneBeamRenderer;
import com.gy_mod.gy_trinket.core.entity.construct.drone.client.renderer.ArmorShardRenderer;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanRenderer;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanEntityModel;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.ExplosiveProjectileRenderer;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.InterceptorConfigContainer;
import com.gy_mod.gy_trinket.client.screen.InterceptorConfigContainerScreen;
import com.gy_mod.gy_trinket.client.model.LightPointCoreBlockModel;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmEntityModel;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmRenderer;
import com.gy_mod.gy_trinket.items.ModItems;
import com.gy_mod.gy_trinket.key.KeyInputHandler;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneInputHandler;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.gy_mod.gy_trinket.core.entity.construct.turret.*;
import com.gy_mod.gy_trinket.core.entity.construct.client.ConstructBuffers;
import com.gytrinket.shared.client.ConstructDetail;
import net.minecraftforge.event.TickEvent;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端初始化类
 * 负责注册客户端相关的渲染器
 */
@Mod.EventBusSubscriber(modid = com.gy_mod.gy_trinket.gytrinket.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ModClient {
    /**
     * 客户端设置事件
     */
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        MinecraftForge.EVENT_BUS.addListener((TickEvent.RenderTickEvent frame) -> {
            if (frame.phase == TickEvent.Phase.START) {
                ConstructDetail.beginFrame();
                SuperModuleColors.beginFrame();
            }
        });
        event.enqueueWork(() -> {
            net.minecraft.client.gui.screens.MenuScreens.register(
                    InterceptorConfigContainer.TYPE, InterceptorConfigContainerScreen::new);
            net.minecraft.client.gui.screens.MenuScreens.register(
                    com.gy_mod.gy_trinket.items.ModMenus.LIGHT_POINT_CORE.get(), com.gy_mod.gy_trinket.client.screen.LightPointCoreScreen::new);
        });

        MinecraftForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onEntityJoin);
        MinecraftForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onEntityLeave);
        MinecraftForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onCustomizeBossBar);
        MinecraftForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onRenderGuiPost);
        MinecraftForge.EVENT_BUS.addListener(ConstructBuffers::onRenderStage);
        MinecraftForge.EVENT_BUS.addListener(GlaucusBeaconRenderer::onRenderLevelStage);
        MinecraftForge.EVENT_BUS.addListener(GlaucusBeaconRenderer::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(LightningRenderManager::onRenderLevelLast);
        MinecraftForge.EVENT_BUS.addListener(GlaucusVfxVolumetricRenderer::onEntityJoin);
        MinecraftForge.EVENT_BUS.addListener(GlaucusVfxVolumetricRenderer::onEntityLeave);
        MinecraftForge.EVENT_BUS.addListener(WorldEffectRender::onRenderStage);
        // 孤岛天空补画必须在 AFTER_LEVEL 的护盾粒子/能量波/闪电之前（HIGHEST），
        // 否则全屏天空会盖住天空像素里的粒子。
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, IslandSky::paintWithShaders);
        ShieldParticleRenderEvent.init();
        ShieldParticleTickEvent.init();
        com.gy_mod.gy_trinket.client.attack_mode.burst_fire.BurstFireClientHandler.init();
    }

    @SubscribeEvent
    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        KeyInputHandler.onRegisterKeyMappings(event);
        DroneInputHandler.onRegisterKeyMappings(event);
    }

    /**
     * 注册自定义着色器
     * shield_glass: 三渲二水晶（顶点带法线，法线长度编码面类型）
     * gytrinket_energy_wave_vol: 能量波体积渲染（3D raymarching）
     * gytrinket_lightning_vol: 闪电3D圆柱体积渲染
     */
    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) throws java.io.IOException {
        if (com.gy_mod.gy_trinket.core.entity.boss.glaucus.GlaucusVfxVolumetricRenderer.ENABLE_BOSS_AURA_VOLUMETRIC) {
            event.registerShader(
                new ShaderInstance(
                    event.getResourceProvider(),
                    new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_glaucus_aura_vol"),
                    DefaultVertexFormat.POSITION_TEX
                ),
                ModShaders::setGlaucusAuraVolShader
            );
        }

        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_beacon_beam"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setGlaucusBeaconBeamShader
        );

        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_glaucus_metallic"),
                DefaultVertexFormat.NEW_ENTITY
            ),
            ModShaders::setGlaucusMetallicShader
        );

        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_glaucus_emissive"),
                DefaultVertexFormat.NEW_ENTITY
            ),
            ModShaders::setGlaucusEmissiveShader
        );

        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_glaucus_maelstrom_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setGlaucusMaelstromVolShader
        );

        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_glaucus_projectile_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setGlaucusProjectileVolShader
        );

        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "shield_field"),
                DefaultVertexFormat.POSITION_TEX_COLOR), ModShaders::setShieldFieldShader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "shield_field_screen"),
                DefaultVertexFormat.POSITION_TEX_COLOR), ModShaders::setShieldFieldScreenShader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "shield_heat"),
                DefaultVertexFormat.POSITION_TEX_COLOR), ModShaders::setShieldHeatShader);
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "shield_glass"),
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL
            ),
            ModShaders::setShieldGlassShader
        );
        // 同一套 vsh/fsh 的加色版本（blend = srcalpha, one）：光晕 Pass 用
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "shield_glass_add"),
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL
            ),
            ModShaders::setShieldGlassAddShader
        );
        // 高光 Pass：同样的加色 blend，但 PassMode 在 JSON 里写死 2.0
        // （1.20.1 的自定义 uniform 在部分驱动/管线组合下拿不到，不能依赖运行时设置）
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "shield_glass_hi"),
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL
            ),
            ModShaders::setShieldGlassHiShader
        );
        // 旧版「贴图转立体」：历史 glass 着色器（贴图 + 顶点色编码法线），顶点格式只到 UV/Color
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "shield_glass_legacy"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setShieldGlassLegacyShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_energy_wave_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setEnergyWaveVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_drone_beam_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setDroneBeamVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_explosion_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setExplosionVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_reflect_shield_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setReflectShieldVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_bullet_trail"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setBulletTrailShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_lightning_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setLightningVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "gytrinket_lightning_composite"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setLightningCompositeShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "island_sky"),
                DefaultVertexFormat.POSITION
            ),
            ModShaders::setIslandSkyShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "island_light"),
                DefaultVertexFormat.POSITION
            ),
            ModShaders::setIslandLightShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                new ResourceLocation(com.gy_mod.gy_trinket.gytrinket.MODID, "island_thread"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setIslandThreadShader
        );
    }

    /**
     * 注册方块实体渲染器事件
     * 在此事件中注册方块实体的渲染器
     * @param event 渲染器注册事件
     */
    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        // 注册光点核心方块的渲染器
        event.registerBlockEntityRenderer(ModBlockEntities.LIGHT_POINT_CORE.get(), LightPointCoreBlockRenderer::new);
        // 注册无人机渲染器
        event.registerEntityRenderer(ModEntities.GLAUCUS.get(), GlaucusBossRenderer::new);
        event.registerEntityRenderer(ModEntities.GLAUCUS_PROJECTILE.get(), GlaucusProjectileRenderer::new);
        event.registerEntityRenderer(ModEntities.GLAUCUS_VENOM_SPIT.get(), GlaucusVenomSpitRenderer::new);
        event.registerEntityRenderer(ModEntities.GLAUCUS_MAELSTROM.get(), GlaucusMaelstromRenderer::new);
        event.registerEntityRenderer(ModEntities.TURRET_CONSTRUCT.get(), TurretRenderer::new);
        event.registerEntityRenderer(ModEntities.TURRET_MISSILE.get(), TurretMissileRenderer::new);
        event.registerEntityRenderer(ModEntities.DRONE_CONSTRUCT.get(), DroneRenderer::new);
        // 注册无人机子弹渲染器
        event.registerEntityRenderer(ModEntities.DRONE_BULLET.get(), DroneBulletRenderer::new);
        // 注册无人机光束炮渲染器
        event.registerEntityRenderer(ModEntities.DRONE_BEAM.get(), DroneBeamRenderer::new);
        event.registerEntityRenderer(ModEntities.ARMOR_SHARD.get(), ArmorShardRenderer::new);
        // 注册僚机渲染器
        event.registerEntityRenderer(ModEntities.WINGMAN_CONSTRUCT.get(), WingmanRenderer::new);
        // 注册爆破弹渲染器
        event.registerEntityRenderer(ModEntities.EXPLOSIVE_PROJECTILE.get(), ExplosiveProjectileRenderer::new);
        // 注册蜂群渲染器
        event.registerEntityRenderer(ModEntities.SWARM_CONSTRUCT.get(), SwarmRenderer::new);
        // 陨石
        event.registerEntityRenderer(MeteorEntities.METEOR_SMALL.get(), MeteorRenderer::new);
        event.registerEntityRenderer(MeteorEntities.METEOR_MEDIUM.get(), MeteorRenderer::new);
        event.registerEntityRenderer(MeteorEntities.METEOR_LARGE.get(), MeteorRenderer::new);
        event.registerEntityRenderer(MeteorEntities.METEOR_HUGE.get(), MeteorRenderer::new);
    }

    /**
     * 注册模型层定义（LayerDefinitions）
     * 标准 EntityModel 渲染需要在此烘焙模型的 LayerLocation
     */
    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(GlaucusHeadEntityModel.LAYER_LOCATION, GlaucusHeadEntityModel::createBodyLayer);
        event.registerLayerDefinition(GlaucusSegmentEntityModel.LAYER_LOCATION, GlaucusSegmentEntityModel::createBodyLayer);
        event.registerLayerDefinition(GlaucusFinEntityModel.LAYER_LOCATION, GlaucusFinEntityModel::createBodyLayer);
        event.registerLayerDefinition(GlaucusFingerEntityModel.LAYER_LOCATION, GlaucusFingerEntityModel::createBodyLayer);
        event.registerLayerDefinition(WingmanEntityModel.LAYER_LOCATION, WingmanEntityModel::createBodyLayer);
        event.registerLayerDefinition(DroneEntityModel.LAYER_LOCATION, DroneEntityModel::createBodyLayer);
        event.registerLayerDefinition(AssaultDroneEntityModel.LAYER_LOCATION, AssaultDroneEntityModel::createBodyLayer);
        event.registerLayerDefinition(DefenseDroneEntityModel.LAYER_LOCATION, DefenseDroneEntityModel::createBodyLayer);
        event.registerLayerDefinition(ArmorFragmentEntityModel.LAYER_LOCATION, ArmorFragmentEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretEntityModel.LAYER_LOCATION, TurretEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretMaxEntityModel.LAYER_LOCATION, TurretMaxEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretPointDefenseEntityModel.LAYER_LOCATION, TurretPointDefenseEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretWarMachineEntityModel.LAYER_LOCATION, TurretWarMachineEntityModel::createBodyLayer);
        event.registerLayerDefinition(DroneBeamEntityModel.LAYER_LOCATION, DroneBeamEntityModel::createBodyLayer);
        event.registerLayerDefinition(SwarmEntityModel.LAYER_LOCATION, SwarmEntityModel::createBodyLayer);
    }

    @SubscribeEvent
    public static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        LightPointCoreBlockModel.registerModels(event);
    }
}
