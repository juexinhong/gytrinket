package com.gytrinket.gytrinket.core;

import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.engine.perf.TickProfiler;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.CommanderManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanManager;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmManager;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.util.thread.EffectiveSide;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.*;
import java.util.function.Consumer;

public class TickScheduler {
    private static final Map<String, ScheduledTask> TASKS = new HashMap<>();
    private static long currentTick = 0;
    private static volatile ScheduledTask[] snapshot = new ScheduledTask[0];

    private static class ScheduledTask {
        final int intervalTicks;
        final Consumer<Long> action;
        long lastRunTick = -1;

        ScheduledTask(int intervalTicks, Consumer<Long> action) {
            this.intervalTicks = intervalTicks;
            this.action = action;
        }

        boolean shouldRun(long tick) {
            return lastRunTick < 0 || tick - lastRunTick >= intervalTicks;
        }

        void run(long tick) {
            lastRunTick = tick;
            action.accept(tick);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            TickProfiler.begin("server_tick");
            return;
        }
        TickProfiler.end("server_tick");
        if (event.phase == TickEvent.Phase.END) {
            currentTick++;

            // 本刻遍历固定快照，回调注册的任务在下一刻开始执行。
            for (ScheduledTask task : snapshot) {
                if (task.shouldRun(currentTick)) {
                    task.run(currentTick);
                }
            }
            
            // 处理无人机构建逻辑
            if (EffectiveSide.get() == LogicalSide.SERVER) {
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                if (server != null) {
                    for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                        // 1. 更新构造体构建进度
                        ConstructManager.getInstance().tick(player);

                        // 2. 驱动无人机实例构建循环（每实例物品独立构建，参数为物品级）
                        DroneManager.getInstance().tickBuilds(player);

                        // 3. 驱动僚机实例构建循环（每实例物品独立构建，参数为物品级）
                        WingmanManager.getInstance().tickBuilds(player);

                        // 4. 驱动蜂群实例构建循环（每实例物品独立构建，参数为物品级）
                        SwarmManager.getInstance().tickBuilds(player);

                        // 5. 驱动炮台实例构建循环（每实例物品独立构建，参数为物品级）
                        TurretManager.getInstance().tickBuilds(player);

                        // 6. 指挥官任命逻辑
                        CommanderManager.getInstance().tick(player);
                    }
                }
            }

            // 重置列队阵列的攻击传递状态
            com.gytrinket.gytrinket.core.entity.construct.drone.DroneBeamManager.tick();
            ConstructGroupCache.getInstance().endAttackTick();
        }
    }

    public static void register(String name, int intervalTicks, Runnable task) {
        register(name, intervalTicks, tick -> task.run());
    }

    public static synchronized void register(String name, int intervalTicks, Consumer<Long> task) {
        TASKS.put(name, new ScheduledTask(intervalTicks, task));
        snapshot = TASKS.values().toArray(ScheduledTask[]::new);
    }

    public static synchronized void unregister(String name) {
        if (TASKS.remove(name) != null) snapshot = TASKS.values().toArray(ScheduledTask[]::new);
    }

    public static synchronized void clear() {
        TASKS.clear();
        snapshot = new ScheduledTask[0];
    }

    public static long getCurrentTick() {
        return currentTick;
    }
}