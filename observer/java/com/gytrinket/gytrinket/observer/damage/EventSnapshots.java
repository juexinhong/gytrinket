package com.gytrinket.gytrinket.observer.damage;

import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;

/**
 * 事件「数值快照」：在每个监听器调用前后各取一次，用来判断这个监听器到底改了什么。
 * <p>
 * 覆盖所有会在伤害链里被模组改数值 / 取消的 Forge 事件。
 */
final class EventSnapshots {

    record Snap(float value, boolean canceled, boolean flag) {
    }

    private EventSnapshots() {
    }

    static Snap snap(Event event) {
        if (event instanceof LivingHurtEvent e) {
            return new Snap(e.getAmount(), e.isCanceled(), false);
        }
        if (event instanceof LivingDamageEvent e) {
            return new Snap(e.getAmount(), e.isCanceled(), false);
        }
        if (event instanceof ShieldBlockEvent e) {
            return new Snap(e.getBlockedDamage(), e.isCanceled(), e.shieldTakesDamage());
        }
        if (event instanceof LivingAttackEvent e) {
            return new Snap(e.getAmount(), e.isCanceled(), false);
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
        if (event instanceof LivingHurtEvent) {
            return "LivingHurtEvent";
        }
        if (event instanceof LivingDamageEvent) {
            return "LivingDamageEvent";
        }
        if (event instanceof ShieldBlockEvent) {
            return "ShieldBlockEvent";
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
        if (event instanceof LivingHurtEvent) {
            return "伤害";
        }
        if (event instanceof LivingDamageEvent) {
            return "最终伤害";
        }
        if (event instanceof ShieldBlockEvent) {
            return "格挡";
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
            out.append("shieldTakesDamage=").append(after.flag());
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
