package com.gytrinket.gytrinket.core.modifier.player.health;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.modifier.ModifierHelper;
import com.gytrinket.gytrinket.event.AttributeDynamicChangeEvent;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = gytrinket.MODID)
public class PlayerHealthManager {



    private static final ResourceLocation HEALTH_BASE_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath("gytrinket", "health_base");
    private static final ResourceLocation HEALTH_PERCENT_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath("gytrinket", "health_percent");
    private static final ResourceLocation HEALTH_FLAT_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath("gytrinket", "health_flat");

    private static final Map<UUID, Float> PLAYER_MAX_HEALTH_MAP = new ConcurrentHashMap<>();
    /** 未加转化固定修正的乘后最大生命（转化机制的比较基准，避免从含修正的 maxHealth 反推失真） */
    private static final Map<UUID, Float> PLAYER_NO_FLAT_MAX_HEALTH_MAP = new ConcurrentHashMap<>();
    /**
     * 生命锁定后的当前生命软上限缓存：最大生命 + 对应软上限。
     * 最大生命未变时直接复用，避免每 tick 重算属性组；生命锁定属性变化时由 applyHealthModifiers 主动刷新。
     */
    private static final Map<UUID, HealthCapCache> PLAYER_HEALTH_CAP_CACHE = new ConcurrentHashMap<>();

    private record HealthCapCache(float maxHealth, float healthCap) {
    }

    @SubscribeEvent
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID playerUUID = event.getPlayerUUID();

        ServerPlayer player = event.getPlayer();
        if (player == null) {
            var server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            player = server.getPlayerList().getPlayer(playerUUID);
        }
        if (player == null || !player.isAlive()) {
            return;
        }

