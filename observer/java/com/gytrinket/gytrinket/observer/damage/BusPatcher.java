package com.gytrinket.gytrinket.observer.damage;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventListenerHelper;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.IEventListener;

/** Uses Forge's dispatcher to observe each listener while preserving invocation order. */
public final class BusPatcher {
    private static final List<Class<? extends Event>> TRACKED = List.of(
            LivingAttackEvent.class, LivingHurtEvent.class, LivingDamageEvent.class,
            ShieldBlockEvent.class, LivingHealEvent.class, LivingDeathEvent.class);

    private BusPatcher() {}

    public static boolean post(IEventBus bus, Event event) {
        DamageProbe.markBusHook();
        if (!(event instanceof net.minecraftforge.event.entity.living.LivingEvent living)
                || !DamageChainRecorder.shouldRecord(living.getEntity())) {
            return bus.post(event);
        }

        EventSnapshots.Snap original = EventSnapshots.snap(event);
        boolean canceled = bus.post(event, (listener, dispatched) -> {
            EventSnapshots.Snap before = EventSnapshots.snap(dispatched);
            listener.invoke(dispatched);
            if (!(listener instanceof EventPriority)) {
                DamageProbe.listenerFinished(dispatched, listener, before);
            }
        });
        DamageProbe.eventFinished(event, original);
        return canceled;
    }

    public static String status() {
        return DamageProbe.busHookActive() ? "已捕获 Forge 伤害事件" : "等待首次 Forge 伤害事件";
    }

    public static List<String> listenerReport() {
        List<String> lines = new ArrayList<>();
        try {
            IEventBus bus = MinecraftForge.EVENT_BUS;
            Field id = bus.getClass().getDeclaredField("busID");
            id.setAccessible(true);
            int busId = id.getInt(bus);
            for (Class<? extends Event> eventType : TRACKED) {
                lines.add(eventType.getSimpleName());
                for (IEventListener listener : EventListenerHelper.getListenerList(eventType).getListeners(busId)) {
                    if (!(listener instanceof EventPriority)) {
                        lines.add("  [" + ModNames.ofListener(listener) + "] " + ModNames.listenerDetail(listener));
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            lines.add("无法读取 Forge 监听器列表：" + exception.getClass().getSimpleName());
        }
        return lines;
    }
}
