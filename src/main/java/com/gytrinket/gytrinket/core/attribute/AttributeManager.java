package com.gytrinket.gytrinket.core.attribute;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.shared.combat.DamageModifiers;
import com.gytrinket.gytrinket.event.AttributeDynamicChangeEvent;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import com.gytrinket.gytrinket.core.TickScheduler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = gytrinket.MODID)
public class AttributeManager {
    private static final Map<String, AttributeDefinition> ATTRIBUTE_DEFINITIONS = new ConcurrentHashMap<>();
    private static final Map<String, List<String>> ATTRIBUTE_GROUPS = new ConcurrentHashMap<>();
    private static final Map<String, ItemAttributeConfig> ITEM_ATTRIBUTES = new LinkedHashMap<>();

    private static final Map<UUID, Map<String, AttributeValueSet>> PLAYER_STATIC_ATTRIBUTES = new HashMap<>();
    private static final Map<UUID, Map<String, AttributeValueSet>> PLAYER_DYNAMIC_ATTRIBUTES = new ConcurrentHashMap<>();
    // 齐射时同一玩家的所有命中共用不可变快照。属性源变更时立即失效，不等防抖事件。
    private static final Map<UUID, DamageModifiers> DAMAGE_MODIFIERS = new ConcurrentHashMap<>();

    // ===== 局部重算：脏属性追踪 + 防抖 =====

    /** 每个玩家的脏属性集合（并发安全） */
    private static final Map<UUID, Set<String>> DIRTY_ATTRIBUTES = new ConcurrentHashMap<>();

    /** 防抖：记录每个玩家的待处理时间戳 */
    private static final Map<UUID, Long> PENDING_RECALC = new ConcurrentHashMap<>();

    /** 防抖延迟 tick 数 */
    private static final int RECALC_DEBOUNCE_TICKS = 1;

    /** 防抖调度器是否已注册 */
    private static boolean recalcSchedulerRegistered = false;

    private AttributeManager() {}

    private static volatile Set<String> registeredNames;

    /** Immutable snapshot shared until a new attribute name is registered. */
    public static Set<String> registeredNames() {
        Set<String> names = registeredNames;
        if (names != null) return names;
        synchronized (AttributeManager.class) {
            if (registeredNames == null) registeredNames = Collections.unmodifiableSet(new TreeSet<>(ATTRIBUTE_DEFINITIONS.keySet()));
            return registeredNames;
        }
    }

    public static void registerAttribute(String name, AttributeType type) {
        registerAttribute(name, type, null);
    }

    public static synchronized void registerAttribute(String name, AttributeType type, String group) {
        AttributeDefinition definition = new AttributeDefinition(name, type, group);
        AttributeDefinition previous = ATTRIBUTE_DEFINITIONS.put(name, definition);
        if (previous == null) registeredNames = null;
        if (previous != null && previous.getGroup() != null && !Objects.equals(previous.getGroup(), group)) {
            List<String> oldGroup = ATTRIBUTE_GROUPS.get(previous.getGroup());
            if (oldGroup != null) oldGroup.remove(name);
        }

        if (group != null) {
            // 组列表查重：数据包 registry 每次重进世界都会重新加载并重新注册，
            // 若不查重会导致组内属性重复累积，getGroupAttribute 累加翻倍（如护盾值 8→16→24）
            List<String> groupList = ATTRIBUTE_GROUPS.computeIfAbsent(group, k -> new ArrayList<>());
            if (!groupList.contains(name)) {
                groupList.add(name);
            }
        }

        if (!DAMAGE_MODIFIERS.isEmpty()) DAMAGE_MODIFIERS.clear();
    }

    public static void registerItemAttributes(String itemId, ItemAttributeConfig config) {
        ITEM_ATTRIBUTES.put(itemId, config);
    }

    public static void registerItemAttributes(String itemId, Map<String, Double> attributes) {
        ItemAttributeConfig config = new ItemAttributeConfig(itemId);
        attributes.forEach(config::addAttribute);
        registerItemAttributes(itemId, config);
    }

    public static AttributeDefinition getAttributeDefinition(String name) {
        return ATTRIBUTE_DEFINITIONS.get(name);
    }

