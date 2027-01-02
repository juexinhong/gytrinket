package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.client.screen.SuperModuleColors;
import com.gytrinket.gytrinket.blocks.ModBlockEntities;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.client.LightningRenderManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager;
import com.gytrinket.gytrinket.client.effect.dronebeam.DroneBeamVisualManager;
import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager;
import com.gytrinket.gytrinket.client.effect.particle.ShieldParticleRenderEvent;
import com.gytrinket.gytrinket.client.effect.particle.ShieldParticleTickEvent;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossBarHudEvent;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossRenderer;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusFinEntityModel;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusFingerEntityModel;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusHeadEntityModel;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusMaelstromRenderer;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusProjectileRenderer;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusSegmentEntityModel;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusVenomSpitRenderer;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusVfxVolumetricRenderer;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.drone.ArmorFragmentEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.drone.AssaultDroneEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.drone.DefenseDroneEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneRenderer;
import com.gytrinket.gytrinket.core.entity.meteor.MeteorEntities;
import com.gytrinket.gytrinket.core.entity.meteor.client.MeteorRenderer;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBulletRenderer;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.ArmorShardRenderer;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanRenderer;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectileRenderer;
import com.gytrinket.gytrinket.core.entity.construct.wingman.InterceptorConfigContainer;
import com.gytrinket.gytrinket.client.screen.InterceptorConfigContainerScreen;
import com.gytrinket.gytrinket.client.model.LightPointCoreBlockModel;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmRenderer;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMaxEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMissileRenderer;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretPointDefenseEntityModel;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretRenderer;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretWarMachineEntityModel;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.key.KeyInputHandler;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneInputHandler;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructBuffers;
import com.gytrinket.shared.client.ConstructDetail;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端初始化类
 * 负责注册客户端相关的渲染器
 */
@EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID, value = Dist.CLIENT)
public class ModClient {
    /**
     * 客户端设置事件
     */
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Pre frame) -> {
            ConstructDetail.beginFrame();
            SuperModuleColors.beginFrame();
        });
        NeoForge.EVENT_BUS.addListener(LightningRenderManager::onRenderLevelLast);
        NeoForge.EVENT_BUS.addListener(EnergyWaveVisualManager::onRenderLevelLast);
        NeoForge.EVENT_BUS.addListener(ReflectShieldVisualManager::onRenderLevelLast);
        NeoForge.EVENT_BUS.addListener(DroneBeamVisualManager::onRenderLevelLast);
        NeoForge.EVENT_BUS.addListener(DroneBulletTrailManager::onRenderLevelLast);
        NeoForge.EVENT_BUS.addListener(GlaucusVfxVolumetricRenderer::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(GlaucusVfxVolumetricRenderer::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(GlaucusVfxVolumetricRenderer::onRenderLevelLast);
        NeoForge.EVENT_BUS.addListener(ConstructBuffers::onRenderStage);
        NeoForge.EVENT_BUS.addListener(GlaucusBeaconRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(GlaucusBeaconRenderer::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onCustomizeBossBar);
        NeoForge.EVENT_BUS.addListener(GlaucusBossBarHudEvent::onRenderGuiPost);
        ShieldParticleRenderEvent.init();
        ShieldParticleTickEvent.init();
    }

    /**
     * 注册光点核心物品的自定义渲染器扩展
     * 使 Minecraft 使用 BEWLR 渲染路径，由 LightPointCoreItemRenderer 接管 3D 模型渲染
     */
    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return LightPointCoreItemRenderer.getRenderer();
            }
        }, ModItems.LIGHT_POINT_CORE.get());
    }

    @SubscribeEvent
    public static void onRegisterMenuScreens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
        event.register(InterceptorConfigContainer.TYPE, InterceptorConfigContainerScreen::new);
        event.register(com.gytrinket.gytrinket.menu.LightPointCoreMenu.TYPE, com.gytrinket.gytrinket.client.screen.LightPointCoreScreen::new);
    }

    @SubscribeEvent
    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        KeyInputHandler.onRegisterKeyMappings(event);
        DroneInputHandler.onRegisterKeyMappings(event);
    }

    /**
     * 注册自定义着色器
     * shield_glass: Alpha 混合（玻璃表面）
     * gytrinket_energy_wave_vol: 能量波体积渲染（3D raymarching）
     */
    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) throws java.io.IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "shield_field"),
                DefaultVertexFormat.POSITION_TEX_COLOR), ModShaders::setShieldFieldShader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "shield_heat"),
                DefaultVertexFormat.POSITION_TEX_COLOR), ModShaders::setShieldHeatShader);
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "shield_glass"),
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL
            ),
            ModShaders::setShieldGlassShader
        );
        // 旧版「贴图转立体」：git 历史里的 glass 着色器（贴图 + 顶点色编码法线）
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "shield_glass_legacy"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setShieldGlassLegacyShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_energy_wave_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setEnergyWaveVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_reflect_shield_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setReflectShieldVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_explosion_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setExplosionVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_drone_beam_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setDroneBeamVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_bullet_trail"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setBulletTrailShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_lightning_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setLightningVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_lightning_composite"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setLightningCompositeShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "island_sky"),
                DefaultVertexFormat.POSITION
            ),
            ModShaders::setIslandSkyShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "island_light"),
                DefaultVertexFormat.POSITION
            ),
            ModShaders::setIslandLightShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "island_thread"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setIslandThreadShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_glaucus_maelstrom_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setGlaucusMaelstromVolShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_glaucus_projectile_vol"),
                DefaultVertexFormat.POSITION_TEX
            ),
            ModShaders::setGlaucusProjectileVolShader
        );
        if (GlaucusVfxVolumetricRenderer.ENABLE_BOSS_AURA_VOLUMETRIC) {
            event.registerShader(
                new ShaderInstance(
                    event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_glaucus_aura_vol"),
                    DefaultVertexFormat.POSITION_TEX
                ),
                ModShaders::setGlaucusAuraVolShader
            );
        }
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_beacon_beam"),
                DefaultVertexFormat.POSITION_TEX_COLOR
            ),
            ModShaders::setGlaucusBeaconBeamShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_glaucus_metallic"),
                DefaultVertexFormat.NEW_ENTITY
            ),
            ModShaders::setGlaucusMetallicShader
        );
        event.registerShader(
            new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(com.gytrinket.gytrinket.gytrinket.MODID, "gytrinket_glaucus_emissive"),
                DefaultVertexFormat.NEW_ENTITY
            ),
            ModShaders::setGlaucusEmissiveShader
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
        event.registerEntityRenderer(ModEntities.DRONE_CONSTRUCT.get(), DroneRenderer::new);
        // 注册无人机子弹渲染器
        event.registerEntityRenderer(ModEntities.DRONE_BULLET.get(), DroneBulletRenderer::new);
        event.registerEntityRenderer(ModEntities.ARMOR_SHARD.get(), ArmorShardRenderer::new);
        // 注册僚机渲染器
        event.registerEntityRenderer(ModEntities.WINGMAN_CONSTRUCT.get(), WingmanRenderer::new);
        // 注册爆破弹渲染器
        event.registerEntityRenderer(ModEntities.EXPLOSIVE_PROJECTILE.get(), ExplosiveProjectileRenderer::new);
        // 注册蜂群渲染器
        event.registerEntityRenderer(ModEntities.SWARM_CONSTRUCT.get(), SwarmRenderer::new);
        // 注册炮台渲染器与战争机器导弹渲染器
        event.registerEntityRenderer(ModEntities.TURRET_CONSTRUCT.get(), TurretRenderer::new);
        event.registerEntityRenderer(ModEntities.TURRET_MISSILE.get(), TurretMissileRenderer::new);
        // 注册陨石渲染器（四种变体共用同一个渲染器）
        event.registerEntityRenderer(MeteorEntities.METEOR_SMALL.get(), MeteorRenderer::new);
        event.registerEntityRenderer(MeteorEntities.METEOR_MEDIUM.get(), MeteorRenderer::new);
        event.registerEntityRenderer(MeteorEntities.METEOR_LARGE.get(), MeteorRenderer::new);
        event.registerEntityRenderer(MeteorEntities.METEOR_HUGE.get(), MeteorRenderer::new);
        // 注册蓝龙 Boss 及其弹射物/蛇形火焰/漩涡渲染器
        event.registerEntityRenderer(ModEntities.GLAUCUS.get(), GlaucusBossRenderer::new);
        event.registerEntityRenderer(ModEntities.GLAUCUS_PROJECTILE.get(), GlaucusProjectileRenderer::new);
        event.registerEntityRenderer(ModEntities.GLAUCUS_VENOM_SPIT.get(), GlaucusVenomSpitRenderer::new);
        event.registerEntityRenderer(ModEntities.GLAUCUS_MAELSTROM.get(), GlaucusMaelstromRenderer::new);
    }

    /**
     * 注册模型层定义（LayerDefinitions）
     * 标准 EntityModel 渲染需要在此烘焙模型的 LayerLocation
     */
    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(WingmanEntityModel.LAYER_LOCATION, WingmanEntityModel::createBodyLayer);
        event.registerLayerDefinition(DroneEntityModel.LAYER_LOCATION, DroneEntityModel::createBodyLayer);
        event.registerLayerDefinition(AssaultDroneEntityModel.LAYER_LOCATION, AssaultDroneEntityModel::createBodyLayer);
        event.registerLayerDefinition(DefenseDroneEntityModel.LAYER_LOCATION, DefenseDroneEntityModel::createBodyLayer);
        event.registerLayerDefinition(ArmorFragmentEntityModel.LAYER_LOCATION, ArmorFragmentEntityModel::createBodyLayer);
        event.registerLayerDefinition(SwarmEntityModel.LAYER_LOCATION, SwarmEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretEntityModel.LAYER_LOCATION, TurretEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretPointDefenseEntityModel.LAYER_LOCATION, TurretPointDefenseEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretWarMachineEntityModel.LAYER_LOCATION, TurretWarMachineEntityModel::createBodyLayer);
        event.registerLayerDefinition(TurretMaxEntityModel.LAYER_LOCATION, TurretMaxEntityModel::createBodyLayer);
        event.registerLayerDefinition(GlaucusHeadEntityModel.LAYER_LOCATION, GlaucusHeadEntityModel::createBodyLayer);
        event.registerLayerDefinition(GlaucusSegmentEntityModel.LAYER_LOCATION, GlaucusSegmentEntityModel::createBodyLayer);
        event.registerLayerDefinition(GlaucusFinEntityModel.LAYER_LOCATION, GlaucusFinEntityModel::createBodyLayer);
        event.registerLayerDefinition(GlaucusFingerEntityModel.LAYER_LOCATION, GlaucusFingerEntityModel::createBodyLayer);
    }

    @SubscribeEvent
    public static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        LightPointCoreBlockModel.registerModels(event);
    }
}
