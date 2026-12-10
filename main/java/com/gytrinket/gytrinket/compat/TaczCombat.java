package com.gytrinket.gytrinket.compat;

import com.gytrinket.gytrinket.core.attack_mode.assault.AssaultManager;
import com.gytrinket.gytrinket.core.attack_mode.burst_fire.ProjectileBurstManager;
import com.gytrinket.gytrinket.core.modifier.player.attack.AttackSpeedManager;
import com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager;
import com.gytrinket.gytrinket.gytrinket;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.config.common.GunConfig;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ServerMessageSound;
import com.tacz.guns.resource.modifier.custom.SilenceModifier;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.sound.SoundManager;
import it.unimi.dsi.fastutil.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;

import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/** TaCZ 击发、点射复制与强袭在同一套枪械数据上结算。 */
public final class TaczCombat {
    private static final long TICK_MILLIS = 50L;
    private TaczCombat() {}

    public static boolean isGun(ItemStack stack) {
        return isLoaded() && Guns.isGun(stack);
    }

    @Nullable
    public static Double getGunFireRate(LivingEntity shooter, ItemStack stack) {
        return isLoaded() ? TaczCompat.getGunFireRate(shooter, stack) : null;
    }

    @Nullable
    public static ShotProfile captureCopyProfile(ServerPlayer player, Projectile projectile) {
        return isLoaded() ? Guns.captureCopyProfile(player, projectile) : null;
    }

    public static void applyCopyDamage(ServerPlayer player, Projectile copy, ShotProfile sound) {
        scaleDamage(copy, overflowMultiplier(sound.millisPerRound, assaultMultiplier(player)));
    }

    public static void onCopySpawn(ServerPlayer player, ShotProfile sound) {
        if (isLoaded()) {
            AssaultManager.triggerAssault(player);
            Guns.playCopySound(player, sound);
        }
    }

    private static boolean isLoaded() {
        return ModList.get().isLoaded("tacz");
    }

    public static double assaultMultiplier(LivingEntity shooter) {
        if (!(shooter instanceof Player player)) {
            return 1.0;
        }
        return player.getLevel().isClientSide
                ? AttackSpeedManager.getAssaultMultiplier(player)
                : AssaultManager.getSpeedMultiplier(player);
    }

    public static long scaledInterval(long interval, double multiplier) {
        return multiplier > 1.0 ? Math.max(TICK_MILLIS, (long) (interval / multiplier)) : interval;
    }

    public static float overflowMultiplier(double interval, double multiplier) {
        return interval > 0.0 && multiplier > 1.0
                ? (float) Math.max(1.0, TICK_MILLIS * multiplier / interval) : 1.0F;
    }

    private static void scaleDamage(Projectile projectile, float multiplier) {
        if (multiplier > 1.0F && projectile instanceof DamageAccess damage) {
            damage.gytrinket$scaleGunDamage(multiplier);
        }
    }

    public interface DamageAccess {
        void gytrinket$scaleGunDamage(float multiplier);
    }

    public record ShotProfile(ResourceLocation gunId, ResourceLocation displayId, double millisPerRound,
                            int distance, boolean silenced) {}

    /** 仅由装有 TaCZ 的联动入口和 TaCZ 专用 Mixin 调用。 */
    public static final class Guns {
        // 仅在服务端线程使用。一个击发事件可以产生多颗弹丸。
        private static final Map<ServerPlayer, Shot> SHOTS = new WeakHashMap<>();
        private static boolean shotFailureLogged;

        private Guns() {}

        private static boolean isGun(ItemStack stack) {
            return IGun.getIGunOrNull(stack) != null;
        }

        public static long triggerInterval(LivingEntity shooter, ItemStack stack, FireMode mode, GunData data) {
            if (mode == FireMode.BURST && data.getBurstData() != null) {
                return (long) (data.getBurstData().getMinInterval() * 1000.0);
            }
            Double fireRate = TaczCompat.getGunFireRate(shooter, stack);
            return fireRate == null ? -1L : Math.round(1000.0 / fireRate);
        }

        public static long scaledTriggerInterval(long original, double multiplier, FireMode mode, GunData data) {
            long interval = scaledInterval(original, multiplier);
            if (mode == FireMode.BURST && data.getBurstData() != null) {
                // 连发组之间留出足够时间让前一组的弹丸依次发射。
                interval = Math.max(interval, scaledInterval(data.getBurstShootInterval(), multiplier)
                        * Math.max(0, data.getBurstData().getCount() - 1) + TICK_MILLIS);
            }
            return interval;
        }