    public static ItemAttributeConfig getItemAttributes(String itemId) {
        return ITEM_ATTRIBUTES.get(itemId);
    }

    public static Map<String, Double> getPlayerAttributes(Player player) {
        return getPlayerAttributes(player.getUUID());
    }

    public static Map<String, Double> getPlayerAttributes(UUID playerUUID) {
        return collectPlayerAttributes(playerUUID, true);
    }

    /** Attributes to display, using the same baselines as the server's attribute calculation. */
    public static Map<String, Double> getActivePlayerAttributes(UUID playerUUID) {
        return collectPlayerAttributes(playerUUID, false);
    }

    private static Map<String, Double> collectPlayerAttributes(UUID playerUUID, boolean includeDefaults) {
        Map<String, Double> result = new HashMap<>();

        Map<String, AttributeValueSet> staticAttrs = PLAYER_STATIC_ATTRIBUTES.get(playerUUID);
        Map<String, AttributeValueSet> dynamicAttrs = PLAYER_DYNAMIC_ATTRIBUTES.get(playerUUID);

        for (Map.Entry<String, AttributeDefinition> entry : ATTRIBUTE_DEFINITIONS.entrySet()) {
            String attrName = entry.getKey();
            AttributeType type = entry.getValue().getType();

            double staticValue = getStaticAttributeValue(staticAttrs, attrName, type);
            double dynamicValue = getDynamicAttributeValue(dynamicAttrs, attrName, type);

            double value = calculateFinalAttributeValue(staticValue, dynamicValue, type);
            if (includeDefaults || value != getDefaultValue(type)) {
                result.put(attrName, value);
            }
        }

        return result;
    }

    private static double getStaticAttributeValue(Map<String, AttributeValueSet> attrs, String attrName, AttributeType type) {
        if (attrs == null) {
            return getDefaultValue(type);
        }
        AttributeValueSet valueSet = attrs.get(attrName);
        if (valueSet == null) {
            return getDefaultValue(type);
        }
        return valueSet.getFinalValue(type);
    }

    private static double getDynamicAttributeValue(Map<String, AttributeValueSet> attrs, String attrName, AttributeType type) {
        if (attrs == null) {
            return getDynamicDefaultValue(type);
        }
        AttributeValueSet valueSet = attrs.get(attrName);
        if (valueSet == null) {
            return getDynamicDefaultValue(type);
        }
        return valueSet.getDynamicFinalValue(type);
    }

    private static double getDefaultValue(AttributeType type) {
        return switch (type) {
            case BASE -> 0;
            case PERCENT -> 1;
            case INDEPENDENT_MULTIPLY -> 1;
            case POST_ADD -> 0;
        };
    }

    private static double getDynamicDefaultValue(AttributeType type) {
        return switch (type) {
            case BASE -> 0;
            case PERCENT -> 0;
            case INDEPENDENT_MULTIPLY -> 1;
            case POST_ADD -> 0;
        };
    }

    private static double calculateFinalAttributeValue(double staticValue, double dynamicValue, AttributeType type) {
        return switch (type) {
            case BASE -> staticValue + dynamicValue;
            case PERCENT -> staticValue + dynamicValue;
            case INDEPENDENT_MULTIPLY -> staticValue * dynamicValue;
            case POST_ADD -> staticValue + dynamicValue;
        };
    }

    public static double getPlayerAttribute(Player player, String attributeName) {
        return getPlayerAttribute(player.getUUID(), attributeName);
    }

    public static double getPlayerAttribute(UUID playerUUID, String attributeName) {
        AttributeDefinition definition = ATTRIBUTE_DEFINITIONS.get(attributeName);
        if (definition == null) return 0.0;
        AttributeType type = definition.getType();
        return calculateFinalAttributeValue(
                getStaticAttributeValue(PLAYER_STATIC_ATTRIBUTES.get(playerUUID), attributeName, type),
                getDynamicAttributeValue(PLAYER_DYNAMIC_ATTRIBUTES.get(playerUUID), attributeName, type), type);
    }

