package com.gytrinket.observer.damage;

import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 伤害链的 NeoForge 事件挂点。
 * <p>
 * 全部用 {@code LOWEST} + {@code receiveCanceled = true}：
 * 这样即使别的模组取消了事件、或把数值改到 0，我们也能在最后看到“终值”，
 * 而每个监听器的具体改动由 {@code EventBusMixin} 逐个记录。
 */
public final class DamageChainEvents {

    private DamageChainEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageProbe.onIncomingFinal(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        DamageProbe.onShieldBlock(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamagePre(LivingDamageEvent.Pre event) {
        DamageProbe.onDamagePre(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamagePost(LivingDamageEvent.Post event) {
        DamageProbe.onDamagePost(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onInvulnerabilityCheck(EntityInvulnerabilityCheckEvent event) {
        DamageProbe.onInvulnerabilityCheck(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onHeal(LivingHealEvent event) {
        DamageProbe.onHeal(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDeath(LivingDeathEvent event) {
        DamageProbe.onDeathEvent(event);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        DamageProbe.endOfTick();
        if (event.getServer().getTickCount() % 100 == 0) {
            BusPatcher.revalidate();
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        DamageChainCommand.register(event.getDispatcher());
    }
}
