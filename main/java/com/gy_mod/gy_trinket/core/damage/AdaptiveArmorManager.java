package com.gy_mod.gy_trinket.core.damage;

import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.attribute.AttributeManager;
import com.gy_mod.gy_trinket.core.shield.DisableSystem;
import com.gy_mod.gy_trinket.core.shield.ShieldManager;
import com.gy_mod.gy_trinket.event.PlayerAttributesCalculatedEvent;
import com.gy_mod.gy_trinket.network.NetworkHandler;
import com.gy_mod.gy_trinket.storage.PlayerStoreUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;

import java.util.*;

/**
 * 适应性装甲管理器（对齐新星漂移 Adaptive Armor + Channeling 逻辑）
 * <p>
 * 新星漂移核心参数与换算（MC 20 HP ↔ 新星漂移 100 船体，1:5 折算）：
 * <ul>
 *   <li>叠层系数：{@code armorStackQuantity = 0.175} × 5 = {@code 0.875} 层/点 MC 伤害（每 20 点 MC 伤害产生 17.5 层）</li>
 *   <li>小数累加器：{@code armorStackFraction} 跨受击保留小数叠层；直接命中保底 1 层，持续伤害/自伤不保底</li>
 *   <li>总层数上限：{@code armorStackMax = 50} 层</li>
 *   <li>持续时间：{@code armorStackBaseDuration = 2.5s}（50 tick），每批独立计时，受 {@code adaptive_armor_duration} 缩放</li>
 *   <li>伤害减免：复利公式 {@code 1 - (1 - 0.01)^stacks = 1 - 0.99^stacks}（50 层满层减伤 39.50%）</li>
 *   <li>联结（Channeling）：每层线性提供 +1% 护盾效果与 +1% 恢复效率（独立乘区，50 层最高 +50%）</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = com.gy_mod.gy_trinket.gytrinket.MODID)
public class AdaptiveArmorManager {
    private static final AdaptiveArmorManager INSTANCE = new AdaptiveArmorManager();

    /** 新星漂移原生单层复利减伤率（armorStackResistanceMult = 0.01） */
    public static final double ND_RESISTANCE_PER_STACK = 0.01;
    /** 新星漂移原生总层数上限（armorStackMax = 50） */
    public static final int ND_MAX_STACKS = 50;
    /** 新星漂移原生基础持续时间（2.5 秒 = 50 tick） */
    public static final int ND_BASE_DURATION_TICKS = 50;
    /** 按 1:5 血量比例折算后的默认叠层系数（0.175 * 5 = 0.875 层/点 MC 伤害） */
    public static final double DEFAULT_LAYERS_PER_DAMAGE = 0.875;
    /** 联结（Channeling）每层线性提供的护盾效果与恢复效率加成（+1%/层） */
    public static final double ND_BOND_BONUS_PER_STACK = 0.01;

    /** 玩家是否启用适应性装甲的缓存 */
    private static final Set<UUID> PLAYER_HAS_ADAPTIVE_ARMOR = new java.util.concurrent.CopyOnWriteArraySet<>();

    /** 玩家是否启用适应性装甲护盾效果（联结）的缓存 */
    private static final Set<UUID> PLAYER_HAS_ADAPTIVE_ARMOR_SHIELD_EFFECT = new java.util.concurrent.CopyOnWriteArraySet<>();

    /**
     * 玩家的装甲叠层数据（每批独立到期时间戳）
     * <p>
     * 线程安全约定：该结构仅允许在服务端主线程访问（伤害链、PlayerTickEvent、
     * 服务端发包均运行于服务端主线程；客户端 tick 已通过 isClientSide() 拦截）。
     */
    private static final Map<UUID, List<ArmorLayerBatch>> PLAYER_ARMOR_LAYERS = new java.util.concurrent.ConcurrentHashMap<>();

    /** 玩家的叠层小数累加器（对应新星漂移 armorStackFraction） */
    private static final Map<UUID, Double> PLAYER_STACK_FRACTION = new java.util.concurrent.ConcurrentHashMap<>();

    private AdaptiveArmorManager() {}

    public static AdaptiveArmorManager getInstance() {
        return INSTANCE;
    }

    /**
     * 检查玩家是否启用适应性装甲
     */
    public boolean hasAdaptiveArmor(Player player) {
        return PLAYER_HAS_ADAPTIVE_ARMOR.contains(player.getUUID());
    }

    /**
     * 检查玩家是否启用适应性装甲护盾效果（联结）
     */
    public boolean hasAdaptiveArmorShieldEffect(Player player) {
        return PLAYER_HAS_ADAPTIVE_ARMOR_SHIELD_EFFECT.contains(player.getUUID());
    }

    /**
     * 获取玩家当前装甲叠层提供的联结（护盾效果 / 恢复效率）加成值（线性 +1%/层，50层 +50%）
     */
    public double getAdaptiveArmorShieldEffect(Player player) {
        if (!hasAdaptiveArmorShieldEffect(player)) {
            return 0.0;
        }
        return computeBondBonus(getTotalArmorLayers(player));
    }

    /**
     * 判断伤害来源是否为持续伤害或自伤（对应新星漂移 spawnArmorStack 第二参数 guaranteeAtLeastOne = false）。
     * 此类伤害仅按小数累加器累积叠层，不会在每次微小伤害跳字时保底送 1 层。
     */
    public static boolean isDotOrSelfDamage(DamageSource source) {
        if (source == null) {
            return false;
        }
        ResourceKey<DamageType> key = source.typeHolder().unwrapKey().orElse(null);
        if (key == ModDamageTypes.PLAYER_SELF_DAMAGE
                || key == ModDamageTypes.SHIELD_SELF_DAMAGE
                || key == ModDamageTypes.PROTOCOL_PLAYER_SELF_DAMAGE
                || key == ModDamageTypes.PROTOCOL_SHIELD_SELF_DAMAGE
                || key == ModDamageTypes.BURN_DAMAGE
                || key == ModDamageTypes.ON_FIRE_DAMAGE
                || key == ModDamageTypes.SIPHON_DAMAGE) {
            return true;
        }
        if (source.is(DamageTypeTags.IS_FIRE)) {
            return true;
        }
        return key == DamageTypes.WITHER
                || key == DamageTypes.MAGIC
                || key == DamageTypes.INDIRECT_MAGIC
                || key == DamageTypes.STARVE
                || key == DamageTypes.DROWN
                || key == DamageTypes.FREEZE
                || key == DamageTypes.DRY_OUT
                || key == DamageTypes.CRAMMING
                || key == DamageTypes.IN_WALL
                || key == DamageTypes.SWEET_BERRY_BUSH
                || key == DamageTypes.CACTUS
                || key == DamageTypes.DRAGON_BREATH;
    }

    /**
     * 纯函数：按新星漂移 {@code spawnArmorStack(damage, guaranteeAtLeastOne)} 计算本次产生的整数层数与剩余小数。
     *
     * @param currentStacks       当前活跃总层数
     * @param currentFraction     当前小数累加器
     * @param damage              本次承受的 MC 伤害值
     * @param layersPerDamage     每点 MC 伤害转化的叠层数（默认 0.875 = 5 * 0.175）
     * @param maxStacks           活跃总层数上限（默认 50）
     * @param guaranteeAtLeastOne 是否至少产生 1 层（直接受击为 true，持续伤害/自伤为 false）
     * @return {@code [spawnedCount, nextFraction]}
     */
    public static double[] computeSpawnedStacks(int currentStacks, double currentFraction,
                                                double damage, double layersPerDamage,
                                                int maxStacks, boolean guaranteeAtLeastOne) {
        double safeFraction = Double.isFinite(currentFraction) ? Math.max(0.0, currentFraction) : 0.0;
        if (!Double.isFinite(damage) || !Double.isFinite(layersPerDamage)
                || damage <= 0.0 || layersPerDamage <= 0.0 || maxStacks <= 0 || currentStacks >= maxStacks) {
            return new double[]{0.0, safeFraction};
        }

        double raw = safeFraction + damage * layersPerDamage;
        double room = maxStacks - currentStacks;
        if (raw > room) {
            raw = room;
        }

        int count = (int) Math.floor(raw);
        if (guaranteeAtLeastOne && count < 1) {
            count = 1;
            raw = 1.0;
        }

        double nextFraction = Math.max(0.0, raw - count);
        return new double[]{count, nextFraction};
    }

    /**
     * 纯函数：新星漂移适应性装甲复利减伤公式 {@code 1 - (1 - 0.01)^stacks}。
     * <ul>
     *   <li>0 层 → 0.00%</li>
     *   <li>1 层 → 1.00%</li>
     *   <li>10 层 → 9.56%</li>
     *   <li>25 层 → 22.22%</li>
     *   <li>50 层（满层）→ 39.50%</li>
     * </ul>
     */
    public static double computeDamageReduction(int totalStacks) {
        if (totalStacks <= 0) {
            return 0.0;
        }
        return 1.0 - Math.pow(1.0 - ND_RESISTANCE_PER_STACK, totalStacks);
    }

    /**
     * 纯函数：新星漂移联结（Channeling）加成公式，每层线性提供 +1%（50 层 +50%）。
     */
    public static double computeBondBonus(int totalStacks) {
        if (totalStacks <= 0) {
            return 0.0;
        }
        return totalStacks * ND_BOND_BONUS_PER_STACK;
    }

    /** 记录一次实际承伤。直接命中保底一层，自伤和持续伤害使用小数累加。 */
    public void recordDamage(Player player, DamageSource source, double damage) {
        if (!(player instanceof ServerPlayer) || !player.isAlive() || !hasAdaptiveArmor(player)
                || !Double.isFinite(damage) || damage <= 0.0) {
            return;
        }
        addArmorLayersFromDamage(player, damage, !isDotOrSelfDamage(source));
    }

    private void addArmorLayersFromDamage(Player player, double damage, boolean guaranteeAtLeastOne) {
        UUID uuid = player.getUUID();
        long now = player.level().getGameTime();
        boolean expired = pruneExpired(uuid, now);

        int currentStacks = getTotalArmorLayers(uuid);
        int maxStacks = Config.getAdaptiveArmorMaxStacks();
        double currentFraction = PLAYER_STACK_FRACTION.getOrDefault(uuid, 0.0);
        double layersPerDamage = Config.getAdaptiveArmorLayersPerDamage();

        double[] result = computeSpawnedStacks(
                currentStacks, currentFraction, damage, layersPerDamage, maxStacks, guaranteeAtLeastOne);
        int spawned = (int) result[0];
        double nextFraction = result[1];

        if (nextFraction > 1e-9) {
            PLAYER_STACK_FRACTION.put(uuid, nextFraction);
        } else {
            PLAYER_STACK_FRACTION.remove(uuid);
        }

        if (spawned <= 0) {
            if (expired) {
                publishLayers(player);
            }
            return;
        }

        // 获取基础持续时间与玩家的适应性装甲持续时间属性（百分比加成，基准 1.0）
        int baseDuration = Config.getAdaptiveArmorDuration();
        double durationPercent = AttributeManager.getPlayerAttribute(uuid, "adaptive_armor_duration");
        long finalDuration = Math.max(1L, Math.min(Math.round(baseDuration * durationPercent), Integer.MAX_VALUE));

        PLAYER_ARMOR_LAYERS.computeIfAbsent(uuid, k -> new ArrayList<>())
                .add(new ArmorLayerBatch(spawned, now + finalDuration));

        publishLayers(player);
    }

    /**
     * 更新联结（护盾效果和恢复效率）动态属性：线性 +1%/层（独立乘区）
     */
    private static void updateShieldEffectAttribute(UUID uuid) {
        if (!PLAYER_HAS_ADAPTIVE_ARMOR_SHIELD_EFFECT.contains(uuid)) {
            removeBondDynamicAttributes(uuid);
            return;
        }

        int totalStacks = getTotalArmorLayers(uuid);
        if (totalStacks <= 0) {
            removeBondDynamicAttributes(uuid);
        } else {
            double bondBonus = computeBondBonus(totalStacks);
            AttributeManager.setDynamicAttribute(uuid, "adaptive_armor", "shield_effect_independent", bondBonus);
            AttributeManager.setDynamicAttribute(uuid, "adaptive_armor", "recovery_efficiency_independent", bondBonus);
        }
    }

    private static void removeBondDynamicAttributes(UUID uuid) {
        AttributeManager.removeDynamicAttribute(uuid, "adaptive_armor", "shield_effect_independent");
        AttributeManager.removeDynamicAttribute(uuid, "adaptive_armor", "recovery_efficiency_independent");
    }

    private static void syncHud(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            UUID uuid = serverPlayer.getUUID();
            NetworkHandler.sendShieldSyncToPlayer(
                    serverPlayer,
                    ShieldManager.getCurrentShield(uuid),
                    ShieldManager.getMaxShield(uuid));
        }
    }

    private static void publishLayers(Player player) {
        updateShieldEffectAttribute(player.getUUID());
        syncHud(player);
    }

    private static boolean pruneExpired(UUID uuid, long now) {
        List<ArmorLayerBatch> batches = PLAYER_ARMOR_LAYERS.get(uuid);
        if (batches == null) {
            return false;
        }
        boolean expired = batches.removeIf(batch -> batch.expireTick <= now);
        if (batches.isEmpty()) {
            PLAYER_ARMOR_LAYERS.remove(uuid);
        }
        return expired;
    }

    /**
     * 获取玩家当前所有活跃装甲叠层的总数（整数）
     */
    public static int getTotalArmorLayers(Player player) {
        if (player == null) {
            return 0;
        }
        return getTotalArmorLayers(player.getUUID());
    }

    private static int getTotalArmorLayers(UUID uuid) {
        List<ArmorLayerBatch> batches = PLAYER_ARMOR_LAYERS.get(uuid);
        if (batches == null) {
            return 0;
        }
        int total = 0;
        for (ArmorLayerBatch batch : batches) {
            total += batch.layers;
        }
        return total;
    }

    /** HUD 使用当前叠层显示减伤率。到期处理由服务端 tick 与承伤入口负责。 */
    public static double calculateDamageReduction(Player player) {
        return computeDamageReduction(getTotalArmorLayers(player));
    }

    public float reduceDamage(Player player, float damage) {
        if (!hasAdaptiveArmor(player) || damage <= 0.0F) {
            return damage;
        }
        if (pruneExpired(player.getUUID(), player.level().getGameTime())) {
            publishLayers(player);
        }
        return damage * (1.0F - (float) calculateDamageReduction(player));
    }

    /**
     * 每刻检查装甲叠层到期时间戳，移除过期的批次
     */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player player = event.player;
        if (player.level().isClientSide()) {
            return;
        }

        if (pruneExpired(player.getUUID(), player.level().getGameTime())) {
            publishLayers(player);
        }
    }

    /**
     * 监听属性计算完毕事件，检测玩家是否有适应性装甲与联结物品
     */
    @SubscribeEvent
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID playerUUID = event.getPlayerUUID();

        boolean hasAdaptiveArmor = false;
        boolean hasShieldEffect = false;

        // 已装备物品 = 光点核心存储 + Curios 饰品栏（光点核心内容扩展）
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (DisableSystem.isItemDisabled(playerUUID, stack)) continue;
            if (Config.isAdaptiveArmorItem(stack.getItem())) {
                hasAdaptiveArmor = true;
            }
            if (Config.isAdaptiveArmorShieldEffectItem(stack.getItem())) {
                hasShieldEffect = true;
            }
            if (hasAdaptiveArmor && hasShieldEffect) {
                break;
            }
        }

        if (hasAdaptiveArmor) {
            PLAYER_HAS_ADAPTIVE_ARMOR.add(playerUUID);
        } else {
            PLAYER_HAS_ADAPTIVE_ARMOR.remove(playerUUID);
            PLAYER_ARMOR_LAYERS.remove(playerUUID);
            PLAYER_STACK_FRACTION.remove(playerUUID);
        }

        if (hasShieldEffect && hasAdaptiveArmor) {
            PLAYER_HAS_ADAPTIVE_ARMOR_SHIELD_EFFECT.add(playerUUID);
        } else {
            PLAYER_HAS_ADAPTIVE_ARMOR_SHIELD_EFFECT.remove(playerUUID);
        }
        updateShieldEffectAttribute(playerUUID);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        PLAYER_HAS_ADAPTIVE_ARMOR.remove(uuid);
        PLAYER_HAS_ADAPTIVE_ARMOR_SHIELD_EFFECT.remove(uuid);
        clearPlayerState(uuid);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        clearPlayerState(event.getEntity().getUUID());
    }

    private static void clearPlayerState(UUID uuid) {
        PLAYER_ARMOR_LAYERS.remove(uuid);
        PLAYER_STACK_FRACTION.remove(uuid);
        removeBondDynamicAttributes(uuid);
    }

    /**
     * 装甲叠层批次类
     * 记录单次伤害产生的整数装甲叠层数量和到期游戏时间（绝对时间戳，每批独立计时）
     */
    private static class ArmorLayerBatch {
        final int layers;
        final long expireTick;

        ArmorLayerBatch(int layers, long expireTick) {
            this.layers = layers;
            this.expireTick = expireTick;
        }
    }
}
