package com.gytrinket.gytrinket.client.world;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 战场（孤岛）维度的天空与雾。
 * <p>
 * 天空由 {@link IslandSky} 绘制星海、日食和镜海远景。云团全部来自区块内的凝云方块。
 */
public class IslandDimensionEffects extends DimensionSpecialEffects {

    public IslandDimensionEffects() {
        // SkyType.NONE tells shader packs / other sky renderers that this
        // dimension has no vanilla-style sky to draw.  Our own fullscreen sky
        // is still rendered from DimensionSpecialEffects.renderSky and the
        // deferred pass in IslandSky, so shader packs must not replace it.
        super(Float.NaN, true, SkyType.NONE, false, false);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        // 地形远端使用与暮色衔接的灰蓝紫底色。
        return IslandSky.FOG_COLOR;
    }

    @Override
    public boolean isFoggyAt(int x, int z) {
        return false;
    }

    @Override
    public float[] getSunriseColor(float timeOfDay, float partialTicks) {
        // 自绘天空没有原版日月，也不需要原版的橙红日出染色。
        return null;
    }

    /** 屋外增加冷色天光，室内及灯火附近仍由方块光主导。光照曲线与星空分开设置。 */
    @Override
    public void adjustLightmapColors(ClientLevel level, float partialTicks, float skyDarken,
                                     float blockLightRedFlicker, float skyLight, int pixelX, int pixelY,
                                     Vector3f colors) {
        float exposure = pixelY / 15.0F;
        float fill = exposure * exposure * (1.0F - pixelX / 15.0F);
        colors.add(0.05F * fill, 0.072F * fill, 0.118F * fill);
    }

    /** 这个维度不用原版云层，天空完全交给自绘天球。 */
    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partialTick,
                                com.mojang.blaze3d.vertex.PoseStack poseStack,
                                double camX, double camY, double camZ,
                                Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        return true;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelView,
                             Camera camera, Matrix4f projection, boolean isFoggy, Runnable setupFog) {
        IslandSky.prepare(level, partialTick, camera, isFoggy);
        return true;
    }

    /** No rain or snow rendering in this dimension. */
    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partialTick,
                                     LightTexture lightTexture, double camX, double camY, double camZ) {
        return true;
    }

    /** No client-side rain ticking/particles in this dimension. */
    @Override
    public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
        return true;
    }
}
