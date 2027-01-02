package com.gytrinket.gytrinket.core.attack_mode.electric_discharge;

import com.gytrinket.gytrinket.compat.TaczCombat;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attack_mode.AttackModeManager;
import com.gytrinket.gytrinket.core.attack_mode.PlayerAttackLockManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.modifier.player.attack.AttackSpeedManager;
import com.gytrinket.gytrinket.core.projectile.ConstructProjectile;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import com.gytrinket.shared.combat.DamageModifiers;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

/** 出手时快照护盾自伤和武器攻速，命中时才结算附伤和电弧。只在服务端线程访问。 */
public final class InfuseManager {
    private static final String SET = "infuse_items";
    private static final String TAG = "gytrinket.infuse";
    private static final String SPENT = "gytrinket.infuse_spent";
    private static final Map<ServerPlayer, State> STATES = new WeakHashMap<>();

    private InfuseManager() {}

    private static final class State {
        long volleyTick;
        CompoundTag volley;
        long meleeTick;
        int meleeTarget;
        CompoundTag melee;
        final DischargeClock clock = new DischargeClock();
    }

    /** 同一玩家同一刻的弹射物共享同一个子标签。只更新总数，命中时平分，存盘后仍保留最终分母。 */
    public static void launch(Projectile projectile) {
        if (!(projectile.getOwner() instanceof ServerPlayer player)
                || !AttackModeManager.getPlayerModes(player.getUUID()).hasElectricDischarge()
                || projectile instanceof ConstructProjectile || projectile instanceof FishingHook
                || projectile.getPersistentData().contains(TAG)
                || projectile instanceof ThrownExperienceBottle || projectile instanceof ThrownPotion
                || PlayerAttackLockManager.isLocked(player) || Config.isProjectileBlacklisted(projectile)
                || ShieldTypeManager.isReflectedProjectile(projectile)
                || !PlayerStoreUtils.hasActiveItem(player, Config::isInfuseItem)
                || Config.isSpawnedByTracedPackage()) return;

        long now = player.level().getGameTime();
        State state = STATES.computeIfAbsent(player, ignored -> new State());
        if (state.volley == null || state.volleyTick != now) {
            state.volleyTick = now;
            state.volley = charge(player, true);
        }
        CompoundTag volley = state.volley;
        if (volley == null) return;
        volley.putInt("count", volley.getInt("count") + 1);
        projectile.getPersistentData().put(TAG, volley);
    }

    /** 横扫、派生伤害不能再拿一份主目标附伤。 */
    public static void beginMelee(ServerPlayer player, Entity target) {
        if (!AttackModeManager.getPlayerModes(player.getUUID()).hasElectricDischarge()
                || !PlayerStoreUtils.hasActiveItem(player, Config::isInfuseItem)) return;
        State state = STATES.computeIfAbsent(player, ignored -> new State());
        state.meleeTick = player.level().getGameTime();
        state.meleeTarget = target.getId();
        state.melee = charge(player, false);
    }

    private static CompoundTag charge(ServerPlayer player, boolean ranged) {
        var params = DefsManager.mechanicValues(player.getServer(), player.getUUID(), SET);
        if (params.isEmpty() || !PlayerStoreUtils.hasActiveItem(player, Config::isElectricDischargeItem)) return null;
        double ratio = params.get("shield_cost_ratio", MechanicValueDefs.defaultValueOf(SET, "shield_cost_ratio", 0.08));
        double multiplier = params.get("added_damage_multiplier", MechanicValueDefs.defaultValueOf(SET, "added_damage_multiplier", 4));
        double rate = params.get("discharges_per_second", MechanicValueDefs.defaultValueOf(SET, "discharges_per_second", 12));
        double minimum = params.get("minimum_shield", MechanicValueDefs.defaultValueOf(SET, "minimum_shield", 0.1));
        double cost = nominalCost(ShieldManager.getCurrentShield(player.getUUID()), ratio, minimum);
        Double gunRate = ranged ? TaczCombat.getGunFireRate(player, player.getMainHandItem()) : null;
        CompoundTag shot = new CompoundTag();
        shot.putUUID("owner", player.getUUID());
        shot.putDouble("damage", cost * Math.max(0, multiplier));
        shot.putDouble("speed", gunRate == null ? AttackSpeedManager.getBaseAttackSpeed(player) : gunRate);
        shot.putInt("rate", (int) Math.round(Math.max(1, Math.min(20, rate))));
        if (cost > 0) {
            player.hurt(ModDamageTypes.getShieldSelfDamageSource(player.level()), (float) cost);
        }
        return shot;
    }

