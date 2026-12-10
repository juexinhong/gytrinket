package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.explosion.SimulatedExplosion;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 防御无人机反制脉冲行为（对齐《新星漂移》Counterpulse 机制）
 * <p>
 * <ul>
 *   <li>基础冷却 3 秒（60 tick），基础伤害 1.0（原版 100 按 1/100 换算）</li>
 *   <li>仅在冷却结束后（{@code cooldown <= 0}）累计充能时间，冷却期间不充能</li>
 *   <li>充能倍率遵循原版 {@code inverseFunction(time, 3.2, 0.08, 0.75, 0.01)}：
 *       {@code M(t) = 0.75 + 2.45 * (1 - 1 / (1 + 0.08 * t)) + 0.01 * t}（{@code t} 为冷却结束后的秒数）</li>
 *   <li>主动触发时索敌半径按原版 {@code mean(1, 1, charge)} 缩放（并钳制不超过实际爆炸半径），
 *       爆炸半径与伤害均按 {@code charge} 线性缩放，触发后重置充能时间并进入冷却</li>
 *   <li>受击触发时对齐原版 {@code hitCounterPulse(undefined)}：固定以 {@code 1.0x} 基础倍率原地引爆，
 *       无视冷却、不检查范围内是否有敌人、不消耗/重置当前充能与冷却</li>
 * </ul>
 */
public class CounterPulseBehavior implements IDroneSpecialBehavior {

    /** 对齐《新星漂移》inverseFunction(time, 3.2, 0.08, 0.75, 0.01) 参数 */
    public static final double CHARGE_MAX_ASYMPTOTE = 3.2;
    public static final double CHARGE_RATE_PER_SECOND = 0.08;
    public static final double CHARGE_MIN_VALUE = 0.75;
    public static final double CHARGE_LINEAR_SLOPE_PER_SECOND = 0.01;
    /** 受击触发时的固定倍率（原版 hitCounterPulse(undefined) 默认 arg0 = 1） */
    public static final double DAMAGE_TRIGGER_MULTIPLIER = 1.0;

    private static final Map<UUID, DroneCounterPulseInfo> droneCounterPulseMap = new ConcurrentHashMap<>();

    private static final String TAG_COOLDOWN = "CPCooldown";
    private static final String TAG_CHARGE_TICKS = "CPChargeTicks";

    /**
     * 计算冷却结束后等待 {@code chargeTicks} tick 时的充能倍率
     * <p>
     * 精确对应《新星漂移》{@code inverseFunction(time, 3.2, 0.08, 0.75, 0.01)}：
     * {@code M(t) = 0.75 + (3.2 - 0.75) * (1 - 1 / (1 + 0.08 * t)) + 0.01 * t}（{@code t = chargeTicks / 20.0}）。
     */
    public static double computeChargeMultiplier(int chargeTicks) {
        double seconds = Math.max(0, chargeTicks) / 20.0;
        double diminishing = (CHARGE_MAX_ASYMPTOTE - CHARGE_MIN_VALUE)
                * (1.0 - 1.0 / (1.0 + CHARGE_RATE_PER_SECOND * seconds));
        return CHARGE_MIN_VALUE + diminishing + CHARGE_LINEAR_SLOPE_PER_SECOND * seconds;
    }

    /**
     * 计算索敌半径倍率（对齐原版 {@code mean(1, 1, charge) = (2 + charge) / 3}）
     * <p>
     * 当充能倍率低于 1.0（刚转好冷却的 0~1.38 秒内）时，钳制不超过实际爆炸倍率，避免在爆炸范围外误触发空爆。
     */
    public static double computeDetectRadiusMultiplier(double chargeMultiplier) {
        return Math.min(chargeMultiplier, (2.0 + chargeMultiplier) / 3.0);
    }

    @Override
    public String getId() {
        return "counter_pulse";
    }

    @Override
    public Set<String> getRequiredTags() {
        return Set.of();
    }

    @Override
    public int getPriority() {
        return 40;
    }

