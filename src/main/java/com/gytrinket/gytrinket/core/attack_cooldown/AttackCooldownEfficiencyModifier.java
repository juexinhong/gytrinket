package com.gytrinket.gytrinket.core.attack_cooldown;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.shield.NaturalRecoveryManager;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 换装时按触发时机分组合并。自然恢复系统负责统一判定出手和攻击冷却。 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class AttackCooldownEfficiencyModifier {
    private static final String NAMESPACE = "attack_cooldown_efficiency";
    private static final Map<UUID, AttackCooldownEfficiencyModifier> EQUIPPED = new HashMap<>();
    private final EfficiencyEffects.Phases phases;
    private Map<String, Double> active = Map.of();

    private AttackCooldownEfficiencyModifier(EfficiencyEffects.Phases phases) {
        this.phases = phases;
    }

    @SubscribeEvent
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID id = event.getPlayerUUID();
        ServerPlayer player = event.getPlayer();
        if (player == null || !player.isAlive()) {
            clear(id);
            return;
        }
        var values = DefsManager.mechanicValues(ServerLifecycleHooks.getCurrentServer(), id, EfficiencyEffects.SET);
        if (values.isEmpty()) {
            clear(id);
            return;
        }
        var next = new AttackCooldownEfficiencyModifier(EfficiencyEffects.resolve(values));
        var previous = EQUIPPED.put(id, next);
        if (previous != null) next.active = previous.active;
        next.apply(id, next.phases.forState(NaturalRecoveryManager.isAttacking(player)));
    }

    public static void setAttacking(UUID id, boolean attacking) {
        var modifier = EQUIPPED.get(id);
        if (modifier != null) modifier.apply(id, modifier.phases.forState(attacking));
    }

    /** 装备易伤不写入随时间衰减的状态表，也不刷新或覆盖其它来源。 */
    public static float vulnerability(UUID id) {
        var modifier = EQUIPPED.get(id);
        if (modifier == null) return 0;
        return modifier.active.getOrDefault(EfficiencyEffects.VULNERABILITY, 0.0).floatValue();
    }

    private void apply(UUID id, Map<String, Double> effects) {
        if (active == effects) return;
        var old = active;
        active = effects;
        for (String key : old.keySet()) {
            if (!key.equals(EfficiencyEffects.VULNERABILITY) && !effects.containsKey(key)) {
                AttributeManager.removeDynamicAttribute(id, NAMESPACE, key);
            }
        }
        effects.forEach((key, value) -> {
            if (!key.equals(EfficiencyEffects.VULNERABILITY) && AttributeManager.isAttributeRegistered(key)) {
                AttributeManager.setDynamicAttribute(id, NAMESPACE, key, value);
            }
        });
    }

    public static void clear(UUID id) {
        var previous = EQUIPPED.remove(id);
        if (previous != null) previous.apply(id, Map.of());
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!event.getEntity().level().isClientSide()) clear(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        EQUIPPED.clear();
    }
}
