package com.gytrinket.portableturret;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;

/** 区块退为非实体活动状态后，弹体自己的 tick 不再运行。此时从维度末尾清理，避开区块实体遍历。 */
@EventBusSubscriber(modid = PortableTurretMod.MODID)
public final class ProjectileLifecycle {
    private static final Map<ServerLevel, ArrayList<Projectile>> ACTIVE = new IdentityHashMap<>();

    private ProjectileLifecycle() {}

    static void track(ServerLevel level, Projectile projectile) {
        ACTIVE.computeIfAbsent(level, ignored -> new ArrayList<>()).add(projectile);
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ArrayList<Projectile> projectiles = ACTIVE.get(level);
        if (projectiles == null) return;
        for (int i = projectiles.size() - 1; i >= 0; i--) {
            Projectile projectile = projectiles.get(i);
            if (!projectile.isRemoved() && projectile.level() == level) {
                if (!level.isPositionEntityTicking(projectile.blockPosition())) projectile.discard();
                else if (level.getEntity(projectile.getId()) == projectile) continue;
            }
            int last = projectiles.size() - 1;
            if (last != i) projectiles.set(i, projectiles.get(last));
            projectiles.remove(last);
        }
        if (projectiles.isEmpty()) ACTIVE.remove(level);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) ACTIVE.remove(level);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        ACTIVE.clear();
    }
}