    @Override
    public void onTick(DroneConstructEntity drone) {
        if (!drone.isDefenseDrone()) return;
        if (drone.getLevel().isClientSide) return;
        if (!hasRequiredItems(drone)) return;

        DroneCounterPulseInfo info = getOrCreateInfo(drone);

        // 对齐原版 oConstructDrone_Step_0：冷却期间只递减冷却，不累计充能
        if (info.cooldown > 0) {
            info.cooldown--;
            saveInfoToPersistentData(drone, info);
            return;
        }

        double chargeMultiplier = computeChargeMultiplier(info.chargeTicks);
        double detectRadius = calculateDetectRadius(drone, chargeMultiplier);

        if (!getEnemiesInRange(drone, detectRadius).isEmpty()) {
            executeCounterPulse(drone, chargeMultiplier);
            info.resetCharge();
            info.cooldown = resolveCooldownTicks(drone);
            saveInfoToPersistentData(drone, info);
            return;
        }

        info.chargeTicks++;
        saveInfoToPersistentData(drone, info);
    }

    @Override
    public void onDamageTaken(DroneConstructEntity drone, DamageSource source, float amount) {
        if (!drone.isDefenseDrone()) return;
        if (drone.getLevel().isClientSide) return;
        if (!hasRequiredItems(drone)) return;

        Player owner = drone.getOwner() instanceof Player p ? p : null;
        if (shouldIgnoreDamageSource(source, drone, owner)) return;

        // 对齐原版受击触发 hitCounterPulse(undefined)：
        // 固定 1.0x 基础倍率、无视冷却、不检查范围内是否有敌人、不消耗/重置充能与冷却
        executeCounterPulse(drone, DAMAGE_TRIGGER_MULTIPLIER);
    }

    private boolean shouldIgnoreDamageSource(DamageSource source, DroneConstructEntity drone, Player owner) {
        if (source.getEntity() == drone || source.getDirectEntity() == drone) return true;
        if (owner != null && source.getEntity() == owner) return true;
        if (owner != null && source.getEntity() instanceof DroneConstructEntity otherDrone
                && otherDrone.getOwnerUUID() != null && otherDrone.getOwnerUUID().equals(drone.getOwnerUUID())) return true;
        if (owner != null && source.getEntity() instanceof TamableAnimal tame && tame.getOwner() == owner) return true;
        return false;
    }

    private void executeCounterPulse(DroneConstructEntity drone, double chargeMultiplier) {
        if (!(drone.getLevel() instanceof ServerLevel)) return;

        double explosionRadius = calculateExplosionRadius(drone, chargeMultiplier);
        float explosionDamage = calculateExplosionDamage(drone, chargeMultiplier);

        Player owner = drone.getOwner() instanceof Player p ? p : null;

        DamageSource explosionSource = owner != null
                ? DamageSource.explosion(owner)
                : DamageSource.explosion((LivingEntity) drone);

        SimulatedExplosion.execute(
                drone.getLevel(),
                drone.position(),
                explosionRadius,
                explosionDamage,
                explosionSource,
                entity -> entity != drone && entity.isAlive() && !entity.isInvisible()
                        && !(entity instanceof Player)
                        && (owner == null || !HostileTargetManager.isEntityProtectedByPlayer(entity, owner))
                        && HostileTargetManager.shouldAttackPlayer(entity, owner),
                true,
                owner,
                -1.0,
                "simulated_explosion"
        );

        // 爆炸特效统一由 SimulatedExplosion 的贴图特效呈现，此处不再发送原版爆炸粒子
        drone.getLevel().playSound(null, drone.getX(), drone.getY(), drone.getZ(),
                SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1.0F, 1.0F);
    }

