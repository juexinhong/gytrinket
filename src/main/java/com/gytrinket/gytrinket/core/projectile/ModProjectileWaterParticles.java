package com.gytrinket.gytrinket.core.projectile;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;

/**
 * 本模组弹射物的水面粒子抑制判定。
 * <p>
 * 大量子弹/导弹在水中飞行时，原版 {@code ThrowableProjectile} 的水中气泡拖尾和
 * {@code Entity#doWaterSplashEffect} 的入水水花会每刻生成大量粒子，拖慢客户端渲染。
 * 这里按实体类型命名空间统一识别本模组的弹射物（含后续新增实体），
 * 只取消粒子，不影响弹道、水中减速、入水音效与游戏事件。
 */
public final class ModProjectileWaterParticles {
    private ModProjectileWaterParticles() {
    }

    public static boolean isSuppressed(Object candidate) {
        if (!(candidate instanceof Entity entity) || !(entity instanceof Projectile)) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return id != null && com.gytrinket.gytrinket.gytrinket.MODID.equals(id.getNamespace());
    }
}
