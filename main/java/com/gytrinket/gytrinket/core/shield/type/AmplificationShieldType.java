package com.gytrinket.gytrinket.core.shield.type;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.ShieldValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretVariantManager;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.network.packet.AmplifierLinksPayload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 增幅护盾类型
 * <p>
 * 功能：
 * 1. 当玩家有护盾值时，提供基础攻击伤害加成（20%独立乘区）
 * 2. 每5刻检测玩家或被保护实体周围的威胁实体（敌对生物、危险物）
 * 3. 每个威胁实体提供固定伤害加成（5%），并按敌人最大生命提供额外加成（每点+1%）
 * 4. 攻击伤害加成上限为100%
 * 5. 当有护盾值时，提供移动速度独立乘区加成（受护盾效果影响，不受威胁数量影响）
 * <p>
 * 属性影响：
 * - shield_effect 属性组：影响基础加成、上限和移动速度加成
 * - shield_effect_radius 属性组：影响检测半径
 * <p>
 * 伤害加成施加方式：
 * - 玩家：通过 AttributeManager 动态属性（类似幽灵机身的伤害修改机制），
 *   与其他动态属性（如幽灵机身）按独立乘区叠加
 * - 护盾移植时：被保护实体为玩家时同样使用动态属性；非玩家实体（构造体/其他生物）
 *   回退为原版 ATTACK_DAMAGE 修饰符
 * <p>
 * 护盾移植支持：
 * - 当护盾移植时，在被保护实体位置检测威胁
 * - 攻击伤害通过动态属性/修饰符施加，移动速度修饰符直接施加在被保护实体上
 */
public class AmplificationShieldType implements IShieldType {

    /** 动态属性命名空间（用于 AttributeManager 动态属性，与其他系统独立叠加） */
    private static final String NAMESPACE = "amplification_shield";

    /** 攻击伤害独立乘区属性名（与幽灵机身共用同一属性，按乘区叠加） */
    private static final String ATTR_DAMAGE_INDEPENDENT = "attack_damage_independent";

    /** 移动速度独立乘区属性名（玩家经属性池施加，面板可显示；非玩家实体回退原版修饰符） */
    private static final String ATTR_MOVEMENT_SPEED_INDEPENDENT = "movement_speed_independent";

    /** 追踪的威胁实体：实例键 -> 威胁实体集合（每物品实例独立） */
    private static final Map<String, Set<Entity>> TRACKED_THREAT_ENTITIES = new HashMap<>();

    /** 按锚点实体分桶的威胁实体：实例键 -> (锚点实体ID -> 该锚点周围威胁实体集合)，用于护盾移植后正确锚定视觉连线 */
    private static final Map<String, Map<Integer, Set<Entity>>> TRACKED_ANCHOR_THREATS = new HashMap<>();

    /** 计时器：实例键 -> 刻数 */
    private static final Map<String, Integer> TICK_COUNTER = new HashMap<>();

    /** 增幅进度（0~1，按实例存，玩家级取最大值）：客户端渲染亮度的驱动值，0=无危险物/仅基础增幅，1=达到增幅上限 */
    private static final Map<String, Double> INSTANCE_PROGRESS = new HashMap<>();

    /** 每实例最近一次计算的伤害加成（玩家级聚合求和后施加） */
    private static final Map<String, Double> INSTANCE_DAMAGE_BONUS = new HashMap<>();

    /** 每实例最近一次计算的移动速度加成（玩家级聚合求和后施加） */
    private static final Map<String, Double> INSTANCE_MOVE_SPEED_BONUS = new HashMap<>();

    /** 威胁检测间隔（刻） */
    private static final int CHECK_INTERVAL = 5;

    /** 攻击伤害修饰符ID（仅用于非玩家实体回退） */
    private static final ResourceLocation ATTACK_DAMAGE_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath("gytrinket", "amplification_shield_attack_damage");

    /** 移动速度修饰符ID */
    public static final ResourceLocation MOVEMENT_SPEED_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath("gytrinket", "amplification_shield_movement_speed");

    /** 获取当前服务端（护盾数值解析用，离线/null 时回退 Config 默认） */
    private static net.minecraft.server.MinecraftServer currentServer() {
        return net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
    }

    /** 物品实例状态键（UUID 与 itemId 均不含 '|'，可安全拼接） */
    private static String instanceKey(UUID playerUUID, ItemStack source) {
        return playerUUID + "|" + BuiltInRegistries.ITEM.getKey(source.getItem());
    }

