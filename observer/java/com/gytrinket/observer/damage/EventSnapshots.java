package com.gytrinket.observer.damage;

import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

/**
 * 事件「数值快照」：在每个监听器调用前后各取一次，用来判断这个监听器到底改了什么。
 * <p>
 * 覆盖所有会在伤害链里被模组改数值 / 取消的 NeoForge 事件。
 * {@link LivingDamageEvent.Post} 是只读快照事件，不参与比较。
 */
final class EventSnapshots {

    record Snap(float value, boolean canceled, boolean flag) {
    }

    private EventSnapshots() {
    }

    static Snap snap(Event event) {
        if (event instanceof LivingIncomingDamageEvent e) {
            return new Snap(e.getAmount(), e.isCanceled(), false);
        }
        if (event instanceof LivingDamageEvent.Pre e) {
            return new Snap(e.getNewDamage(), false, false);
        }
        if (event instanceof LivingShieldBlockEvent e) {
            return new Snap(e.getBlockedDamage(), e.isCanceled(), e.getBlocked());
        }
        if (event instanceof EntityInvulnerabilityCheckEvent e) {
            return new Snap(Float.NaN, false, e.isInvulnerable());
        }
        if (event instanceof LivingHealEvent e) {
            return new Snap(e.getAmount(), e.isCanceled(), false);
        }
        if (event instanceof LivingDeathEvent e) {
            return new Snap(Float.NaN, e.isCanceled(), false);
        }
        return null;
    }

    /** 事件短名，用于阶段标题 / 统计。 */
    static String label(Event event) {
        if (event instanceof LivingIncomingDamageEvent) {
            return "LivingIncomingDamageEvent";
        }
        if (event instanceof LivingDamageEvent.Pre) {
            return "LivingDamageEvent.Pre";
        }
        if (event instanceof LivingShieldBlockEvent) {
            return "LivingShieldBlockEvent";
        }
        if (event instanceof EntityInvulnerabilityCheckEvent) {
            return "EntityInvulnerabilityCheckEvent";
        }
        if (event instanceof LivingHealEvent) {
            return "LivingHealEvent";
        }
        if (event instanceof LivingDeathEvent) {
            return "LivingDeathEvent";
        }
        return event.getClass().getSimpleName();
    }

    /** 数值的名字，让聊天栏里“改了哪个数”一目了然。 */
    private static String valueName(Event event) {
        if (event instanceof LivingIncomingDamageEvent) {
            return "伤害";
        }
        if (event instanceof LivingDamageEvent.Pre) {
            return "最终伤害";
        }
        if (event instanceof LivingShieldBlockEvent) {
            return "格挡";
        }
        if (event instanceof EntityInvulnerabilityCheckEvent) {
            return "无敌";
        }
        if (event instanceof LivingHealEvent) {
            return "治疗";
        }
        return "数值";
    }

    static boolean changed(Event event, Snap before, Snap after) {
        if (after == null || before == null) {
            return false;
        }
        if (before.canceled() != after.canceled()) {
            return true;
        }
        if (before.flag() != after.flag()) {
            return true;
        }
        if (!Float.isNaN(before.value()) && !Float.isNaN(after.value())) {
            return Math.abs(before.value() - after.value()) > 1.0E-4F;
        }
        return false;
    }

    static String describe(Event event, Snap before, Snap after) {
        StringBuilder out = new StringBuilder();
        String name = valueName(event);
        if (before != null && after != null && !Float.isNaN(before.value()) && !Float.isNaN(after.value())
                && Math.abs(before.value() - after.value()) > 1.0E-4F) {
            out.append(name).append(' ').append(DamageChain.delta(before.value(), after.value()));
        }
        if (before != null && after != null && before.flag() != after.flag()) {
            if (!out.isEmpty()) {
                out.append(", ");
            }
            out.append(name).append('=').append(after.flag());
        }
        if (before != null && after != null && before.canceled() != after.canceled()) {
            if (!out.isEmpty()) {
                out.append(", ");
            }
            out.append("cancel=").append(after.canceled());
        }
        if (out.isEmpty()) {
            out.append("（未改数值）");
        }
        return out.toString();
    }
}
