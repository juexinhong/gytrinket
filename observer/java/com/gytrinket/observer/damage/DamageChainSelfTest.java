package com.gytrinket.observer.damage;

import com.gytrinket.observer.ObserverMod;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * 归因自检：一个“已知会改伤害”的监听器。
 * <p>
 * 默认关闭，{@code /dmgchain selftest on} 后对非玩家的活体把来袭伤害砍半。
 * 它的唯一用途是验证「逐监听器归因」这条链真的工作：
 * 任意整合包里打开它、打一下非玩家生物，伤害链里应该出现
 * <pre>✎ LivingIncomingDamageEvent [gytrinket_observer] DamageChainSelfTest.onIncoming @HIGH：伤害 6 → 3 (-3)</pre>
 * 看不到就说明这个整合包的事件总线结构变了，得看 {@code /dmgchain status} 的接线状态。
 */
public final class DamageChainSelfTest {

    private static volatile boolean enabled;

    private DamageChainSelfTest() {
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        ObserverMod.LOGGER.info("[damage] selftest listener = {}", value);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!enabled || event.getEntity() instanceof Player) {
            return;
        }
        float amount = event.getAmount();
        if (amount <= 0.0F) {
            return;
        }
        event.setAmount(amount * 0.5F);
        ObserverMod.LOGGER.info("[damage] selftest halved {} damage {} → {}",
                event.getEntity().getName().getString(), amount, amount * 0.5F);
    }
}
