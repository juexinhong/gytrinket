package com.gytrinket.gytrinket.core.damage;

import net.minecraft.world.damagesource.DamageSource;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 次级攻击伤害合并管理器
 * <p>
 * 无人机子弹、僚机爆破弹、模拟爆炸、能量波爆炸等次级攻击的伤害，
 * 对同一归属、同一目标的同类型伤害在配置的时间窗口内累积合并，时间结束后一次性施加，
 * 降低实体受击频率（减少无敌帧重置/伤害事件开销）。
 * <p>
 * 合并仅推迟 {@code hurt} 的时机，伤害施加时保留原有机制
 * （移除无敌时间、易伤施加、斩杀归属等由调用方提供的 {@link HitApplier} 保证）。
 * 无击退攻击应在回调内用 {@link com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager#withoutKnockback}
 * 包裹实际 hurt 调用。入队时设置的目标标记不会随批次保存。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class SecondaryDamageMerger {

    /** 伤害施加回调：在时间窗口结束时用累积后的总伤害执行完整命中逻辑 */
    @FunctionalInterface
    public interface HitApplier {
        void apply(LivingEntity target, float totalDamage);
    }

    private record MergeKey(UUID targetId, UUID ownerId, String typeId) {}

    private static final class PendingBatch {
        LivingEntity target;
        double totalDamage;
        double extraDamage;
        long expireTick;
        HitApplier applier;
        DamageSource source;

        void add(float damage, double scale) {
            totalDamage += damage;
            if (scale != 1) extraDamage += damage * (scale - 1);
        }

        void apply() {
            float amount = (float) Math.min(totalDamage, Float.MAX_VALUE);
            if (extraDamage == 0 && ConstructDamageTiming.multiplier() == 1) {
                applier.apply(target, amount);
                return;
            }
            PendingBatch previous = applying;
            applying = this;
            try {
                applier.apply(target, amount);
            } finally {
                source = null;
                applying = previous;
            }
        }
    }

    // 只在服务端同步结算期间有效。来源实例和受击目标必须同时匹配，避免嵌套的另一击继承倍率。
    private static PendingBatch applying;

    /** 供合并回调代替直接 hurt。伤害事件仍看见原始合计，构造体补偿只在输出结算处乘一次。 */
    public static boolean hurt(Entity hitbox, DamageSource source, float amount) {
        PendingBatch batch = applying;
        if (batch != null && batch.source == null) batch.source = source;
        return hitbox.hurt(source, amount);
    }

    static double constructMultiplier(Entity target, DamageSource source) {
        PendingBatch batch = applying;
        if (batch != null && batch.source == source && batch.target == target) {
            return 1 + batch.extraDamage / batch.totalDamage;
        }
        return ConstructDamageTiming.multiplier();
    }

    /** 待施加批次：键 = (目标UUID, 归属UUID, 类型ID) */
    private static final Map<MergeKey, PendingBatch> PENDING = new ConcurrentHashMap<>();

    /** 爆炸伤害收集期时长：0.5秒 = 10刻 */
    private static final long EXPLOSION_COLLECT_TICKS = 10L;

    private SecondaryDamageMerger() {}

    /** 同一玩家的同类构造体可合并，无主炮台按发射实体隔离。 */
    private static UUID ownerId(Entity source) {
        if (source instanceof OwnableEntity construct && construct.getOwnerUUID() != null) {
            return construct.getOwnerUUID();
        }
        return source == null ? null : source.getUUID();
    }

    /**
     * 累积一次次级攻击伤害。
     * <p>
     * 未启用合并或目标无效时立即调用 applier 施加。
     *
     * @param target   目标实体
     * @param typeId   伤害类型 ID（同类型才会合并，如 drone_bullet/energy_wave）
     * @param damage   本次伤害
     * @param applier  伤害施加回调（用累积总伤害执行完整命中逻辑）
     */
    public static void accumulate(LivingEntity target, String typeId, float damage, HitApplier applier) {
        accumulate(target, typeId, damage, null, applier);
    }

    public static void accumulate(LivingEntity target, String typeId, float damage, Entity source, HitApplier applier) {
        accumulate(target, typeId, damage, source, 0, applier);
    }

    /** 0 表示使用命中刻倍率。已按开火周期取样的炮弹即使跨刻命中也只领取一次。 */
    public static void accumulate(LivingEntity target, String typeId, float damage, Entity source,
                                  double burstScale, HitApplier applier) {
        submit(target, typeId, damage, source, burstScale, false, applier);
    }

    /**
     * 累积一次爆炸伤害（归属玩家时使用"先应用后收集"模式）。
     * <p>
     * 与其他伤害"先收集后应用"不同：归属玩家的爆炸伤害在目标第一次受到该类型时
     * 立即结算本次伤害，随后开启 0.5 秒收集期；收集期内的后续伤害累积，
     * 收集期结束时一次性施加。之后再受到该类型伤害时又立即结算并开启新的收集期。
     * <p>
     * 未归属玩家的爆炸伤害与普通伤害一致（先收集后应用）。
     *
     * @param ownedByPlayer 爆炸是否归属玩家
     */
    public static void accumulateExplosion(LivingEntity target, String typeId, float damage,
                                           boolean ownedByPlayer, HitApplier applier) {
        accumulateExplosion(target, typeId, damage, ownedByPlayer, null, applier);
    }

    public static void accumulateExplosion(LivingEntity target, String typeId, float damage,
                                           boolean ownedByPlayer, Entity source, HitApplier applier) {
        accumulateExplosion(target, typeId, damage, ownedByPlayer, source, 0, applier);
    }

    public static void accumulateExplosion(LivingEntity target, String typeId, float damage,
                                           boolean ownedByPlayer, Entity source, double burstScale, HitApplier applier) {
        submit(target, typeId, damage, source, burstScale, ownedByPlayer, applier);
    }

    private static void submit(LivingEntity target, String typeId, float damage, Entity source,
                               double burstScale, boolean firstImmediate, HitApplier applier) {
        if (target == null || !target.isAlive()) return;
        double current = ConstructDamageTiming.multiplier();
        double scale = burstScale > 0 && burstScale <= 4 && Config.CONSTRUCT_LAG_COMPENSATION.get()
                ? burstScale : current;
        if (!Config.SECONDARY_DAMAGE_MERGE_ENABLED.get()) {
            applyNow(target, damage, applier, current, scale);
            return;
        }

        MergeKey key = new MergeKey(target.getUUID(), ownerId(source), typeId);
        PendingBatch batch = PENDING.get(key);
        if (batch == null || batch.target != target) {
            batch = new PendingBatch();
            batch.target = target;
            batch.expireTick = target.getLevel().getGameTime()
                    + (firstImmediate ? EXPLOSION_COLLECT_TICKS : Config.SECONDARY_DAMAGE_MERGE_WINDOW_TICKS.get());
            batch.applier = applier;
            PENDING.put(key, batch);
            if (firstImmediate) {
                // 先开空窗口，避免受击回调内的同源爆炸递归地重复开启首击。
                try {
                    applyNow(target, damage, applier, current, scale);
                } finally {
                    if (!target.isAlive()) PENDING.remove(key, batch);
                }
                return;
            }
        }
        batch.add(damage, scale);
    }

    private static void applyNow(LivingEntity target, float damage, HitApplier applier, double current, double scale) {
        if (current == scale || !(damage > 0)) {
            applier.apply(target, damage);
            return;
        }
        // 首击和关闭合并时也保留原始事件伤害，仍由统一输出路径施加补偿。
        PendingBatch immediate = new PendingBatch();
        immediate.target = target;
        immediate.applier = applier;
        immediate.add(damage, scale);
        immediate.apply();
    }

    /** 每刻检查到期的合并批次并施加 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (PENDING.isEmpty()) {
            return;
        }

        long now = event.getServer().overworld().getGameTime();
        List<MergeKey> toApply = null;
        for (Map.Entry<MergeKey, PendingBatch> entry : PENDING.entrySet()) {
            if (entry.getValue().expireTick <= now) {
                if (toApply == null) toApply = new ArrayList<>();
                toApply.add(entry.getKey());
            }
        }

        if (toApply == null) return;
        for (MergeKey key : toApply) {
            PendingBatch batch = PENDING.remove(key);
            if (batch == null || batch.target == null || !batch.target.isAlive()
                    || batch.target.getLevel().isClientSide || !(batch.target.getLevel() instanceof ServerLevel)) {
                continue;
            }
            if (batch.totalDamage <= 0) {
                continue;
            }
            batch.apply();
        }
    }

    /** 清除指定实体的所有待施加批次（实体死亡/移除时调用） */
    public static void removeTarget(UUID targetId) {
        PENDING.keySet().removeIf(key -> key.targetId().equals(targetId));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clearAll();
    }

    public static void clearAll() {
        PENDING.clear();
    }
}