    private List<LivingEntity> getEnemiesInRange(DroneConstructEntity drone, double radius) {
        AABB boundingBox = drone.getBoundingBox().inflate(radius);
        Player owner = drone.getOwner() instanceof Player p ? p : null;

        // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段；
        // 每个父实体只记一次（脉冲伤害由 SimulatedExplosion 结算，本身也是多体节感知的）
        List<LivingEntity> enemies = new ArrayList<>();
        for (MultipartHitScan.Hit hit : MultipartHitScan.collectInRegion(
                drone.getLevel(), boundingBox, drone.position(),
                entity -> entity != drone && entity.isAlive() && !entity.isInvisible()
                        && !(entity instanceof Player)
                        && (owner == null || !HostileTargetManager.isEntityProtectedByPlayer(entity, owner))
                        && HostileTargetManager.shouldAttackPlayer(entity, owner),
                boundingBox::intersects,
                false,
                // 本方法每 tick 执行，体节探测外扩取 2 格（脉冲半径本身很小）
                2.0D)) {
            enemies.add(hit.target());
        }
        return enemies;
    }

    private double resolveBaseRadius(DroneConstructEntity drone) {
        return DefsQueries.resolveMechanicValue(drone.getLevel().getServer(), drone.getOwnerUUID(),
                "counter_pulse_items", "explosion_radius",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "counter_pulse_items", "explosion_radius", 1.3));
    }

    private double calculateDetectRadius(DroneConstructEntity drone, double chargeMultiplier) {
        return resolveBaseRadius(drone) * computeDetectRadiusMultiplier(chargeMultiplier);
    }

    private double calculateExplosionRadius(DroneConstructEntity drone, double chargeMultiplier) {
        return resolveBaseRadius(drone) * chargeMultiplier;
    }

    private float calculateExplosionDamage(DroneConstructEntity drone, double chargeMultiplier) {
        float baseDamage = (float) DefsQueries.resolveMechanicValue(drone.getLevel().getServer(), drone.getOwnerUUID(),
                "counter_pulse_items", "explosion_damage",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "counter_pulse_items", "explosion_damage", 1.0));
        return (float) (baseDamage * chargeMultiplier);
    }

    private int resolveCooldownTicks(DroneConstructEntity drone) {
        return Math.max(0, (int) Math.round(DefsQueries.resolveMechanicValue(drone.getLevel().getServer(), drone.getOwnerUUID(),
                "counter_pulse_items", "cooldown",
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "counter_pulse_items", "cooldown", 60.0))));
    }

    private DroneCounterPulseInfo getOrCreateInfo(DroneConstructEntity drone) {
        UUID droneUUID = drone.getUUID();
        DroneCounterPulseInfo info = droneCounterPulseMap.get(droneUUID);
        if (info != null) return info;

        CompoundTag data = drone.getPersistentData();
        info = new DroneCounterPulseInfo();
        if (data.contains(TAG_COOLDOWN)) {
            info.cooldown = Math.max(0, data.getInt(TAG_COOLDOWN));
        }
        if (data.contains(TAG_CHARGE_TICKS)) {
            info.chargeTicks = Math.max(0, data.getInt(TAG_CHARGE_TICKS));
        }

        droneCounterPulseMap.put(droneUUID, info);
        return info;
    }

    private void saveInfoToPersistentData(DroneConstructEntity drone, DroneCounterPulseInfo info) {
        CompoundTag data = drone.getPersistentData();
        data.putInt(TAG_COOLDOWN, info.cooldown);
        data.putInt(TAG_CHARGE_TICKS, info.chargeTicks);
    }

    private boolean hasRequiredItems(DroneConstructEntity drone) {
        UUID ownerUUID = drone.getOwnerUUID();
        if (ownerUUID == null) return false;
        MinecraftServer server = drone.getLevel().getServer();
        if (server == null) return false;
        // 检查玩家装备的物品是否声明了「反制脉冲」特殊机制（数据驱动/覆盖层优先）
        return DefsQueries.playerHasEquippedMechanic(server, ownerUUID, "counter_pulse_items");
    }

    private static class DroneCounterPulseInfo {
        public int cooldown = 0;
        public int chargeTicks = 0;

        public void resetCharge() {
            chargeTicks = 0;
        }
    }
}
