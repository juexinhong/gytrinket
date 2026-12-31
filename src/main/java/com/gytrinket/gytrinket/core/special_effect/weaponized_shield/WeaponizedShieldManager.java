package com.gytrinket.gytrinket.core.special_effect.weaponized_shield;
import com.gytrinket.gytrinket.core.defs.DefsQueries;

import com.gytrinket.gytrinket.bootstrap.GyBuses;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityApplyEvent;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityManager;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public class WeaponizedShieldManager {

    private static final Set<UUID> PLAYER_HAS_WEAPONIZED_SHIELD = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static final Map<UUID, Set<UUID>> PLAYER_VULNERABILITY_TARGETS = new java.util.concurrent.ConcurrentHashMap<>();

    private static final Map<UUID, Integer> TICK_COUNTER = new java.util.concurrent.ConcurrentHashMap<>();

    // 目标 -> 按施加先后排列的来源。非叠加易伤沿用最后一次施加的数值。
    private static final Map<UUID, LinkedHashMap<UUID, Float>> SOURCES = new HashMap<>();

    private static final int CHECK_INTERVAL = 5;
    private static final String VULNERABILITY_NAME = "weaponized_shield";

    public static void onPlayerTick(Player eventPlayer) {
        Player player = eventPlayer;
        if (player.getLevel().isClientSide) {
            return;
        }

        UUID playerUUID = player.getUUID();

        if (!PLAYER_HAS_WEAPONIZED_SHIELD.contains(playerUUID)) {
            clearAllVulnerabilities(playerUUID);
            return;
        }

        double currentShield = ShieldManager.getCurrentShield(playerUUID);
        if (currentShield <= 0) {
            clearAllVulnerabilities(playerUUID);
            return;
        }

        int tickCounter = TICK_COUNTER.getOrDefault(playerUUID, 0);
        tickCounter++;
        TICK_COUNTER.put(playerUUID, tickCounter);

        if (tickCounter < CHECK_INTERVAL) {
            return;
        }
        TICK_COUNTER.put(playerUUID, 0);

        processWeaponizedShield(player);
    }

    private static void processWeaponizedShield(Player player) {
        UUID playerUUID = player.getUUID();

        List<LivingEntity> effectCenters;
        if (!ShieldTransferManager.shouldProtectPlayer(player)) {
            effectCenters = ShieldTransferManager.getProtectedEntities(playerUUID, player.getLevel());
        } else {
            effectCenters = List.of(player);
        }

        double shieldEffectRadius = AttributeManager.getGroupAttribute(playerUUID, "shield_effect_radius");
        var values = DefsQueries.mechanicValues(player.getServer(), playerUUID, "weaponized_shield_items");
        double baseRadius = values.get("radius", MechanicValueDefs.defaultValueOf("weaponized_shield_items", "radius", 4));
        double radius = baseRadius * shieldEffectRadius;

        double shieldEffect = AttributeManager.getGroupAttribute(playerUUID, "shield_effect");
        float baseVulnerability = (float) values.get("vulnerability", MechanicValueDefs.defaultValueOf("weaponized_shield_items", "vulnerability", 0.2));
        float vulnerabilityValue = (float)(baseVulnerability * shieldEffect);

        Set<UUID> currentTargets = new HashSet<>();

        for (LivingEntity center : effectCenters) {
            if (center == null || !center.isAlive()) {
                continue;
            }

            AABB boundingBox = center.getBoundingBox().inflate(radius);
            // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段；
            // 易伤按生物结算（每个父实体只记一次）
            for (MultipartHitScan.Hit hit : MultipartHitScan.collectShieldHits(
                    player.getLevel(), boundingBox, center.position(),
                    entity -> isValidTarget((LivingEntity) entity, player),
                    boundingBox::intersects)) {
                LivingEntity target = hit.target();
                UUID targetUUID = target.getUUID();
                if (currentTargets.add(targetUUID)) {
                    LinkedHashMap<UUID, Float> owners = SOURCES.computeIfAbsent(targetUUID, ignored -> new LinkedHashMap<>());
                    owners.remove(playerUUID);
                    owners.put(playerUUID, vulnerabilityValue);
                    applyVulnerability(target, vulnerabilityValue);
                }
            }
        }

        Set<UUID> previousTargets = PLAYER_VULNERABILITY_TARGETS.getOrDefault(playerUUID, Collections.emptySet());

        for (UUID targetUUID : previousTargets) {
            if (!currentTargets.contains(targetUUID)) {
                removeVulnerabilityForTarget(playerUUID, targetUUID);
            }
        }

        PLAYER_VULNERABILITY_TARGETS.put(playerUUID, currentTargets);
    }

    private static boolean isValidTarget(LivingEntity entity, Player player) {
        if (entity == null || !entity.isAlive()) {
            return false;
        }

        return HostileTargetManager.shouldAttackPlayer(entity, player);
    }

    private static void applyVulnerability(LivingEntity target, float vulnerabilityValue) {
        VulnerabilityApplyEvent event = new VulnerabilityApplyEvent(
            VULNERABILITY_NAME,
            vulnerabilityValue,
            target,
            false
        );
        GyBuses.INTERNAL.post(event);
    }

    private static void removeVulnerabilityForTarget(UUID playerUUID, UUID targetUUID) {
        var owners = SOURCES.get(targetUUID);
        if (owners == null || owners.remove(playerUUID) == null) return;
        Float remaining = null;
        for (Float value : owners.values()) remaining = value;
        if (owners.isEmpty()) SOURCES.remove(targetUUID);
        VulnerabilityManager.withdrawSource(targetUUID, VULNERABILITY_NAME, remaining);
    }

    private static void clearAllVulnerabilities(UUID playerUUID) {
        Set<UUID> targets = PLAYER_VULNERABILITY_TARGETS.remove(playerUUID);
        if (targets != null) {
            for (UUID targetUUID : targets) {
                removeVulnerabilityForTarget(playerUUID, targetUUID);
            }
        }
    }

    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID playerUUID = event.getPlayerUUID();

        boolean hasWeaponizedShield = false;

        // 已装备物品 = 光点核心存储 + Curios 饰品栏（光点核心内容扩展）
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (!DisableSystem.isItemDisabled(playerUUID, stack) && Config.isWeaponizedShieldItem(stack.getItem())) {
                hasWeaponizedShield = true;
                break;
            }
        }

        if (hasWeaponizedShield) {
            PLAYER_HAS_WEAPONIZED_SHIELD.add(playerUUID);
        } else {
            PLAYER_HAS_WEAPONIZED_SHIELD.remove(playerUUID);
            clearAllVulnerabilities(playerUUID);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clearPlayerData(player.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clearAllData();
    }

    public static void clearPlayerData(UUID playerUUID) {
        PLAYER_HAS_WEAPONIZED_SHIELD.remove(playerUUID);
        clearAllVulnerabilities(playerUUID);
        TICK_COUNTER.remove(playerUUID);
    }

    public static void clearAllData() {
        PLAYER_HAS_WEAPONIZED_SHIELD.clear();
        PLAYER_VULNERABILITY_TARGETS.forEach((playerUUID, targets) -> {
            for (UUID targetUUID : targets) {
                removeVulnerabilityForTarget(playerUUID, targetUUID);
            }
        });
        PLAYER_VULNERABILITY_TARGETS.clear();
        SOURCES.clear();
        TICK_COUNTER.clear();
    }
}
