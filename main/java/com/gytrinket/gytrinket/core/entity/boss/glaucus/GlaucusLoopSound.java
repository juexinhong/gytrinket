package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.sound.ModSounds;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.IdentityHashMap;
import java.util.Map;

/** 每个蓝龙漩涡只跟踪一个单声道声源，使用已有的位置、半径同步数据。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class GlaucusLoopSound extends AbstractTickableSoundInstance {
    private static final Map<Entity, GlaucusLoopSound> TRACKED = new IdentityHashMap<>();
    private final Entity entity;

    private GlaucusLoopSound(Entity entity, SoundEvent event) {
        super(event, SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
        this.entity = entity;
        this.looping = true;
        this.volume = 0.0F;
        tick();
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide && entity instanceof GlaucusMaelstromEntity) {
            TRACKED.putIfAbsent(entity, null);
        }
    }

    private static boolean isSilent(Entity entity) {
        if (entity instanceof GlaucusMaelstromEntity orb) {
            Entity owner = orb.getOwner();
            if (owner != null && owner.isSilent()) {
                return true;
            }
        }
        return entity.isSilent();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (TRACKED.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        SoundManager sounds = mc.getSoundManager();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        boolean muted = mc.options.getSoundSourceVolume(SoundSource.HOSTILE) == 0.0F
                || mc.options.getSoundSourceVolume(SoundSource.MASTER) == 0.0F;
        var it = TRACKED.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            Entity entity = entry.getKey();
            GlaucusLoopSound sound = entry.getValue();
            if (entity.getLevel() != mc.level || !entity.isAlive()) {
                if (sound != null) {
                    sound.stop();
                }
                it.remove();
                continue;
            }
            SoundEvent loop = ModSounds.GLAUCUS_MAELSTROM_LOOP.get();
            float range = loop.getRange(1.0F);
            if (muted || isSilent(entity) || entity.distanceToSqr(camera) > range * range) {
                if (sound != null) {
                    sound.stop();
                    entry.setValue(null);
                }
            } else if (!mc.isPaused() && (sound == null || entity.tickCount % 10 == 0 && !sounds.isActive(sound))) {
                // 中途进入听距、取消静音或重载资源时，从当前蓄力进度恢复。
                sound = new GlaucusLoopSound(entity, loop);
                entry.setValue(sound);
                sounds.play(sound);
            }
        }
    }

    @Override
    public void tick() {
        if (!entity.isAlive() || entity.getLevel() != Minecraft.getInstance().level) {
            stop();
            return;
        }
        if (!(entity instanceof GlaucusMaelstromEntity orb)) {
            stop();
            return;
        }
        Vec3 pos = orb.getRenderCenter(1.0F);
        float scale = Mth.clamp(orb.getRadius() / GlaucusMaelstromEntity.MAX_RADIUS, 0.0F, 1.0F);
        float targetVolume;
        float targetPitch;
        if (orb.isReleased()) {
            targetVolume = 0.32F * scale;
            targetPitch = 0.72F + 0.26F * scale;
        } else {
            targetVolume = 0.18F + 0.48F * scale;
            targetPitch = 0.70F + 0.92F * scale * scale;
        }
        this.x = pos.x;
        this.y = pos.y;
        this.z = pos.z;
        this.pitch = volume == 0.0F ? targetPitch : Mth.lerp(0.28F, pitch, targetPitch);
        this.volume = Mth.lerp(0.22F, volume, targetVolume);
    }
}