    /** 按玩家前缀清理全部实例槽位（onRemoved 无 source 上下文，采用玩家级清理） */
    private static void clearInstanceSlots(UUID playerUUID) {
        String prefix = playerUUID + "|";
        TRACKED_THREAT_ENTITIES.keySet().removeIf(key -> key.startsWith(prefix));
        TRACKED_ANCHOR_THREATS.keySet().removeIf(key -> key.startsWith(prefix));
        TICK_COUNTER.keySet().removeIf(key -> key.startsWith(prefix));
        INSTANCE_PROGRESS.keySet().removeIf(key -> key.startsWith(prefix));
        INSTANCE_DAMAGE_BONUS.keySet().removeIf(key -> key.startsWith(prefix));
        INSTANCE_MOVE_SPEED_BONUS.keySet().removeIf(key -> key.startsWith(prefix));
    }

    /** 按实例键清理单实例槽位（实例破裂失活：进度归零 → 客户端贴图随确认超时淡出） */
    private static void clearInstanceSlot(UUID playerUUID, String instanceKey) {
        TRACKED_THREAT_ENTITIES.remove(instanceKey);
        TRACKED_ANCHOR_THREATS.remove(instanceKey);
        TICK_COUNTER.remove(instanceKey);
        INSTANCE_PROGRESS.remove(instanceKey);
        INSTANCE_DAMAGE_BONUS.remove(instanceKey);
        INSTANCE_MOVE_SPEED_BONUS.remove(instanceKey);
    }

    /**
     * 实例级激活条件：该物品的增幅护盾池实例存在且有池量。
     * 实例破裂（池量归零）或实例不存在（物品卸下/禁用）→ 效果关闭
     */
    private static boolean isInstancePoolEmpty(UUID playerUUID, String itemId) {
        return ShieldManager.isInstancePoolEmpty(playerUUID, itemId, "amplification");
    }

