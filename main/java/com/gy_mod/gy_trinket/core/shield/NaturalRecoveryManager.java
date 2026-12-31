package com.gy_mod.gy_trinket.core.shield;

import com.gy_mod.gy_trinket.config.Config;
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

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            WINDOWS.computeIfAbsent(player.getUUID(), key -> new RecoveryWindow()).onAttack();
        }
    }

    /**
     * 监听玩家刻事件
     * 每4刻执行一次自然恢复逻辑
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }

        UUID playerUUID = player.getUUID();

        if (!player.isAlive()) {
            WINDOWS.remove(playerUUID);
            return;
        }
        RecoveryWindow window = WINDOWS.computeIfAbsent(playerUUID, key -> new RecoveryWindow());
        int penalizedTicks = window.advance(player.getAttackStrengthScale(0.0F));
        if (penalizedTicks < 0) return;

        boolean shieldPresent = ShieldManager.hasAnyShieldValue(playerUUID);
        boolean needsHealing = player.getHealth() > 0 && player.getHealth() < player.getMaxHealth()
                && player.getHealth() < PlayerHealthManager.getPlayerHealthCap(player);
        if (!needsHealing && !shieldPresent) return;

        double recoveryEfficiency = AttributeManager.getGroupAttribute(playerUUID, "recovery_efficiency");
        recoveryEfficiency = Math.max(recoveryEfficiency, 0.0);

        double recoveryTime = RecoveryWindow.fractionOfSecond(penalizedTicks,
                penalizedTicks > 0 ? Config.getNaturalRecoveryAttackCooldownPenalty() : 1.0);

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

        double playerHealthRecovery;
        if (Config.NATURAL_RECOVERY_PLAYER_HEALTH_ENABLED.get() || recoveryEfficiency > 1.0) {
            playerHealthRecovery = Config.getNaturalRecoveryPlayerHealth() * recoveryEfficiency * recoveryTime;
        } else {
            playerHealthRecovery = 0.0;
        }

        // 护盾再生速率（每秒）：（全局基础值（默认 0）+ 模块物品级 regen_per_second）
        // × 恢复效率属性 × 攻击冷却惩罚，再乘“有护盾值时护盾再生效率”
        double shieldRegenPerSecond = (Config.getNaturalRecoveryShield() + moduleRegenPerSecond)
                * recoveryEfficiency;
        double shieldRecovery = shieldRegenPerSecond * shieldModifier * recoveryTime;

        playerHealthRecovery *= healthModifier;

        if (needsHealing && playerHealthRecovery > 0) {
            // 有限资源制：恢复基数 = 原版最大生命（限20）叠加本模组生命修改属性，其他模组修饰符不计入；到锁定软上限即停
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
