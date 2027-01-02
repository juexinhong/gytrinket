package com.gy_mod.gy_trinket.core.shield;

import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.attack_cooldown.AttackCooldownEfficiencyModifier;
import com.gy_mod.gy_trinket.core.attribute.AttributeManager;
import com.gy_mod.gy_trinket.core.modifier.player.health.PlayerHealthManager;
import com.gy_mod.gy_trinket.gytrinket;
import com.gytrinket.shared.combat.RecoveryWindow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 自然恢复管理器（有限资源制）
 * <p>
 * 功能：
 * 1. 玩家生命自然恢复：以恢复基数为上限资源，按配置比例每秒恢复
 * 2. 护盾自然恢复：以最大护盾值为上限资源，按配置比例每秒恢复
 * 3. 攻击冷却惩罚：出手当刻与后续未完全冷却的每刻均降低恢复速度（默认 20%）
 * <p>
 * 有限资源制（替代旧的25周期逐段折半制）：
 * - 生命恢复基数 = 原版最大生命值（高于 20 时限为 20，低于 20 使用低值）
 *   再叠加本模组生命修改属性（player_health / player_health_percent / player_health_independent），
 *   其他模组的生命修饰符不计入
 * - 护盾恢复基数 = 最大护盾值（配置默认 0，仅装备再生护盾机制物品时由模块提供恢复基数）
 * <p>
 * 恢复计算公式（每秒）：
 * - 玩家生命恢复 = 恢复基数 × 配置基础恢复 × 恢复效率 × 攻击冷却惩罚
 * - 护盾恢复 =（全局基础恢复 + 模块 regen_per_second）× 恢复效率 × 攻击冷却惩罚 × 护盾再生效率，
 *   按各实例自身最大护盾值分配（池量为 0 的实例不恢复）
 * <p>
 * 每四刻实际应用一次恢复量。各刻按攻击事件与实际冷却进度独立计费。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class NaturalRecoveryManager {

    private static final Map<UUID, RecoveryWindow> WINDOWS = new HashMap<>();

    private NaturalRecoveryManager() {}

    /** 换装或重载时也读取本刻的出手记录，不消耗恢复窗口。 */
    public static boolean isAttacking(ServerPlayer player) {
        RecoveryWindow window = WINDOWS.get(player.getUUID());
        boolean onCooldown = player.getAttackStrengthScale(0.0F) < 1.0F;
        return window == null ? onCooldown : window.isAttacking(onCooldown);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            WINDOWS.computeIfAbsent(player.getUUID(), key -> new RecoveryWindow()).onAttack();
            AttackCooldownEfficiencyModifier.setAttacking(player.getUUID(), true);
        }
    }

    /** 等本刻的自动连击处理完，再统一更新效率，早于护盾冷却推进。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlayerTick(PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }

        UUID playerUUID = player.getUUID();

        if (!player.isAlive()) {
            WINDOWS.remove(playerUUID);
            AttackCooldownEfficiencyModifier.clear(playerUUID);
            return;
        }
        RecoveryWindow window = WINDOWS.computeIfAbsent(playerUUID, key -> new RecoveryWindow());
        // 原版冷却进度只有回满才算结束。出手事件另由窗口记录，避免漏掉当刻已回满的攻击。
        boolean attacking = window.beginTick(player.getAttackStrengthScale(0.0F) < 1.0F);
        AttackCooldownEfficiencyModifier.setAttacking(playerUUID, attacking);
        var recovery = window.advance(AttributeManager.getGroupAttribute(playerUUID, "recovery_efficiency"),
                Config.getNaturalRecoveryAttackCooldownPenalty(), Config.NATURAL_RECOVERY_PLAYER_HEALTH_ENABLED.get());
        if (recovery == null) return;

        boolean shieldPresent = ShieldManager.hasAnyShieldValue(playerUUID);
        boolean needsHealing = player.getHealth() > 0 && player.getHealth() < player.getMaxHealth()
                && player.getHealth() < PlayerHealthManager.getPlayerHealthCap(player);
        if (!needsHealing && !shieldPresent) return;

        // 有护盾值 = 任一护盾实例池量 > 0；全部实例为 0 视为无护盾值（决定生命/护盾再生效率取哪一组物品级参数）
        boolean hasModule = ShieldNaturalRecoveryHandler.hasShieldNaturalRecovery(playerUUID);

        double healthModifier = 1.0;
        double shieldModifier = 1.0;
        double moduleRegenPerSecond = 0.0;

        if (hasModule) {
            var rates = ShieldNaturalRecoveryHandler.rates(playerUUID, shieldPresent);
            moduleRegenPerSecond = rates.regen();
            healthModifier = rates.healthModifier();
            shieldModifier = rates.shieldModifier();
        }

        double playerHealthRecovery = Config.getNaturalRecoveryPlayerHealth()
                * recovery.healthSeconds() * healthModifier;
        double shieldRecovery = (Config.getNaturalRecoveryShield() + moduleRegenPerSecond)
                * recovery.shieldSeconds() * shieldModifier;

        if (needsHealing && playerHealthRecovery > 0) {
            // 有限资源制：恢复基数 = 原版最大生命（限20）叠加本模组生命修改属性，其他模组修饰符不计入
            // 当前生命已到生命锁定软上限时不再空转治疗（锁定不改变恢复基数本身）
            double recoveryBaseMaxHealth = PlayerHealthManager.getNaturalRecoveryMaxHealth(playerUUID, player);
            float healAmount = (float) (recoveryBaseMaxHealth * playerHealthRecovery);
            player.heal(healAmount);
        }

        if (shieldPresent && shieldRecovery > 0) {
            // 逐实例恢复：每个实例按自身最大护盾值 × 本次比例；池量为 0 的实例不恢复
            ShieldManager.regenDamagedInstances(playerUUID, shieldRecovery);
        }
    }

    /**
     * 监听玩家退出事件
     * 清理玩家数据，防止内存泄漏
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) WINDOWS.remove(player.getUUID());
    }
}
