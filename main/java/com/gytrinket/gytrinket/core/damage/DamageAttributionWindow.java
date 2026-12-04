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
 * 在施加处临时登记归属玩家；{@link ExecuteDamageHandler} 在
 * {@link net.minecraftforge.event.entity.living.LivingDamageEvent}
 * （扣血前）阶段做致命一击预估，伤害足以杀死目标时读取该窗口解析归属玩家，
 * 取消原伤害并改用归属玩家的斩杀伤害源完成最后一击。
 * <p>
 * hurt() 同步执行，事件必然发生在 mark/unmark 之间；
 * unmark 放在 finally 中保证异常时也不泄漏。
 * <p>
 * <b>窗口绑定伤害源实例</b>：窗口覆盖整个 hurt() 调用栈，期间其他模组可能在
 * LivingHurtEvent / LivingDeathEvent 中追加伤害（例如 Apotheosis「狂战士之怒」
 * 在 LivingHurtEvent 里对受伤者自身施加 apotheosis:corrupted 伤害）。这类伤害
 * 同样发生在 mark/unmark 之间，若只以"窗口存在"判定归属，外来伤害会被误判成
 * 本模组伤害并再次触发斩杀重施加，导致死亡事件无限递归（StackOverflowError）。
 * 因此窗口登记本次 hurt() 实际使用的伤害源，只有<b>同一个伤害源实例</b>才认归属。
 */
public final class DamageAttributionWindow {

    /** 单次施加的归属登记：归属玩家 + 本次 hurt() 实际使用的伤害源实例 */
    private record Entry(Player player, DamageSource source) {}

    /** 归属窗口（目标UUID -> 登记项），仅覆盖单次 hurt 调用的同步窗口 */
    private static final Map<UUID, Entry> PENDING = new HashMap<>();

    private DamageAttributionWindow() {}

    public static void mark(LivingEntity target, Player player, DamageSource source) {
        PENDING.put(target.getUUID(), new Entry(player, source));
    }

    public static void unmark(LivingEntity target) {
        PENDING.remove(target.getUUID());
    }

    /**
     * 仅当窗口仍在、且传入的伤害源正是窗口登记的那一次施加时返回归属玩家；
     * 嵌套进来的其他伤害源（其他模组追加的伤害）一律返回 null。
     */
    public static Player get(LivingEntity target, DamageSource source) {
        Entry entry = PENDING.get(target.getUUID());
        return entry != null && entry.source() == source ? entry.player() : null;
    }
}
