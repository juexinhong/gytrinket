package com.gytrinket.observer.damage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 一条完整的“受击伤害链”：从某次 {@code hurt(...)} 调用进来到它返回，
 * 中间所有数值变化、谁改的、在哪一步被拦住，全部按顺序记在 {@link #stages} 里。
 * <p>
 * 只保留最近若干条（见 {@link DamageChainRecorder}），不会无限增长：
 * 单条链的阶段数有上限（{@link #MAX_STAGES}），超出后只计数不记录。
 */
public final class DamageChain {

    /** 阶段类型，只影响聊天栏配色与排版。 */
    public enum Kind {
        /** 入口调用 / 参数。 */
        CALL,
        /** 关卡判断（无敌帧、isInvulnerableTo、创造模式……）。 */
        GATE,
        /** 原版数值处理（护甲、附魔、吸收、扣血）。 */
        VANILLA,
        /** NeoForge 事件本身（事件结束时的汇总值）。 */
        EVENT,
        /** 单个监听器对数值的修改（谁改的、改成多少）。 */
        LISTENER,
        /** 最终结算 / hurt 返回值。 */
        APPLY,
        /** 伤害链之外的旁证（事后回血、死亡被取消、治疗事件……）。 */
        SIDE,
        /** 纯说明（状态快照、嵌套调用）。 */
        NOTE
    }

    public static final int MAX_STAGES = 160;

    public record Stage(Kind kind, String label, String actor, String detail,
                        boolean hasValue, float before, float after) {
    }

    public final long id;
    public final long tick;
    public final long createdAt = System.currentTimeMillis();

    public final UUID entityId;
    public final String entityName;
    public final String entityClass;
    public final String dimension;
    public final String origin;

    public final String sourceText;
    public final float originalAmount;

    public final List<Stage> stages = new ArrayList<>();
    public final Map<String, Integer> listenerRuns = new LinkedHashMap<>();
    public final Map<String, Integer> listenerChanges = new LinkedHashMap<>();
    private final Map<String, Integer> labelCounts = new HashMap<>();

    public int droppedStages;
    /** 嵌套 hurt 的父链 id；-1 表示顶层。 */
    public long parentId = -1L;
    public boolean finished;

    // ---- hurt() 的进出状态 ----
    public boolean hurtResult;
    public boolean incomingSeen;
    public boolean invulnCheckSeen;
    public boolean invulnCheckResult;
    public boolean canceled;
    public boolean iframePredicted;
    public boolean iframeStageAdded;
    public boolean iframeBlocked;
    public boolean zeroedAtPre;
    public boolean fullyAbsorbed;
    public boolean applied;
    public boolean healthRestored;
    public boolean deathCanceled;
    /** 链内某个监听器把伤害改成 0 或取消。 */
    public boolean preChanged;
    public String zeroedBy;

    public float healthAtEnter = Float.NaN;
    public float healthAtExit = Float.NaN;
    public float absorptionAtEnter = Float.NaN;
    public float absorptionAtExit = Float.NaN;
    public int invulnTicksAtEnter = -1;
    public int invulnTicksAtExit = -1;
    public float lastHurtAtEnter = Float.NaN;
    public float lastHurtAtExit = Float.NaN;
    public int hurtTimeAtEnter = -1;

    public int postInvulnTicks = -1;
    public String invulnTicksSetBy;
    public String callSite;

    DamageChain(long id, long tick, UUID entityId, String entityName, String entityClass,
                String dimension, String origin, String sourceText, float originalAmount) {
        this.id = id;
        this.tick = tick;
        this.entityId = entityId;
        this.entityName = entityName;
        this.entityClass = entityClass;
        this.dimension = dimension;
        this.origin = origin;
        this.sourceText = sourceText;
        this.originalAmount = originalAmount;
    }

    public void add(Kind kind, String label, String actor, String detail) {
        add(kind, label, actor, detail, false, Float.NaN, Float.NaN);
    }

    public void add(Kind kind, String label, String actor, String detail, float before, float after) {
        add(kind, label, actor, detail, true, before, after);
    }

    public void add(Kind kind, String label, String actor, String detail,
                    boolean hasValue, float before, float after) {
        if (stages.size() >= MAX_STAGES) {
            droppedStages++;
            return;
        }
        String finalLabel = label;
        int repeat = labelCounts.merge(kind + "|" + label, 1, Integer::sum);
        if (repeat > 1) {
            finalLabel = label + " #" + repeat;
        }
        stages.add(new Stage(kind, finalLabel, actor, detail, hasValue, before, after));
    }

    public static String fmt(float value) {
        if (Float.isNaN(value)) {
            return "-";
        }
        if (Float.isInfinite(value)) {
            return value > 0 ? "∞" : "-∞";
        }
        if (value == (long) value) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    public static String delta(float before, float after) {
        float diff = after - before;
        String sign = diff > 0 ? "+" : "";
        return fmt(before) + " → " + fmt(after) + " (" + sign + fmt(diff) + ")";
    }

    public boolean isNested() {
        return parentId >= 0L;
    }

    public boolean vanillaEntityClass() {
        return entityClass == null
                || entityClass.startsWith("net.minecraft.")
                || entityClass.startsWith("com.mojang.");
    }
}