        public static void beginShot(LivingEntity shooter, ItemStack stack) {
            if (!(shooter instanceof ServerPlayer player) || !player.isAlive()) {
                return;
            }
            try {
                captureShot(player, stack);
            } catch (RuntimeException | LinkageError failure) {
                SHOTS.remove(player);
                if (!shotFailureLogged) {
                    shotFailureLogged = true;
                    gytrinket.LOGGER.warn("无法读取 TaCZ 击发数据", failure);
                }
            }
        }

        private static void captureShot(ServerPlayer player, ItemStack stack) {
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null) {
                return;
            }
            ResourceLocation id = gun.getGunId(stack);
            var index = id == null ? null : TimelessAPI.getCommonGunIndex(id).orElse(null);
            if (index == null) {
                return;
            }
            GunData data = index.getGunData();
            FireMode mode = gun.getFireMode(stack);
            double interval = triggerInterval(player, stack, mode, data);
            if (mode == FireMode.BURST && data.getBurstData() != null) {
                interval = Math.max(data.getBurstShootInterval(), interval / Math.max(1, data.getBurstData().getCount()));
            }
            ShotProfile sound = captureSound(player, id, gun.getGunDisplayId(stack), interval);
            SHOTS.put(player, new Shot(player.getLevel().getGameTime(), sound,
                    overflowMultiplier(interval, assaultMultiplier(player))));
        }

        /** 点射先抓取未增幅的弹丸快照，随后才结算本次原始击发。 */
        public static void onBulletSpawn(EntityJoinLevelEvent event) {
            if (event.isCanceled() || event.loadedFromDisk() || event.getLevel().isClientSide
                    || !(event.getEntity() instanceof EntityKineticBullet bullet)
                    || !(bullet.getOwner() instanceof ServerPlayer player)
                    || ProjectileBurstManager.isBurstCopy(bullet)
                    || ShieldTypeManager.isReflectedProjectile(bullet)) {
                return;
            }
            Shot shot = findShot(player, bullet);
            if (shot == null) {
                return;
            }
            scaleDamage(bullet, shot.damageMultiplier);
            if (!shot.counted) {
                shot.counted = true;
                AssaultManager.triggerAssault(player);
            }
        }

        @Nullable
        public static ShotProfile captureCopyProfile(ServerPlayer player, Projectile projectile) {
            if (!(projectile instanceof EntityKineticBullet bullet)) {
                return null;
            }
            Shot shot = findShot(player, bullet);
            if (shot != null) {
                return shot.sound;
            }
            return captureSound(player, bullet.getGunId(), bullet.getGunDisplayId(), -1.0);
        }

        private static void playCopySound(ServerPlayer player, ShotProfile sound) {
            float pitch = 0.9F + player.getRandom().nextFloat() * 0.125F;
            String firstPerson = sound.silenced ? SoundManager.SILENCE_SOUND : SoundManager.SHOOT_SOUND;
            String thirdPerson = sound.silenced ? SoundManager.SILENCE_3P_SOUND : SoundManager.SHOOT_3P_SOUND;
            try {
                if (sound.distance > 0) {
                    SoundManager.sendSoundToNearby(player, sound.distance, sound.gunId, sound.displayId, thirdPerson, 0.8F, pitch);
                }
                NetworkHandler.sendToClientPlayer(new ServerMessageSound(player.getId(), sound.gunId, sound.displayId,
                        firstPerson, sound.silenced ? 0.6F : 0.8F, pitch, Math.max(1, sound.distance)), player);
            } catch (RuntimeException | LinkageError failure) {
                gytrinket.LOGGER.debug("无法发送 TaCZ 点射音效", failure);
            }
        }

        private static ShotProfile captureSound(ServerPlayer player, ResourceLocation id, ResourceLocation displayId, double interval) {
            var cache = IGunOperator.fromLivingEntity(player).getCacheProperty();
            if (cache != null) {
                Pair<Integer, Boolean> silence = cache.getCache(SilenceModifier.ID);
                if (silence != null) {
                    return new ShotProfile(id, displayId, interval, silence.left(), silence.right());
                }
            }
            return new ShotProfile(id, displayId, interval, GunConfig.DEFAULT_GUN_FIRE_SOUND_DISTANCE.get(), false);
        }

        @Nullable
        private static Shot findShot(ServerPlayer player, EntityKineticBullet bullet) {
            Shot shot = SHOTS.get(player);
            return shot != null && shot.gameTime == player.getLevel().getGameTime()
                    && shot.sound.gunId.equals(bullet.getGunId()) ? shot : null;
        }

        private static final class Shot {
            final long gameTime;
            final ShotProfile sound;
            final float damageMultiplier;
            boolean counted;

            Shot(long gameTime, ShotProfile sound, float damageMultiplier) {
                this.gameTime = gameTime;
                this.sound = sound;
                this.damageMultiplier = damageMultiplier;
            }
        }
    }
}
