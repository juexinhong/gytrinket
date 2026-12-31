package com.gytrinket.gytrinket.core.attack_mode.charged_attack;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attack_mode.AttackModeManager;
import com.gytrinket.gytrinket.core.attack_mode.AttackStateManager;
import com.gytrinket.gytrinket.core.attack_mode.PlayerAttackLockManager;
import com.gytrinket.gytrinket.core.attack_mode.GrudgeManager;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.modifier.player.attack.AttackSpeedManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 充能攻击管理器 - 服务端核心逻辑
 * <p>
 * 对齐《新星漂移》(Nova Drift) 充能射击（Charged Shot）充能与伤害机制（60 FPS 原生递推按 1 MC tick = 3 帧子步积分）：
 * 1. 需要光点核心中有指定物品才能启用
 * 2. 生效时禁用玩家正常攻击行为
 * 3. 按住左键（或右键）时充能，每 60 FPS 帧增量：
 *    {@code max(0.014 * chargeRate * charge * (1 - charge / 2.5) + 0.006, 0.00125 * chargeRate)}
 *    其中 {@code chargeRate} 为射速修正倍率（未加成基准为 1.0，不受武器固有攻速差异干扰）
 * 4. 总充能值 {@code storedCharge = chargedScale + rancorScale}（含积怨转化）
 * 5. 松开释放攻击：伤害 = 基础伤害 × (1 + storedCharge)；释放后积怨立即清零，
 *    基础充能值每 60 FPS 帧按 {@code × 0.975} 消退（低于 {@code 0.005} 归零），供点射连发平滑继承
 * <p>
 * 跨系统交互通过 AttackModeManager 策略管理：
 * - 充能期间强袭触发由管理器处理
 * - 充能释放后触发点射由管理器处理
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class ChargedAttackManager {

    /** 1 MC tick (20 TPS) 对应的新星漂移帧数 (60 FPS) */
    public static final int FRAMES60_PER_MC_TICK = 3;
    /** 新星漂移 chargeWeapons: S 型增速系数 (0.014) */
    public static final double ND_CHARGE_LOGISTIC_RATE = 0.014;
    /** 新星漂移 chargeWeapons: 收益递减软拐点 (2.5) */
    public static final double ND_CHARGE_SOFT_CAP = 2.5;
    /** 新星漂移 chargeWeapons: 起步基础步进 (0.006 / 60fps 帧) */
    public static final double ND_CHARGE_BASE_STEP = 0.006;
    /** 新星漂移 chargeWeapons: 过拐点后的保底缓增系数 (0.00125 * chargeRate / 60fps 帧) */
    public static final double ND_CHARGE_FLOOR_RATE = 0.00125;
    /** 新星漂移 oPowers_Step_0: 释放后每 60fps 帧保留倍率 (0.975) */
    public static final double ND_RELEASE_DECAY_MULT_PER_FRAME60 = 0.975;
    /** 新星漂移 oPowers_Step_0: 释放消退归零阈值 (0.005) */
    public static final double ND_RELEASE_ZERO_THRESHOLD = 0.005;
    /** 新星漂移 shootSpecialCases3: 玩家充能弹射物速度加成系数 (1 + 0.2 * storedCharge) */
    public static final double ND_PROJECTILE_VELOCITY_PER_CHARGE = 0.2;
    /** 新星漂移 shootSpecialCases3: 玩家充能范围/爆破半径加成系数 (1 + 0.2 * storedCharge) */
    public static final double ND_SWEEP_RANGE_PER_CHARGE = 0.2;

    // 玩家充能数据
    private static final Map<UUID, ChargedAttackData> PLAYER_CHARGE_DATA = new ConcurrentHashMap<>();

    // 拥有充能攻击能力的玩家集合
    private static final Set<UUID> PLAYER_HAS_CHARGED_ATTACK = new java.util.concurrent.CopyOnWriteArraySet<>();

    // 长按右键充能攻速修正值的动态属性命名空间与属性名
    private static final String CHARGED_ATTACK_NAMESPACE = "charged_attack";
    private static final String ATTACK_SPEED_FLAT_ATTRIBUTE = "attack_speed_flat";

    private ChargedAttackManager() {}

    /**
     * 新星漂移单帧（60 FPS）充能递推（纯数学，便于单元测试）
     *
     * @param currentCharge 当前基础充能值（不含积怨）
     * @param chargeRate    射速修正倍率（未加成基准为 1.0）
     * @return 推进 1 帧（1/60 秒）后的基础充能值
     */
    public static double stepChargeFrame60(double currentCharge, double chargeRate) {
        double safeCharge = Math.max(0.0, currentCharge);
        double safeRate = Math.max(0.0, chargeRate);
        double logistic = ND_CHARGE_LOGISTIC_RATE * safeRate * safeCharge
                * (1.0 - safeCharge / ND_CHARGE_SOFT_CAP) + ND_CHARGE_BASE_STEP;
        double floor = ND_CHARGE_FLOOR_RATE * safeRate;
        return safeCharge + Math.max(logistic, floor);
    }

    /**
     * 推进 1 MC tick（= 3 帧 60 FPS）的基础充能值
     */
    public static double stepChargeTick(double currentCharge, double chargeRate) {
        double value = Math.max(0.0, currentCharge);
        for (int i = 0; i < FRAMES60_PER_MC_TICK; i++) {
            value = stepChargeFrame60(value, chargeRate);
        }
        return value;
    }

    /**
     * 新星漂移单帧（60 FPS）释放消退递推
     */
    public static double stepReleaseDecayFrame60(double currentCharge) {
        if (currentCharge <= 0.0) {
            return 0.0;
        }
        double next = currentCharge * ND_RELEASE_DECAY_MULT_PER_FRAME60;
        return next < ND_RELEASE_ZERO_THRESHOLD ? 0.0 : next;
    }

    /**
     * 推进 1 MC tick（= 3 帧 60 FPS）的释放消退值
     */
    public static double stepReleaseDecayTick(double currentCharge) {
        double value = currentCharge;
        for (int i = 0; i < FRAMES60_PER_MC_TICK && value > 0.0; i++) {
            value = stepReleaseDecayFrame60(value);
        }
        return value;
    }

    /**
     * 充能攻击伤害倍率：1 + storedCharge（对齐新星漂移射弹/近战剑充能伤害公式）
     */
    public static double computeDamageMultiplier(double storedCharge) {
        return 1.0 + Math.max(0.0, storedCharge);
    }

    /**
     * 将充能物品白名单攻击速度修正值写入模组属性账本（动态属性，命名空间 charged_attack）
     * 由 AttackSpeedManager 监听账本变化统一投影到原版攻击速度属性
     * 仅对非武器物品（武器类与组件武器自带攻速修正，不受限）且修正值非0时写入，
     * 武器类或修正值为0时确保移除残留
     */
    private static void applyItemUseChargeSpeedAttribute(ServerPlayer player) {
        ItemStack mainHand = player.getMainHandItem();
        if (Config.isWeaponLikeItem(mainHand)) {
            removeItemUseChargeSpeedAttribute(player);
            return;
        }
        double modifierValue = Config.getItemUseChargeSpeedModifier(mainHand.getItem());
        if (modifierValue == 0) {
            removeItemUseChargeSpeedAttribute(player);
            return;
        }
        AttributeManager.setDynamicAttribute(
            player.getUUID(), CHARGED_ATTACK_NAMESPACE, ATTACK_SPEED_FLAT_ATTRIBUTE, modifierValue);
    }

    /**
     * 从模组属性账本移除长按右键充能的攻速修正值动态属性
     * 不存在时为无操作（不触发事件），充能结束/取消时调用
     */
    private static void removeItemUseChargeSpeedAttribute(Player player) {
        AttributeManager.removeDynamicAttribute(
            player.getUUID(), CHARGED_ATTACK_NAMESPACE, ATTACK_SPEED_FLAT_ATTRIBUTE);
    }

    /**
     * 通过UUID从模组属性账本移除长按右键充能的攻速修正值动态属性（玩家可能不在充能调用链中）
     */
    private static void removeItemUseChargeSpeedAttribute(UUID playerUUID) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(playerUUID);
        if (player != null) {
            removeItemUseChargeSpeedAttribute(player);
        }
    }

    /**
     * 判断玩家是否拥有充能攻击能力
     */
    public static boolean hasChargedAttack(Player player) {
        return PLAYER_HAS_CHARGED_ATTACK.contains(player.getUUID());
    }

    /**
     * 设置玩家是否拥有充能攻击能力
     */
    public static void setHasChargedAttack(UUID playerUUID, boolean has) {
        if (has) {
            PLAYER_HAS_CHARGED_ATTACK.add(playerUUID);
        } else {
            PLAYER_HAS_CHARGED_ATTACK.remove(playerUUID);
            cancelCharging(playerUUID);
        }
    }

    /**
     * 玩家是否正在充能中
     */
    public static boolean isCharging(Player player) {
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(player.getUUID());
        return data != null && data.phase == ChargePhase.CHARGING;
    }

    /**
     * 获取玩家当前基础充能值（不含积怨附加池，对应新星漂移 chargedScale）
     */
    public static double getBaseChargeValue(Player player) {
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(player.getUUID());
        return data != null ? data.chargeValue : 0.0;
    }

    /**
     * 获取玩家当前总充能值（对应新星漂移 getStoredCharge = chargedScale + rancorScale）
     */
    public static double getChargeValue(Player player) {
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(player.getUUID());
        if (data == null) {
            return 0.0;
        }
        double rancor = data.phase == ChargePhase.CHARGING ? GrudgeManager.getRancorScale(player.getUUID()) : data.releasingRancor;
        return data.chargeValue + rancor;
    }

    /**
     * 计算玩家当前的射速修正倍率（对齐新星漂移 chargeWeapons 的 chargeRate）：
     * 武器自身的固有基础攻速不影响充能速率（空手/剑/斧/弓未加成时均为 1.0），
     * 仅玩家身上的攻速修饰符（模组攻速、强袭、征途、急迫、挖掘疲劳等）按比例缩放充能速率。
     */
    public static double computeRofMultiplier(Player player) {
        AttributeInstance attr = player.getAttribute(Attributes.ATTACK_SPEED);
        if (attr == null) {
            return 1.0;
        }
        double addBase = attr.getBaseValue();
        double multBase = 0.0;
        double multTotal = 1.0;

        ItemStack mainHand = player.getMainHandItem();
        if (!mainHand.isEmpty()) {
            double[] acc = {addBase, multBase, multTotal};
            mainHand.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (attribute.equals(Attributes.ATTACK_SPEED)) {
                    switch (modifier.operation()) {
                        case ADD_VALUE -> acc[0] += modifier.amount();
                        case ADD_MULTIPLIED_BASE -> acc[1] += modifier.amount();
                        case ADD_MULTIPLIED_TOTAL -> acc[2] *= (1.0 + modifier.amount());
                    }
                }
            });
            addBase = acc[0];
            multBase = acc[1];
            multTotal = acc[2];
        }

        // 右键非武器充能时，attack_speed_flat 代表非武器等效基础攻速修正（与武器主手攻速同层），
        // 归入基准攻速后，充能速率倍率仅由射速修饰符决定。
        AttributeModifier flatMod = attr.getModifier(AttackSpeedManager.FLAT_MODIFIER_ID);
        if (flatMod != null && flatMod.operation() == AttributeModifier.Operation.ADD_VALUE) {
            addBase += flatMod.amount();
        }

        double weaponBaseSpeed = addBase * (1.0 + multBase) * multTotal;
        if (weaponBaseSpeed <= 0.01) {
            return 1.0;
        }
        return Math.max(0.05, attr.getValue() / weaponBaseSpeed);
    }

    /**
     * 计算当前充能速率倍率（新星漂移 chargeRate × 配置全局倍率）
     * 仅受攻速修饰符影响，不受攻击伤害与武器基础攻速差异影响
     */
    public static double calculateChargeRate(Player player) {
        return computeRofMultiplier(player) * Config.getChargedAttackSpeedScaleFactor();
    }

    /**
     * 开始充能
     * 如果已经在充能中，不重置充能值（幂等操作）
     */
    public static void startCharging(ServerPlayer player) {
        startCharging(player, ChargeInput.MELEE);
    }

    public static void startItemUseCharge(ServerPlayer player) {
        startCharging(player, ChargeInput.ITEM_USE);
    }

    private static void startCharging(ServerPlayer player, ChargeInput input) {
        UUID uuid = player.getUUID();
        if (!hasChargedAttack(player) || PlayerAttackLockManager.isLocked(uuid)
                || AttackModeManager.isChargingDisabledDuringBurstFire(player) || isCharging(player)) {
            return;
        }

        PLAYER_CHARGE_DATA.put(uuid, new ChargedAttackData(input));
        ChargedAttackDamageTracker.removePlayer(uuid);
        GrudgeManager.clearGrudge(uuid);
        if (input == ChargeInput.ITEM_USE) {
            applyItemUseChargeSpeedAttribute(player);
        }
    }

    /** 近战释放包可以复用服务端已进入消退期的当前值。 */
    public static double resolveMeleeRelease(ServerPlayer player) {
        double charge = ChargedAttackDamageTracker.getChargeValue(player.getUUID());
        return charge > 0.0 ? charge : releaseCharge(player, ChargeInput.MELEE);
    }

    public static void releaseChargeFromItemUse(ServerPlayer player) {
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(player.getUUID());
        if (data == null || data.input != ChargeInput.ITEM_USE || data.phase != ChargePhase.CHARGING) {
            return;
        }

        removeItemUseChargeSpeedAttribute(player);
        releaseCharge(player, ChargeInput.ITEM_USE);
        NetworkHandler.sendChargedAttackSyncToPlayer(player, 0);
    }

    private static double releaseCharge(ServerPlayer player, ChargeInput input) {
        UUID uuid = player.getUUID();
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(uuid);
        if (data == null || data.phase != ChargePhase.CHARGING || data.input != input) {
            return 0.0;
        }

        double rancor = GrudgeManager.consumeRancorScale(uuid);
        double storedCharge = data.chargeValue + rancor;
        if (!(storedCharge > 0.0)) {
            PLAYER_CHARGE_DATA.remove(uuid);
            return 0.0;
        }

        data.phase = ChargePhase.RELEASING;
        if (input == ChargeInput.MELEE) {
            ChargedAttackDamageTracker.setChargeValue(uuid, storedCharge);
        } else {
            data.releasingRancor = rancor;
        }
        NeoForge.EVENT_BUS.post(new ChargedAttackEvent(ChargedAttackEvent.Type.RELEASED, player));
        return storedCharge;
    }

    /** 消退中的当前值供箭矢类弹射物读取，右键释放当刻还包含积怨。 */
    public static double getReleasingChargeValue(UUID uuid) {
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(uuid);
        return data != null && data.phase == ChargePhase.RELEASING ? data.chargeValue + data.releasingRancor : 0.0;
    }

    public static void cancelCharging(UUID uuid) {
        PLAYER_CHARGE_DATA.remove(uuid);
        ChargedAttackDamageTracker.removePlayer(uuid);
        GrudgeManager.clearGrudge(uuid);
        removeItemUseChargeSpeedAttribute(uuid);
    }

    public static void cancelChargingAndSync(ServerPlayer player) {
        UUID uuid = player.getUUID();
        if (PLAYER_CHARGE_DATA.containsKey(uuid)) {
            cancelCharging(uuid);
            NetworkHandler.sendChargedAttackSyncToPlayer(player, 0);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        UUID uuid = player.getUUID();
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(uuid);
        if (data == null) {
            return;
        }
        if (!player.isAlive() || PlayerAttackLockManager.isLocked(uuid)) {
            cancelChargingAndSync(player);
            return;
        }

        if (data.phase == ChargePhase.CHARGING) {
            tickCharging(player, data);
        } else {
            tickReleaseDecay(uuid, data);
        }
    }

    private static void tickCharging(ServerPlayer player, ChargedAttackData data) {
        if (!isChargeInputHeld(player, data)) {
            // 先确认过按住，再接受松开。输入状态包和启动包可能跨 tick 处理。
            if (data.hasSeenHeld && AttackStateManager.isPlayerReleased(player)) {
                releaseCharge(player, ChargeInput.MELEE);
                NetworkHandler.sendChargedAttackSyncToPlayer(player, 0);
            }
            return;
        }

        data.hasSeenHeld = true;
        if (player.getAttackStrengthScale(0.0F) >= 1.0F) {
            data.chargeValue = stepChargeTick(data.chargeValue, calculateChargeRate(player));
        }
        NeoForge.EVENT_BUS.post(new ChargedAttackEvent(ChargedAttackEvent.Type.CHARGING, player));
        if (++data.syncTickCounter >= 3) {
            data.syncTickCounter = 0;
            NetworkHandler.sendChargedAttackSyncToPlayer(player, getChargeValue(player));
        }
    }

    public static boolean isChargingWithHeldInput(Player player) {
        ChargedAttackData data = PLAYER_CHARGE_DATA.get(player.getUUID());
        return data != null && data.phase == ChargePhase.CHARGING && isChargeInputHeld(player, data);
    }

    private static boolean isChargeInputHeld(Player player, ChargedAttackData data) {
        return data.input == ChargeInput.ITEM_USE || AttackStateManager.isPlayerHeld(player);
    }

    private static void tickReleaseDecay(UUID uuid, ChargedAttackData data) {
        data.releasingRancor = 0.0;
        data.chargeValue = stepReleaseDecayTick(data.chargeValue);

        if (data.chargeValue <= 0.0) {
            PLAYER_CHARGE_DATA.remove(uuid);
            ChargedAttackDamageTracker.removePlayer(uuid);
        } else if (data.input == ChargeInput.MELEE) {
            ChargedAttackDamageTracker.setChargeValue(uuid, data.chargeValue);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            UUID uuid = player.getUUID();
            cancelCharging(uuid);
            PLAYER_HAS_CHARGED_ATTACK.remove(uuid);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cancelCharging(player.getUUID());
        }
    }

    public static void clearAllData() {
        PLAYER_CHARGE_DATA.clear();
        PLAYER_HAS_CHARGED_ATTACK.clear();
        ChargedAttackDamageTracker.clearAll();
    }

    private enum ChargePhase {
        CHARGING, RELEASING
    }

    private enum ChargeInput {
        MELEE, ITEM_USE
    }

    private static final class ChargedAttackData {
        final ChargeInput input;
        ChargePhase phase = ChargePhase.CHARGING;
        double chargeValue;
        double releasingRancor;
        int syncTickCounter;
        boolean hasSeenHeld;

        ChargedAttackData(ChargeInput input) {
            this.input = input;
        }
    }
}
