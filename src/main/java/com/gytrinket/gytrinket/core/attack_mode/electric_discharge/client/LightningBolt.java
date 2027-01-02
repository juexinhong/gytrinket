package com.gytrinket.gytrinket.core.attack_mode.electric_discharge.client;

import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.LightningRenderData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** 客户端每条闪电只计算一次的宽度和整条分形路径的保守边界。 */
final class LightningBolt {
    final LightningRenderData data;
    final float lengthScale, minRadius, maxRadius;
    private final AABB bounds;

    LightningBolt(LightningRenderData data) {
        this.data = data;
        lengthScale = (float) Math.pow(Math.max(data.getMainReach(), 2.0) / 6.0, 0.34);
        float override = data.getMaxWidthOverride();
        maxRadius = override > 0 ? override : 0.038f * lengthScale;
        minRadius = override > 0 ? maxRadius * 0.08f : 0.0040f * lengthScale;

        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (var stroke : data.getStrokes()) {
            Vec3 a = stroke.start(), b = stroke.end();
            minX = Math.min(minX, Math.min(a.x, b.x));
            minY = Math.min(minY, Math.min(a.y, b.y));
            minZ = Math.min(minZ, Math.min(a.z, b.z));
            maxX = Math.max(maxX, Math.max(a.x, b.x));
            maxY = Math.max(maxY, Math.max(a.y, b.y));
            maxZ = Math.max(maxZ, Math.max(a.z, b.z));
        }
        // 回击最大宽度 1.22 倍，起点火花最大 1.45 倍、辉光最大 0.96。
        // 两端沿三条正交轴的扩张投影至多为单轴的 sqrt(3) 倍，取 2 并给火花和舍入留余量。
        double margin = 2.0 * (boxRadius(1.45f * maxRadius, 0.96f, Float.POSITIVE_INFINITY) + 0.05);
        bounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(margin);
    }

    static float boxRadius(float maxRad, float glowRange, float length) {
        float cracklePad = Math.min(length * 0.05f, Math.max(maxRad * 1.6f, 0.09f));
        return maxRad + glowRange * 1.10f + cracklePad + 0.04f;
    }

    boolean visible(Matrix4f clip, Vec3 camera) {
        // 顶点先减相机世界坐标再转 float。边界和顶点必须遵循相同的次序。
        return clip.testAab((float) (bounds.minX - camera.x), (float) (bounds.minY - camera.y),
                (float) (bounds.minZ - camera.z), (float) (bounds.maxX - camera.x),
                (float) (bounds.maxY - camera.y), (float) (bounds.maxZ - camera.z));
    }
}
