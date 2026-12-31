package com.gytrinket.gytrinket.client.world;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;

/**
 * 战场（孤岛）维度的天空与雾。
 * <p>
 * 天空由 {@link IslandSky} 绘制星海、日食和镜海远景。云团全部来自区块内的凝云方块。
 */
public class IslandDimensionEffects extends DimensionSpecialEffects {

    public IslandDimensionEffects() {
        // SkyType.NONE 告诉光影包 / 其它天空渲染器：本维度没有原版样式的天空。
        // 自己的全屏天空由 IslandSky 负责，光影包不得替换它。
        super(Float.NaN, true, SkyType.NONE, false, false);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        // 地形远端使用与暮色衔接的灰蓝紫底色。
        return IslandSky.FOG_COLOR;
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

    @Override
    public boolean isFoggyAt(int x, int z) {
        return false;
    }

    @Override
    public float[] getSunriseColor(float timeOfDay, float partialTicks) {
        // 自绘天空没有原版日月，也不需要原版的橙红日出染色。
        return null;
    }

    /** 这个维度不用原版云层，天空完全交给自绘天球。 */
    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partialTick, PoseStack poseStack,
                                double camX, double camY, double camZ, Matrix4f projectionMatrix) {
        return true;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, PoseStack poseStack,
                             Camera camera, Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
        // 无光影延迟至 AFTER_CUTOUT_BLOCKS，Oculus 延迟至 RenderLevelLastEvent。
        IslandSky.prepare(level, partialTick, camera, isFoggy, projectionMatrix);
        return true;
    }

    /** 本维度不绘制雨雪。 */
    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partialTick,
                                     LightTexture lightTexture, double camX, double camY, double camZ) {
        return true;
    }

    /** 本维度不做客户端降雨 tick。 */
    @Override
    public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
        return true;
    }
}
