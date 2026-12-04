package com.gy_mod.gy_trinket.core.entity.construct;

import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.attribute.AttributeManager;
import com.gy_mod.gy_trinket.core.attribute.AttributeType;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.drone.DroneConstructTypes;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.MothershipManager;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretConstructTypes;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanConstructEntity;
import com.gy_mod.gy_trinket.core.entity.construct.wingman.WingmanConstructTypes;
import com.gy_mod.gy_trinket.core.modifier.ModifierHelper;
import com.gy_mod.gy_trinket.event.PlayerAttributesCalculatedEvent;
import com.gy_mod.gy_trinket.event.PlayerLightPointStoreChangedEvent;
import com.gy_mod.gy_trinket.gytrinket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class ConstructAttributeApplier {

    private static final ResourceLocation CONSTRUCT_HEALTH_MODIFIER_ID = new ResourceLocation("gytrinket", "construct_health_addition");
    private static final ResourceLocation CONSTRUCT_HEALTH_PERCENT_MODIFIER_ID = new ResourceLocation("gytrinket", "construct_health_percent");
    private static final ResourceLocation CONSTRUCT_DAMAGE_MODIFIER_ID = new ResourceLocation("gytrinket", "construct_damage_addition");
    private static final ResourceLocation CONSTRUCT_DAMAGE_PERCENT_MODIFIER_ID = new ResourceLocation("gytrinket", "construct_damage_percent");

    private static final Map<UUID, Map<String, Double>> PLAYER_CONSTRUCT_ATTR_CACHE = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onLightPointStoreChanged(PlayerLightPointStoreChangedEvent event) {
        UUID playerUUID = event.getPlayerUUID();
        ServerPlayer player = ServerLifecycleHooks.getCurrentServer() != null
                ? ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayer(playerUUID)
                : null;
        if (player == null) {
            return;
        }

        refreshForPlayer(playerUUID, player);
    }

    // ===== 事件监听（LOW 优先级：确保动态属性提供者先执行） =====

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        ServerPlayer player = event.getPlayer();
        if (player == null) return;

        UUID playerUUID = player.getUUID();

        if (event.isFullRecalculation()) {
            // 全量重算：刷新所有构造体
            refreshForPlayer(playerUUID, player);
        } else {
            // 局部重算：仅刷新受影响的构造体类型
            partialRefreshForPlayer(playerUUID, player, event.getDirtyAttributes());
        }
    }

    public static void refreshForPlayer(UUID playerUUID, ServerPlayer player) {
        // 先更新蜂群溢出倍率（基于数量上限，非当前数量），确保随后应用属性时蜂群立即使用最新倍率
        updateSwarmOverflowMultiplier(playerUUID);

        Map<String, Double> constructAttrs = computeConstructAttributes(playerUUID);
        PLAYER_CONSTRUCT_ATTR_CACHE.put(playerUUID, constructAttrs);
        applyAttributesToConstructs(playerUUID, player, constructAttrs);
    }

    /**
     * 计算蜂群数量上限的溢出倍率并存储到 MothershipManager。
     * <p>
     * 仅在属性重算时调用：溢出倍率跟随数量上限变化，而非当前蜂群数量。
     * 当原始上限 > 极限值时，溢出倍率 = 原始上限 / 极限值，用于放大每只蜂群的属性和易伤值。
     */
    private static void updateSwarmOverflowMultiplier(UUID playerUUID) {
        int swarmLimit = Config.getSwarmCountLimit();
        if (swarmLimit <= 0) {
            MothershipManager.setOverflowMultiplier(playerUUID, 1.0);
            return;
        }

        ConstructType swarmType = ConstructManager.getInstance().getConstructType(SwarmConstructTypes.SWARM);
        if (swarmType == null) {
            MothershipManager.setOverflowMultiplier(playerUUID, 1.0);
            return;
        }

        double rawCount = computeRawMaxCount(playerUUID, swarmType, swarmType.getMaxCount());

        if (rawCount > swarmLimit) {
            double overflowMultiplier = rawCount / swarmLimit;
            MothershipManager.setOverflowMultiplier(playerUUID, overflowMultiplier);
        } else {
            MothershipManager.setOverflowMultiplier(playerUUID, 1.0);
        }
    }

    /**
     * 局部刷新：根据脏属性集合，仅刷新受影响的构造体类型。
     * <p>
     * 解析脏属性的目标标签，只对这些类型的构造体重新应用属性。
     * 如果脏属性含非构造体属性或无法确定类型，刷新所有构造体。
     */
    private static void partialRefreshForPlayer(UUID playerUUID, ServerPlayer player, Set<String> dirtyAttributes) {
        // 更新缓存
        Map<String, Double> constructAttrs = computeConstructAttributes(playerUUID);
        PLAYER_CONSTRUCT_ATTR_CACHE.put(playerUUID, constructAttrs);

        // 如果脏属性中含非构造体属性，先更新蜂群溢出倍率再刷新所有构造体
        if (!dirtyAttributes.stream().allMatch(ConstructAttributeNameParser::isConstructAttribute)) {
            updateSwarmOverflowMultiplier(playerUUID);
            applyAttributesToConstructs(playerUUID, player, constructAttrs);
            return;
        }

        // 从脏属性中解析受影响的构造体类型
        Set<String> affectedTypeIds = new HashSet<>();
        boolean affectsAll = false;
        for (String attrName : dirtyAttributes) {
            ConstructAttributeNameParser.ParsedAttribute parsed = ConstructAttributeNameParser.parse(attrName);
            if (parsed == null) continue;

            // 无类型限制 = 影响所有构造体类型
            if (parsed.getConstructTypes().isEmpty()) {
                affectsAll = true;
                break;
            }
            affectedTypeIds.addAll(parsed.getConstructTypes());
        }

        // 如果无法确定类型或影响所有类型，先更新蜂群溢出倍率再刷新所有构造体
        if (affectsAll || affectedTypeIds.isEmpty()) {
            updateSwarmOverflowMultiplier(playerUUID);
            applyAttributesToConstructs(playerUUID, player, constructAttrs);
            return;
        }

        if (affectedTypeIds.contains(SwarmConstructTypes.SWARM)) {
            updateSwarmOverflowMultiplier(playerUUID);
        }

        // 仅刷新受影响的构造体类型
        for (String typeId : affectedTypeIds) {
            if (DroneConstructTypes.DRONE.equals(typeId)) {
                applyToType(playerUUID, typeId, DroneConstructEntity.class, constructAttrs);
            } else if (WingmanConstructTypes.WINGMAN.equals(typeId)) {
                applyToType(playerUUID, typeId, WingmanConstructEntity.class, constructAttrs);
            } else if (SwarmConstructTypes.SWARM.equals(typeId)) {
                applyToType(playerUUID, typeId, SwarmConstructEntity.class, constructAttrs);
            } else if (TurretConstructTypes.TURRET.equals(typeId)) {
                applyToType(playerUUID, typeId, TurretConstructEntity.class, constructAttrs);
            }
        }
    }

    /**
     * 构造体主动获取自身属性（三种场景：构建完毕、玩家重登恢复、待机恢复）。
     * <p>
     * 构造体通过此方法获取当前已计算的属性并应用到自身。
     * 如果缓存中没有属性数据，则从 AttributeManager 实时计算。
     */
    public static void fetchAttributesForConstruct(AbstractConstructEntity construct, LivingEntity livingEntity) {
        UUID ownerUUID = construct.getOwnerUUID();
        if (ownerUUID == null) return;

        Map<String, Double> constructAttrs = PLAYER_CONSTRUCT_ATTR_CACHE.get(ownerUUID);
        if (constructAttrs == null) {
            constructAttrs = computeConstructAttributes(ownerUUID);
            PLAYER_CONSTRUCT_ATTR_CACHE.put(ownerUUID, constructAttrs);
        }

        String typeId = construct.getConstructTypeId();
        ConstructType type = ConstructManager.getInstance().getConstructType(typeId);
        Set<String> instanceTags = construct.getInstanceTags();
        applyAttributesToConstruct(construct, instanceTags, type, constructAttrs);
    }

    // Cache definitions only. Each query still reads the player's current equipment and dynamic values.
    private record ConstructIndex(Set<String> names, List<String> constructNames,
                                  Map<ConstructAttributeNameParser.EffectType, List<ConstructAttributeNameParser.ParsedAttribute>> byEffect) {}
    private static volatile ConstructIndex index;

    private static ConstructIndex constructIndex() {
        Set<String> names = AttributeManager.registeredNames();
        ConstructIndex cached = index;
        if (cached != null && cached.names == names) return cached;
        var byEffect = new EnumMap<ConstructAttributeNameParser.EffectType, List<ConstructAttributeNameParser.ParsedAttribute>>(
                ConstructAttributeNameParser.EffectType.class);
        List<String> constructNames = new ArrayList<>();
        for (String name : names) {
            if (!ConstructAttributeNameParser.isConstructAttribute(name)) continue;
            constructNames.add(name);
            var parsed = ConstructAttributeNameParser.parse(name);
            if (parsed != null && parsed.getEffectType() != null) {
                byEffect.computeIfAbsent(parsed.getEffectType(), ignored -> new ArrayList<>()).add(parsed);
            }
        }
        cached = new ConstructIndex(names, constructNames, byEffect);
        index = cached;
        return cached;
    }

    public static Map<String, Double> computeConstructAttributes(UUID playerUUID) {
        Map<String, Double> result = new HashMap<>();
        for (String name : constructIndex().constructNames) {
            result.put(name, AttributeManager.getPlayerAttribute(playerUUID, name));
        }
        return result;
    }

    /**
     * 将缓存的构造体属性应用到玩家所有活跃的构造体实体（无人机/僚机/蜂群/炮台）。
     */
    private static void applyAttributesToConstructs(UUID playerUUID, ServerPlayer player, Map<String, Double> constructAttrs) {
        applyToType(playerUUID, DroneConstructTypes.DRONE, DroneConstructEntity.class, constructAttrs);
        applyToType(playerUUID, WingmanConstructTypes.WINGMAN, WingmanConstructEntity.class, constructAttrs);
        applyToType(playerUUID, SwarmConstructTypes.SWARM, SwarmConstructEntity.class, constructAttrs);
        applyToType(playerUUID, TurretConstructTypes.TURRET, TurretConstructEntity.class, constructAttrs);
    }

    /**
     * 通用：对指定类型的所有活跃实体应用属性。
     * <p>
     * 统一读取实体自身的 {@link IConstructEntity#getInstanceTags()} 作为唯一标签来源，
     * 保证新建、恢复、读档与在线重算时的标签匹配结果完全一致。
     */
    private static <T extends Entity & IConstructEntity> void applyToType(
            UUID playerUUID,
            String typeId,
            Class<T> entityClass,
            Map<String, Double> constructAttrs) {
        Map<UUID, Entity> entities = ConstructManager.getInstance().getActiveConstructEntities(playerUUID, typeId);
        if (entities == null || entities.isEmpty()) {
            return;
        }
        ConstructType type = ConstructManager.getInstance().getConstructType(typeId);
        for (Entity entity : entities.values()) {
            if (!entityClass.isInstance(entity)) continue;
            T constructEntity = entityClass.cast(entity);
            if (!constructEntity.isAlive()) continue;
            applyAttributesToConstruct(constructEntity, constructEntity.getInstanceTags(), type, constructAttrs);
        }
    }

    /**
     * 构造体属性计算快照（纯数值结果，便于统一应用与回归测试验证）。
     */
    public record ComputedConstructStats(
            double finalMaxHealth,
            double finalAttackDamage,
            double attackSpeedMultiplier,
            double weaponAttackSpeedMultiplier,
            double moveSpeedMultiplier,
            double orbitSpeedMultiplier,
            double rotationSpeedMultiplier,
            double sizeMultiplier
    ) {}

    /**
     * 纯函数计算构造体最终属性。
     * <p>
     * 聚合规则与 {@link AttributeManager} 普通属性组语义保持一致：
     * <ul>
     *   <li>{@code BASE}：直接累加到基础值 {@code base + ΣbaseBonus}；</li>
     *   <li>{@code PERCENT}：同乘区相加（每项已含基准 1.0，先减 1.0 取增量再求和，最终 {@code max(0, 1 + Σ(v - 1))}）；</li>
     *   <li>{@code INDEPENDENT_MULTIPLY}：独立乘区连乘 {@code Πv}。</li>
     * </ul>
     */
    public static ComputedConstructStats computeConstructStats(
            String typeId,
            ConstructType type,
            Set<String> instanceTags,
            double baseMaxHealth,
            double baseAttackDamage,
            Map<String, Double> constructAttrs) {
        double healthBase = 0.0;
        double healthPercentBonus = 0.0;
        double healthIndependent = 1.0;
        double damageBase = 0.0;
        double damagePercentBonus = 0.0;
        double damageIndependent = 1.0;
        double attackSpeedPercentBonus = 0.0;
        double attackSpeedIndependent = 1.0;
        double weaponAttackSpeedPercentBonus = 0.0;
        double weaponAttackSpeedIndependent = 1.0;
        double moveSpeedPercentBonus = 0.0;
        double orbitSpeedPercentBonus = 0.0;
        double rotationSpeedPercentBonus = 0.0;
        double sizePercentBonus = 0.0;
        double sizeIndependent = 1.0;

        for (Map.Entry<String, Double> entry : constructAttrs.entrySet()) {
            String attrName = entry.getKey();
            double value = entry.getValue();

            ConstructAttributeNameParser.ParsedAttribute parsed = ConstructAttributeNameParser.parse(attrName);
            if (parsed == null || type == null || !parsed.matches(typeId, type, instanceTags)) {
                continue;
            }

            AttributeType valueType = parsed.getValueType();
            if (valueType == null || parsed.getEffectType() == null) continue;

            switch (parsed.getEffectType()) {
                case HEALTH -> {
                    switch (valueType) {
                        case BASE -> healthBase += value;
                        case PERCENT -> healthPercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> healthIndependent *= value;
                    }
                }
                case DAMAGE -> {
                    switch (valueType) {
                        case BASE -> damageBase += value;
                        case PERCENT -> damagePercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> damageIndependent *= value;
                    }
                }
                case ATTACK_SPEED -> {
                    switch (valueType) {
                        case BASE -> {} // 攻击速度无 BASE 类型
                        case PERCENT -> attackSpeedPercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> attackSpeedIndependent *= value;
                    }
                }
                case WEAPON_ATTACK_SPEED -> {
                    switch (valueType) {
                        case BASE -> {} // 武器攻击速度无 BASE 类型
                        case PERCENT -> weaponAttackSpeedPercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> weaponAttackSpeedIndependent *= value;
                    }
                }
                case MOVE_SPEED -> {
                    switch (valueType) {
                        case BASE -> {}
                        case PERCENT -> moveSpeedPercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> {}
                    }
                }
                case ORBIT_SPEED -> {
                    switch (valueType) {
                        case BASE -> {}
                        case PERCENT -> orbitSpeedPercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> {}
                    }
                }
                case ROTATION_SPEED -> {
                    switch (valueType) {
                        case BASE -> {}
                        case PERCENT -> rotationSpeedPercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> {}
                    }
                }
                case SIZE -> {
                    switch (valueType) {
                        case BASE -> {} // 大小无 BASE 类型
                        case PERCENT -> sizePercentBonus += (value - 1.0);
                        case INDEPENDENT_MULTIPLY -> sizeIndependent *= value;
                    }
                }
                default -> {} // MAX_COUNT, BUILD_SPEED, EXPLOSIVE_COUNT 不应用到实体属性
            }
        }

        double healthPercent = Math.max(0.0, 1.0 + healthPercentBonus);
        double damagePercent = Math.max(0.0, 1.0 + damagePercentBonus);
        double attackSpeedPercent = Math.max(0.0, 1.0 + attackSpeedPercentBonus);
        double weaponAttackSpeedPercent = Math.max(0.0, 1.0 + weaponAttackSpeedPercentBonus);
        double moveSpeedPercent = Math.max(0.0, 1.0 + moveSpeedPercentBonus);
        double orbitSpeedPercent = Math.max(0.0, 1.0 + orbitSpeedPercentBonus);
        double rotationSpeedPercent = Math.max(0.0, 1.0 + rotationSpeedPercentBonus);
        double sizePercent = Math.max(0.0, 1.0 + sizePercentBonus);

        double finalMaxHealth = Math.max(0.0, (baseMaxHealth + healthBase) * healthPercent * healthIndependent);
        double finalAttackDamage = Math.max(0.0, (baseAttackDamage + damageBase) * damagePercent * damageIndependent);
        double finalAttackSpeedMultiplier = attackSpeedPercent * attackSpeedIndependent;
        double finalWeaponAttackSpeedMultiplier = weaponAttackSpeedPercent * weaponAttackSpeedIndependent;
        double finalSizeMultiplier = sizePercent * sizeIndependent;

        return new ComputedConstructStats(
                finalMaxHealth,
                finalAttackDamage,
                finalAttackSpeedMultiplier,
                finalWeaponAttackSpeedMultiplier,
                moveSpeedPercent,
                orbitSpeedPercent,
                rotationSpeedPercent,
                finalSizeMultiplier
        );
    }

    /**
     * 通用属性应用：基于 {@link IConstructEntity} 接口统一处理所有构造体类型。
     * <p>
     * 计算 HEALTH / DAMAGE / ATTACK_SPEED 等属性的 BASE/PERCENT/INDEPENDENT_MULTIPLY 加成，
     * 同步原版 {@code MAX_HEALTH} / {@code ATTACK_DAMAGE} 基础值并施加修饰器，按比例保留当前生命值。
     */
    public static void applyAttributesToConstruct(IConstructEntity entity, Set<String> instanceTags,
                                                   ConstructType type, Map<String, Double> constructAttrs) {
        String typeId = entity.getConstructTypeId();
        double baseMaxHealth = entity.getBaseMaxHealth();
        double baseAttackDamage = entity.getBaseAttackDamage();

        ComputedConstructStats stats = computeConstructStats(
                typeId, type, instanceTags, baseMaxHealth, baseAttackDamage, constructAttrs);

        LivingEntity livingEntity = (LivingEntity) entity;
        applyHealthModifier(livingEntity, baseMaxHealth, stats.finalMaxHealth());
        applyDamageModifier(livingEntity, baseAttackDamage, stats.finalAttackDamage());

        entity.setAttackSpeedMultiplier(stats.attackSpeedMultiplier());
        entity.setWeaponAttackSpeedMultiplier(stats.weaponAttackSpeedMultiplier());
        entity.setMoveSpeedMultiplier(stats.moveSpeedMultiplier());
        entity.setOrbitSpeedMultiplier(stats.orbitSpeedMultiplier());
        entity.setRotationSpeedMultiplier(stats.rotationSpeedMultiplier());
        // 大小倍率：同时缩放渲染模型与碰撞箱（客户端经 SynchedEntityData 同步）
        entity.setSizeMultiplier(stats.sizeMultiplier());
        // 重置低血量攻速独立乘区（炉心融解模块动态施加，属性重算时清除）
        entity.setLowHpAttackSpeedMultiplier(1.0);
        entity.onConstructAttributesRefreshed();
    }

    /**
     * 通用生命值修饰器应用：
     * 先记录当前生命比例，再同步原版 {@code MAX_HEALTH} 基础值为实体当前基础生命，
     * 移除旧修饰器并施加新差值修饰器，最后按比例保留当前生命值。
     */
    private static void applyHealthModifier(LivingEntity entity, double baseHealth, double targetMaxHealth) {
        AttributeInstance healthAttr = entity.getAttribute(Attributes.MAX_HEALTH);
        if (healthAttr == null) {
            return;
        }

        double oldMaxHealth = entity.getMaxHealth();
        float currentHealth = entity.getHealth();
        float healthRatio = oldMaxHealth > 0 ? Math.min(1.0f, currentHealth / (float) oldMaxHealth) : 1.0f;

        applySyncedAttributeValue(healthAttr, CONSTRUCT_HEALTH_MODIFIER_ID, CONSTRUCT_HEALTH_PERCENT_MODIFIER_ID,
                baseHealth, targetMaxHealth);

        double newMaxHealth = entity.getMaxHealth();
        float newHealth = (float) (newMaxHealth * healthRatio);
        if (newHealth > newMaxHealth) {
            newHealth = (float) newMaxHealth;
        }
        entity.setHealth(newHealth);
    }

    /**
     * 通用伤害修饰器应用：同步原版 {@code ATTACK_DAMAGE} 基础值，移除旧修饰器并施加新差值修饰器。
     */
    private static void applyDamageModifier(LivingEntity entity, double baseDamage, double targetDamage) {
        AttributeInstance damageAttr = entity.getAttribute(Attributes.ATTACK_DAMAGE);
        if (damageAttr == null) {
            return;
        }

        applySyncedAttributeValue(damageAttr, CONSTRUCT_DAMAGE_MODIFIER_ID, CONSTRUCT_DAMAGE_PERCENT_MODIFIER_ID,
                baseDamage, targetDamage);
    }

    /**
     * 属性基础值同步与差值修饰器计算结果。
     */
    public record SyncedAttributePlan(double baseValue, double addModifier, double expectedValue) {}

    public static SyncedAttributePlan planSyncedAttributeValue(double baseValue, double targetValue) {
        double addition = targetValue - baseValue;
        return new SyncedAttributePlan(baseValue, addition, baseValue + addition);
    }

    /**
     * 同步属性实例基础值并施加目标差值修饰器：
     * 始终先写入 {@code baseValue}，再施加 {@code targetValue - baseValue} 的 {@code ADD_VALUE} 修饰器，
     * 确保无论注册默认值或此前覆盖值为何，最终属性值严格等于 {@code targetValue}（受原版属性范围约束）。
     */
    public static void applySyncedAttributeValue(AttributeInstance attr,
                                                 ResourceLocation addModifierId,
                                                 ResourceLocation legacyPercentModifierId,
                                                 double baseValue,
                                                 double targetValue) {
        SyncedAttributePlan plan = planSyncedAttributeValue(baseValue, targetValue);
        attr.setBaseValue(plan.baseValue());
        ModifierHelper.removeModifier(attr, addModifierId);
        if (legacyPercentModifierId != null) {
            ModifierHelper.removeModifier(attr, legacyPercentModifierId);
        }

        if (plan.addModifier() != 0) {
            AttributeModifier addModifier = new AttributeModifier(
                    modifierUuid(addModifierId), addModifierId.toString(), plan.addModifier(), AttributeModifier.Operation.ADDITION);
            attr.addPermanentModifier(addModifier);
        }
    }

    /**
     * 由 ResourceLocation 派生稳定的 UUID（1.20.1 AttributeModifier 以 UUID 为 ID，名称用于移除匹配）。
     */
    private static UUID modifierUuid(ResourceLocation id) {
        return UUID.nameUUIDFromBytes(id.toString().getBytes(StandardCharsets.UTF_8));
    }

    // ===== 类型特定的薄包装方法（保留以兼容现有调用方） =====

    public static void applyAttributesToDrone(UUID playerUUID, DroneConstructEntity drone, Map<String, Double> constructAttrs) {
        ConstructType type = ConstructManager.getInstance().getConstructType(DroneConstructTypes.DRONE);
        applyAttributesToConstruct(drone, drone.getInstanceTags(), type, constructAttrs);
    }

    public static void applyAttributesToWingman(UUID playerUUID, WingmanConstructEntity wingman, Map<String, Double> constructAttrs) {
        ConstructType type = ConstructManager.getInstance().getConstructType(WingmanConstructTypes.WINGMAN);
        applyAttributesToConstruct(wingman, wingman.getInstanceTags(), type, constructAttrs);
    }

    public static void applyAttributesToSwarm(UUID playerUUID, SwarmConstructEntity swarm, Map<String, Double> constructAttrs) {
        ConstructType type = ConstructManager.getInstance().getConstructType(SwarmConstructTypes.SWARM);
        applyAttributesToConstruct(swarm, swarm.getInstanceTags(), type, constructAttrs);
    }

    public static void applyAttributesToTurret(UUID playerUUID, TurretConstructEntity turret, Map<String, Double> constructAttrs) {
        ConstructType type = ConstructManager.getInstance().getConstructType(TurretConstructTypes.TURRET);
        applyAttributesToConstruct(turret, turret.getInstanceTags(), type, constructAttrs);
    }

    public static double getCachedAttribute(UUID playerUUID, String attributeName) {
        Map<String, Double> cached = PLAYER_CONSTRUCT_ATTR_CACHE.get(playerUUID);
        if (cached == null) {
            return 0.0;
        }
        return cached.getOrDefault(attributeName, 0.0);
    }

    public static double getEffectiveMaxCount(UUID playerUUID, ConstructType type) {
        return getEffectiveMaxCountForInstance(playerUUID, type, type.getMaxCount());
    }

    /**
     * 实例化机制的数量上限：基础数量由调用方按实例解析（如无人机按物品级 base_count），
     * 属性修正（数量上限属性的 BASE/PERCENT/INDEPENDENT_MULTIPLY）照常作用于该基础值。
     */
    public static double getEffectiveMaxCountForInstance(UUID playerUUID, ConstructType type, int baseCountOverride) {
        double rawCount = computeRawMaxCount(playerUUID, type, baseCountOverride);

        // 蜂群数量极限值截断（溢出倍率在 refreshForPlayer 中计算，不在此处设置副作用）
        // 注意：缔造机身不削减构造体数量上限本身（保留上限用于持续构建轮转及督战者等上限联动），
        // 仅在部署时将场上同时存在的活跃构造体限制为 1 个并自动自毁旧构造体。
        if (SwarmConstructTypes.SWARM.equals(type.getId())) {
            int swarmLimit = Config.getSwarmCountLimit();
            if (swarmLimit > 0 && rawCount > swarmLimit) {
                return swarmLimit;
            }
        }

        return rawCount;
    }

    /**
     * 计算构造体数量上限的原始值（不应用极限值截断）。
     */
    private static double computeRawMaxCount(UUID playerUUID, ConstructType type, int baseCount) {
        double baseBonus = 0.0;
        double percentBonus = 0.0;
        double independent = 1.0;
        String typeId = type.getId();

        for (var parsed : constructIndex().byEffect.getOrDefault(ConstructAttributeNameParser.EffectType.MAX_COUNT, List.of())) {
            if (!parsed.matches(typeId, type, Collections.emptySet())) continue;

            AttributeType valueType = parsed.getValueType();
            if (valueType == null) continue;

            double value = AttributeManager.getPlayerAttribute(playerUUID, parsed.getAttributeName());
            switch (valueType) {
                case BASE -> baseBonus += value;
                case PERCENT -> percentBonus += (value - 1.0);
                case INDEPENDENT_MULTIPLY -> independent *= value;
            }
        }

        double percent = Math.max(0.0, 1.0 + percentBonus);
        // 向下取整：小数部分累积到整数时才生效，避免半值向上取整导致超量
        return Math.floor(Math.max(0.0, (baseCount + baseBonus) * percent * independent));
    }

    public static double getEffectiveBuildSpeed(UUID playerUUID, ConstructType type) {
        double percentBonus = 0.0;
        double independent = 1.0;
        String typeId = type.getId();

        for (var parsed : constructIndex().byEffect.getOrDefault(ConstructAttributeNameParser.EffectType.BUILD_SPEED, List.of())) {
            if (!parsed.matches(typeId, type, Collections.emptySet())) continue;

            AttributeType valueType = parsed.getValueType();
            if (valueType == null) continue;

            double value = AttributeManager.getPlayerAttribute(playerUUID, parsed.getAttributeName());
            switch (valueType) {
                case PERCENT -> percentBonus += (value - 1.0);
                case INDEPENDENT_MULTIPLY -> independent *= value;
            }
        }

        return Math.max(0.0, 1.0 + percentBonus) * independent;
    }

    /**
     * 获取有效爆破弹数量
     * 基础值来自 Config，加上 wingman_explosive_count 属性的加成
     */
    public static int getEffectiveExplosiveCount(UUID playerUUID, ConstructType type) {
        int baseCount = Config.getWingmanExplosiveCount();
        double baseBonus = 0;
        String typeId = type.getId();

        for (var parsed : constructIndex().byEffect.getOrDefault(ConstructAttributeNameParser.EffectType.EXPLOSIVE_COUNT, List.of())) {
            if (!parsed.matches(typeId, type, Collections.emptySet())) continue;

            AttributeType valueType = parsed.getValueType();
            if (valueType == null) continue;

            double value = AttributeManager.getPlayerAttribute(playerUUID, parsed.getAttributeName());
            if (valueType == AttributeType.BASE) {
                baseBonus += value;
            }
        }

        return Math.max(1, (int) Math.floor(baseCount + baseBonus));
    }

    public static void clearPlayerCache(UUID playerUUID) {
        PLAYER_CONSTRUCT_ATTR_CACHE.remove(playerUUID);
    }
}