    /**
     * 获取玩家属性值，排除指定命名空间的动态贡献。
     * <p>
     * 用于拦截机等场景：需要本模组的攻击速度加成，但排除强袭等不应继承的动态属性。
     *
     * @param playerUUID    玩家UUID
     * @param attributeName 属性名
     * @param excludePrefix 要排除的provider key前缀（如 "assault:"）
     * @return 排除后的属性最终值
     */
    public static double getPlayerAttributeExcludingNamespace(UUID playerUUID, String attributeName, String excludePrefix) {
        AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attributeName);
        if (def == null) return 0.0;
        AttributeType type = def.getType();

        // 静态值不受命名空间排除影响
        Map<String, AttributeValueSet> staticAttrs = PLAYER_STATIC_ATTRIBUTES.get(playerUUID);
        double staticValue = getStaticAttributeValue(staticAttrs, attributeName, type);

        // 动态值：排除指定前缀的provider
        Map<String, AttributeValueSet> dynamicAttrs = PLAYER_DYNAMIC_ATTRIBUTES.get(playerUUID);
        double dynamicValue = getDynamicAttributeValueExcluding(dynamicAttrs, attributeName, type, excludePrefix);

        return calculateFinalAttributeValue(staticValue, dynamicValue, type);
    }

    private static double getDynamicAttributeValueExcluding(Map<String, AttributeValueSet> attrs, String attrName, AttributeType type, String excludePrefix) {
        if (attrs == null) return getDynamicDefaultValue(type);
        AttributeValueSet valueSet = attrs.get(attrName);
        if (valueSet == null) return getDynamicDefaultValue(type);
        return valueSet.getDynamicFinalValueExcluding(type, excludePrefix);
    }

    public static AttributeResult calculatePlayerAttributes(Player player) {
        return calculatePlayerAttributes(player.getUUID());
    }

    public static AttributeResult calculatePlayerAttributes(UUID playerUUID) {
        Map<String, AttributeValueSet> staticAttrs = new HashMap<>();
        // 已装备物品 = 光点核心存储 + Curios 饰品栏（光点核心内容扩展）
        // 属性数据源 = 统一物品定义（覆写层优先 → 权威 item_definitions），同 id 装备多件只生效一份
        for (String itemId : PlayerStoreUtils.getAllEquippedItemIds(playerUUID)) {
            Map<String, DefsManager.ParamValue> itemAttrs = DefsManager.getEffectiveItemAttributes(itemId);
            if (itemAttrs != null && !itemAttrs.isEmpty() && !DisableSystem.isItemDisabled(playerUUID, itemId)) {
                applyItemAttributes(itemAttrs, staticAttrs);
            }
        }

        PLAYER_STATIC_ATTRIBUTES.put(playerUUID, staticAttrs);
        DAMAGE_MODIFIERS.remove(playerUUID);

        AttributeResult result = new AttributeResult();
        for (Map.Entry<String, AttributeDefinition> entry : ATTRIBUTE_DEFINITIONS.entrySet()) {
            String attrName = entry.getKey();
            AttributeType type = entry.getValue().getType();

            AttributeValueSet valueSet = staticAttrs.get(attrName);
            double finalValue = valueSet != null ? valueSet.getFinalValue(type) : getDefaultValue(type);
            result.setAttribute(attrName, finalValue);
        }

        return result;
    }

    /** 将物品属性贡献累加进玩家静态属性集（仅已注册属性生效） */
    private static void applyItemAttributes(Map<String, DefsManager.ParamValue> attributes, Map<String, AttributeValueSet> staticAttrs) {
        for (Map.Entry<String, DefsManager.ParamValue> entry : attributes.entrySet()) {
            String attrName = entry.getKey();
            double value = entry.getValue().value();

            AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attrName);
            if (def != null) {
                AttributeValueSet valueSet = staticAttrs.computeIfAbsent(attrName, k -> new AttributeValueSet());
                valueSet.addValue(def.getType(), value);
            }
        }
    }

    /**
     * 全量重算并缓存玩家属性（光点核心物品变化时调用）。
     * <p>
     * 重新扫描所有物品，计算静态属性，合并动态属性，触发全量 PlayerAttributesCalculatedEvent。
     */
    public static void recalculateAndCachePlayerAttributes(UUID playerUUID) {
        DisableSystem.updateDisabledItems(playerUUID);
        calculatePlayerAttributes(playerUUID);
        Map<String, Double> finalValues = getPlayerAttributes(playerUUID);

        // 全量重算：清除该玩家的脏标记
        DIRTY_ATTRIBUTES.remove(playerUUID);
        PENDING_RECALC.remove(playerUUID);

        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerPlayer player = server != null
                ? server.getPlayerList().getPlayer(playerUUID)
                : null;

        if (player != null) {
            NeoForge.EVENT_BUS.post(new PlayerAttributesCalculatedEvent(player, finalValues));
        } else {
            NeoForge.EVENT_BUS.post(new PlayerAttributesCalculatedEvent(playerUUID, finalValues));
        }
    }

    public static void recalculateAndCachePlayerAttributes(Player player) {
        DisableSystem.updateDisabledItems(player.getUUID());
        calculatePlayerAttributes(player.getUUID());

        Map<String, Double> finalValues = getPlayerAttributes(player.getUUID());

        // 全量重算：清除该玩家的脏标记
        DIRTY_ATTRIBUTES.remove(player.getUUID());
        PENDING_RECALC.remove(player.getUUID());

        if (player instanceof ServerPlayer serverPlayer) {
            NeoForge.EVENT_BUS.post(new PlayerAttributesCalculatedEvent(serverPlayer, finalValues));
        }
    }

    public static void clearPlayerCache(UUID playerUUID) {
        PLAYER_STATIC_ATTRIBUTES.remove(playerUUID);
        DAMAGE_MODIFIERS.remove(playerUUID);
        DIRTY_ATTRIBUTES.remove(playerUUID);
        PENDING_RECALC.remove(playerUUID);
    }

    public static void clearPlayerCache(Player player) {
        clearPlayerCache(player.getUUID());
    }

    public static boolean isAttributeRegistered(String attributeName) {
        return ATTRIBUTE_DEFINITIONS.containsKey(attributeName);
    }

    /**
     * 设置动态属性值，并标记该属性为脏，触发防抖局部重算。
     * <p>
     * 同一 tick 内多次调用会合并脏属性，防抖到期后只执行一次局部重算。
     */
    public static void setDynamicAttribute(UUID playerUUID, String namespace, String attributeName, double value) {
        AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attributeName);
        if (def == null) {
            gytrinket.LOGGER.warn("尝试设置未注册的动态属性: {}", attributeName);
            return;
        }

        Map<String, AttributeValueSet> dynamicAttrs = PLAYER_DYNAMIC_ATTRIBUTES.computeIfAbsent(playerUUID, k -> new ConcurrentHashMap<>());
        AttributeValueSet valueSet = dynamicAttrs.computeIfAbsent(attributeName, k -> new AttributeValueSet());

        String providerKey = namespace + ":" + attributeName;

        // 检查值是否实际变化，避免无变化时触发重算循环
        double oldValue = valueSet.getProviderValue(def.getType(), providerKey);
        if (Double.compare(oldValue, value) == 0) {
            return; // 值未变化，跳过事件和重算
        }

        valueSet.setProviderValue(def.getType(), providerKey, value);
        invalidateDamageModifiers(playerUUID, def);

        // 立即触发 AttributeDynamicChangeEvent，让需要即时响应的监听器（如 AttackSpeedManager）更新 Vanilla 属性
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerUUID);
            if (player != null) {
                NeoForge.EVENT_BUS.post(new AttributeDynamicChangeEvent(
                        playerUUID, namespace, attributeName, value, AttributeDynamicChangeEvent.ChangeType.UPDATE));
            }
        }

        // 标记脏属性并调度防抖重算（用于构造体属性等延迟响应的系统）
        markDirtyAndScheduleRecalc(playerUUID, attributeName);
    }

    public static double getDynamicAttribute(UUID playerUUID, String namespace, String attributeName) {
        Map<String, AttributeValueSet> dynamicAttrs = PLAYER_DYNAMIC_ATTRIBUTES.get(playerUUID);
        if (dynamicAttrs == null) {
            AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attributeName);
            return def != null ? getDynamicDefaultValue(def.getType()) : 0;
        }

        AttributeValueSet valueSet = dynamicAttrs.get(attributeName);
        if (valueSet == null) {
            AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attributeName);
            return def != null ? getDynamicDefaultValue(def.getType()) : 0;
        }

        AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attributeName);
        return def != null ? valueSet.getDynamicFinalValue(def.getType()) : 0;
    }

    /**
     * 移除动态属性值，并标记该属性为脏，触发防抖局部重算。
     */
    public static void removeDynamicAttribute(UUID playerUUID, String namespace, String attributeName) {
        Map<String, AttributeValueSet> dynamicAttrs = PLAYER_DYNAMIC_ATTRIBUTES.get(playerUUID);
        if (dynamicAttrs == null) return;

        AttributeValueSet valueSet = dynamicAttrs.get(attributeName);
        if (valueSet != null) {
            String providerKey = namespace + ":" + attributeName;

            // 检查是否存在该值，不存在则无需移除
            AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attributeName);
            double oldValue = def != null ? valueSet.getProviderValue(def.getType(), providerKey) : Double.NaN;
            if (Double.isNaN(oldValue)) {
                return; // 值不存在，无需移除和触发重算
            }

            valueSet.removeProviderValue(providerKey);
            invalidateDamageModifiers(playerUUID, def);

            if (valueSet.isEmpty()) {
                dynamicAttrs.remove(attributeName);
            }

            if (dynamicAttrs.isEmpty()) {
                PLAYER_DYNAMIC_ATTRIBUTES.remove(playerUUID);
            }

            // 立即触发 AttributeDynamicChangeEvent，让需要即时响应的监听器更新
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                ServerPlayer player = server.getPlayerList().getPlayer(playerUUID);
                if (player != null) {
                    NeoForge.EVENT_BUS.post(new AttributeDynamicChangeEvent(
                            playerUUID, namespace, attributeName, 0, AttributeDynamicChangeEvent.ChangeType.REMOVE));
                }
            }

            // 标记脏属性并调度防抖重算（用于构造体属性等延迟响应的系统）
            markDirtyAndScheduleRecalc(playerUUID, attributeName);
        }
    }

    public static double getGroupAttribute(UUID playerUUID, String groupName) {
        return calculateGroup(playerUUID, groupName, null, false);
    }

    /**
     * 计算属性组的乘数值：PERCENT 求和 × INDEPENDENT 连乘（静态+动态），不含 BASE 项。
     * 组不存在时返回 1.0（中性乘数）。
     * <p>
     * 用于"基础值来自物品定义、修正来自属性组"的物品级参数缩放
     * （如护盾实例 shield_base × shield 组乘数）。
     */
    public static double getGroupMultiplier(UUID playerUUID, String groupName) {
        return calculateGroup(playerUUID, groupName, null, true);
    }

    public static DamageModifiers getDamageModifiers(UUID playerUUID) {
        DamageModifiers cached = DAMAGE_MODIFIERS.get(playerUUID);
        if (cached != null) return cached;
        // 离线玩家可能还有延迟命中，避免重新缓存已清理的 UUID。
        if (!PLAYER_STATIC_ATTRIBUTES.containsKey(playerUUID) && !PLAYER_DYNAMIC_ATTRIBUTES.containsKey(playerUUID)) {
            return DamageModifiers.NONE;
        }
        return DAMAGE_MODIFIERS.computeIfAbsent(playerUUID, id -> new DamageModifiers(
                getPlayerAttribute(id, "melee_damage"), getGroupMultiplier(id, "melee_damage"),
                getPlayerAttribute(id, "ranged_damage"), getGroupMultiplier(id, "ranged_damage"),
                getGroupMultiplier(id, "global_damage")));
    }

    private static void invalidateDamageModifiers(UUID playerUUID, AttributeDefinition definition) {
        if (definition == null) return;
        String group = definition.getGroup();
        if ("melee_damage".equals(group) || "ranged_damage".equals(group) || "global_damage".equals(group)) {
            DAMAGE_MODIFIERS.remove(playerUUID);
        }
    }

    /**
     * 计算属性组表示的“锁定值”（当前值软上限）。
     * <p>
     * 锁定值 = 目标值 × [(1 + Σ百分比) × Π(1 + 独立乘区) - 1] + 底数 + 末尾固定加法，
     * 最终钳制在 [0, 目标值]。
     * <ul>
     *   <li>BASE：固定锁定值，在百分比/独立乘区计算完成之后额外加上，不参与乘区缩放；</li>
     *   <li>PERCENT：百分比相加；PERCENT 类型的静态终值包含 +1 基数，这里减去 1 得到原始百分比
     *       （条目值 0.3 = 30%）；</li>
     *   <li>INDEPENDENT_MULTIPLY：独立乘区之间相乘，再与百分比乘区相乘；
     *       单独施加独立乘区时也会从 100% 基数得到锁定比例
     *       （条目值 0.3 = ×1.3 = 锁定 30%）；</li>
     *   <li>POST_ADD：末尾固定值，和底数一样在乘区之后加上。</li>
     * </ul>
     * 锁定只限制“当前值”，不会修改目标值上限本身（例如最大生命/最大护盾值），
     * 因此按最大生命/最大护盾计数的效果不受影响。
     *
     * @param playerUUID  玩家 UUID
     * @param groupName   锁定属性组名（如 player_health_lock / shield_lock）
     * @param targetValue 目标值（最大生命、最大护盾值等）
     * @return 应锁定的数值，范围 [0, targetValue]
     */
    public static double getGroupLockAmount(UUID playerUUID, String groupName, double targetValue) {
        List<String> groupAttributes = ATTRIBUTE_GROUPS.get(groupName);
        if (groupAttributes == null || groupAttributes.isEmpty() || !(targetValue > 0)) {
            return 0.0;
        }

        double base = 0.0;
        double percent = 0.0;
        double independent = 1.0;
        double postAdd = 0.0;

        Map<String, AttributeValueSet> staticAttrs = PLAYER_STATIC_ATTRIBUTES.get(playerUUID);
        Map<String, AttributeValueSet> dynamicAttrs = PLAYER_DYNAMIC_ATTRIBUTES.get(playerUUID);

        for (String attrName : groupAttributes) {
            AttributeDefinition def = ATTRIBUTE_DEFINITIONS.get(attrName);
            if (def == null) continue;

            AttributeType type = def.getType();
            double staticValue = getStaticAttributeValue(staticAttrs, attrName, type);
            double dynamicValue = getDynamicAttributeValue(dynamicAttrs, attrName, type);

            switch (type) {
                case BASE -> base += staticValue + dynamicValue;
                // PERCENT 静态终值 = 1 + Σ贡献，减去基数后才是真正的百分比贡献
                case PERCENT -> percent += (staticValue - 1.0) + dynamicValue;
                case INDEPENDENT_MULTIPLY -> independent *= staticValue * dynamicValue;
                case POST_ADD -> postAdd += staticValue + dynamicValue;
            }
        }

        // 百分比乘区与独立乘区先相乘，再减 100% 基数得到“锁定比例”。
        // 这样单独施加独立乘区（例如 0.3 -> ×1.3）也会锁定 30%，不会因为没有百分比属性而失效。
        double lockFraction = Math.max(0.0, (1.0 + percent) * independent - 1.0);
        double locked = targetValue * lockFraction + base + postAdd;
        return Math.max(0.0, Math.min(locked, targetValue));
    }

    /**
     * 获取属性组最终值，排除指定命名空间的动态属性贡献
     */
    public static double getGroupAttributeExcludingNamespace(UUID playerUUID, String groupName, String excludeNamespace) {
        return calculateGroup(playerUUID, groupName, excludeNamespace, false);
    }

    private static double calculateGroup(UUID playerUUID, String groupName, String excludeNamespace,
                                         boolean multiplierOnly) {
        List<String> members = ATTRIBUTE_GROUPS.get(groupName);
        if (members == null || members.isEmpty()) return multiplierOnly ? 1.0 : 0.0;

        Map<String, AttributeValueSet> staticAttrs = PLAYER_STATIC_ATTRIBUTES.get(playerUUID);
        Map<String, AttributeValueSet> dynamicAttrs = PLAYER_DYNAMIC_ATTRIBUTES.get(playerUUID);
        double base = 0.0, percent = 0.0, independent = 1.0, postAdd = 0.0;
        boolean hasBase = false;
        for (String name : members) {
            AttributeDefinition definition = ATTRIBUTE_DEFINITIONS.get(name);
            if (definition == null) continue;
            AttributeType type = definition.getType();
            if (multiplierOnly && (type == AttributeType.BASE || type == AttributeType.POST_ADD)) continue;
            double fixed = getStaticAttributeValue(staticAttrs, name, type);
            double dynamic = excludeNamespace == null ? getDynamicAttributeValue(dynamicAttrs, name, type)
                    : getDynamicAttributeValueExcluding(dynamicAttrs, name, type, excludeNamespace);
            switch (type) {
                case BASE -> {
                    hasBase = true;
                    base += fixed + dynamic;
                }
                // Each static PERCENT includes its own neutral 1. Count that baseline once per group.
                case PERCENT -> percent += (fixed - 1.0) + dynamic;
                case INDEPENDENT_MULTIPLY -> independent *= fixed * dynamic;
                case POST_ADD -> postAdd += fixed + dynamic;
            }
        }
        return (hasBase ? base : 1.0) * (1.0 + percent) * independent + postAdd;
    }

    public static void clearPlayerDynamicAttributes(UUID playerUUID) {
        PLAYER_DYNAMIC_ATTRIBUTES.remove(playerUUID);
        DAMAGE_MODIFIERS.remove(playerUUID);
    }

    public static boolean isItemAttributeRegistered(String itemId) {
        return ITEM_ATTRIBUTES.containsKey(itemId);
    }

    public static void clearAllItemAttributes() {
        ITEM_ATTRIBUTES.clear();
    }

    public static void resetToDefaults() {
        ITEM_ATTRIBUTES.clear();
    }

    public static Set<String> getAllRegisteredAttributes() {
        return new HashSet<>(ATTRIBUTE_DEFINITIONS.keySet());
    }

    public static Set<String> getAllRegisteredItemAttributes() {
        return new LinkedHashSet<>(ITEM_ATTRIBUTES.keySet());
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID playerUUID = player.getUUID();
        PLAYER_STATIC_ATTRIBUTES.remove(playerUUID);
        DAMAGE_MODIFIERS.remove(playerUUID);
        PLAYER_DYNAMIC_ATTRIBUTES.remove(playerUUID);
        DIRTY_ATTRIBUTES.remove(playerUUID);
        PENDING_RECALC.remove(playerUUID);
    }

    // 禁用状态与移速缓存先重建，生命值在 LOWEST 阶段恢复。
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOW)
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        recalculateAndCachePlayerAttributes(player);
    }

    /**
     * 标记脏属性并调度防抖重算。
     * <p>
     * 同一 tick 内多个动态属性修改会合并到同一批脏属性中，
     * 防抖到期后只执行一次局部重算。
     */
    private static void markDirtyAndScheduleRecalc(UUID playerUUID, String attributeName) {
        DIRTY_ATTRIBUTES.computeIfAbsent(playerUUID, k -> ConcurrentHashMap.newKeySet()).add(attributeName);

        long scheduleTick = TickScheduler.getCurrentTick() + RECALC_DEBOUNCE_TICKS;
        PENDING_RECALC.put(playerUUID, scheduleTick);

        if (!recalcSchedulerRegistered) {
            recalcSchedulerRegistered = true;
            TickScheduler.register("attr_partial_recalc", 1, AttributeManager::processScheduledRecalculations);
        }
    }

    /**
     * 防抖处理：tick 末检查待处理的局部重算。
     * <p>
     * 仅对脏属性进行局部重算（不重新扫描物品），然后触发 PlayerAttributesCalculatedEvent（附带脏属性集合）。
     */
    private static void processScheduledRecalculations(long currentTick) {
        if (PENDING_RECALC.isEmpty()) return;

        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;

        Set<UUID> toProcess = new HashSet<>();
        for (Map.Entry<UUID, Long> entry : PENDING_RECALC.entrySet()) {
            if (currentTick >= entry.getValue()) {
                toProcess.add(entry.getKey());
            }
        }

        for (UUID playerUUID : toProcess) {
            PENDING_RECALC.remove(playerUUID);
            Set<String> dirtyAttrs = DIRTY_ATTRIBUTES.remove(playerUUID);
            if (dirtyAttrs == null || dirtyAttrs.isEmpty()) continue;

            ServerPlayer player = server.getPlayerList().getPlayer(playerUUID);
            if (player == null) continue;

            // 局部重算：不需要重新扫描物品，只需重新计算脏属性对应的终值
            // 动态属性已在 setDynamicAttribute 中直接修改，此处只需触发事件
            Map<String, Double> allAttrs = getPlayerAttributes(playerUUID);

            // 发出局部重算事件，附带脏属性集合
            NeoForge.EVENT_BUS.post(new PlayerAttributesCalculatedEvent(playerUUID, allAttrs, player, dirtyAttrs));
        }
    }

    public static void clearAllPlayerAttributes() {
        PLAYER_STATIC_ATTRIBUTES.clear();
        DAMAGE_MODIFIERS.clear();
    }

    public static class AttributeValueSet {
        private final Map<AttributeType, Map<String, Double>> values = new EnumMap<>(AttributeType.class);

        private final Map<AttributeType, Double> totals = new EnumMap<>(AttributeType.class);

        public void addValue(AttributeType type, double value) {
            Map<String, Double> providers = values.computeIfAbsent(type, ignored -> new HashMap<>());
            providers.put("static_" + providers.size(), value);
            totals.remove(type);
        }

        public void setProviderValue(AttributeType type, String providerKey, double value) {
            values.computeIfAbsent(type, ignored -> new HashMap<>()).put(providerKey, value);
            totals.remove(type);
        }

        public double getProviderValue(AttributeType type, String providerKey) {
            var providers = values.get(type);
            return providers == null ? Double.NaN : providers.getOrDefault(providerKey, Double.NaN);
        }

        public void removeProviderValue(String providerKey) {
            for (var it = values.entrySet().iterator(); it.hasNext();) {
                var entry = it.next();
                if (entry.getValue().remove(providerKey) == null) continue;
                totals.remove(entry.getKey());
                if (entry.getValue().isEmpty()) it.remove();
            }
        }

        public double getFinalValue(AttributeType type) {
            double total = getDynamicFinalValue(type);
            return type == AttributeType.PERCENT ? total + 1 : total;
        }

        public double getDynamicFinalValue(AttributeType type) {
            Double cached = totals.get(type);
            if (cached != null) return cached;
            var providers = values.get(type);
            if (providers == null) return getDynamicDefaultValue(type);
            double total = type == AttributeType.INDEPENDENT_MULTIPLY
                    ? providers.values().stream().mapToDouble(v -> 1 + v).reduce(1, (a, b) -> a * b)
                    : providers.values().stream().mapToDouble(Double::doubleValue).sum();
            totals.put(type, total);
            return total;
        }

        /**
         * 获取排除指定前缀provider后的动态最终值
         */
        public double getDynamicFinalValueExcluding(AttributeType type, String excludePrefix) {
            Map<String, Double> typeValues = values.get(type);
            if (typeValues == null) return getDynamicDefaultValue(type);

            return switch (type) {
                case BASE -> typeValues.entrySet().stream()
                        .filter(e -> !e.getKey().startsWith(excludePrefix))
                        .mapToDouble(Map.Entry::getValue).sum();
                case PERCENT -> typeValues.entrySet().stream()
                        .filter(e -> !e.getKey().startsWith(excludePrefix))
                        .mapToDouble(Map.Entry::getValue).sum();
                case INDEPENDENT_MULTIPLY -> typeValues.entrySet().stream()
                        .filter(e -> !e.getKey().startsWith(excludePrefix))
                        .mapToDouble(e -> 1 + e.getValue()).reduce(1, (a, b) -> a * b);
                case POST_ADD -> typeValues.entrySet().stream()
                        .filter(e -> !e.getKey().startsWith(excludePrefix))
                        .mapToDouble(Map.Entry::getValue).sum();
            };
        }

        public boolean isEmpty() {
            return values.isEmpty();
        }
    }
}
