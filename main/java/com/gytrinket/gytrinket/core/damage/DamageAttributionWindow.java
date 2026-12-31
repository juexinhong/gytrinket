package com.gytrinket.gytrinket.core.damage;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 伤害施加期归属窗口
 * <p>
 * 模拟爆炸/能量波/虹吸等施加"无攻击者"伤害时（避免非致死时对玩家触发仇恨），
 * 在施加处临时登记归属玩家。{@link ExecuteDamageHandler} 在死亡事件发布前
 * 读取窗口，只替换死亡结算使用的伤害源。
 * <p>
 * hurt() 同步执行，由该次伤害触发的死亡事件发生在 mark/unmark 之间。
 * <p>
 * <b>窗口绑定伤害源实例</b>：窗口覆盖整个 hurt() 调用栈，期间其他模组可能在
 * LivingHurtEvent / LivingDeathEvent 中追加伤害（例如 Apotheosis「狂战士之怒」
 * 在 LivingHurtEvent 里对受伤者自身施加 apotheosis:corrupted 伤害）。这类伤害
 * 同样发生在 mark/unmark 之间，若只以"窗口存在"判定归属，外来伤害会被误判成
 * 本模组伤害，导致外来击杀错误归属给窗口中的玩家。
 * 因此窗口登记本次 hurt() 实际使用的伤害源，只有<b>同一个伤害源实例</b>才认归属。
 */
public final class DamageAttributionWindow {

    /** 单次施加的归属登记：归属玩家 + 本次 hurt() 实际使用的伤害源实例 */
    record Entry(Player player, DamageSource source, DamageSource original, Entry previous) {}

    /** 归属窗口（目标UUID -> 登记项），仅覆盖单次 hurt 调用的同步窗口 */
    private static final Map<UUID, Entry> PENDING = new HashMap<>();

    private DamageAttributionWindow() {}

    public static void mark(LivingEntity target, Player player, DamageSource source) {
        mark(target, player, source, source);
    }

    /** 保留隐去仇恨前的原始来源，区分构造体弹头和玩家自行触发的爆炸。 */
    public static void mark(LivingEntity target, Player player, DamageSource source, DamageSource original) {
        UUID id = target.getUUID();
        // 同一目标可能在受击回调内触发另一轮爆炸，结束内层时仍须保留外层玩家。
        PENDING.put(id, new Entry(player, source, original, PENDING.get(id)));
    }

    public static void unmark(LivingEntity target) {
        UUID id = target.getUUID();
        Entry entry = PENDING.get(id);
        if (entry == null) return;
        if (entry.previous() == null) PENDING.remove(id);
        else PENDING.put(id, entry.previous());
    }

    /**
     * 仅当窗口仍在、且传入的伤害源正是窗口登记的那一次施加时返回归属玩家；
     * 嵌套进来的其他伤害源（其他模组追加的伤害）一律返回 null。
     */
    public static Player get(LivingEntity target, DamageSource source) {
        Entry entry = find(target, source);
        return entry == null ? null : entry.player();
    }

    static Entry find(LivingEntity target, DamageSource source) {
        if (PENDING.isEmpty()) return null;
        Entry entry = PENDING.get(target.getUUID());
        return entry != null && entry.source() == source ? entry : null;
    }
}
