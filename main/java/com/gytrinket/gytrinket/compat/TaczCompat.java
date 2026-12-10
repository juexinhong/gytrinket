package com.gytrinket.gytrinket.compat;

import com.gytrinket.gytrinket.core.attack_mode.burst_fire.ProjectileBurstManager;
import com.gytrinket.gytrinket.core.projectile.ProjectileSnapshot;
import com.gytrinket.gytrinket.gytrinket;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

/** TaCZ 的可选联动入口，只有模组加载后才触及其类型。 */
public final class TaczCompat {
    private TaczCompat() {}

    public static void init() {
        if (isTaczLoaded()) {
            Integration.registerListeners();
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, net.neoforged.neoforge.event.entity.EntityJoinLevelEvent.class, TaczCombat.Guns::onBulletSpawn);
        }
    }

    @Nullable
    public static Double getGunFireRate(LivingEntity shooter, ItemStack gunStack) {
        return isTaczLoaded() ? Integration.getGunFireRate(shooter, gunStack) : null;
    }

    public static boolean isTaczBullet(Projectile projectile) {
        return isTaczLoaded() && Integration.isBullet(projectile);
    }

    @Nullable
    public static Projectile copyReflectedBullet(Projectile original, Level level, Vec3 origin) {
        try {
            Projectile reflected = ProjectileSnapshot.capture(original).restore(level);
            if (reflected != null) {
                Integration.resetBulletOrigin(reflected, origin);
            }
            return reflected;
        } catch (RuntimeException | LinkageError failure) {
            gytrinket.LOGGER.warn("[tacz] 反射护盾克隆子弹失败，已跳过本次反弹", failure);
            return null;
        }
    }

    public static boolean isTaczLoaded() {
        return ModList.get().isLoaded("tacz");
    }

    private static final class Integration {
        private static final AtomicBoolean FIRE_RATE_FAILURE_LOGGED = new AtomicBoolean();
        private static final Field BULLET_START_POS = findBulletStartPos();

        private static void registerListeners() {
            NeoForge.EVENT_BUS.addListener(GunShootEvent.class, event -> {
                if (shouldBlockGunAction(event.getShooter(), event.getGunItemStack())) {
                    event.setCanceled(true);
                }
            });
            NeoForge.EVENT_BUS.addListener(GunFireEvent.class, event -> {
                if (shouldBlockGunAction(event.getShooter(), event.getGunItemStack())) {
                    event.setCanceled(true);
                } else {
                    TaczCombat.Guns.beginShot(event.getShooter(), event.getGunItemStack());
                }
            });
        }

        private static boolean shouldBlockGunAction(LivingEntity shooter, ItemStack gunStack) {
            if (!(shooter instanceof Player player)) {
                return false;
            }
            if (player.level().isClientSide()) {
                return player.getCooldowns().isOnCooldown(gunStack.getItem());
            }
            return player instanceof ServerPlayer && ProjectileBurstManager.isInProjectileBurstCooldown(player);
        }

        @Nullable
        private static Double getGunFireRate(LivingEntity shooter, ItemStack gunStack) {
            try {
                IGun gun = IGun.getIGunOrNull(gunStack);
                if (gun == null) {
                    return null;
                }
                ResourceLocation gunId = gun.getGunId(gunStack);
                if (gunId == null) {
                    return null;
                }
                FireMode fireMode = gun.getFireMode(gunStack);
                return TimelessAPI.getCommonGunIndex(gunId)
                        .map(index -> getShootInterval(index.getGunData(), shooter, fireMode, gunStack))
                        .filter(interval -> interval > 0)
                        .map(interval -> 1000.0 / interval)
                        .orElse(null);
            } catch (RuntimeException | LinkageError failure) {
                if (FIRE_RATE_FAILURE_LOGGED.compareAndSet(false, true)) {
                    gytrinket.LOGGER.warn("[tacz] 读取枪械射速失败，点射冷却回退默认攻速", failure);
                }
                return null;
            }
        }

        private static long getShootInterval(GunData data, LivingEntity shooter, FireMode fireMode, ItemStack gunStack) {
            try {
                // TaCZ 在开火间隔中计算配件和枪管热量的射速修正。
                long interval = data.getShootInterval(shooter, fireMode, gunStack);
                if (interval > 0) {
                    return interval;
                }
            } catch (RuntimeException | LinkageError ignored) {
                // 无法读取实际间隔时按当前射击模式的基础 RPM 计算。
            }
            int rpm = data.getRoundsPerMinute(fireMode);
            return rpm > 0 ? 60_000L / rpm : -1;
        }

        private static boolean isBullet(Projectile projectile) {
            return projectile instanceof EntityKineticBullet;
        }

        @Nullable
        private static Field findBulletStartPos() {
            try {
                Field field = EntityKineticBullet.class.getDeclaredField("startPos");
                if (field.trySetAccessible()) {
                    return field;
                }
            } catch (NoSuchFieldException | SecurityException failure) {
                gytrinket.LOGGER.warn("[tacz] 无法读取动能子弹的距离衰减起点", failure);
            }
            return null;
        }

        private static void resetBulletOrigin(Projectile bullet, Vec3 origin) {
            if (BULLET_START_POS != null) {
                try {
                    BULLET_START_POS.set(bullet, origin);
                } catch (IllegalAccessException failure) {
                    gytrinket.LOGGER.warn("[tacz] 无法重设反弹子弹的距离衰减起点", failure);
                }
            }
        }
    }
}
