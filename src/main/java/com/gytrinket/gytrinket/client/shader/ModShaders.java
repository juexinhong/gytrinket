package com.gytrinket.gytrinket.client.shader;

import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

public class ModShaders {
    public static final ResourceLocation ENERGY_WAVE_SHADER = ResourceLocation.fromNamespaceAndPath("gytrinket", "shaders/core/energy_wave");
    public static final ResourceLocation VOLMETRIC_RENDER_SHADER = ResourceLocation.fromNamespaceAndPath("gytrinket", "shaders/core/volumetric_render");
    public static final ResourceLocation GHOST_FUSELAGE_SHADER = ResourceLocation.fromNamespaceAndPath("gytrinket", "shaders/core/ghost_fuselage");
    public static final ResourceLocation SWARM_SHADER = ResourceLocation.fromNamespaceAndPath("gytrinket", "shaders/core/swarm");

    // ===== ShaderInstance 对象缓存（运行时填充） =====
    private static ShaderInstance shieldGlassShader;
    /** 旧版「贴图转立体」专用着色器（历史 glass） */
    private static ShaderInstance shieldGlassLegacyShader;
    private static ShaderInstance energyWaveVolShader;
    private static ShaderInstance reflectShieldVolShader;
    private static ShaderInstance explosionVolShader;
    private static ShaderInstance droneBeamVolShader;
    private static ShaderInstance bulletTrailShader;
    private static ShaderInstance lightningVolShader;
    private static ShaderInstance lightningCompositeShader;
    private static ShaderInstance islandSkyShader;
    private static ShaderInstance islandLightShader;
    private static ShaderInstance islandThreadShader;
    private static ShaderInstance shieldFieldShader;
    private static ShaderInstance shieldHeatShader;
    private static ShaderInstance glaucusMaelstromVolShader;
    private static ShaderInstance glaucusProjectileVolShader;
    private static ShaderInstance glaucusAuraVolShader;
    private static ShaderInstance glaucusBeaconBeamShader;
    private static ShaderInstance glaucusMetallicShader;
    private static ShaderInstance glaucusEmissiveShader;

    public static void setShieldFieldShader(ShaderInstance shader) {
        shieldFieldShader = shader;
    }

    public static ShaderInstance getShieldFieldShader() {
        return shieldFieldShader;
    }

    public static void setShieldHeatShader(ShaderInstance shader) {
        shieldHeatShader = shader;
    }

    public static ShaderInstance getShieldHeatShader() {
        return shieldHeatShader;
    }

    private static boolean initialized = false;

    public static void init() {
        if (initialized) return;
        initialized = true;
    }

    public static ResourceLocation getEnergyWaveShader() {
        return ENERGY_WAVE_SHADER;
    }

    public static ResourceLocation getVolumetricRenderShader() {
        return VOLMETRIC_RENDER_SHADER;
    }

    public static ResourceLocation getGhostFuselageShader() {
        return GHOST_FUSELAGE_SHADER;
    }

    public static ResourceLocation getSwarmShader() {
        return SWARM_SHADER;
    }

    // ===== ShieldGlass 着色器（护盾粒子体积渲染） =====

    public static void setShieldGlassShader(ShaderInstance shader) {
        shieldGlassShader = shader;
    }

    @Nullable
    public static ShaderInstance getShieldGlassShader() {
        return shieldGlassShader;
    }

    public static void setShieldGlassLegacyShader(ShaderInstance shader) {
        shieldGlassLegacyShader = shader;
    }

    @Nullable
    public static ShaderInstance getShieldGlassLegacyShader() {
        return shieldGlassLegacyShader;
    }

    // ===== EnergyWave 体积着色器（能量波 raymarching） =====

    public static void setEnergyWaveVolShader(ShaderInstance shader) {
        energyWaveVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getEnergyWaveVolShader() {
        return energyWaveVolShader;
    }

    // ===== ReflectShield 体积着色器（反射护盾模块 3D raymarching） =====

    public static void setReflectShieldVolShader(ShaderInstance shader) {
        reflectShieldVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getReflectShieldVolShader() {
        return reflectShieldVolShader;
    }

    // ===== ExplosionVol 着色器（模拟爆炸新星漂移风 3D 体积渲染） =====

    public static void setExplosionVolShader(ShaderInstance shader) {
        explosionVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getExplosionVolShader() {
        return explosionVolShader;
    }

    // ===== DroneBeam 体积着色器（无人机光束炮 3D 解析体积渲染） =====

    public static void setDroneBeamVolShader(ShaderInstance shader) {
        droneBeamVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getDroneBeamVolShader() {
        return droneBeamVolShader;
    }

    // ===== BulletTrail 着色器（无人机子弹 / 爆破弹全视角光带） =====

    public static void setBulletTrailShader(ShaderInstance shader) {
        bulletTrailShader = shader;
    }

    @Nullable
    public static ShaderInstance getBulletTrailShader() {
        return bulletTrailShader;
    }

    // ===== LightningVol 着色器（闪电无重叠场累积 + 屏幕合成） =====

    public static void setLightningVolShader(ShaderInstance shader) {
        lightningVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getLightningVolShader() {
        return lightningVolShader;
    }

    public static void setLightningCompositeShader(ShaderInstance shader) {
        lightningCompositeShader = shader;
    }

    @Nullable
    public static ShaderInstance getLightningCompositeShader() {
        return lightningCompositeShader;
    }

    // ===== IslandSky 着色器（孤岛星场、晨光和悬街光丝） =====

    public static void setIslandSkyShader(ShaderInstance shader) {
        islandSkyShader = shader;
    }

    @Nullable
    public static ShaderInstance getIslandSkyShader() {
        return islandSkyShader;
    }

    public static void setIslandLightShader(ShaderInstance shader) {
        islandLightShader = shader;
    }

    @Nullable
    public static ShaderInstance getIslandLightShader() {
        return islandLightShader;
    }

    public static void setIslandThreadShader(ShaderInstance shader) {
        islandThreadShader = shader;
    }

    @Nullable
    public static ShaderInstance getIslandThreadShader() {
        return islandThreadShader;
    }

    // ===== Glaucus 蓝龙体积着色器（追踪漩涡 + 弹射物与蓄力球） =====

    public static void setGlaucusMaelstromVolShader(ShaderInstance shader) {
        glaucusMaelstromVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getGlaucusMaelstromVolShader() {
        return glaucusMaelstromVolShader;
    }

    public static void setGlaucusProjectileVolShader(ShaderInstance shader) {
        glaucusProjectileVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getGlaucusProjectileVolShader() {
        return glaucusProjectileVolShader;
    }

    public static void setGlaucusAuraVolShader(ShaderInstance shader) {
        glaucusAuraVolShader = shader;
    }

    @Nullable
    public static ShaderInstance getGlaucusAuraVolShader() {
        return glaucusAuraVolShader;
    }

    public static void setGlaucusBeaconBeamShader(ShaderInstance shader) {
        glaucusBeaconBeamShader = shader;
    }

    @Nullable
    public static ShaderInstance getGlaucusBeaconBeamShader() {
        return glaucusBeaconBeamShader;
    }

    public static void setGlaucusMetallicShader(ShaderInstance shader) {
        glaucusMetallicShader = shader;
    }

    @Nullable
    public static ShaderInstance getGlaucusMetallicShader() {
        return glaucusMetallicShader;
    }

    public static void setGlaucusEmissiveShader(ShaderInstance shader) {
        glaucusEmissiveShader = shader;
    }

    @Nullable
    public static ShaderInstance getGlaucusEmissiveShader() {
        return glaucusEmissiveShader;
    }
}