    static double nominalCost(double shield, double ratio, double minimum) {
        return shield > Math.max(0, minimum) && Double.isFinite(shield) && Double.isFinite(ratio)
                ? shield * Math.max(0, Math.min(1, ratio)) : 0;
    }

    private static CompoundTag shot(Entity target, DamageSource source, ServerPlayer player) {
        if (target == player || source.is(DamageTypeTags.IS_EXPLOSION)) return null;
        Entity direct = source.getDirectEntity();
        if (direct == player && source.is(DamageTypes.PLAYER_ATTACK)) {
            State state = STATES.get(player);
            return state != null && state.meleeTick == player.level().getGameTime()
                    && state.meleeTarget == target.getId() ? state.melee : null;
        }
        if (!(direct instanceof Projectile projectile) || !projectile.getPersistentData().contains(TAG)
                || projectile.getOwner() != player || ShieldTypeManager.isReflectedProjectile(projectile)
                || source.is(ModDamageTypes.FINAL_DAMAGE) || source.is(ModDamageTypes.EXECUTE_DAMAGE)) return null;
        CompoundTag data = projectile.getPersistentData().getCompound(TAG);
        return data.hasUUID("owner") && player.getUUID().equals(data.getUUID("owner")) ? data : null;
    }

    /** 普通武器增幅之后、全局倍率之前加算。护盾预览和实际扣血共用这段纯读取逻辑。 */
    public static float addDamage(Entity target, DamageSource source, float amount) {
        if (!(amount > 0) || !(source.getEntity() instanceof ServerPlayer player)) return amount;
        if (source.getDirectEntity() instanceof Projectile projectile
                && projectile.getPersistentData().getBoolean(SPENT)) return amount;
        CompoundTag shot = shot(target, source, player);
        if (shot == null) return amount;
        double bonus = shot.getDouble("damage") / Math.max(1, shot.getInt("count"));
        return DamageModifiers.asDamage(amount + bonus, amount);
    }

    public static void onHit(Entity target, DamageSource source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return;
        CompoundTag shot = shot(target, source, player);
        if (shot == null) return;
        State state = STATES.computeIfAbsent(player, ignored -> new State());
        long now = player.level().getGameTime();
        Vec3 direction = player.getLookAngle();
        if (source.getDirectEntity() instanceof Projectile projectile) {
            // 每枚只在首个有效命中消耗自己的份额。穿透、跨刻和普通/穿甲分段均不可重复附伤。
            // 标记随弹体存档，不能写入整轮共享的 TAG；后续命中仍可按独立冷却放电。
            projectile.getPersistentData().putBoolean(SPENT, true);
            Vec3 motion = projectile.getDeltaMovement();
            if (motion.lengthSqr() > 1e-6) direction = motion.normalize();
        } else {
            state.melee = null;
        }
        if (!player.isAlive() || ShieldManager.getCurrentShield(player.getUUID()) <= 0
                || !PlayerStoreUtils.hasActiveItem(player, Config::isInfuseItem)
                || !PlayerStoreUtils.hasActiveItem(player, Config::isElectricDischargeItem)
                || !state.clock.tryFire(now, shot.getInt("rate"))) return;
        ElectricDischargeManager.discharge(player, shot.getDouble("speed"),
                new ElectricDischargeManager.ImpactOrigin(target, direction));
    }

    /** 以 1/rate 刻为单位推进冷却。12 次/秒对应 2、2、1 刻循环，闲置不囤积次数。 */
    static final class DischargeClock {
        private long next;
        private int rate;
        private long last = Long.MIN_VALUE;

        boolean tryFire(long tick, int limit) {
            if (tick == last || limit < 1 || limit > 20) return false;
            long now = tick * limit;
            if (limit != rate || now - next >= limit) next = now;
            if (now < next) return false;
            rate = limit;
            last = tick;
            next += 20;
            return true;
        }
    }
}
