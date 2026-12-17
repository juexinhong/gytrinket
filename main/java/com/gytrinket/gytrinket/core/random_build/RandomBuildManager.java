package com.gytrinket.gytrinket.core.random_build;

import net.minecraft.core.Registry;

import com.gytrinket.gytrinket.compat.CuriosCompat;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.event.QuickEquipEvent;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.storage.PlayerStore;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import com.gytrinket.gytrinket.storage.datacenter.PlayerDataCenter;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.critereon.InventoryChangeTrigger;
import net.minecraft.advancements.critereon.ItemPredicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 随机构建系统
 *
 * 启用后玩家面板经验条上方会出现 7 格（六边形排列）随机池，
 * 玩家消耗 1 个升级点即可将随机物品装备到光点核心。
 *
 * 随机池优先级：
 * 1. 玩家核心内没有护盾类物品时 -> 只给基础护盾（不含带"+"的强化护盾）
 * 2. 没有机身类物品时 -> 只给机身
 * 3. 否则 -> 随机模块（注册了属性或特殊机制的物品，排除零件/护盾/机身）
 *
 * 模块过滤规则：
 * - 不出现玩家已拥有的物品（含饰品栏）
 * - 不出现依赖未满足的物品（如模块2依赖模块1但玩家没有模块1）
 * - 不出现被禁用/互斥的物品（如模块1禁用了模块2且玩家装备了模块1）
 * - 不出现仅饰品栏生效的饰品（注册了 Curios ICurio 行为，刷入光点核心会丢失效果）
 */
public class RandomBuildManager {

    public static final int POOL_SIZE = 7;
    /** 兑换一件随机物品消耗的基础升级点（实际消耗 = 该值 × 配置的升级点消耗倍数） */
    public static final int EQUIP_COST = 1;

    /**
     * 从随机池获取 1 件物品的升级点消耗 = 基础 1 点 × 配置的消耗倍数（升级点惩罚，默认 8）。
     * 代币模式不消耗升级点，不受此倍数影响。
     * 快速装备在非免费模式下也跟随此消耗。
     */
    public static int getEquipUpgradePointCost() {
        return EQUIP_COST * Config.getRandomBuildUpgradePointsMultiplier();
    }

    /** 缓存每个玩家最近生成的随机池，用于装备时的合法性校验 */
    private static final Map<UUID, List<String>> CACHED_POOLS = new HashMap<>();

    private RandomBuildManager() {}

    // ==================== 持久化 ====================

    /** 保存随机池到玩家持久数据（重进游戏后保持） */
    private static void savePool(UUID playerUUID, List<String> pool) {
        PlayerDataCenter.setData(playerUUID, RandomBuildDataSlot.KEY, new ArrayList<>(pool));
    }

    /** 清除玩家持久化的随机池（装备完成后） */
    private static void clearStoredPool(UUID playerUUID) {
        PlayerDataCenter.removeData(playerUUID, RandomBuildDataSlot.KEY);
    }

    /** 是否已有可用的随机池（内存缓存或持久化数据） */
    public static boolean hasStoredPool(UUID playerUUID) {
        if (CACHED_POOLS.containsKey(playerUUID)) {
            return !CACHED_POOLS.get(playerUUID).isEmpty();
        }
        List<String> saved = PlayerDataCenter.getData(playerUUID, RandomBuildDataSlot.KEY);
        if (saved != null && !saved.isEmpty()) {
            CACHED_POOLS.put(playerUUID, saved);
            return true;
        }
        return false;
    }

    // ==================== 判定 ====================

    /** 是否为护盾类物品（注册了护盾类型） */
    public static boolean isShieldItem(String itemId, Item item) {
        ResourceLocation rl = ForgeRegistries.ITEMS.getKey(item);
        if (rl == null) return false;
        return !Config.getItemShieldTypes(rl).isEmpty();
    }

