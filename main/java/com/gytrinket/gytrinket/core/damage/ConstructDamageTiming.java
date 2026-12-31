package com.gytrinket.gytrinket.core.damage;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.shared.combat.ConstructTickWindow;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** 用上一批已完成的服务端刻估计持续负荷。每刻一次采样，所有维度共用。 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class ConstructDamageTiming {
    private static final ConstructTickWindow WINDOW = new ConstructTickWindow();
    private static long start;
    private static long lastEnd;

    private ConstructDamageTiming() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeTick(ServerTickEvent.Pre event) {
        var rate = event.getServer().tickRateManager();
        if (rate.isFrozen() || rate.tickrate() != 20.0F || rate.isSprinting()
                || !Config.CONSTRUCT_LAG_COMPENSATION.get()) {
            reset();
            return;
        }
        start = System.nanoTime();
        if (start - lastEnd > 1_000_000_000L) WINDOW.reset();
        WINDOW.begin(start);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterTick(ServerTickEvent.Post event) {
        if (start == 0) return;
        lastEnd = System.nanoTime();
        WINDOW.sample(lastEnd - start);
        start = 0;
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        reset();
    }

    private static void reset() {
        WINDOW.reset();
        start = lastEnd = 0;
    }

    public static double burstMultiplier(int periodTicks) {
        return WINDOW.burstMultiplier(periodTicks);
    }

    static double multiplier() {
        return WINDOW.multiplier();
    }
}
