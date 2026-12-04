package com.gytrinket.observer.damage;

import com.gytrinket.observer.ObserverMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 伤害链的环形缓存：每个实体只保留最近 {@link #CAPACITY} 条。
 * <p>
 * 记录开关 / 目标过滤 / 详细模式都在这里，{@code /dmgchain status|target|verbose|clear} 改的就是这些。
 */
public final class DamageChainRecorder {

    /** 每个实体保留几条最近伤害链。 */
    public static final int CAPACITY = Math.max(1, Integer.getInteger("observer.damage.chains", 5));
    /** 最多缓存多少个实体（target=all 时防止实体越多内存越大）。 */
    private static final int MAX_ENTITIES = Math.max(8, Integer.getInteger("observer.damage.entities", 256));

    public enum Target {
        /** 只记录玩家（默认）。 */
        PLAYERS,
        /** 记录所有活体（调试生物/自己模组的假人时用）。 */
        LIVING,
        /** 关闭记录。 */
        NONE
    }

    private static final Map<UUID, Deque<DamageChain>> RECENT = new ConcurrentHashMap<>();
    private static final Map<UUID, DamageChain> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_TICK = new ConcurrentHashMap<>();

    private static long nextId = 1L;
    private static volatile Target target = Target.PLAYERS;
    private static volatile boolean verbose;
    private static volatile boolean autoLog = Boolean.getBoolean("observer.damage.autolog");

    private DamageChainRecorder() {
    }

    // ------------------------------------------------------------------ 配置

    public static Target target() {
        return target;
    }

    public static void setTarget(Target value) {
        target = value == null ? Target.PLAYERS : value;
    }

    public static boolean verbose() {
        return verbose;
    }

    public static void setVerbose(boolean value) {
        verbose = value;
    }

    public static boolean autoLog() {
        return autoLog;
    }

    public static void setAutoLog(boolean value) {
        autoLog = value;
    }

    public static boolean recording() {
        return DamageProbe.enabled && target != Target.NONE;
    }

    public static boolean shouldRecord(LivingEntity entity) {
        if (!recording() || entity == null) {
            return false;
        }
        if (entity.level().isClientSide()) {
            return false;
        }
        return target == Target.LIVING || entity instanceof Player;
    }

    // ------------------------------------------------------------------ 生命周期

    static DamageChain begin(LivingEntity entity, DamageSource source, float amount, String origin) {
        long tick = entity.level() == null ? 0L : entity.level().getGameTime();
        DamageChain chain = new DamageChain(nextId++, tick, entity.getUUID(),
                entity.getName().getString(), entity.getClass().getName(),
                entity.level().dimension().location().toString(), origin,
                describeSource(source, entity), amount);
        ACTIVE.put(entity.getUUID(), chain);
        LAST_TICK.put(entity.getUUID(), tick);
        return chain;
    }

    static void finish(DamageChain chain) {
        chain.finished = true;
        if (chain.parentId < 0L) {
            ACTIVE.remove(chain.entityId, chain);
        }
        synchronized (RECENT) {
            Deque<DamageChain> deque = RECENT.computeIfAbsent(chain.entityId, key -> new ArrayDeque<>());
            deque.addLast(chain);
            while (deque.size() > CAPACITY) {
                deque.removeFirst();
            }
        }
        if (autoLog) {
            try {
                ObserverMod.LOGGER.info("[damage] chain #{}\n{}", chain.id,
                        DamageChainReport.plain(chain, false));
            } catch (Throwable throwable) {
                ObserverMod.LOGGER.warn("[damage] failed to write chain log", throwable);
            }
        }
        trimBuckets();
    }

    /** 实体太多时按“最近一次受击时间”淘汰最旧的一批。 */
    private static void trimBuckets() {
        if (RECENT.size() <= MAX_ENTITIES) {
            return;
        }
        synchronized (RECENT) {
            while (RECENT.size() > MAX_ENTITIES) {
                UUID oldest = null;
                long oldestTick = Long.MAX_VALUE;
                for (UUID id : RECENT.keySet()) {
                    if (ACTIVE.containsKey(id)) {
                        continue;
                    }
                    long tick = LAST_TICK.getOrDefault(id, 0L);
                    if (tick < oldestTick) {
                        oldestTick = tick;
                        oldest = id;
                    }
                }
                if (oldest == null) {
                    return;
                }
                RECENT.remove(oldest);
                LAST_TICK.remove(oldest);
            }
        }
    }

    static DamageChain active(UUID entityId) {
        return ACTIVE.get(entityId);
    }

    static boolean hasActive() {
        return !ACTIVE.isEmpty();
    }

    /** 兜底：tick 结束时还没结的链（hurt 未返回 / 钩子失效）强制结掉，避免内存泄漏。 */
    static void closeStragglers() {
        if (ACTIVE.isEmpty()) {
            return;
        }
        List<DamageChain> strays = new ArrayList<>(ACTIVE.values());
        for (DamageChain chain : strays) {
            if (!chain.finished) {
                chain.add(DamageChain.Kind.NOTE, "链未正常结束", "observer",
                        "（没收到 hurt 返回：钩子未生效或 hurt 抛异常）");
                finish(chain);
            }
        }
        ACTIVE.clear();
    }

    /** 最近 {@code ticks} 游戏刻内该实体的最后一条链（回血旁证会挂到它身上）。 */
    static DamageChain latestWithin(UUID entityId, int ticks) {
        long now = LAST_TICK.getOrDefault(entityId, -1L);
        if (now < 0L) {
            return null;
        }
        synchronized (RECENT) {
            Deque<DamageChain> deque = RECENT.get(entityId);
            if (deque == null || deque.isEmpty()) {
                return null;
            }
            DamageChain last = deque.peekLast();
            if (last == null) {
                return null;
            }
            if (last.tick > 0L && Math.abs(now - last.tick) > ticks) {
                return null;
            }
            return last;
        }
    }

    // ------------------------------------------------------------------ 查询

    public static List<DamageChain> recent(UUID entityId, int count) {
        List<DamageChain> out = new ArrayList<>();
        synchronized (RECENT) {
            Deque<DamageChain> deque = RECENT.get(entityId);
            if (deque == null) {
                return out;
            }
            int want = Math.max(1, Math.min(CAPACITY, count));
            int skip = Math.max(0, deque.size() - want);
            int index = 0;
            for (DamageChain chain : deque) {
                if (index++ >= skip) {
                    out.add(chain);
                }
            }
        }
        return out;
    }

    public static List<DamageChain> all() {
        List<DamageChain> out = new ArrayList<>();
        synchronized (RECENT) {
            for (Deque<DamageChain> deque : RECENT.values()) {
                out.addAll(deque);
            }
        }
        out.sort((left, right) -> Long.compare(left.id, right.id));
        return out;
    }

    /** 同实体上一条链（用于把「无敌帧是谁设的」串起来）。 */
    static DamageChain previousOf(DamageChain chain) {
        if (chain == null) {
            return null;
        }
        synchronized (RECENT) {
            Deque<DamageChain> deque = RECENT.get(chain.entityId);
            if (deque == null) {
                return null;
            }
            DamageChain previous = null;
            for (DamageChain candidate : deque) {
                if (candidate.id == chain.id) {
                    return previous;
                }
                previous = candidate;
            }
        }
        return null;
    }

    public static void clear(UUID entityId) {
        synchronized (RECENT) {
            RECENT.remove(entityId);
        }
    }
    public static void clearAll() {
        synchronized (RECENT) {
            RECENT.clear();
        }
        ACTIVE.clear();
        LAST_TICK.clear();
    }

    // ------------------------------------------------------------------ 输出

    /** 命令 / 按键请求的统一入口：把最近 n 条链打进聊天栏，同时写一份完整日志。 */
    public static void print(CommandSourceStack source, UUID entityId, String name, int count) {
        List<DamageChain> chains = recent(entityId, count);
        if (chains.isEmpty()) {
            source.sendSuccess(() -> Component.literal(
                    "[伤害链] " + name + " 还没有记录到任何伤害链（记录目标=" + target.name() + "）"), false);
            return;
        }
        for (DamageChain chain : chains) {
            for (Component line : DamageChainReport.lines(chain, verbose)) {
                source.sendSuccess(() -> line, false);
            }
        }
        for (DamageChain chain : chains) {
            ObserverMod.LOGGER.info("[damage] chain #{}\n{}", chain.id, DamageChainReport.plain(chain, true));
        }
    }

    /** 控制台用：没有玩家时打印全局最近几条（方便无头服务器/自动化脚本排查）。 */
    public static void printLatestAny(CommandSourceStack source, int count) {
        List<DamageChain> all = all();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.literal(
                    "[伤害链] 还没有记录到任何伤害链（记录目标=" + target.name() + "）"), false);
            return;
        }
        int want = Math.max(1, Math.min(20, count));
        List<DamageChain> tail = all.subList(Math.max(0, all.size() - want), all.size());
        for (DamageChain chain : tail) {
            for (Component line : DamageChainReport.lines(chain, verbose)) {
                source.sendSuccess(() -> line, false);
            }
        }
        for (DamageChain chain : tail) {
            ObserverMod.LOGGER.info("[damage] chain #{}\n{}", chain.id, DamageChainReport.plain(chain, true));
        }
    }

    /** 客户端按键走这里：只发给发起请求的玩家本人。 */
    public static void printToPlayer(ServerPlayer player, int count) {
        List<DamageChain> chains = recent(player.getUUID(), count);
        if (chains.isEmpty()) {
            player.sendSystemMessage(Component.literal(
                    "[伤害链] 还没有记录到你的受伤记录（目标过滤=" + target.name() + "）"));
            return;
        }
        for (DamageChain chain : chains) {
            for (Component line : DamageChainReport.lines(chain, verbose)) {
                player.sendSystemMessage(line);
            }
        }
        for (DamageChain chain : chains) {
            ObserverMod.LOGGER.info("[damage] chain #{}\n{}", chain.id, DamageChainReport.plain(chain, true));
        }
    }

    public static String statusText() {
        BusPatcher.retry();
        int chains;
        synchronized (RECENT) {
            chains = RECENT.values().stream().mapToInt(Deque::size).sum();
        }
        return "伤害链记录："
                + (DamageProbe.enabled ? "已启用" : "已停用")
                + "，目标=" + target.name()
                + "，每实体保留 " + CAPACITY + " 条，当前共 " + chains + " 条"
                + "，详细模式=" + (verbose ? "开" : "关")
                + "，自动写日志=" + (autoLog ? "开" : "关")
                + "\n  逐监听器归因：" + BusPatcher.status()
                + "\n  原版伤害钩子：" + DamageProbe.hookSummary()
                + "\n  模组归属索引：" + ModNames.indexStatus();
    }

    // ------------------------------------------------------------------ 工具

    static String describeSource(DamageSource source, LivingEntity victim) {
        StringBuilder out = new StringBuilder();
        try {
            out.append(source.getMsgId());
            Entity attacker = source.getEntity();
            Entity direct = source.getDirectEntity();
            if (attacker != null && attacker != victim) {
                out.append(" ← ").append(attacker.getName().getString())
                        .append('[').append(ModNames.ofClass(attacker.getClass())).append(']');
            }
            if (direct != null && direct != attacker) {
                out.append(" via ").append(direct.getName().getString());
            }
        } catch (Throwable throwable) {
            out.append("unknown");
        }
        return out.toString();
    }
}
