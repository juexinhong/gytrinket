package com.gytrinket.observer.damage;

import com.gytrinket.observer.ObserverMod;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * 逐监听器归因的接线器。
 * <p>
 * 为什么不在事件总线上打 mixin：{@code net.neoforged.bus.EventBus} 是带 {@code module-info}
 * 的库模块，在 mixin 配置生效之前就已经被 FML 加载了，mixin 打不上去（实测 debug.log 里
 * 没有 “Mixing EventBusMixin … into …”）。所以这里用反射直接在总线的监听器列表里“插桩”。
 * <p>
 * 对每个关心的伤害事件、每个优先级，把
 * <pre>[L0, L1, L2]  →  [C0, L0, C1, L1, C2, L2, C3]</pre>
 * 每个 {@link ProbeCheckpoint} 在真正的监听器前面跑一次并取一次数值快照，
 * 于是前后两个快照的差就是“上一个监听器改了多少”，归因对象也正是那个监听器。
 * <p>
 * 只改内部 {@code priorities} 列表的内容/顺序，不改总线对外行为：监听器还是原对象、
 * 还是原来的顺序、取消语义也不变（检查点不是 {@code IWrapperListener}，不会被 unwrap）。
 * 每次重包都是“先剥掉旧检查点再包”，因此后注册的监听器也能被归因。
 */
public final class BusPatcher {

    /** 关心的伤害链相关事件。 */
    private static final List<Class<? extends Event>> TRACKED = List.of(
            LivingIncomingDamageEvent.class,
            LivingDamageEvent.Pre.class,
            LivingShieldBlockEvent.class,
            EntityInvulnerabilityCheckEvent.class,
            LivingHealEvent.class,
            LivingDeathEvent.class);

    private static volatile boolean installed;
    private static volatile int checkpoints;
    private static volatile int eventTypes;
    private static volatile String reason = "未尝试";

    private BusPatcher() {
    }

    public static boolean installed() {
        return installed;
    }

    public static String status() {
        if (installed) {
            return "已接线（" + eventTypes + " 个事件类型 / " + checkpoints + " 个监听器被包住）";
        }
        return "未接线：" + reason;
    }

    /** 幂等；服务端启动完成后调用一次即可。 */
    public static synchronized void install() {
        if (installed) {
            return;
        }
        try {
            install0();
        } catch (Throwable throwable) {
            reason = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
            ObserverMod.LOGGER.warn("[damage] per-listener attribution install failed", throwable);
        }
    }

    /** 周期性重包一遍，兜住“运行期才注册监听器”的模组。 */
    public static synchronized void revalidate() {
        if (!installed) {
            install();
            return;
        }
        try {
            install0();
        } catch (Throwable throwable) {
            reason = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
        }
    }

    public static synchronized void retry() {
        if (!installed) {
            install();
        }
    }

    private static void install0() throws Exception {
        Map<?, ?> map = readMap();
        if (map == null) {
            reason = "拿不到 listenerLists 的读视图";
            return;
        }
        int foundEvents = 0;
        int foundCheckpoints = 0;
        for (Class<? extends Event> eventType : TRACKED) {
            Object listenerList = map.get(eventType);
            if (listenerList == null) {
                continue;
            }
            foundEvents++;
            foundCheckpoints += instrument(listenerList);
        }
        boolean wasInstalled = installed;
        int previousEvents = eventTypes;
        int previousCheckpoints = checkpoints;
        eventTypes = foundEvents;
        checkpoints = foundCheckpoints;
        installed = foundCheckpoints > 0;
        reason = installed ? "" : "伤害事件的监听器列表为空";
        if (installed && (!wasInstalled || previousEvents != foundEvents
                || previousCheckpoints != foundCheckpoints)) {
            ObserverMod.LOGGER.info("[damage] per-listener attribution {}", status());
        }
    }

    /** 检查每个检查点指向的实际监听器及末尾哨兵，避免未变更时重建事件总线缓存。 */
    private static boolean isInstrumented(List<EventListener> listeners) {
        int last = listeners.size() - 1;
        if (last < 2 || (last & 1) != 0) return false;
        for (int i = 0; i < last; i += 2) {
            EventListener listener = listeners.get(i + 1);
            if (listener instanceof ProbeCheckpoint || !(listeners.get(i) instanceof ProbeCheckpoint probe)
                    || !probe.precedes(listener)) return false;
        }
        return listeners.get(last) instanceof ProbeCheckpoint end && end.precedes(null);
    }

