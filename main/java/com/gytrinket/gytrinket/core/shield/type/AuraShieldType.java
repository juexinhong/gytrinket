package com.gytrinket.gytrinket.core.shield.type;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.burn.BurnManager;
import com.gytrinket.gytrinket.core.burn.IBurnSource;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.ShieldValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretVariantManager;
import com.gytrinket.gytrinket.core.ignite.IIgniteSource;
import com.gytrinket.gytrinket.core.ignite.IgniteManager;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.util.*;

public class AuraShieldType implements IShieldType {

    /** 实例状态分桶：键 = playerUUID + "|" + itemId（护盾类型数值每物品实例独立） */
    private static final Map<String, Boolean> AURA_DAMAGING = new HashMap<>();
    /** tick 计数：键 = playerUUID + "|" + itemId（每物品实例独立计数；同物品多件共享计数，数值相同等效叠加触发） */
    private static final Map<String, Integer> TICK_COUNTERS = new HashMap<>();

    /** 实例状态键：UUID 与 itemId 均不含 '|'，前缀匹配可安全清理某玩家全部实例 */
    private static String instanceKey(UUID playerUUID, String itemId) {
        return playerUUID + "|" + itemId;
    }

    /**
     * 实例级激活条件：该物品的光环护盾池实例存在且有池量。
     * 实例破裂（池量归零）或实例不存在（物品卸下/禁用）→ 效果关闭
     */
    private static boolean isInstancePoolEmpty(UUID playerUUID, String itemId) {
        return ShieldManager.isInstancePoolEmpty(playerUUID, itemId, "aura");
    }

    private static class AuraBurnSource implements IBurnSource {
        private final Player player;

        public AuraBurnSource(Player player) {
            this.player = player;
        }

        @Override
        public net.minecraft.world.entity.Entity getInitiator() {
            return player;
        }

        @Override
        public String getName() {
            return "AuraShield";
        }
    }

    private static class AuraIgniteSource implements IIgniteSource {
        private final Player player;

        public AuraIgniteSource(Player player) {
            this.player = player;
        }

        @Override
        public net.minecraft.world.entity.Entity getInitiator() {
            return player;
        }

        @Override
        public String getName() {
            return "AuraShield";
        }
    }

    @Override
    public String getName() {
        return "aura";
    }

    @Override
    public boolean isCompatible() {
        return false;
    }

    @Override
    public void onRemoved(Player player) {
        if (player.level().isClientSide) return;
        UUID uuid = player.getUUID();
        clearPlayerData(uuid);
        if (player instanceof ServerPlayer serverPlayer) {
            NetworkHandler.sendShieldSyncToPlayer(serverPlayer,
                ShieldManager.getCurrentShield(uuid), ShieldManager.getMaxShield(uuid));
        }
    }

    @Override
    public void onTick(Player player, ItemStack source) {
        if (player.level().isClientSide) {
            return;
        }

        UUID uuid = player.getUUID();
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(source.getItem()).toString();
        String itemKey = instanceKey(uuid, itemId);

        double currentShield = ShieldManager.getCurrentShield(uuid);
        if (currentShield <= 0 || isInstancePoolEmpty(uuid, itemId)) {
            boolean wasDamaging = Boolean.TRUE.equals(AURA_DAMAGING.remove(itemKey));
            TICK_COUNTERS.remove(itemKey);
            if (wasDamaging && player instanceof ServerPlayer serverPlayer) {
                NetworkHandler.sendShieldSyncToPlayer(serverPlayer, currentShield, ShieldManager.getMaxShield(uuid));
            }
            return;
        }

        int tickCounter = TICK_COUNTERS.getOrDefault(itemKey, 0) + 1;
        int triggerFrequency = Math.max(1, (int) DefsManager.resolveShieldTypeValueForItem(player.getServer(), itemId,
                "aura", "trigger_frequency", ShieldValueDefs.defaultValueOf("aura", "trigger_frequency", 5.0)));
        if (tickCounter < triggerFrequency) {
            TICK_COUNTERS.put(itemKey, tickCounter);
            return;
        }
        TICK_COUNTERS.put(itemKey, 0);

        List<LivingEntity> effectCenters;
        if (!ShieldTransferManager.shouldProtectPlayer(player)) {
            effectCenters = ShieldTransferManager.getProtectedEntities(player.getUUID(), player.level());
        } else {
            effectCenters = List.of(player);
        }

        double shieldEffectRadius = AttributeManager.getGroupAttribute(player.getUUID(), "shield_effect_radius");
        double baseRadius = Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(player.getServer(), itemId,
                "aura", "radius", ShieldValueDefs.defaultValueOf("aura", "radius", 3.5)));
        double radius = baseRadius * shieldEffectRadius;

        int hitCount = 0;

        Map<LivingEntity, Double> chargeWeightPerTarget = new HashMap<>();