    /** 获取基础增幅值（按物品实例取值） */
    private static double getBaseAmplification(String itemId) {
        return Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(currentServer(), itemId,
                "amplification", "base_amplification",
                ShieldValueDefs.defaultValueOf("amplification", "base_amplification", 0.2)));
    }

    /** 获取每个威胁的固定增幅值（按物品实例取值） */
    private static double getThreatAmplification(String itemId) {
        return Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(currentServer(), itemId,
                "amplification", "threat_amplification",
                ShieldValueDefs.defaultValueOf("amplification", "threat_amplification", 0.2)));
    }

    /** 获取每个威胁按最大生命提供的增幅值（每点，按物品实例取值） */
    private static double getHealthAmplificationPerPoint(String itemId) {
        return Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(currentServer(), itemId,
                "amplification", "health_amplification_per_point",
                ShieldValueDefs.defaultValueOf("amplification", "health_amplification_per_point", 0.02)));
    }

    /** 获取最大增幅值（按物品实例取值） */
    private static double getMaxAmplification(String itemId) {
        return Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(currentServer(), itemId,
                "amplification", "max_amplification",
                ShieldValueDefs.defaultValueOf("amplification", "max_amplification", 1.0)));
    }

    /** 获取基础检测半径（按物品实例取值） */
    private static double getBaseRadius(String itemId) {
        return Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(currentServer(), itemId,
                "amplification", "check_radius",
                ShieldValueDefs.defaultValueOf("amplification", "check_radius", 5.0)));
    }

    /** 获取移动速度加成（按物品实例取值） */
    private static double getMovementSpeedBonus(String itemId) {
        return Math.max(0.0, DefsManager.resolveShieldTypeValueForItem(currentServer(), itemId,
                "amplification", "movement_speed_bonus",
                ShieldValueDefs.defaultValueOf("amplification", "movement_speed_bonus", 0.2)));
    }

    @Override
    public String getName() {
        return "amplification";
    }

    @Override
    public boolean isCompatible() {
        return false;
    }

    /**
     * 护盾类型被移除时调用
     * 清理修饰符和追踪数据
     */
    @Override
    public void onRemoved(Player player) {
        UUID playerUUID = player.getUUID();
        // 无 source 上下文，按玩家级清理（重新装备后由 tick 重算恢复）
        clearInstanceSlots(playerUUID);
        AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, ATTR_DAMAGE_INDEPENDENT);
        AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, ATTR_MOVEMENT_SPEED_INDEPENDENT);
        removeAttackDamageModifier(player);
        removeMovementSpeedModifier(player);

        // 移除被保护实体上的动态属性/修饰符
        for (LivingEntity protectedEntity : ShieldTransferManager.getProtectedEntities(playerUUID, player.level())) {
            if (protectedEntity instanceof Player targetPlayer) {
                AttributeManager.removeDynamicAttribute(targetPlayer.getUUID(), NAMESPACE, ATTR_DAMAGE_INDEPENDENT);
            } else {
                removeAttackDamageModifier(protectedEntity);
            }
            removeMovementSpeedModifier(protectedEntity);
        }

        // 同步失活状态到客户端，隐藏渲染贴图
        if (player instanceof ServerPlayer serverPlayer) {
            NetworkHandler.sendShieldSyncToPlayer(serverPlayer,
                ShieldManager.getCurrentShield(playerUUID), ShieldManager.getMaxShield(playerUUID));
        }
    }

    /**
     * 每刻更新（每物品实例独立运行）
     * 1. 检查护盾值，无护盾时清理修饰符
     * 2. 每5刻检测威胁实体（在玩家或被保护实体位置）
     * 3. 计算本实例加成并写入实例槽位，玩家级聚合求和后施加
     */
    @Override
    public void onTick(Player player, ItemStack source) {
        if (player.level().isClientSide) {
            return;
        }

        UUID playerUUID = player.getUUID();
        double currentShield = ShieldManager.getCurrentShield(playerUUID);

        if (currentShield <= 0) {
            // 无护盾时清理所有动态属性/修饰符与全部实例槽位
            deactivate(player);
            return;
        }

        String instanceKey = instanceKey(playerUUID, source);
        String itemId = BuiltInRegistries.ITEM.getKey(source.getItem()).toString();

        // [实例级闸门] 本实例护盾池量归零或实例不存在时：清空本实例槽位与进度并按剩余实例重算聚合加成。
        // 旧实现只检查玩家全局护盾值，其他实例有盾时破裂实例的效果（增伤/贴图）无法关闭
        if (isInstancePoolEmpty(playerUUID, itemId)) {
            boolean wasVisible = INSTANCE_PROGRESS.getOrDefault(instanceKey, 0.0) > 0;
            clearInstanceSlot(playerUUID, instanceKey);
            if (wasVisible && player instanceof ServerPlayer serverPlayer) {
                NetworkHandler.sendShieldSyncToPlayer(serverPlayer, currentShield, ShieldManager.getMaxShield(playerUUID));
            }
            applyAggregatedBonuses(player);
            return;
        }

        int tickCounter = TICK_COUNTER.getOrDefault(instanceKey, 0) + 1;
        boolean isCheckTick = tickCounter >= CHECK_INTERVAL;
        if (isCheckTick) {
            tickCounter = 0;
            updateThreatEntities(player, instanceKey, itemId);
            // 周期性同步增幅进度到客户端（客户端10刻确认超时，间隔5刻 < 10刻保持贴图可见）
            if (player instanceof ServerPlayer serverPlayer) {
                NetworkHandler.sendShieldSyncToPlayer(serverPlayer,
                    ShieldManager.getCurrentShield(playerUUID), ShieldManager.getMaxShield(playerUUID));
            }
        }
        TICK_COUNTER.put(instanceKey, tickCounter);

        // 计算本实例加成，写入实例槽位后玩家级聚合施加
        updateInstanceBonus(player, instanceKey, itemId);
        applyAggregatedBonuses(player);
    }

    /**
     * 无护盾时的清理：移除动态属性/修饰符，并按玩家前缀清空全部实例槽位
     */
    private void deactivate(Player player) {
        UUID playerUUID = player.getUUID();
        clearInstanceSlots(playerUUID);
        AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, ATTR_DAMAGE_INDEPENDENT);
        AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, ATTR_MOVEMENT_SPEED_INDEPENDENT);
        removeAttackDamageModifier(player);
        removeMovementSpeedModifier(player);
        for (LivingEntity protectedEntity : ShieldTransferManager.getProtectedEntities(playerUUID, player.level())) {
            if (protectedEntity instanceof Player targetPlayer) {
                AttributeManager.removeDynamicAttribute(targetPlayer.getUUID(), NAMESPACE, ATTR_DAMAGE_INDEPENDENT);
                AttributeManager.removeDynamicAttribute(targetPlayer.getUUID(), NAMESPACE, ATTR_MOVEMENT_SPEED_INDEPENDENT);
            } else {
                removeAttackDamageModifier(protectedEntity);
            }
            removeMovementSpeedModifier(protectedEntity);
        }
        // 同步失活状态到客户端，隐藏渲染贴图
        if (player instanceof ServerPlayer serverPlayer) {
            NetworkHandler.sendShieldSyncToPlayer(serverPlayer,
                ShieldManager.getCurrentShield(playerUUID), ShieldManager.getMaxShield(playerUUID));
        }
    }

    /**
     * 更新威胁实体列表（按实例独立检测，半径按该实例物品取值）
     * 检测玩家或被保护实体周围的敌对生物和危险物
     */
    private void updateThreatEntities(Player player, String instanceKey, String itemId) {
        UUID playerUUID = player.getUUID();
        Level level = player.level();

        double shieldEffectRadius = AttributeManager.getGroupAttribute(playerUUID, "shield_effect_radius");
        double radius = getBaseRadius(itemId) * shieldEffectRadius;

        Set<Entity> newThreats = new HashSet<>();
        Map<Integer, Set<Entity>> anchorThreats = new HashMap<>();

        // 获取需要检测威胁的实体（玩家或被保护实体）
        List<LivingEntity> targetEntities = new ArrayList<>();

        if (!ShieldTransferManager.shouldProtectPlayer(player)) {
            targetEntities.addAll(ShieldTransferManager.getProtectedEntities(playerUUID, level));
        } else {
            targetEntities.add(player);
        }

        // 在每个目标实体周围按圆柱范围检测威胁（半径 = radius，高度 = 身高 × 1.5，以脚底为中心正负各一半）
        for (LivingEntity targetEntity : targetEntities) {
            if (targetEntity == null || !targetEntity.isAlive()) {
                continue;
            }

            double entityRadius = radius * TurretVariantManager.getPointDefenseShieldRadiusMultiplier(targetEntity);
            AABB broadBox = ShieldRangeUtil.cylinderBroadBox(targetEntity, entityRadius);

            List<Entity> entities = level.getEntities(targetEntity, broadBox,
                entity -> HostileTargetManager.shouldAttackPlayer(entity, player)
                    && ShieldRangeUtil.intersectsCylinder(targetEntity, entityRadius, entity.getBoundingBox())
            );

            newThreats.addAll(entities);
            if (!entities.isEmpty()) {
                anchorThreats.put(targetEntity.getId(), new HashSet<>(entities));
            }
        }

        TRACKED_THREAT_ENTITIES.put(instanceKey, newThreats);
        TRACKED_ANCHOR_THREATS.put(instanceKey, anchorThreats);
    }

    /**
     * 计算单个实例的伤害/移动速度加成并写入实例槽位（数值按该实例物品取）
     * 伤害加成：基础加成 + 威胁加成，不超过上限
     * 威胁加成：每个敌人固定值 + 按敌人最大生命额外加成
     */
    private void updateInstanceBonus(Player player, String instanceKey, String itemId) {
        UUID playerUUID = player.getUUID();

        double shieldEffect = AttributeManager.getGroupAttribute(playerUUID, "shield_effect");

        // 计算基础加成和上限（受护盾效果属性影响）
        double baseBonus = getBaseAmplification(itemId) * shieldEffect;
        double maxBonus = getMaxAmplification(itemId) * shieldEffect;

        // 计算威胁加成：每个敌人固定5% + 按最大生命每点1%，总量不能超出上限
        Set<Entity> threats = TRACKED_THREAT_ENTITIES.getOrDefault(instanceKey, Collections.emptySet());
        double fixedThreat = getThreatAmplification(itemId);
        double healthThreat = getHealthAmplificationPerPoint(itemId);
        double threatBonus = 0;
        for (Entity threat : threats) {
            threatBonus += threatWeight(threat, fixedThreat, healthThreat);
        }

        // 计算总加成，不超过上限
        double totalBonus = baseBonus * (1 + threatBonus);
        totalBonus = Math.min(totalBonus, maxBonus);

        // 计算增幅进度（0~1）：按实例存，玩家级取最大值驱动渲染
        double progress = 0;
        double progressDenominator = maxBonus - baseBonus;
        if (progressDenominator > 0.0001) {
            progress = (totalBonus - baseBonus) / progressDenominator;
            progress = Math.max(0.0, Math.min(1.0, progress));
        }
        INSTANCE_PROGRESS.put(instanceKey, progress);

        // 计算移动速度加成（受护盾效果影响，不受威胁数量影响）
        INSTANCE_DAMAGE_BONUS.put(instanceKey, totalBonus);
        INSTANCE_MOVE_SPEED_BONUS.put(instanceKey, getMovementSpeedBonus(itemId) * shieldEffect);
    }

    private static double threatWeight(Entity threat, double fixedThreat, double healthThreat) {
        return fixedThreat + (threat instanceof LivingEntity living ? living.getMaxHealth() * healthThreat : 0);
    }

    /** A link's weight is the fraction of the amplification range that the target supplies by itself. */
    public static List<AmplifierLinksPayload.Link> getVisualLinks(ServerPlayer owner, List<String> activeItems) {
        return getVisualLinks(owner, owner.getId(), activeItems);
    }

    public static List<AmplifierLinksPayload.Link> getVisualLinks(ServerPlayer owner, int anchorId, List<String> activeItems) {
        Map<Entity, Double> strongest = new HashMap<>();
        for (String itemId : activeItems) {
            double base = getBaseAmplification(itemId);
            double range = getMaxAmplification(itemId) - base;
            if (base <= 0 || range <= 0) continue;

            double fixedThreat = getThreatAmplification(itemId);
            double healthThreat = getHealthAmplificationPerPoint(itemId);
            Map<Integer, Set<Entity>> byAnchor = TRACKED_ANCHOR_THREATS.get(owner.getUUID() + "|" + itemId);
            var threats = byAnchor != null ? byAnchor.getOrDefault(anchorId, Set.of()) : Set.<Entity>of();
            for (Entity threat : threats) {
                if (!threat.isAlive() || threat.level() != owner.level()) continue;
                double weight = base * threatWeight(threat, fixedThreat, healthThreat) / range;
                if (weight > 0 && Double.isFinite(weight)) strongest.merge(threat, weight, Math::max);
            }
        }
        return strongest.entrySet().stream()
                .sorted(Map.Entry.<Entity, Double>comparingByValue(Comparator.reverseOrder())
                        .thenComparingInt(entry -> entry.getKey().getId()))
                .limit(AmplifierLinksPayload.MAX_TARGETS)
                .map(entry -> new AmplifierLinksPayload.Link(entry.getKey().getId(), lineCount(entry.getValue())))
                .toList();
    }

    private static int lineCount(double weight) {
        int levels = AmplifierLinksPayload.MAX_LINES;
        return 1 + Math.min(levels - 1, (int) (Math.min(1, weight) * levels));
    }

    /** 汇总该玩家全部实例的加成（按实例键前缀匹配） */
    private static double sumInstanceBonuses(UUID playerUUID, Map<String, Double> bonuses) {
        String prefix = playerUUID + "|";
        double sum = 0;
        for (Map.Entry<String, Double> entry : bonuses.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                sum += entry.getValue();
            }
        }
        return sum;
    }

    /**
     * 玩家级聚合施加：全部实例的伤害/移动速度加成求和后施加到玩家或被保护实体
     * 玩家用动态属性施加（独立乘区），非玩家实体回退为原版修饰符
     */
    private void applyAggregatedBonuses(Player player) {
        UUID playerUUID = player.getUUID();
        double totalBonus = sumInstanceBonuses(playerUUID, INSTANCE_DAMAGE_BONUS);
        double movementSpeedBonus = sumInstanceBonuses(playerUUID, INSTANCE_MOVE_SPEED_BONUS);

        // 获取需要施加伤害加成的实体
        List<LivingEntity> targetEntities = new ArrayList<>();

        if (!ShieldTransferManager.shouldProtectPlayer(player)) {
            targetEntities.addAll(ShieldTransferManager.getProtectedEntities(playerUUID, player.level()));
            // 玩家自身不再获得伤害/移速加成，移除其动态属性与旧修饰符
            AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, ATTR_DAMAGE_INDEPENDENT);
            removeAttackDamageModifier(player);
            removeMovementSpeedModifier(player);
        } else {
            targetEntities.add(player);
        }

        // 给目标实体施加伤害加成：玩家用动态属性，非玩家回退原版修饰符
        for (LivingEntity targetEntity : targetEntities) {
            if (targetEntity == null || !targetEntity.isAlive()) {
                continue;
            }
            if (targetEntity instanceof Player targetPlayer) {
                AttributeManager.setDynamicAttribute(targetPlayer.getUUID(), NAMESPACE, ATTR_DAMAGE_INDEPENDENT, totalBonus);
                // 玩家移动速度同样走属性池（面板显示 + 统一施加）；移除旧直接修饰符避免叠加
                removeMovementSpeedModifier(targetPlayer);
                AttributeManager.setDynamicAttribute(targetPlayer.getUUID(), NAMESPACE, ATTR_MOVEMENT_SPEED_INDEPENDENT, movementSpeedBonus);
            } else {
                double powerMult = TurretVariantManager.getPointDefenseShieldPowerMultiplier(targetEntity);
                addAttackDamageModifier(targetEntity, totalBonus * powerMult);
                addMovementSpeedModifier(targetEntity, movementSpeedBonus * powerMult);
            }
        }
    }

    /**
     * 给实体添加攻击伤害修饰符
     * @param entity 目标实体
     * @param bonus 加成值（独立乘区，如0.2表示+20%）
     */
    private void addAttackDamageModifier(LivingEntity entity, double bonus) {
        AttributeInstance attribute = entity.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attribute == null) {
            return;
        }

        // 先移除旧修饰符
        removeAttackDamageModifier(entity);

        // 添加新修饰符（使用MULTIPLY_TOTAL，值需要-1因为原版会自动+1）
        AttributeModifier modifier = new AttributeModifier(
            ATTACK_DAMAGE_MODIFIER_ID,
            bonus,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
        );
        attribute.addTransientModifier(modifier);
    }

    /**
     * 移除实体的攻击伤害修饰符
     * @param entity 目标实体
     */
    private void removeAttackDamageModifier(LivingEntity entity) {
        AttributeInstance attribute = entity.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attribute == null) {
            return;
        }

        attribute.removeModifier(ATTACK_DAMAGE_MODIFIER_ID);
    }

    /**
     * 给实体添加移动速度修饰符
     * @param entity 目标实体
     * @param bonus 加成值（独立乘区，如0.2表示+20%）
     */
    private void addMovementSpeedModifier(LivingEntity entity, double bonus) {
        AttributeInstance attribute = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null) {
            return;
        }

        // 数值未变化且修饰符已存在时跳过（避免每刻重复移除/添加造成属性抖动）
        AttributeModifier existing = attribute.getModifier(MOVEMENT_SPEED_MODIFIER_ID);
        if (existing != null && existing.amount() == bonus) {
            return;
        }

        removeMovementSpeedModifier(entity);

        AttributeModifier modifier = new AttributeModifier(
            MOVEMENT_SPEED_MODIFIER_ID,
            bonus,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
        );
        attribute.addTransientModifier(modifier);
    }

    /**
     * 移除实体的移动速度修饰符
     * @param entity 目标实体
     */
    private void removeMovementSpeedModifier(LivingEntity entity) {
        AttributeInstance attribute = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null) {
            return;
        }

        attribute.removeModifier(MOVEMENT_SPEED_MODIFIER_ID);
    }

    /**
     * 查询增幅护盾的增幅进度（0~1），用于客户端渲染亮度
     * 多实例并存时取各实例进度的最大值
     * 0 = 无危险物/仅基础增幅，1 = 达到增幅上限
     * @param playerUUID 玩家UUID
     */
    public static double getProgress(UUID playerUUID) {
        String prefix = playerUUID + "|";
        double max = 0.0;
        for (Map.Entry<String, Double> entry : INSTANCE_PROGRESS.entrySet()) {
            if (entry.getKey().startsWith(prefix) && entry.getValue() > max) {
                max = entry.getValue();
            }
        }
        return max;
    }

    /** 单实例查询：该物品实例的增幅进度（0~1） */
    public static double getProgressForItem(UUID playerUUID, String itemId) {
        return INSTANCE_PROGRESS.getOrDefault(playerUUID + "|" + itemId, 0.0);
    }

    /**
     * 清理玩家数据
     * @param playerUUID 玩家UUID
     */
    public static void clearPlayerData(UUID playerUUID) {
        clearInstanceSlots(playerUUID);
    }

    /**
     * 清理所有数据
     */
    public static void clearAllData() {
        TRACKED_THREAT_ENTITIES.clear();
        TRACKED_ANCHOR_THREATS.clear();
        TICK_COUNTER.clear();
        INSTANCE_PROGRESS.clear();
        INSTANCE_DAMAGE_BONUS.clear();
        INSTANCE_MOVE_SPEED_BONUS.clear();
    }
}