    /** 沿父链插桩（父链上的监听器会在子类事件派发时一起跑）。 */
    private static int instrument(Object listenerList) throws Exception {
        int count = 0;
        Object current = listenerList;
        int guard = 0;
        while (current != null && guard++ < 16) {
            Class<?> type = current.getClass();
            Field prioritiesField = type.getDeclaredField("priorities");
            prioritiesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            ArrayList<ArrayList<EventListener>> priorities =
                    (ArrayList<ArrayList<EventListener>>) prioritiesField.get(current);
            Field writeLockField = type.getDeclaredField("writeLock");
            writeLockField.setAccessible(true);
            Semaphore writeLock = (Semaphore) writeLockField.get(current);
            Field rebuildField = type.getDeclaredField("rebuild");
            rebuildField.setAccessible(true);
            Field parentField = type.getDeclaredField("parent");
            parentField.setAccessible(true);

            boolean changed = false;
            writeLock.acquireUninterruptibly();
            try {
                for (int ordinal = 0; ordinal < priorities.size(); ordinal++) {
                    ArrayList<EventListener> original = priorities.get(ordinal);
                    if (original == null || original.isEmpty()) {
                        continue;
                    }
                    if (isInstrumented(original)) {
                        count += original.size() / 2;
                        continue;
                    }
                    // 监听器发生增删或重排后再重新包装
                    ArrayList<EventListener> real = new ArrayList<>(original.size());
                    for (EventListener listener : original) {
                        if (!(listener instanceof ProbeCheckpoint)) {
                            real.add(listener);
                        }
                    }
                    if (real.isEmpty()) {
                        priorities.set(ordinal, real);
                        changed = true;
                        continue;
                    }
                    ArrayList<EventListener> patched = new ArrayList<>(real.size() * 2 + 1);
                    for (EventListener listener : real) {
                        patched.add(new ProbeCheckpoint(listener));
                        patched.add(listener);
                    }
                    patched.add(new ProbeCheckpoint(null));
                    priorities.set(ordinal, patched);
                    changed = true;
                    count += real.size();
                }
            } finally {
                writeLock.release();
            }
            if (changed) {
                rebuildField.setBoolean(current, true);
            }
            current = parentField.get(current);
        }
        return count;
    }

    /** {@code /dmgchain listeners}：列出每个伤害事件、每个优先级上的监听器与归属模组。 */
    public static List<String> listenerReport() {
        List<String> out = new ArrayList<>();
        try {
            Map<?, ?> map = readMap();
            if (map == null) {
                out.add("拿不到事件总线的监听器表");
                return out;
            }
            for (Class<? extends Event> eventType : TRACKED) {
                Object listenerList = map.get(eventType);
                if (listenerList == null) {
                    out.add(eventType.getSimpleName() + "：没有任何监听器");
                    continue;
                }
                out.add(eventType.getSimpleName() + "：");
                Object current = listenerList;
                int guard = 0;
                while (current != null && guard++ < 16) {
                    Class<?> type = current.getClass();
                    Field prioritiesField = type.getDeclaredField("priorities");
                    prioritiesField.setAccessible(true);
                    @SuppressWarnings("unchecked")
                    ArrayList<ArrayList<EventListener>> priorities =
                            (ArrayList<ArrayList<EventListener>>) prioritiesField.get(current);
                    Field parentField = type.getDeclaredField("parent");
                    parentField.setAccessible(true);
                    String where = current == listenerList ? "" : "（父类事件）";
                    for (int ordinal = 0; ordinal < priorities.size(); ordinal++) {
                        ArrayList<EventListener> listeners = priorities.get(ordinal);
                        if (listeners == null || listeners.isEmpty()) {
                            continue;
                        }
                        int real = 0;
                        StringBuilder line = new StringBuilder();
                        for (EventListener listener : listeners) {
                            if (listener instanceof ProbeCheckpoint) {
                                continue;
                            }
                            real++;
                            if (line.length() > 0) {
                                line.append(" | ");
                            }
                            line.append('[').append(ModNames.ofListener(listener)).append(']')
                                    .append(ModNames.listenerDetail(listener));
                        }
                        if (real > 0) {
                            out.add("  " + EventPriority.values()[ordinal].name() + where
                                    + "（" + real + "）：" + line);
                        }
                    }
                    current = parentField.get(current);
                }
            }
        } catch (Throwable throwable) {
            out.add("读取失败：" + throwable);
        }
        return out;
    }

    private static Map<?, ?> readMap() throws Exception {
        Class<?> busClass = Class.forName("net.neoforged.bus.EventBus");
        Object bus = NeoForge.EVENT_BUS;
        Field listenerListsField = busClass.getDeclaredField("listenerLists");
        listenerListsField.setAccessible(true);
        Object lockHelper = listenerListsField.get(bus);
        Method getReadMap = lockHelper.getClass().getDeclaredMethod("getReadMap");
        getReadMap.setAccessible(true);
        Object raw = getReadMap.invoke(lockHelper);
        return raw instanceof Map<?, ?> map ? map : null;
    }
}