        applyHealthModifiers(playerUUID, player);
    }

    @SubscribeEvent
    public static void onAttributeDynamicChange(AttributeDynamicChangeEvent event) {
        UUID playerUUID = event.getPlayerUUID();
        String attrName = event.getAttributeName();

        if (!attrName.equals("player_health") && !attrName.equals("player_health_percent") && !attrName.equals("player_health_independent")
                && !attrName.equals("player_health_flat")
                && !attrName.equals("player_health_lock")
                && !attrName.equals("player_health_lock_percent")
                && !attrName.equals("player_health_lock_independent")) {
            return;
        }

        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }

        ServerPlayer player = server.getPlayerList().getPlayer(playerUUID);
        if (player == null || !player.isAlive()) {
            return;
        }

        applyHealthModifiers(playerUUID, player);
    }

    /**
     * 计算并应用生命修饰符：
     * 底数/百分比乘区（player_health、player_health_percent、player_health_independent）
     * + 转化固定修正 player_health_flat（POST_ADD 语义："在所有计算之后加固定值"）。
     * <p>
     * 固定修正经 ADD_MULTIPLIED_TOTAL 反推实现：最终 = noFlat × (1 + flat/noFlat) = noFlat + flat，
     * 其中 noFlat 为底数/乘区修饰符加入后、固定修正加入前的属性现值（含其他模组修饰符）。
     * noFlat 作为比较基准记录，供转化机制直接读取（避免从含修正的 maxHealth 反推导致的除零/失真）。
     */
    private static void applyHealthModifiers(UUID playerUUID, ServerPlayer player) {
        double healthBase = AttributeManager.getPlayerAttribute(playerUUID, "player_health");
        double healthPercent = AttributeManager.getPlayerAttribute(playerUUID, "player_health_percent");
        double healthIndependent = AttributeManager.getPlayerAttribute(playerUUID, "player_health_independent");
        double healthFlat = AttributeManager.getPlayerAttribute(playerUUID, "player_health_flat");

        double totalMultiplier = healthPercent * healthIndependent;

        AttributeInstance attribute = player.getAttribute(Attributes.MAX_HEALTH);
        if (attribute == null) {
            return;
        }

        ModifierHelper.removeAllModModifiers(attribute);

        if (healthBase != 0) {
            AttributeModifier baseModifier = new AttributeModifier(HEALTH_BASE_MODIFIER_ID, healthBase, AttributeModifier.Operation.ADD_VALUE);
            attribute.addTransientModifier(baseModifier);
        }

        if (totalMultiplier != 1.0) {
            AttributeModifier percentModifier = new AttributeModifier(HEALTH_PERCENT_MODIFIER_ID, totalMultiplier - 1, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
            attribute.addTransientModifier(percentModifier);
        }

        // 未加转化固定修正的乘后值（转化机制比较基准）：直接读属性现值——
        // 本模组底数/乘区修饰符已加入，其他模组的生命修饰符天然保留在内
        double noFlat = attribute.getValue();

        // 转化固定修正：final = noFlat + flat，经 ADD_MULTIPLIED_TOTAL 反推为末尾固定加法
        if (healthFlat != 0 && noFlat > 0.0001) {
            AttributeModifier flatModifier = new AttributeModifier(HEALTH_FLAT_MODIFIER_ID, healthFlat / noFlat, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            attribute.addTransientModifier(flatModifier);
        }

        float maxHealth = player.getMaxHealth();
        PLAYER_MAX_HEALTH_MAP.put(playerUUID, maxHealth);
        PLAYER_NO_FLAT_MAX_HEALTH_MAP.put(playerUUID, (float) noFlat);

        // 生命锁定：只压低当前生命的软上限，最大生命（含其他模组修饰符）保持原值，
        // 因此按最大生命计数的效果（转化、恢复基数、护盾增幅等）不受锁定影响。
        float healthCap = computeHealthCap(playerUUID, maxHealth);
        cacheHealthCap(playerUUID, maxHealth, healthCap);
        if (player.getHealth() > healthCap) {
            player.setHealth(healthCap);
        }
    }

    /**
     * 计算锁定后的当前生命软上限：
     * 锁定值 = 最大生命 × [(1 + Σ百分比) × Π(1 + 独立乘区) - 1] + 底数，
     * 底数在百分比/独立乘区之后额外锁定，不参与乘区缩放。
     * 软上限 = 最大生命 - 锁定值，最大生命本身不变。
     */
    private static float computeHealthCap(UUID playerUUID, float maxHealth) {
        double locked = AttributeManager.getGroupLockAmount(playerUUID, "player_health_lock", maxHealth);
        return (float) Math.max(0.0, maxHealth - locked);
    }

    private static void cacheHealthCap(UUID playerUUID, float maxHealth, float healthCap) {
        PLAYER_HEALTH_CAP_CACHE.put(playerUUID, new HealthCapCache(maxHealth, healthCap));
    }

    /** 获取玩家当前生命软上限（缓存值；未计算时回退最大生命） */
    public static float getPlayerHealthCap(UUID playerUUID) {
        HealthCapCache cache = PLAYER_HEALTH_CAP_CACHE.get(playerUUID);
        return cache != null ? cache.healthCap() : getPlayerMaxHealth(playerUUID);
    }

    /**
     * 获取玩家当前生命软上限。
     * <p>
     * 热路径：最大生命未变化时直接复用缓存，只有最大生命变化或缓存缺失才重算属性组。
     * 生命锁定属性本身变化时，{@code applyHealthModifiers} 会主动更新缓存。
     */
    public static float getPlayerHealthCap(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        float maxHealth = player.getMaxHealth();
        HealthCapCache cache = PLAYER_HEALTH_CAP_CACHE.get(playerUUID);
        if (cache != null && Float.compare(cache.maxHealth(), maxHealth) == 0) {
            return cache.healthCap();
        }

        float cap = computeHealthCap(playerUUID, maxHealth);
        cacheHealthCap(playerUUID, maxHealth, cap);
        return cap;
    }

    /** 通用 Player 入口：服务端玩家实时重算，其他情况回退缓存 */
    public static float getPlayerHealthCap(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return getPlayerHealthCap(serverPlayer);
        }
        return getPlayerHealthCap(player.getUUID());
    }

    /** 将当前生命钳制到锁定后的软上限 */
    public static void clampHealth(ServerPlayer player) {
        float cap = getPlayerHealthCap(player);
        if (player.getHealth() > cap) {
            player.setHealth(cap);
        }
    }

    /**
     * 每 tick 兜底钳制：覆盖 /sethealth、其他模组 setHealth、最大生命变化等不经过 heal 的路径。
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive()) {
            return;
        }
        clampHealth(player);
    }

    /**
     * 治疗/回血入口限制：不允许治疗把当前生命推高到软上限之上。
     * 放在 LOWEST：其他模组对治疗量的增减先结算，最后再做锁定钳制。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingHeal(LivingHealEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        float cap = getPlayerHealthCap(player);
        float allowed = cap - player.getHealth();
        if (allowed <= 0) {
            event.setCanceled(true);
        } else if (event.getAmount() > allowed) {
            event.setAmount(allowed);
        }
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        AttributeInstance attribute = event.getEntity().getAttribute(Attributes.MAX_HEALTH);
        ModifierHelper.removeAllModModifiers(attribute);
        PLAYER_HEALTH_CAP_CACHE.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        UUID playerUUID = player.getUUID();
        Float maxHealth = PLAYER_MAX_HEALTH_MAP.get(playerUUID);

        if (maxHealth != null && maxHealth > 0) {
            // 重生回满时也要受生命锁定限制（锁定部分不可用）
            player.setHealth(Math.min(maxHealth, getPlayerHealthCap(player)));
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID playerUUID = player.getUUID();
        PLAYER_MAX_HEALTH_MAP.remove(playerUUID);
        PLAYER_NO_FLAT_MAX_HEALTH_MAP.remove(playerUUID);
        PLAYER_HEALTH_CAP_CACHE.remove(playerUUID);
    }

    public static float getPlayerMaxHealth(UUID playerUUID) {
        return PLAYER_MAX_HEALTH_MAP.getOrDefault(playerUUID, 20.0f);
    }

    /** 未加转化固定修正的乘后最大生命（转化机制比较基准用） */
    public static float getNoFlatMaxHealth(UUID playerUUID) {
        return PLAYER_NO_FLAT_MAX_HEALTH_MAP.getOrDefault(playerUUID, 20.0f);
    }

    /**
     * 计算自然恢复使用的恢复基数（有限资源制）：
     * <p>
     * 1. 取玩家 MAX_HEALTH 属性值并剔除本模组的生命修饰符（其他模组的修饰符保留），
     *    得到"原版最大生命值"：高于 20 时限为 20，低于 20 则使用低值；
     * 2. 再叠加本模组的生命修改属性：
     *    (原版最大生命 + player_health) × player_health_percent × player_health_independent + player_health_flat。
     * <p>
     * 例：原版最大生命 20（其他模组 +20 不计入，限为 20），本模组 45% 生命提升 -> 20 × 1.45 = 29。
     * <p>
     * 注意：这是“最大生命”口径，不含 player_health_lock 的当前生命软上限——
     * 锁定不修改最大生命，按最大生命计数的恢复基数也就不受锁定影响。
     */
    public static double getNaturalRecoveryMaxHealth(UUID playerUUID, ServerPlayer player) {
        AttributeInstance attribute = player.getAttribute(Attributes.MAX_HEALTH);
        double vanillaMax = 20.0;
        if (attribute != null) {
            double base = attribute.getBaseValue();
            double multipliedBase = 1.0;
            double multipliedTotal = 1.0;
            for (AttributeModifier modifier : attribute.getModifiers()) {
                if (modifier.id().getNamespace().equals(gytrinket.MODID)) continue;
                switch (modifier.operation()) {
                    case ADD_VALUE -> base += modifier.amount();
                    case ADD_MULTIPLIED_BASE -> multipliedBase *= 1.0 + modifier.amount();
                    case ADD_MULTIPLIED_TOTAL -> multipliedTotal *= 1.0 + modifier.amount();
                }
            }
            // 原版最大生命值：高于 20 限为 20，低于 20 使用低值
            vanillaMax = Math.min(base * multipliedBase * multipliedTotal, 20.0);
        }

        double healthBase = AttributeManager.getPlayerAttribute(playerUUID, "player_health");
        double percentMultiplier = AttributeManager.getPlayerAttribute(playerUUID, "player_health_percent")
                * AttributeManager.getPlayerAttribute(playerUUID, "player_health_independent");
        return (vanillaMax + healthBase) * percentMultiplier
                + AttributeManager.getPlayerAttribute(playerUUID, "player_health_flat");
    }

    public static void clearPlayerData(UUID playerUUID) {
        PLAYER_MAX_HEALTH_MAP.remove(playerUUID);
        PLAYER_NO_FLAT_MAX_HEALTH_MAP.remove(playerUUID);
        PLAYER_HEALTH_CAP_CACHE.remove(playerUUID);
    }

    public static void clearAllData() {
        PLAYER_MAX_HEALTH_MAP.clear();
        PLAYER_NO_FLAT_MAX_HEALTH_MAP.clear();
        PLAYER_HEALTH_CAP_CACHE.clear();
    }
}
