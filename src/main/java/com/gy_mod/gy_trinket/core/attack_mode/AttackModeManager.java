package com.gy_mod.gy_trinket.core.attack_mode;

import com.gy_mod.gy_trinket.core.attack_mode.electric_discharge.InfuseManager;
import com.gy_mod.gy_trinket.compat.TaczCombat;
import com.gy_mod.gy_trinket.core.attack_mode.assault.AssaultManager;
import com.gy_mod.gy_trinket.core.attack_mode.burst_fire.BurstFireManager;
import com.gy_mod.gy_trinket.core.attack_mode.burst_fire.ProjectileBurstManager;
import com.gy_mod.gy_trinket.core.attack_mode.charged_attack.ChargedAttackManager;
import com.gy_mod.gy_trinket.core.attack_mode.charged_attack.ChargedAttackSweepHandler;
import com.gy_mod.gy_trinket.core.attack_mode.electric_discharge.ElectricDischargeManager;
import com.gy_mod.gy_trinket.event.ConstructPenetrationHandler;
import com.gy_mod.gy_trinket.gytrinket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 协调服务端攻击锁、装备组合与强袭、电能释放的联动时序。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public final class AttackModeManager {
    public enum AttackModeCombo {
        NONE,
        ONLY_BURST,
        ONLY_ASSAULT,
        ONLY_CHARGED,
        BURST_ASSAULT,
        BURST_CHARGED,
        ASSAULT_CHARGED,
        BURST_ASSAULT_CHARGED
    }

    public record PlayerAttackModes(boolean hasBurstFire, boolean hasAssault,
                                    boolean hasChargedAttack, boolean hasElectricDischarge) {}

    private static final PlayerAttackModes NO_MODES = new PlayerAttackModes(false, false, false, false);
    private static final Map<UUID, PlayerAttackModes> PLAYER_MODES = new ConcurrentHashMap<>();
    // 攻击事件和玩家 tick 只在服务端线程访问。
    private static final Map<UUID, AttackActivity> ATTACK_ACTIVITY = new HashMap<>();

    private AttackModeManager() {}

    public static PlayerAttackModes getPlayerModes(UUID uuid) {
        return PLAYER_MODES.getOrDefault(uuid, NO_MODES);
    }

    public static void updatePlayerModes(UUID uuid, boolean hasBurst, boolean hasAssault, boolean hasCharged, boolean hasElectric) {
        var modes = new PlayerAttackModes(hasBurst, hasAssault, hasCharged, hasElectric);
        if (modes.equals(NO_MODES)) {
            PLAYER_MODES.remove(uuid);
        } else {
            PLAYER_MODES.put(uuid, modes);
        }
    }

    public static AttackModeCombo getCombo(UUID uuid) {
        PlayerAttackModes modes = getPlayerModes(uuid);
        return computeCombo(modes.hasBurstFire(), modes.hasAssault(), modes.hasChargedAttack());
    }

    public static AttackModeCombo computeCombo(boolean hasBurst, boolean hasAssault, boolean hasCharged) {
        if (hasBurst && hasAssault && hasCharged) return AttackModeCombo.BURST_ASSAULT_CHARGED;
        if (hasBurst && hasAssault) return AttackModeCombo.BURST_ASSAULT;
        if (hasBurst && hasCharged) return AttackModeCombo.BURST_CHARGED;
        if (hasAssault && hasCharged) return AttackModeCombo.ASSAULT_CHARGED;
        if (hasBurst) return AttackModeCombo.ONLY_BURST;
        if (hasAssault) return AttackModeCombo.ONLY_ASSAULT;
        if (hasCharged) return AttackModeCombo.ONLY_CHARGED;
        return AttackModeCombo.NONE;
    }

    public static boolean canBurstFireTriggerFromNormalAttack(AttackModeCombo combo) {
        return combo == AttackModeCombo.ONLY_BURST || combo == AttackModeCombo.BURST_ASSAULT;
    }

    public static boolean canBurstFireTriggerFromChargedRelease(AttackModeCombo combo) {
        return combo == AttackModeCombo.BURST_CHARGED || combo == AttackModeCombo.BURST_ASSAULT_CHARGED;
    }

    public static boolean isChargingDisabledDuringBurstFire(Player player) {
        return BurstFireManager.isInBurstFireState(player)
                || BurstFireManager.isInComboCooldown(player.getUUID())
                || ProjectileBurstManager.isInProjectileBurstCooldown(player);
    }

    /** 近战点射开始时一次性支付该轮强袭自伤。 */
    public static void onMeleeBurstStarted(ServerPlayer player, int totalCycleTicks) {
        UUID uuid = player.getUUID();
        if (getCombo(uuid) == AttackModeCombo.BURST_ASSAULT) {
            getActivity(uuid).assaultAttack = true;
            AssaultManager.packageBurstSelfDamage(player, totalCycleTicks);
        }
    }

    /** 自动段在各自的执行入口结束后回调一次。 */
    public static void onBurstFireAutoAttack(ServerPlayer player) {
        UUID uuid = player.getUUID();
        if (getCombo(uuid) == AttackModeCombo.BURST_ASSAULT) {
            AssaultManager.activateAssault(player);
        }
        if (getPlayerModes(uuid).hasElectricDischarge()) {
            AttackActivity activity = getActivity(uuid);
            activity.attacked = true;
            activity.electricDischarged = true;
            ElectricDischargeManager.releaseElectric(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttackLock(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var target = ChargedAttackSweepHandler.livingTarget(event.getTarget());
        if (target == null) return;
        if (!BurstFireManager.isAutoAttacking(player.getUUID())) {
            ConstructPenetrationHandler.markMeleeAttempt(player, target);
        }
        if (PlayerAttackLockManager.isLocked(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttackAccepted(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || PlayerAttackLockManager.isLocked(player)) return;
        UUID uuid = player.getUUID();
        if (getPlayerModes(uuid).hasElectricDischarge()) {
            var living = ChargedAttackSweepHandler.livingTarget(event.getTarget());
            InfuseManager.beginMelee(player, living != null ? living : event.getTarget());
        }
        if (BurstFireManager.isAutoAttacking(uuid)) return;
        if (getPlayerModes(uuid).hasElectricDischarge()) {
            getActivity(uuid).attacked = true;
            triggerElectricDischarge(player);
        }
        AttackModeCombo combo = getCombo(uuid);
        if ((combo == AttackModeCombo.ONLY_ASSAULT || combo == AttackModeCombo.BURST_ASSAULT)
                && AttackStateManager.isPlayerHeld(player)
                && ChargedAttackSweepHandler.livingTarget(event.getTarget()) != null) {
            getActivity(uuid).assaultAttack = true;
            AssaultManager.activateAssault(player);
        }
    }

    /** 主动攻击、横扫和挥空共用单刻电能释放记录。 */
    public static void triggerElectricDischarge(ServerPlayer player) {
        UUID uuid = player.getUUID();
        if (!getPlayerModes(uuid).hasElectricDischarge()) {
            return;
        }
        AttackActivity activity = getActivity(uuid);
        if (!activity.electricDischarged) {
            activity.electricDischarged = true;
            ElectricDischargeManager.releaseElectric(player);
        }
    }

    // 先投影强袭攻速，正常优先级的充能 tick 随后读取该攻速。
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAssaultTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }
        UUID uuid = player.getUUID();
        if (PlayerAttackLockManager.isLocked(uuid)) {
            PlayerAttackLockManager.cancelActiveModes(player);
            ATTACK_ACTIVITY.remove(uuid);
            return;
        }
        if (player.isAlive() && getPlayerModes(uuid).hasAssault()) {
            AttackActivity activity = ATTACK_ACTIVITY.get(uuid);
            tickAssault(player, getCombo(uuid), activity != null && activity.assaultAttack);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttackTickFinished(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.player instanceof ServerPlayer player) || PlayerAttackLockManager.isLocked(player)) {
            return;
        }
        UUID uuid = player.getUUID();
        if (!player.isAlive() || !getPlayerModes(uuid).hasElectricDischarge()) {
            ATTACK_ACTIVITY.remove(uuid);
            return;
        }

        AttackActivity activity = getActivity(uuid);
        float strength = player.getAttackStrengthScale(0.0F);
        if (!activity.attacked && activity.previousStrength >= 0.9F && strength < activity.previousStrength) {
            triggerElectricDischarge(player);
        }
        activity.previousStrength = strength;
        activity.attacked = false;
        activity.assaultAttack = false;
        activity.electricDischarged = false;
    }

    private static void tickAssault(ServerPlayer player, AttackModeCombo combo, boolean attackedThisTick) {
        UUID uuid = player.getUUID();
        boolean holdingAttack = AttackStateManager.isPlayerHeld(player);
        boolean firingBurst = BurstFireManager.isInBurstFireState(player);
        boolean hasGunCopies = ProjectileBurstManager.hasActiveTaczCopies(player);
        boolean holdingGun = holdingAttack && TaczCombat.isGun(player.getMainHandItem());
        boolean gunCycle = hasGunCopies || holdingGun;

        if (combo == AttackModeCombo.ASSAULT_CHARGED || combo == AttackModeCombo.BURST_ASSAULT_CHARGED) {
            if (ChargedAttackManager.isChargingWithHeldInput(player)) {
                if (player.getAttackStrengthScale(0.0F) >= 1.0F) {
                    AssaultManager.activateAssault(player);
                    AssaultManager.tickAssault(player);
                }
            } else if (gunCycle && AssaultManager.isActive(player)) {
                AssaultManager.tickAssault(player);
            } else {
                AssaultManager.clearAssault(uuid);
            }
            return;
        }

        boolean meleeBurst = combo == AttackModeCombo.BURST_ASSAULT;
        if (!holdingAttack && !hasGunCopies && !(meleeBurst && firingBurst)) {
            AssaultManager.clearAssault(uuid);
            return;
        }
        if (!AssaultManager.isActive(player)) {
            return;
        }
        if (gunCycle) {
            AssaultManager.tickAssault(player);
            return;
        }

        boolean vanillaCooldown = player.getAttackStrengthScale(0.0F) < 1.0F;
        boolean burstCooldown = meleeBurst && (firingBurst || BurstFireManager.isInComboCooldown(uuid));
        if (attackedThisTick || vanillaCooldown || burstCooldown) {
            // 近战点射已一次性支付整轮自伤，后续只推进升温。
            AssaultManager.tickAssault(player, !meleeBurst);
        }
    }

    private static AttackActivity getActivity(UUID uuid) {
        return ATTACK_ACTIVITY.computeIfAbsent(uuid, ignored -> new AttackActivity());
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        PLAYER_MODES.remove(uuid);
        ATTACK_ACTIVITY.remove(uuid);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        ATTACK_ACTIVITY.remove(event.getEntity().getUUID());
    }

    public static void clearAllData() {
        PLAYER_MODES.clear();
        ATTACK_ACTIVITY.clear();
    }

    private static final class AttackActivity {
        boolean attacked;
        boolean assaultAttack;
        boolean electricDischarged;
        float previousStrength;
    }
}