        for (LivingEntity center : effectCenters) {
            if (center == null || !center.isAlive()) {
                continue;
            }

            double centerRadius = radius * TurretVariantManager.getPointDefenseShieldRadiusMultiplier(center);
            double centerPower = TurretVariantManager.getPointDefenseShieldPowerMultiplier(center);
            AABB broadBox = ShieldRangeUtil.cylinderBroadBox(center, centerRadius);
            // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段；
            // 采用精确圆柱体与碰撞箱相交判定（半径 = centerRadius，高度 = 身高 × 1.5，以脚底为中心正负各一半）
            List<MultipartHitScan.Hit> hits = MultipartHitScan.collectInRegion(
                player.level(), broadBox, center.position(),
                entity -> isValidTarget((LivingEntity) entity, center),
                box -> ShieldRangeUtil.intersectsCylinder(center, centerRadius, box),
                false);

            for (MultipartHitScan.Hit hit : hits) {
                chargeWeightPerTarget.merge(hit.target(), centerPower, Double::sum);
            }
            hitCount += hits.size();
        }

        boolean hasEnemies = hitCount > 0;
        AURA_DAMAGING.put(itemKey, hasEnemies);

        // 同步auraDamaging到客户端：光环渲染贴图透明度由客户端damaging状态驱动，
        // 若不同步，客户端10刻确认超时后会将damaging置false，导致纯光环攻击时贴图不显示。
        // 光环触发频率默认5刻（< 客户端超时10刻），每次触发同步即可保持贴图可见。
        if (player instanceof ServerPlayer serverPlayer) {
            NetworkHandler.sendShieldSyncToPlayer(serverPlayer,
                ShieldManager.getCurrentShield(uuid), ShieldManager.getMaxShield(uuid));
        }

        if (!hasEnemies) return;
        double chargeRate = Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(player.getServer(), itemId,
                "aura", "damage", ShieldValueDefs.defaultValueOf("aura", "damage", 0.75)));
        float charge = (float) (chargeRate * AttributeManager.getGroupAttribute(uuid, "shield_effect"));
        double cost = Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(player.getServer(), itemId,
                "aura", "shield_cost", ShieldValueDefs.defaultValueOf("aura", "shield_cost", 0.042)));
        IBurnSource burnSource = new AuraBurnSource(player);
        for (Map.Entry<LivingEntity, Double> entry : chargeWeightPerTarget.entrySet()) {
            BurnManager.applyBurnCharge(entry.getKey(), (float) (entry.getValue() * charge), burnSource);
        }

        IIgniteSource igniteSource = new AuraIgniteSource(player);
        for (LivingEntity target : chargeWeightPerTarget.keySet()) {
            IgniteManager.applyIgnite(target, igniteSource, "AuraShield", false);
        }

        DamageSource shieldSelfDamage = ModDamageTypes.getShieldSelfDamageSource(player.level());
        player.hurt(shieldSelfDamage, (float) (cost * hitCount));
    }

    private boolean isValidTarget(LivingEntity entity, LivingEntity center) {
        if (entity == center) {
            return false;
        }

        if (entity instanceof Player targetPlayer) {
            if (!HostileTargetManager.shouldAttackPlayer(center, targetPlayer)) {
                return false;
            }
        }

        if (center instanceof Player centerPlayer) {
            return HostileTargetManager.shouldAttackPlayer(entity, centerPlayer);
        }

        UUID ownerUUID = ShieldTransferManager.getShieldOwnerUUID(center);
        if (ownerUUID != null) {
            Player owner = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayer(ownerUUID);
            if (owner != null) {
                return HostileTargetManager.shouldAttackPlayer(entity, owner);
            }
        }

        return false;
    }

    /** 玩家全部 aura 实例任一处于攻击状态（HUD/聚合显示用） */
    public static boolean isAuraDamaging(UUID playerUUID) {
        String prefix = playerUUID + "|";
        for (Map.Entry<String, Boolean> e : AURA_DAMAGING.entrySet()) {
            if (e.getKey().startsWith(prefix) && Boolean.TRUE.equals(e.getValue())) {
                return true;
            }
        }
        return false;
    }

    /** 单实例查询：仅查询该物品实例的攻击状态（同步/渲染按实例独立） */
    public static boolean isAuraDamagingForItem(UUID playerUUID, String itemId) {
        return AURA_DAMAGING.getOrDefault(instanceKey(playerUUID, itemId), false);
    }

    public static void clearPlayerData(UUID playerUUID) {
        String prefix = playerUUID + "|";
        AURA_DAMAGING.keySet().removeIf(key -> key.startsWith(prefix));
        TICK_COUNTERS.keySet().removeIf(key -> key.startsWith(prefix));
    }

    public static void clearAllData() {
        AURA_DAMAGING.clear();
        TICK_COUNTERS.clear();
    }
}