    /** 是否为基础护盾（不含带"+"的强化护盾，如 shield_gy2/shield_aura_ring3 等） */
    public static boolean isBaseShieldItem(String itemId, Item item) {
        return isShieldItem(itemId, item) && !itemId.matches(".*\\d$");
    }

    /** 是否为机身类物品 */
    public static boolean isBodyItem(Item item) {
        return Config.isBodyItem(item);
    }

    /** 是否为零件类物品（id 以 _part 结尾，如 drone_part；纯名零件本身不注册属性/机制，已被 isQuickEquipItem 排除） */
    public static boolean isPartItem(String itemId) {
        return itemId.endsWith("_part");
    }

    /**
     * 是否饰品类物品（注册了 Curios ICurio 行为，可穿戴在饰品栏）。
     * <p>
     * 这类物品的效果由 Curios 在穿戴时提供，放进光点核心反而会失效：
     * 从随机构建池候选排除，且禁止快速装备到光点核心。未安装 Curios 时恒为 false。
     */
    public static boolean isTrinketItem(Item item) {
        if (!CuriosCompat.isCuriosLoaded()) return false;
        ItemStack stack = new ItemStack(item);
        if (stack.isEmpty()) return false;
        return CuriosApi.getCuriosHelper().getCurio(stack).isPresent();
    }

    /** 是否为模块类物品：注册了属性或特殊机制，且不是护盾/机身/零件 */
    public static boolean isModuleItem(String itemId, Item item) {
        if (!QuickEquipEvent.isQuickEquipItem(itemId, item)) return false;
        if (isShieldItem(itemId, item)) return false;
        if (isBodyItem(item)) return false;
        if (isPartItem(itemId)) return false;
        return true;
    }

    /** 是否被禁用：玩家装备的物品禁用了该物品（互斥/类别），或该物品依赖未满足 */
    private static boolean isDisabledByEquipped(UUID playerUUID, String itemId, Set<String> coreIds) {
        // 互斥：玩家装备了 disabler，其 disables 列表含 itemId
        Map<String, Set<String>> disableTargets = DefsManager.getDisableTargets();
        for (Map.Entry<String, Set<String>> entry : disableTargets.entrySet()) {
            if (coreIds.contains(entry.getKey()) && entry.getValue().contains(itemId)) {
                return true;
            }
        }
        // 类别禁用：玩家装备了 disabler，其 disablesCategories 对应类别含 itemId（如快速重构禁用护盾类）
        Map<String, Set<String>> disableCategories = DefsManager.getDisableCategories();
        for (Map.Entry<String, Set<String>> entry : disableCategories.entrySet()) {
            if (!coreIds.contains(entry.getKey())) continue;
            for (String category : entry.getValue()) {
                if (Config.resolveDisableCategory(category).contains(itemId)) {
                    return true;
                }
            }
        }
        // OR 依赖（dependsOn）：所有依赖都未装备时不可用
        Set<String> deps = DefsManager.getDependencies().get(itemId);
        if (deps != null && !deps.isEmpty()) {
            boolean anyDepAvailable = false;
            for (String dep : deps) {
                if (coreIds.contains(dep)) {
                    anyDepAvailable = true;
                    break;
                }
            }
            if (!anyDepAvailable) return true;
        }
        // AND 依赖（dependsOnAll，OR 组）：组间 AND、组内 OR，支持 category:xxx 类别引用
        List<List<String>> groups = DefsManager.getDependenciesAll().get(itemId);
        if (groups != null && !groups.isEmpty()) {
            for (List<String> group : groups) {
                boolean anyInGroup = false;
                for (String dep : group) {
                    if (dependencyAvailable(coreIds, dep)) {
                        anyInGroup = true;
                        break;
                    }
                }
                if (!anyInGroup) return true;
            }
        }
        return false;
    }

    /** 判断单个依赖在玩家核心中是否可用：支持普通物品 id 与 "category:xxx" 类别引用 */
    private static boolean dependencyAvailable(Set<String> coreIds, String dep) {
        if (dep.startsWith("category:")) {
            Set<String> items = Config.resolveDependencyCategory(dep.substring("category:".length()));
            for (String id : items) {
                if (coreIds.contains(id)) return true;
            }
            return false;
        }
        return coreIds.contains(dep);
    }

