package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;
import com.gytrinket.gytrinket.core.defs.DefsQueries;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class NearDeathExplosionBehavior implements IDroneSpecialBehavior {

    private static final String TAG_EXPLODING = "NDEExploding";
    private static final String TAG_EXPLOSION_TIMER = "NDETimer";
    private static final String TAG_EXPLOSION_SPEED = "NDESpeed";
    private static final String TAG_ROT_SPEED = "NDERotSpeed";
    private static final String TAG_PENDING_EXPLODE_X = "NDEPendingX";
    private static final String TAG_PENDING_EXPLODE_Y = "NDEPendingY";
    private static final String TAG_PENDING_EXPLODE_Z = "NDEPendingZ";
    private static final String TAG_MOVE_SPEED = "NDEMoveSpeed";
    private static final String TAG_VELOCITY_X = "NDEVelX";
    private static final String TAG_VELOCITY_Y = "NDEVelY";
    private static final String TAG_VELOCITY_Z = "NDEVelZ";

    /**
     * 项目构造体基准移动速度（格/tick）。
     * 项目按 0.06 格/tick = 1 原版速度单位换算，原版无人机约 5 速度单位/帧，对应约 0.30 格/tick；
     * 再乘以构造体移速倍率（含炉心融解等）。
     */
    private static final double BASE_CONSTRUCT_MOVE_SPEED = 0.30D;
    /** 速度单位换算：0.06 格/tick = 1 原版速度单位/帧 */
    private static final double BLOCKS_PER_TICK_PER_GAME_SPEED_UNIT = 0.06D;
    /** 原版每帧加速公式倍率：dashSpeed = (dashSpeed + moveSpeed/150) × 1.0065 */
    private static final double DASH_ACCELERATION_FACTOR = 1.0065D;
    /** 原版速度趋近系数：每帧 hspeed/vspeed 向朝向×dashSpeed 靠拢 0.02 */
    private static final double VELOCITY_STEER_FACTOR = 0.02D;
    /** 原版转向增益：每帧角度差 × (rotSpeed / 128) */
    private static final double ROTATION_GAIN_DIVISOR = 128.0D;
    /** 游戏 60fps → Minecraft 20tps：每 tick 执行 3 个原版帧步 */
    private static final int GAME_FRAMES_PER_TICK = 3;

    @Override
    public String getId() {
        return "near_death_explosion";
    }

    @Override
    public Set<String> getRequiredTags() {
        return Set.of();
    }

    @Override
    public int getPriority() {
        return 20;
    }

    @Override
    public boolean tryPreventDeath(DroneConstructEntity drone, DamageSource source) {
        if (!hasRequiredItems(drone)) {
            return false;
        }

        CompoundTag data = drone.getPersistentData();

        // 原版进入 kamikaze 后 canDie=false：持续期间阻止死亡，但不提供无敌时间。
        if (drone.isExploding()) {
            if (drone.getHealth() <= 0.0f) {
                drone.setHealth(1.0f);
            }
            return true;
        }

        // Minecraft 端必须保留至少 1 点生命避免原版立即移除实体；不再添加无敌标记，也不再回满血。
        drone.setHealth(1.0f);

        // 原版 kamikaze 时会清除自身护盾保护（isShielded=false）。
        UUID ownerUUID = drone.getOwnerUUID();
        if (ownerUUID != null) {
            ShieldTransferManager.removeProtectionForEntity(ownerUUID, drone.getUUID());
        }

        int timeoutTicks = Config.NEAR_DEATH_EXPLOSION_TIMEOUT_TICKS.get();
        // 原版 dashSpeed = moveSpeed；项目没有单独 moveSpeed 字段，用基准移速 × 构造体移速倍率作为 moveSpeed。
        double moveSpeed = BASE_CONSTRUCT_MOVE_SPEED * Math.max(0.05D, drone.getMoveSpeedMultiplier());
        // 原版 rotSpeed 初始值受构造体转向速度影响（炉心融解等）。
        double rotSpeed = Config.NEAR_DEATH_EXPLOSION_BASE_ROT_SPEED.get()
                * Math.max(0.05D, drone.getRotationSpeedMultiplier());
        Vec3 initialVelocity = drone.getLookDirection().scale(moveSpeed);

        drone.setExploding(true);

        data.putBoolean(TAG_EXPLODING, true);
        data.putInt(TAG_EXPLOSION_TIMER, timeoutTicks);
        data.putDouble(TAG_EXPLOSION_SPEED, moveSpeed);
        data.putDouble(TAG_ROT_SPEED, rotSpeed);
        data.putDouble(TAG_MOVE_SPEED, moveSpeed);
        data.putDouble(TAG_VELOCITY_X, initialVelocity.x);
        data.putDouble(TAG_VELOCITY_Y, initialVelocity.y);
        data.putDouble(TAG_VELOCITY_Z, initialVelocity.z);

        drone.setExplosionTimer(timeoutTicks);
        drone.setExplosionSpeed(moveSpeed);
        drone.setDeltaMovement(initialVelocity);

        return true;
    }

    @Override
    public void onTick(DroneConstructEntity drone) {
        if (!drone.isExploding()) {
            return;
        }

        Level level = drone.getLevel();
        if (level.isClientSide) {
            return;
        }

        CompoundTag data = drone.getPersistentData();

        // 上一刻已预测到本刻命中：先移动到预计算的相交位置，再自爆
        if (data.contains(TAG_PENDING_EXPLODE_X)) {
            drone.setPos(data.getDouble(TAG_PENDING_EXPLODE_X),
                    data.getDouble(TAG_PENDING_EXPLODE_Y),
                    data.getDouble(TAG_PENDING_EXPLODE_Z));
            data.remove(TAG_PENDING_EXPLODE_X);
            data.remove(TAG_PENDING_EXPLODE_Y);
            data.remove(TAG_PENDING_EXPLODE_Z);
            drone.explodeAndRemove();
            return;
        }

        int timer = data.getInt(TAG_EXPLOSION_TIMER);
        if (timer <= 0) {
            drone.explodeAndRemove();
            return;
        }

        timer--;
        data.putInt(TAG_EXPLOSION_TIMER, timer);
        drone.setExplosionTimer(timer);

        double searchRadius = Config.NEAR_DEATH_EXPLOSION_SEARCH_RADIUS.get();
        LivingEntity target = findNearestDangerousEntity(drone, searchRadius);
        Vec3 steerTarget = null;
        if (target != null) {
            steerTarget = target.position().add(0, target.getEyeHeight() * 0.5, 0);
        } else {
            Entity owner = drone.getOwner();
            if (owner != null && owner.isAlive()) {
                steerTarget = owner.position().add(0, owner.getEyeHeight() * 0.5, 0);
            }
        }

        // 原版每帧：
        //   rotSpeed += moveSpeed / 750
        //   dashSpeed = (dashSpeed + moveSpeed/150) × 1.0065
        //   朝向按 angleDifference × (rotSpeed/128) 收敛
        //   hspeed/vspeed 向“朝向 × dashSpeed”按 0.02 系数靠拢
        // 项目 20tps，每 tick 执行 3 个游戏帧子步；项目速度单位换算为 0.06 格/tick = 1 原版速度单位/帧。
        double moveSpeed = data.contains(TAG_MOVE_SPEED)
                ? data.getDouble(TAG_MOVE_SPEED)
                : BASE_CONSTRUCT_MOVE_SPEED * Math.max(0.05D, drone.getMoveSpeedMultiplier());
        double moveSpeedInGameUnits = moveSpeed / BLOCKS_PER_TICK_PER_GAME_SPEED_UNIT;
        double rotSpeed = data.contains(TAG_ROT_SPEED)
                ? data.getDouble(TAG_ROT_SPEED)
                : Config.NEAR_DEATH_EXPLOSION_BASE_ROT_SPEED.get()
                        * Math.max(0.05D, drone.getRotationSpeedMultiplier());
        double speed = data.getDouble(TAG_EXPLOSION_SPEED);
        double accelerationStep = moveSpeed / 150.0D;
        Vec3 velocity = new Vec3(
                data.getDouble(TAG_VELOCITY_X),
                data.getDouble(TAG_VELOCITY_Y),
                data.getDouble(TAG_VELOCITY_Z));
        for (int frame = 0; frame < GAME_FRAMES_PER_TICK; frame++) {
            rotSpeed += moveSpeedInGameUnits / 750.0D;
            speed = (speed + accelerationStep) * DASH_ACCELERATION_FACTOR;
            if (steerTarget != null) {
                rotateToward(drone, steerTarget, rotSpeed);
            }
            Vec3 desiredVelocity = drone.getLookDirection().scale(speed);
            velocity = velocity.add(desiredVelocity.subtract(velocity).scale(VELOCITY_STEER_FACTOR));
        }
        data.putDouble(TAG_EXPLOSION_SPEED, speed);
        data.putDouble(TAG_ROT_SPEED, rotSpeed);
        data.putDouble(TAG_VELOCITY_X, velocity.x);
        data.putDouble(TAG_VELOCITY_Y, velocity.y);
        data.putDouble(TAG_VELOCITY_Z, velocity.z);
        drone.setExplosionSpeed(speed);
        Vec3 movement = velocity;
        drone.setDeltaMovement(movement);

        if (target != null) {
            // 射线判定（取代原距离≤2格范围判定）：
            // 本刻运动扫掠从本刻碰撞箱沿运动距离延伸（天然覆盖本刻重叠情况），
            // 与目标碰撞箱相交 → 下一刻在相交位置（本刻预计算）自爆。
            // 多体节：体节不注册进 level 实体列表，目标父实体的 AABB 可能只是头部，
            // 逐个测体节碰撞箱（本方法每 tick 执行，探测外扩取 2 格）
            AABB sweepBox = drone.getBoundingBox().expandTowards(movement);
            boolean sweptHit = !MultipartHitScan.collectInRegion(level, sweepBox, drone.position(),
                    entity -> entity == target,
                    sweepBox::intersects,
                    false,
                    2.0D).isEmpty();
            if (sweptHit) {
                Vec3 hitPos = drone.position().add(movement);
                data.putDouble(TAG_PENDING_EXPLODE_X, hitPos.x);
                data.putDouble(TAG_PENDING_EXPLODE_Y, hitPos.y);
                data.putDouble(TAG_PENDING_EXPLODE_Z, hitPos.z);
                return;
            }
        }

        if (level instanceof ServerLevel serverLevel) {
            Vec3 pos = drone.position();
            // 只保留火焰粒子，数量消减30%（3 → 2）
            serverLevel.sendParticles(ParticleTypes.FLAME,
                    pos.x, pos.y, pos.z, 2,
                    0.1, 0.1, 0.1, 0.02);
        }
    }

    /**
     * 原版 accelAngleTowards 的朝向收敛部分：每帧按 rotSpeed/128 的比例把当前角度误差向目标收敛。
     * 项目同时维护偏航/俯仰，两个轴都按同一比例收敛。
     */
    private static void rotateToward(DroneConstructEntity drone, Vec3 targetPos, double rotSpeed) {
        Vec3 pos = drone.position();
        double dx = targetPos.x - pos.x;
        double dy = targetPos.y - pos.y;
        double dz = targetPos.z - pos.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double gain = Math.max(0.0D, rotSpeed / ROTATION_GAIN_DIVISOR);

        if (horizontal > 1.0E-4) {
            float targetYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
            float deltaYaw = Mth.wrapDegrees(targetYaw - drone.getYRot());
            float newYaw = drone.getYRot() + (float) (deltaYaw * gain);
            drone.setYRot(newYaw);
            drone.setYHeadRot(newYaw);
            drone.yBodyRot = newYaw;
        }

        double stableHorizontal = Math.max(horizontal, 0.35D);
        float targetPitch = Mth.clamp(
                -(float) (Math.atan2(dy, stableHorizontal) * (180.0 / Math.PI)), -75.0f, 75.0f);
        float deltaPitch = targetPitch - drone.getXRot();
        drone.setXRot(drone.getXRot() + (float) (deltaPitch * gain));
    }

    private LivingEntity findNearestDangerousEntity(DroneConstructEntity drone, double searchRadius) {
        Level level = drone.getLevel();
        Vec3 dronePos = drone.position();

        AABB searchBox = new AABB(
                dronePos.x - searchRadius, dronePos.y - searchRadius, dronePos.z - searchRadius,
                dronePos.x + searchRadius, dronePos.y + searchRadius, dronePos.z + searchRadius
        );

        Player player = drone.getOwner() instanceof Player ? (Player) drone.getOwner() : null;

        // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段；
        // 每个父实体只记一次（本方法每 tick 执行，体节探测外扩取 2 格）
        List<MultipartHitScan.Hit> targets = MultipartHitScan.collectInRegion(level, searchBox, dronePos,
                entity -> {
                    if (entity == drone || !entity.isAlive()) return false;
                    if (entity instanceof Player) return false;
                    return HostileTargetManager.shouldAttackPlayer(entity, player);
                },
                searchBox::intersects,
                false,
                2.0D);

        if (targets.isEmpty()) {
            return null;
        }

        return targets.stream()
                .min(Comparator.comparingDouble(hit -> drone.distanceTo(hit.target())))
                .map(MultipartHitScan.Hit::target)
                .orElse(null);
    }

    private boolean hasRequiredItems(DroneConstructEntity drone) {
        UUID ownerUUID = drone.getOwnerUUID();
        if (ownerUUID == null) {
            return false;
        }
        MinecraftServer server = drone.getLevel().getServer();
        if (server == null) {
            return false;
        }
        return DefsQueries.playerHasEquippedMechanic(server, ownerUUID, "near_death_explosion_items");
    }
}
