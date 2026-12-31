package com.gytrinket.gytrinket.core.attack_cooldown;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.minecraft.world.item.ItemStack;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public class AttackCooldownEfficiencyModifier {

    private static final String NAMESPACE = "attack_cooldown_efficiency";

    private static final String SHIELD_COOLDOWN_ATTR = "shield_cooldown_reduction_independent";

    private static final String RECOVERY_EFFICIENCY_ATTR = "recovery_efficiency_independent";

    private static final double EFFICIENCY_BONUS = 0.2;

    private static final float ATTACK_COOLDOWN_THRESHOLD = 0.9f;

    private static final Set<UUID> PLAYER_HAS_EFFICIENCY_ITEM = new HashSet<>();

    private static final Map<UUID, Boolean> PLAYER_ATTACK_COOLDOWN_STATE = new HashMap<>();

    @SubscribeEvent
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID playerUUID = event.getPlayerUUID();

        boolean hasEfficiencyItem = false;
        // 已装备物品 = 光点核心存储 + Curios 饰品栏（光点核心内容扩展）
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (!DisableSystem.isItemDisabled(playerUUID, stack) && Config.isAttackCooldownEfficiencyItem(stack.getItem())) {
                hasEfficiencyItem = true;
                break;
            }
        }

        if (hasEfficiencyItem) {
            PLAYER_HAS_EFFICIENCY_ITEM.add(playerUUID);
        } else {
            PLAYER_HAS_EFFICIENCY_ITEM.remove(playerUUID);
            PLAYER_ATTACK_COOLDOWN_STATE.remove(playerUUID);
            AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, SHIELD_COOLDOWN_ATTR);
            AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, RECOVERY_EFFICIENCY_ATTR);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!(player instanceof net.minecraft.server.level.ServerPlayer)) {
            return;
        }

        UUID playerUUID = player.getUUID();

        if (!PLAYER_HAS_EFFICIENCY_ITEM.contains(playerUUID)) {
            return;
        }

        float attackStrength = player.getAttackStrengthScale(0.0f);
        boolean isInAttackCooldown = attackStrength < ATTACK_COOLDOWN_THRESHOLD;

        Boolean previousState = PLAYER_ATTACK_COOLDOWN_STATE.get(playerUUID);
        if (previousState != null && previousState.equals(isInAttackCooldown)) {
            return;
        }

        PLAYER_ATTACK_COOLDOWN_STATE.put(playerUUID, isInAttackCooldown);

        if (!isInAttackCooldown) {
            AttributeManager.setDynamicAttribute(playerUUID, NAMESPACE, SHIELD_COOLDOWN_ATTR, EFFICIENCY_BONUS);
            AttributeManager.setDynamicAttribute(playerUUID, NAMESPACE, RECOVERY_EFFICIENCY_ATTR, EFFICIENCY_BONUS);
        } else {
            AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, SHIELD_COOLDOWN_ATTR);
            AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, RECOVERY_EFFICIENCY_ATTR);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)) return;
        PLAYER_HAS_EFFICIENCY_ITEM.remove(player.getUUID());
        PLAYER_ATTACK_COOLDOWN_STATE.remove(player.getUUID());
    }
}