    /** 护盾类别是否被禁用（如装备了快速重构模块 -> 禁用了整个护盾类） */
    private static boolean isShieldCategoryDisabled(Set<String> coreIds) {
        Map<String, Set<String>> disableCategories = DefsManager.getDisableCategories();
        for (Map.Entry<String, Set<String>> entry : disableCategories.entrySet()) {
            if (coreIds.contains(entry.getKey()) && entry.getValue().contains("shields")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 是否为主护盾增幅模块（primary_shield_amplification_items 声明）。
     * <p>
     * 护盾类别被禁用时（如装备快速重构模块），这些模块不会主动被禁用
     * （部分模块仍有非护盾增幅效果），但不再出现在随机构建池中。
     */
    private static boolean isPrimaryShieldAmplificationItem(String itemId) {
        return DefsManager.getItemSet("primary_shield_amplification_items").contains(itemId);
    }

    // ==================== 候选物品收集 ====================

    private static List<String> collectItems(ItemFilter filter) {
        List<String> result = new ArrayList<>();
        // 遍历全部已注册物品（不限本模组命名空间），由 filter 判定是否注册了本模组属性或特殊机制
        for (Item item : ForgeRegistries.ITEMS) {
            ResourceLocation rl = ForgeRegistries.ITEMS.getKey(item);
            if (rl == null) continue;
            // 排除仅饰品栏生效的饰品：刷入光点核心会丢失效果
            if (isTrinketItem(item)) continue;
            String itemId = rl.toString();
            if (filter.accept(itemId, item)) {
                result.add(itemId);
            }
        }
        return result;
    }

    private interface ItemFilter {
        boolean accept(String itemId, Item item);
    }

    // ==================== 随机池生成 ====================

    public static List<String> generatePool(ServerPlayer player) {
        return generatePool(player, null);
    }

    /**
     * 生成随机池
     * @param player 玩家
     * @param avoid 需要尽量避免的物品 id 集合（如上一轮随机池），可为 null
     */
    public static List<String> generatePool(ServerPlayer player, Set<String> avoid) {
        if (!Config.isRandomBuildEnabled()) return List.of();

        // 已装备物品 = 光点核心存储 + Curios 饰品栏（光点核心内容扩展）
        Set<String> coreIds = new HashSet<>();
        for (ItemStack stack : PlayerStoreUtils.getAllEquippedStacks(player)) {
            ResourceLocation rl = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (rl != null) coreIds.add(rl.toString());
        }

        List<String> pool = new ArrayList<>();
        boolean hasShield = false;
        boolean hasBody = false;
        for (String id : coreIds) {
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
            if (item == null) continue;
            if (isShieldItem(id, item)) hasShield = true;
            if (isBodyItem(item)) hasBody = true;
        }

        if (!hasShield && !isShieldCategoryDisabled(coreIds)) {
            // 护盾池：仅基础护盾，过滤已拥有/被禁用（护盾类别被禁用时直接跳过，不进入护盾池）
            pool.addAll(collectItems((id, item) -> isBaseShieldItem(id, item)
                    && !coreIds.contains(id)
                    && !isDisabledByEquipped(player.getUUID(), id, coreIds)));
        } else if (!hasBody) {
            // 机身池
            pool.addAll(collectItems((id, item) -> isBodyItem(item)
                    && !coreIds.contains(id)
                    && !isDisabledByEquipped(player.getUUID(), id, coreIds)));
        } else {
            // 模块池：排除已有、依赖未满足、被禁用的；护盾类别被禁用时排除主护盾增幅模块
            boolean shieldCategoryDisabled = isShieldCategoryDisabled(coreIds);
            pool.addAll(collectItems((id, item) -> isModuleItem(id, item)
                    && !coreIds.contains(id)
                    && !isDisabledByEquipped(player.getUUID(), id, coreIds)
                    && !(shieldCategoryDisabled && isPrimaryShieldAmplificationItem(id))));
        }

        // 尽量不与上一轮重复：优先从排除 avoid 的候选中取，不足时再补足
        if (avoid != null && !avoid.isEmpty()) {
            List<String> avoided = new ArrayList<>();
            for (String id : pool) {
                if (!avoid.contains(id)) avoided.add(id);
            }
            if (avoided.size() < pool.size() && avoided.size() < POOL_SIZE) {
                List<String> rest = new ArrayList<>();
                for (String id : pool) {
                    if (!avoided.contains(id)) rest.add(id);
                }
                Collections.shuffle(rest);
                int need = Math.min(POOL_SIZE - avoided.size(), rest.size());
                for (int i = 0; i < need; i++) {
                    avoided.add(rest.get(i));
                }
            }
            pool = avoided;
        }

        Collections.shuffle(pool);
        if (pool.size() > POOL_SIZE) {
            pool = new ArrayList<>(pool.subList(0, POOL_SIZE));
        }
        CACHED_POOLS.put(player.getUUID(), pool);
        savePool(player.getUUID(), pool);
        return pool;
    }

    public static List<String> getCurrentPool(UUID playerUUID) {
        List<String> pool = CACHED_POOLS.get(playerUUID);
        if (pool != null) return pool;
        List<String> saved = PlayerDataCenter.getData(playerUUID, RandomBuildDataSlot.KEY);
        if (saved != null) {
            CACHED_POOLS.put(playerUUID, saved);
            return saved;
        }
        return List.of();
    }

    /**
     * 打开玩家面板时主动检查装备详情：
     * 若玩家已装备独占类物品（护盾/机身），但当前随机池仍是对应独占类池（护盾池/机身池），
     * 则重新生成随机池并持久化（解决持久化池在装备变化后不及时更新的问题）。
     * @return 是否发生了刷新
     */
    public static boolean refreshIfExclusiveStale(ServerPlayer player) {
        List<String> pool = getCurrentPool(player.getUUID());
        if (pool.isEmpty()) return false;

        boolean hasShield = false;
        boolean hasBody = false;
        for (ItemStack stack : PlayerStoreUtils.getAllEquippedStacks(player)) {
            ResourceLocation rl = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (rl == null) continue;
            Item item = stack.getItem();
            String id = rl.toString();
            if (isShieldItem(id, item)) hasShield = true;
            if (isBodyItem(item)) hasBody = true;
        }

        boolean allShield = true;
        boolean allBody = true;
        for (String id : pool) {
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
            if (item == null) continue;
            if (!isShieldItem(id, item)) allShield = false;
            if (!isBodyItem(item)) allBody = false;
        }

        if (hasShield && allShield) {
            generatePool(player, new HashSet<>(pool));
            return true;
        }
        if (hasBody && allBody) {
            generatePool(player, new HashSet<>(pool));
            return true;
        }
        return false;
    }

    /** 玩家登出时清理内存缓存（持久化数据保留，重进后恢复） */
    public static void clearPlayerData(UUID playerUUID) {
        CACHED_POOLS.remove(playerUUID);
    }

    // ==================== 装备 ====================

    /**
     * 将随机池中的物品装备到光点核心。
     * <p>
     * 代币机制启用时消耗玩家背包中的代币（每次 1 个，不受倍数影响），
     * 否则消耗升级点（基础 1 点 × 配置的升级点消耗倍数，默认 5 点）。
     * @return 成功返回 true；失败返回 false（调用方负责发送提示消息）
     */
    public static boolean equipItem(ServerPlayer player, String itemId) {
        if (!Config.isRandomBuildEnabled()) return false;
        UUID uuid = player.getUUID();
        boolean tokenMode = Config.isRandomBuildTokenEnabled();
        int upgradePointCost = getEquipUpgradePointCost();

        // 代币模式：检查背包代币；否则检查升级点（含消耗倍数惩罚）
        if (tokenMode) {
            if (countTokens(player) < EQUIP_COST) return false;
        } else {
            if (ModLevelManager.getUpgradePoints(uuid) < upgradePointCost) return false;
        }

        List<String> pool = CACHED_POOLS.get(uuid);
        if (pool == null || !pool.contains(itemId)) return false;

        ResourceLocation rl = new ResourceLocation(itemId);
        Item item = ForgeRegistries.ITEMS.getValue(rl);
        if (item == null) return false;

        PlayerStore store = PlayerStoreManager.getPlayerStore(player);
        if (store == null) return false;
        ItemStackHandler handler = store.getItemHandler();

        // 再次校验依赖/禁用/重复
        Set<String> coreIds = new HashSet<>();
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (!stack.isEmpty()) {
                ResourceLocation sr = ForgeRegistries.ITEMS.getKey(stack.getItem());
                if (sr != null) coreIds.add(sr.toString());
            }
        }
        if (coreIds.contains(itemId)) return false;
        if (isDisabledByEquipped(uuid, itemId, coreIds)) return false;
        // 护盾类别被禁用时，主护盾增幅模块不可装备（与池生成一致）
        if (isShieldCategoryDisabled(coreIds) && isPrimaryShieldAmplificationItem(itemId)) return false;

        int emptySlot = -1;
        for (int i = 0; i < handler.getSlots(); i++) {
            if (handler.getStackInSlot(i).isEmpty()) {
                emptySlot = i;
                break;
            }
        }
        if (emptySlot < 0) return false;

        handler.setStackInSlot(emptySlot, new ItemStack(item, 1));
        if (tokenMode) {
            // 代币模式：消耗背包代币 1 个（不消耗升级点，不受倍数影响）
            if (!consumeToken(player)) {
                handler.setStackInSlot(emptySlot, ItemStack.EMPTY);
                return false;
            }
        } else {
            // 常规模式：消耗升级点（基础 1 点 × 配置倍数）
            if (!ModLevelManager.consumeUpgradePoints(uuid, upgradePointCost)) {
                handler.setStackInSlot(emptySlot, ItemStack.EMPTY);
                return false;
            }
        }

        // 装备成功：物品直接进入光点核心（绕过玩家背包），手动触发对应物品的"获得物品"进度
        triggerItemAdvancements(player, new ItemStack(item, 1));

        CACHED_POOLS.remove(uuid);
        clearStoredPool(uuid);
        return true;
    }

    /**
     * 触发该物品对应的"获得物品"进度。
     * <p>
     * 原版 {@link InventoryChangeTrigger}（inventory_changed）在物品进入玩家背包时触发；
     * 随机构建池将物品直接装备到光点核心存储，不经过背包，因此需要手动遍历进度，
     * 对 criterion 中 inventory_changed 条件匹配该物品的进度调用 award
     * （award 内部会校验前置进度，前置未满足时自动忽略）。
     */
    public static void triggerItemAdvancements(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        int matched = 0;
        for (Advancement advancement : player.server.getAdvancements().getAllAdvancements()) {
            for (Map.Entry<String, net.minecraft.advancements.Criterion> criterionEntry : advancement.getCriteria().entrySet()) {
                net.minecraft.advancements.Criterion criterion = criterionEntry.getValue();
                if (criterion.getTrigger() instanceof InventoryChangeTrigger.TriggerInstance t
                        && matchesInventoryTrigger(t, stack)) {
                    matched++;
                    boolean awarded = player.getAdvancements().award(advancement, criterionEntry.getKey());
                }
            }
        }
        if (matched > 0) {
        } else {
        }
    }

    /** 判断 inventory_changed 条件的物品谓词列表是否匹配该物品（忽略 count/slots 约束）
     *  1.20.1 的 TriggerInstance 无公共访问器，通过反射读取私有字段 predicates
     *  （双名回退：开发环境 Mojang 名 predicates / 正式发布 SRG 名 f_43179_） */
    private static boolean matchesInventoryTrigger(InventoryChangeTrigger.TriggerInstance t, ItemStack stack) {
        try {
            net.minecraft.advancements.critereon.ItemPredicate[] items = null;
            for (String fieldName : new String[]{"predicates", "f_43179_"}) {
                try {
                    java.lang.reflect.Field field = InventoryChangeTrigger.TriggerInstance.class.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    items = (net.minecraft.advancements.critereon.ItemPredicate[]) field.get(t);
                    break;
                } catch (NoSuchFieldException ignored) {
                }
            }
            if (items == null) {
                return false;
            }
            for (net.minecraft.advancements.critereon.ItemPredicate p : items) {
                if (p.matches(stack)) {
                    return true;
                }
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    /** 解析配置中的代币物品；无效配置返回 null */
    public static Item getTokenItem() {
        String id = Config.getRandomBuildTokenItemId();
        if (id == null || id.isEmpty()) return null;
        try {
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
            return (item != null && item != net.minecraft.world.item.Items.AIR) ? item : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 获取配置的代币物品堆栈（反悔配方产物）；配置无效时返回空堆栈 */
    public static ItemStack getTokenStack() {
        Item token = getTokenItem();
        return token == null ? ItemStack.EMPTY : new ItemStack(token, 1);
    }

    /** 是否为配置的代币物品本身 */
    public static boolean isTokenItem(Item item) {
        Item token = getTokenItem();
        return token != null && token == item;
    }

    // ==================== 构建池物品标签 ====================

    /**
     * 构建池物品标签（data/gytrinket/tags/items/random_build_pool.json）。
     * <p>
     * 判定 {@link #isRandomBuildPoolItem} = 标签成员 ∪ 护盾（含 + 系列）/机身/模块。
     * 标签文件用于额外声明数据驱动之外的物品（类似原版物品标签行为）。
     */
    public static final TagKey<Item> RANDOM_BUILD_POOL_TAG =
            TagKey.create(Registry.ITEM_REGISTRY, new ResourceLocation(gytrinket.MODID, "random_build_pool"));

    /**
     * 是否为构建池物品（反悔配方可转化范围）：全部护盾（含 + 系列强化护盾）/机身/模块，
     * 或构建池标签声明的物品。范围大于随机构建池的洗入范围（洗入仅限基础护盾，排除 + 系列）。
     * <p>
     * 排除仅饰品栏生效的饰品（与随机构建池候选的排除机制一致：效果由 Curios 穿戴提供，
     * 刷入光点核心会失效，也不应被反悔转化）。反悔配方（物品 → 点点光辉）以此判定可合成物品。
     */
    public static boolean isRandomBuildPoolItem(Item item) {
        // 排除仅饰品栏生效的饰品：与随机构建池候选排除机制一致
        if (isTrinketItem(item)) return false;
        if (item.builtInRegistryHolder().is(RANDOM_BUILD_POOL_TAG)) {
            return true;
        }
        ResourceLocation rl = ForgeRegistries.ITEMS.getKey(item);
        if (rl == null) return false;
        String itemId = rl.toString();
        // 护盾类用完整判定（含 + 系列强化护盾）：构建池不洗入强化护盾，但反悔转化允许
        return isShieldItem(itemId, item) || isBodyItem(item) || isModuleItem(itemId, item);
    }

    /** 统计玩家背包中持有的代币数量 */
    public static int countTokens(ServerPlayer player) {
        Item token = getTokenItem();
        if (token == null) return 0;
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty() && stack.getItem() == token) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** 从玩家背包扣除 1 个代币；成功返回 true */
    private static boolean consumeToken(ServerPlayer player) {
        Item token = getTokenItem();
        if (token == null) return false;
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty() && stack.getItem() == token) {
                stack.shrink(1);
                return true;
            }
        }
        return false;
    }
}
