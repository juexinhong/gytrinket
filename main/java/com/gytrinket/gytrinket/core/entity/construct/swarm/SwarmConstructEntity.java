package com.gytrinket.gytrinket.core.entity.construct.swarm;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidCalculator;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityApplyEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 蜂群构造体实体类
 * <p>
 * 基础其他构造体，行为类似无人机追击阵列（含鸟群算法 Boid）。
 * 攻击时发射电弧（范围伤害，单次伤害，施加可叠加易伤）。
 * 玩家护盾受损时部分蜂群转为修复模式（伤害转化为护盾恢复）；
 * 玩家护盾破裂时全员获得攻速/移速增益，且不修复护盾。
 * 单实例构建时有小概率提升等阶（标准/高阶），获得生命与伤害加成。
 * <p>
 * 性能优化：通过 ConstructGroupCache 共享 Boid 邻居数据、索敌结果、护盾状态和修复分配，
 * 避免每实体独立重复查询导致的 O(N²) 开销。
 */
public class SwarmConstructEntity extends AbstractConstructEntity {

    /** 等阶：0=基础 1=标准 2=高阶 */
    private int tier = SwarmConstructTypes.TIER_BASIC;

    private SwarmConstruct swarmConstruct;

    /** 实例键（来源物品 ID），非实例化路径为 null */
    @Nullable
    private String instanceKey;

    // ===== 客户端同步标志 =====
    /** 修复模式标志（服务端计算，客户端读取，避免客户端因无护盾数据而误入待机分支） */
    private static final EntityDataAccessor<Boolean> DATA_REPAIR_MODE =
            SynchedEntityData.defineId(SwarmConstructEntity.class, EntityDataSerializers.BOOLEAN);
    /** 护盾破裂标志（服务端计算，客户端读取，用于移动速度倍率） */
    private static final EntityDataAccessor<Boolean> DATA_SHIELD_BROKEN =
            SynchedEntityData.defineId(SwarmConstructEntity.class, EntityDataSerializers.BOOLEAN);
    /** 实例键（来源物品 ID）：同步到客户端，使客户端能按覆盖表镜像解析实例参数 */
    private static final EntityDataAccessor<String> DATA_INSTANCE_KEY =
            SynchedEntityData.defineId(SwarmConstructEntity.class, EntityDataSerializers.STRING);

    /** 偏航角基础转向速度（每刻度数：原 10°/tick 提升 20% 至 12°/tick） */
    private static final float SWARM_YAW_TURN_SPEED = 12.0f;
    /** 俯仰角基础转向速度（每刻度数：平滑收敛，避免高频上下抖动） */
    private static final float SWARM_PITCH_TURN_SPEED = 8.0f;

    /** 客户端渲染专用平滑俯仰角（消除服务端 byte 量化同步与客户端预测拉扯造成的俯仰抖动） */
    private float visualPitch = 0.0f;
    private float visualPitchO = 0.0f;
    private boolean visualPitchInitialized = false;

    public float getVisualPitch() {
        return visualPitchInitialized ? visualPitch : this.getXRot();
    }

    public float getVisualPitchO() {
        return visualPitchInitialized ? visualPitchO : this.xRotO;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        // 仅同步平滑位置，避免原版 1.4° 量化字节旋转包覆盖客户端连续插值朝向引发俯仰角抖动
        super.lerpTo(x, y, z, this.getYRot(), this.getXRot(), steps);
    }
    /** 待机跟随高度（朝向玩家上方此高度处） */
    private static final float STANDBY_HEIGHT = 3.5f;
    /** 待机跟随触发距离 */
    private static final float STANDBY_RANGE = 5.0f;
    /** 护盾破裂时攻速倍率（攻击冷却减半） */
    private static final double SHIELD_BROKEN_ATTACK_SPEED_MULT = 2.0;
    /** 护盾破裂时移速倍率 */
    private static final double SHIELD_BROKEN_MOVE_SPEED_MULT = 1.5;

    // 追击距离分级（与目标的水平距离，单位：格）
    /** d < DIST_LEAVE：太近，尝试离开（远离目标） */
    private static final double DIST_LEAVE = 1.0;
    /** d <= DIST_STOP_MAX：停止水平移动（下界为 DIST_LEAVE） */
    private static final double DIST_STOP_MAX = 2.5;
    /** d <= DIST_SLOW_MAX：慢速接近；超过则全速追击 */
    private static final double DIST_SLOW_MAX = 5.0;
    /** 慢速接近速度倍率 */
    private static final double SLOW_APPROACH_SPEED_MULT = 0.5;

    // Boid 参数（蜂群更紧凑）
    private static final double BOID_COMFORT_RANGE = 0.6;
    private static final double BOID_SEPARATION_RANGE = 1.2;
    private static final double BOID_SEPARATION_STRENGTH = 0.035;
    private static final double BOID_COHESION_RANGE = 4.0;
    private static final double BOID_COHESION_STRENGTH = 0.02;
    private static final double BOID_ALIGNMENT_RANGE = 3.0;
    private static final double BOID_ALIGNMENT_STRENGTH = 0.025;
    private static final double VELOCITY_DAMPING = 0.85;

    public SwarmConstructEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.baseMaxHealth = com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "swarm_module_items", "base_health", 1.6);
        this.baseAttackDamage = com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "swarm_module_items", "base_damage", 0.08);
        // 攻击冷却错峰：创建时随机偏移初始冷却，避免所有蜂群同一帧攻击
        this.attackCooldown = level.random.nextInt(Math.max(1, (int)(
                com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                        "swarm_module_items", "attack_interval", 1.5) * 20)));
    }

    public SwarmConstructEntity(Level level, UUID ownerUUID, SwarmConstruct swarmConstruct) {
        this(ModEntities.SWARM_CONSTRUCT.get(), level);
        setOwnerUUID(ownerUUID);
        this.swarmConstruct = swarmConstruct;
        this.tier = swarmConstruct.getTier();
        setInstanceKey(swarmConstruct.getInstanceKey());
        applyAttributeModifiers();
    }

    // ===== 实例化参数（来源物品 ID 相同的蜂群共用一套物品级参数，修改即时生效） =====

    /** 实例键（来源物品 ID），非实例化路径为 null */
    @Nullable
    @Override
    public String getInstanceKey() {
        // 客户端优先读取同步数据（网络生成包携带），服务端读实体数据未设置时回退字段
        String synced = this.entityData.get(DATA_INSTANCE_KEY);
        return (synced != null && !synced.isEmpty()) ? synced : instanceKey;
    }

    public void setInstanceKey(@Nullable String instanceKey) {
        this.instanceKey = instanceKey;
        this.entityData.set(DATA_INSTANCE_KEY, instanceKey == null ? "" : instanceKey);
    }

    /**
     * 解析实例参数值；实例键为空（非实例化路径）或环境不完整时返回 fallback。
     * 服务端走 DefsManager 服务端覆盖表；逻辑客户端（集成服不可达）按同步的实例键走客户端覆盖表镜像，
     * 保证客户端表现与服务端实际生效数值一致。
     */
    private double resolveInstanceParam(String paramKey, double fallback) {
        String key = getInstanceKey();
        if (key == null) return fallback;
        if (this.level().isClientSide) {
            return SwarmInstanceParams.resolveClient(this.level().registryAccess(), key, paramKey);
        }
        net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || getOwnerUUID() == null) return fallback;
        return SwarmInstanceParams.resolve(server, key, paramKey);
    }

    /** 实例攻击间隔（秒）；0 表示未定义，沿用 Config 默认 */
    public float getInstanceAttackInterval() {
        return (float) resolveInstanceParam(SwarmInstanceParams.KEY_ATTACK_INTERVAL, 0.0D);
    }

    /** 蜂群基础攻击间隔（秒）：物品级定义优先，否则 Config 默认 */
    public float getBaseAttackInterval() {
        float iv = getInstanceAttackInterval();
        return iv > 0 ? iv : (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "swarm_module_items", "attack_interval", 1.5);
    }

    /** 实例攻击范围（格）；0 表示未定义，沿用 Config 默认 */
    public float getInstanceAttackRange() {
        return (float) resolveInstanceParam(SwarmInstanceParams.KEY_ATTACK_RANGE, 0.0D);
    }

    /** 蜂群基础攻击范围（格）：物品级定义优先，否则 Config 默认 */
    public float getBaseAttackRange() {
        float range = getInstanceAttackRange();
        return range > 0 ? range : (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "swarm_module_items", "attack_range", 4.0);
    }

    /** 实例索敌范围（格）；0 表示未定义，沿用 Config 默认 */
    public float getInstanceSearchRange() {
        return (float) resolveInstanceParam(SwarmInstanceParams.KEY_SEARCH_RANGE, 0.0D);
    }

    /** 蜂群基础索敌范围（格）：物品级定义优先，否则 Config 默认 */
    public float getBaseSearchRange() {
        float range = getInstanceSearchRange();
        return range > 0 ? range : (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "swarm_module_items", "search_range", 20.0);
    }

    /** 蜂群移速倍率：属性倍率 × 物品级倍率（默认 1.0） */
    @Override
    public double getMoveSpeedMultiplier() {
        return super.getMoveSpeedMultiplier()
                * resolveInstanceParam(SwarmInstanceParams.KEY_MOVE_SPEED, 1.0D);
    }

    /** 蜂群基础最大生命：物品级参数 × 等阶倍率 × 母舰溢出倍率（在线改配置/溢出倍率变动即时生效） */
    @Override
    public double getBaseMaxHealth() {
        double base = resolveInstanceParam(SwarmInstanceParams.KEY_BASE_HEALTH, super.getBaseMaxHealth());
        return base * getTierMultiplier() * MothershipManager.getOverflowMultiplier(getOwnerUUID());
    }

    /** 蜂群基础攻击伤害：物品级参数 × 等阶倍率 × 母舰溢出倍率（在线改配置/溢出倍率变动即时生效） */
    @Override
    public double getBaseAttackDamage() {
        double base = resolveInstanceParam(SwarmInstanceParams.KEY_BASE_DAMAGE, super.getBaseAttackDamage());
        return base * getTierMultiplier() * MothershipManager.getOverflowMultiplier(getOwnerUUID());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_REPAIR_MODE, false);
        builder.define(DATA_SHIELD_BROKEN, false);
        builder.define(DATA_INSTANCE_KEY, "");
    }

    public SwarmConstruct getSwarmConstruct() {
        return swarmConstruct;
    }

    public int getTier() {
        return tier;
    }

    /** 设置等阶并重新应用属性修饰器（用于退出待机/重登恢复时重建实体） */
    public void setTier(int tier) {
        this.tier = tier;
        applyAttributeModifiers();
    }

    /** 根据等阶返回生命/伤害加成倍率：基础1.0 标准2.0 高阶3.0 */
    public double getTierMultiplier() {
        switch (tier) {
            case SwarmConstructTypes.TIER_STANDARD: return 2.0;
            case SwarmConstructTypes.TIER_ADVANCED: return 3.0;
            default: return 1.0;
        }
    }

    @Override
    public void tick() {
        super.tick();

        if (!this.level().isClientSide && this.tickCount > 100 && this.tickCount % 20 == 0) {
            checkManagerRegistration();
        }

        if (this.isNoGravity()) {
            this.setDeltaMovement(this.getDeltaMovement().multiply(0.98, 0.98, 0.98));
        }

        Entity ownerEntity = this.getOwner();
        if (ownerEntity == null || !ownerEntity.isAlive() || !this.isAlive()) return;
        LivingEntity owner = (LivingEntity) ownerEntity;

        // ===== 护盾状态判定 =====
        // 服务端：从 ConstructGroupCache 计算并同步给客户端
        // 客户端：读取同步标志
        boolean shieldBroken;
        boolean repairMode;
        double speedMult;
        double attackSpeedMult;

        if (this.level().isClientSide) {
            // 客户端：使用服务端同步的标志
            shieldBroken = this.entityData.get(DATA_SHIELD_BROKEN);
            repairMode = this.entityData.get(DATA_REPAIR_MODE);
            speedMult = shieldBroken ? SHIELD_BROKEN_MOVE_SPEED_MULT : 1.0;
            attackSpeedMult = 1.0; // 客户端不执行攻击，无需
        } else {
            // 服务端：从 ConstructGroupCache 获取护盾状态
            ConstructGroupCache cache = ConstructGroupCache.getInstance();
            ConstructGroupCache.CachedShieldState shieldState = cache.getShieldState(owner.getUUID(), this.level());

            shieldBroken = shieldState.broken;
            speedMult = shieldBroken ? SHIELD_BROKEN_MOVE_SPEED_MULT : 1.0;
            attackSpeedMult = shieldBroken ? SHIELD_BROKEN_ATTACK_SPEED_MULT : 1.0;

            // 修复模式：仅在护盾可修复时分配部分蜂群
            repairMode = shieldState.canRepair && cache.getRepairAssignment(owner.getUUID(), this.level()).isAssigned(this.getUUID());

            // 同步给客户端（避免客户端因无护盾数据而误入待机分支覆盖朝向）
            this.entityData.set(DATA_SHIELD_BROKEN, shieldBroken);
            this.entityData.set(DATA_REPAIR_MODE, repairMode);
        }

        if (repairMode) {
            repairMovement(this, owner);
            // 修复模式：朝向玩家身高一半处（偏航角速度 12°/tick）
            Vec3 repairFacePos = owner.position().add(0, owner.getBbHeight() * 0.5, 0);
            facePositionWithInterpolation(repairFacePos, SWARM_YAW_TURN_SPEED, SWARM_PITCH_TURN_SPEED);
            executeShieldRepair(this, owner);
        } else {
            LivingEntity target = findTarget(owner);
            if (target != null) {
                pursuitMovement(this, owner, target, speedMult);
                // 追击朝向目标（偏航角速度提升 20% 至 12°/tick）
                facePositionWithInterpolation(target.position().add(0, target.getEyeHeight() * 0.5, 0),
                        SWARM_YAW_TURN_SPEED, SWARM_PITCH_TURN_SPEED);
                executeArcAttack(this, owner, target, attackSpeedMult);
            } else {
                // 无攻击目标：朝向玩家位置高 STANDBY_HEIGHT 格处；高度在 2 格容差内时平滑回正俯仰角到 0°，避免硬跳变抖动
                Vec3 standbyFacePos = owner.position().add(0, STANDBY_HEIGHT, 0);
                standbyMovement(this, owner, speedMult);
                Vec3 smoothAimPos = Math.abs(this.getY() - standbyFacePos.y) <= 2.0
                        ? new Vec3(standbyFacePos.x, this.getY(), standbyFacePos.z)
                        : standbyFacePos;
                facePositionWithInterpolation(smoothAimPos, SWARM_YAW_TURN_SPEED, SWARM_PITCH_TURN_SPEED);
            }
        }

        if (this.level().isClientSide) {
            if (!visualPitchInitialized) {
                visualPitch = this.getXRot();
                visualPitchO = visualPitch;
                visualPitchInitialized = true;
            } else {
                visualPitchO = visualPitch;
                visualPitch += (this.getXRot() - visualPitch) * 0.45f;
            }
        }
    }

    // ===== 索敌（使用共享缓存） =====

    /**
     * 使用 ConstructGroupCache 共享索敌结果。
     * 同玩家的所有蜂群共享一次以玩家为中心的索敌查询，
     * 此方法仅做距离过滤取最近目标。
     */
    private LivingEntity findTarget(LivingEntity owner) {
        float searchRange = getBaseSearchRange();
        return ConstructGroupCache.getInstance().findNearestTarget(
            owner.getUUID(), owner, this.position(), searchRange);
    }

    // ===== Boid 集群力（使用共享缓存） =====

    /**
     * 计算Boid集群力，使用 ConstructGroupCache 共享邻居数据。
     * 同玩家的所有蜂群共享一次 getEntitiesOfClass 查询结果。
     */
    private Vec3 calculateBoidForce(Entity swarm, LivingEntity owner) {
        ConstructGroupCache cache = ConstructGroupCache.getInstance();

        // 使用缓存获取排除自身的邻居数据
        ConstructGroupCache.NeighborData neighborData = cache.getNeighborData(
            owner.getUUID(), SwarmConstructTypes.SWARM, swarm.getUUID(), swarm.level(), owner.position());

        Vec3 pos = swarm.position();
        Vec3 velocity = swarm.getDeltaMovement();

        Vec3 separation = BoidCalculator.separation(pos, neighborData.positions,
                BOID_COMFORT_RANGE, BOID_SEPARATION_RANGE, BOID_SEPARATION_STRENGTH);
        Vec3 cohesion = BoidCalculator.cohesion(pos, neighborData.positions,
                BOID_COMFORT_RANGE, BOID_COHESION_RANGE, BOID_COHESION_STRENGTH);
        Vec3 alignment = BoidCalculator.alignment(velocity, neighborData.velocities,
                BOID_ALIGNMENT_RANGE, BOID_ALIGNMENT_STRENGTH);

        return separation.add(cohesion).add(alignment);
    }

    // ===== 移动逻辑 =====

    /**
     * 追击移动：基于与目标的水平距离分级控制行为，叠加 Boid 集群力。
     * 距离分级：
     *   d < 1          : 太近，尝试离开（远离目标）
     *   1 <= d <= 2.5  : 理想距离，停止水平移动
     *   2.5 < d <= 5   : 边缘，慢速接近
     *   d > 5          : 超出范围，追击（全速接近，远处略加速）
     */
    private void pursuitMovement(Entity swarm, LivingEntity owner, LivingEntity target, double speedMult) {
        Vec3 pos = swarm.position();
        Vec3 targetPos = target.position();

        double horizontalDist = Math.sqrt(
            Math.pow(pos.x - targetPos.x, 2) + Math.pow(pos.z - targetPos.z, 2)
        );

        double moveSpeed = Config.getSwarmMoveSpeed() * getMoveSpeedMultiplier();

        double speed = 0;
        Vec3 direction = Vec3.ZERO;

        if (horizontalDist < DIST_LEAVE) {
            // 离开：远离目标
            Vec3 away = pos.subtract(targetPos);
            Vec3 horizontalAway = new Vec3(away.x, 0, away.z);
            if (horizontalAway.lengthSqr() > 1.0E-4) {
                direction = horizontalAway.normalize();
            }
            speed = moveSpeed;
        } else if (horizontalDist <= DIST_STOP_MAX) {
            // 停止移动
            speed = 0;
        } else if (horizontalDist <= DIST_SLOW_MAX) {
            // 慢速接近
            Vec3 toTarget = targetPos.subtract(pos);
            Vec3 horizontalToTarget = new Vec3(toTarget.x, 0, toTarget.z);
            if (horizontalToTarget.lengthSqr() > 1.0E-4) {
                direction = horizontalToTarget.normalize();
            }
            speed = moveSpeed * SLOW_APPROACH_SPEED_MULT;
        } else {
            // 追击：全速接近，远处略加速
            Vec3 toTarget = targetPos.subtract(pos);
            Vec3 horizontalToTarget = new Vec3(toTarget.x, 0, toTarget.z);
            if (horizontalToTarget.lengthSqr() > 1.0E-4) {
                direction = horizontalToTarget.normalize();
            }
            double excess = horizontalDist - DIST_SLOW_MAX;
            double speedMultiplier = 1.0 + Math.min(excess, 20.0) * 0.15;
            speed = moveSpeed * speedMultiplier;
        }

        // 高度调整：保持在目标身高 50%~90% 区间
        double targetHeightMin = targetPos.y + target.getBbHeight() * 0.5;
        double targetHeightMax = targetPos.y + target.getBbHeight() * 0.9;

        Vec3 verticalDirection = Vec3.ZERO;
        if (pos.y > targetHeightMax) {
            double diff = pos.y - targetHeightMax;
            verticalDirection = new Vec3(0, -moveSpeed * (1.0 + diff * 0.3) * speedMult, 0);
        } else if (pos.y < targetHeightMin) {
            double diff = targetHeightMin - pos.y;
            verticalDirection = new Vec3(0, moveSpeed * (1.0 + diff * 0.3) * speedMult, 0);
        }

        Vec3 finalMovement = direction.scale(speed * speedMult);
        if (verticalDirection != Vec3.ZERO) {
            finalMovement = finalMovement.add(verticalDirection);
        }

        // 叠加 Boid 集群力
        Vec3 boidForce = calculateBoidForce(swarm, owner);
        finalMovement = finalMovement.add(boidForce);

        // 限制最大速度
        double maxSpeed = moveSpeed * 5.0 * speedMult;
        double currentSpeed = finalMovement.length();
        if (currentSpeed > maxSpeed) {
            finalMovement = finalMovement.normalize().scale(maxSpeed);
        }

        finalMovement = finalMovement.scale(VELOCITY_DAMPING);
        swarm.setDeltaMovement(finalMovement);
    }

    /**
     * 待机移动：水平朝向玩家移动，垂直保持在 STANDBY_HEIGHT 高度（与朝向位置高度一致）。
     * <p>
     * 高度调整速度与自身移动速度（moveSpeed * speedMult）相关，距离越远调整越快。
     * 叠加 Boid 集群力。
     */
    private void standbyMovement(Entity swarm, LivingEntity owner, double speedMult) {
        Vec3 pos = swarm.position();
        Vec3 ownerPos = owner.position();
        // 待机保持高度 = 朝向位置高度（均使用 STANDBY_HEIGHT，保证一致）
        double standbyTargetY = ownerPos.y + STANDBY_HEIGHT;

        double horizontalDist = Math.sqrt(
            Math.pow(pos.x - ownerPos.x, 2) + Math.pow(pos.z - ownerPos.z, 2)
        );

        // 过远时传送（3D 距离）
        double dist3D = pos.distanceTo(new Vec3(ownerPos.x, standbyTargetY, ownerPos.z));
        if (dist3D > 40.0) {
            swarm.teleportTo(ownerPos.x, standbyTargetY, ownerPos.z);
            return;
        }

        double moveSpeed = Config.getSwarmMoveSpeed() * getMoveSpeedMultiplier();

        // 水平移动：朝向玩家，超过 STANDBY_RANGE 时加速接近
        Vec3 toOwner = new Vec3(ownerPos.x - pos.x, 0, ownerPos.z - pos.z);
        Vec3 horizontalDir = toOwner.lengthSqr() > 1.0E-4 ? toOwner.normalize() : Vec3.ZERO;

        Vec3 finalMovement = Vec3.ZERO;
        if (horizontalDist > STANDBY_RANGE) {
            double excess = horizontalDist - STANDBY_RANGE;
            double speedBoost = 1.0 + Math.min(excess, 20.0) * 0.15;
            finalMovement = horizontalDir.scale(moveSpeed * speedBoost * speedMult);
        }

        // 高度调整：保持在 STANDBY_HEIGHT，速度与自身速度相关
        double heightDiff = standbyTargetY - pos.y;
        if (Math.abs(heightDiff) > 0.3) {
            double heightSpeed = moveSpeed * (1.0 + Math.abs(heightDiff) * 0.3) * speedMult;
            finalMovement = finalMovement.add(new Vec3(0, Math.signum(heightDiff) * heightSpeed, 0));
        }

        Vec3 boidForce = calculateBoidForce(swarm, owner);
        finalMovement = finalMovement.add(boidForce);

        double maxSpeed = moveSpeed * 5.0 * speedMult;
        double currentSpeed = finalMovement.length();
        if (currentSpeed > maxSpeed) {
            finalMovement = finalMovement.normalize().scale(maxSpeed);
        }

        finalMovement = finalMovement.scale(VELOCITY_DAMPING);
        swarm.setDeltaMovement(finalMovement);
    }

    /**
     * 修复模式移动：靠近归属者（用于触发护盾恢复），叠加 Boid 集群力。
     */
    private void repairMovement(Entity swarm, LivingEntity owner) {
        Vec3 pos = swarm.position();
        Vec3 ownerPos = owner.position();
        double attackRange = getBaseAttackRange();

        double horizontalDist = Math.sqrt(
            Math.pow(pos.x - ownerPos.x, 2) + Math.pow(pos.z - ownerPos.z, 2)
        );

        double moveSpeed = Config.getSwarmMoveSpeed() * getMoveSpeedMultiplier();

        Vec3 toOwner = new Vec3(ownerPos.x - pos.x, 0, ownerPos.z - pos.z);
        Vec3 horizontalDir = toOwner.lengthSqr() > 0.001 ? toOwner.normalize() : Vec3.ZERO;

        Vec3 finalMovement = Vec3.ZERO;
        if (horizontalDist > attackRange) {
            double excess = horizontalDist - attackRange;
            double speedMultiplier = 1.0 + Math.min(excess, 20.0) * 0.15;
            finalMovement = horizontalDir.scale(moveSpeed * speedMultiplier);
        }

        // 高度贴近玩家
        double targetY = ownerPos.y + owner.getBbHeight() * 0.5;
        double heightDiff = targetY - pos.y;
        if (Math.abs(heightDiff) > 0.3) {
            double heightSpeed = moveSpeed * (1.0 + Math.abs(heightDiff) * 0.3);
            finalMovement = finalMovement.add(new Vec3(0, Math.signum(heightDiff) * heightSpeed, 0));
        }

        Vec3 boidForce = calculateBoidForce(swarm, owner);
        finalMovement = finalMovement.add(boidForce);

        double maxSpeed = moveSpeed * 5.0;
        double currentSpeed = finalMovement.length();
        if (currentSpeed > maxSpeed) {
            finalMovement = finalMovement.normalize().scale(maxSpeed);
        }

        finalMovement = finalMovement.scale(VELOCITY_DAMPING);
        swarm.setDeltaMovement(finalMovement);
    }

    // ===== 攻击逻辑 =====

    /** 蜂群攻击朝向容差（度）：必须朝向目标 20° 以内才允许发动攻击 */
    private static final double ATTACK_FACING_TOLERANCE_DEGREES = 20.0;
    private static final double ATTACK_FACING_COS_THRESHOLD = Math.cos(Math.toRadians(ATTACK_FACING_TOLERANCE_DEGREES));

    /**
     * 电弧攻击（范围）：目标在攻击范围内且自身朝向目标（容差 20°）时，对范围内合法敌人造成单次伤害并施加可叠加易伤。
     */
    private void executeArcAttack(Entity swarm, LivingEntity owner, LivingEntity target, double attackSpeedMult) {
        if (this.level().isClientSide) return;
        if (this.attackCooldown > 0) return;

        double baseAttackRange = getBaseAttackRange();
        // 使用目标身高7/10处为检查点
        Vec3 targetCheckPos = target.position().add(0, target.getBbHeight() * 0.7, 0);
        // 大碰撞箱优化：目标碰撞箱宽度每有1格，攻击范围增加1格
        double effectiveAttackRange = baseAttackRange + (int) target.getBbWidth();

        double distance = swarm.position().distanceTo(targetCheckPos);
        if (distance > effectiveAttackRange) return;

        // 朝向校验：须朝向目标 20° 容差内；贴脸/接触碰撞箱或视线落入目标 3D 碰撞箱 20° 锥内均视为朝向目标
        if (!isFacingTarget(swarm.position(), target)) {
            return;
        }

        float damage = (float) this.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float vulnValue = (float) (Config.getSwarmVulnerabilityValue() * MothershipManager.getOverflowMultiplier(owner.getUUID()));

        // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段
        // （娜迦父实体只有头部 2×2，身体节段拖出 20+ 格）；每个父实体只结算一次，
        // 命中箱取离蜂群最近的那个
        float arcSearchRange = (float) (baseAttackRange + 4.0);
        AABB arcBox = new AABB(swarm.position(), swarm.position()).inflate(arcSearchRange);
        List<MultipartHitScan.Hit> hits = MultipartHitScan.collectInRegion(
            this.level(), arcBox, swarm.position(),
            entity -> canArcHit(owner, entity),
            box -> {
                // 与大碰撞箱优化一致：检查点取碰撞箱 7/10 高度处，范围按碰撞箱宽度加成
                Vec3 checkPos = new Vec3(box.getCenter().x, box.minY + box.getYsize() * 0.7, box.getCenter().z);
                double effectiveRange = baseAttackRange + (int) box.getXsize();
                return swarm.position().distanceToSqr(checkPos) <= effectiveRange * effectiveRange;
            },
            false);

        boolean hitAny = false;
        for (MultipartHitScan.Hit hit : hits) {
            LivingEntity hitTarget = hit.target();
            Entity hitbox = hit.hitbox();

            // 攻击前：取消击退标记（伤害经次级伤害合并系统延迟施加，同类型伤害窗口内累积合并）
            KnockbackManager.markNoKnockback(hitTarget.getUUID());
            // 体节命中时合并键带上体节 ID，保证合并批次与施加时命中的碰撞箱一致
            String arcMergeType = hitbox == hitTarget
                ? "swarm_arc"
                : "swarm_arc:part:" + hitbox.getId();
            SecondaryDamageMerger.accumulate(hitTarget, arcMergeType, damage, (t, mergedDamage) -> {
                // 攻击前：取消无敌时间（合并延迟施加时重置）
                t.invulnerableTime = 0;

                // 蜂群电弧伤害（自定义伤害类型，归属蜂群构造体）；
                // 预估致死时由 ExecuteDamageHandler 取消原伤害并改用归属玩家的
                // 斩杀伤害源（execute_damage）完成最后一击。
                // 命中体节时由体节自身结算，保留各模组的体节倍率
                DamageSource source = ModDamageTypes.getSwarmDamageSource(t.level(), swarm);
                hitbox.hurt(source, mergedDamage);

                // 攻击后：取消无敌时间
                t.invulnerableTime = 0;

                // 施加可叠加易伤（与伤害同时刻结算，与无人机子弹模式一致）
                if (vulnValue > 0.0f) {
                    NeoForge.EVENT_BUS.post(
                        new VulnerabilityApplyEvent("swarm_arc", vulnValue, t, true)
                    );
                }
            });

            hitAny = true;
        }

        // 只生成一次能量波（不因多目标重复）
        if (hitAny) {
            spawnAttackEnergyWave(swarm);
            this.level().playSound(null, swarm.blockPosition(), SoundEvents.SHULKER_SHOOT,
                    net.minecraft.sounds.SoundSource.NEUTRAL, 0.4f, 1.5f);
        }

        double attackInterval = getBaseAttackInterval();
        int cooldown = (int) (attackInterval * 20.0 / (attackSpeedMult * this.attackSpeedMultiplier));
        this.attackCooldown = Math.max(1, cooldown);
    }

    /**
     * 判断蜂群是否朝向目标（容差 20°）：
     * <ul>
     *   <li>若蜂群已贴近或处于目标膨胀碰撞箱内（贴脸接触），直接视为朝向目标，避免极近距离单点仰俯角剧烈偏折导致漏判；</li>
     *   <li>否则同时检测视线与目标瞄准点、以及视线沿前向投影到目标 3D 碰撞箱最近点之间的夹角，任一满足 20° 即放行。</li>
     * </ul>
     */
    private boolean isFacingTarget(Vec3 swarmPos, LivingEntity target) {
        AABB box = target.getBoundingBox();
        if (box.inflate(0.35).contains(swarmPos)) {
            return true;
        }

        Vec3 lookDir = this.getLookAngle().normalize();

        // 1) 标准瞄准点（与 facePositionWithInterpolation 一致）
        Vec3 targetAimPos = target.position().add(0, target.getEyeHeight() * 0.5, 0);
        Vec3 toAim = targetAimPos.subtract(swarmPos);
        if (toAim.lengthSqr() <= 1.0E-6 || lookDir.dot(toAim.normalize()) >= ATTACK_FACING_COS_THRESHOLD) {
            return true;
        }

        // 2) 目标 3D 碰撞箱体积容差：将视线在目标距离处的采样点钳制回 AABB，近距离只要指向目标身体任意部位即放行
        Vec3 toCenter = box.getCenter().subtract(swarmPos);
        double forwardDist = Math.max(0.0, toCenter.dot(lookDir));
        Vec3 raySample = swarmPos.add(lookDir.scale(forwardDist));
        Vec3 nearestOnBox = new Vec3(
                net.minecraft.util.Mth.clamp(raySample.x, box.minX, box.maxX),
                net.minecraft.util.Mth.clamp(raySample.y, box.minY, box.maxY),
                net.minecraft.util.Mth.clamp(raySample.z, box.minZ, box.maxZ)
        );
        Vec3 toBox = nearestOnBox.subtract(swarmPos);
        return toBox.lengthSqr() <= 1.0E-6 || lookDir.dot(toBox.normalize()) >= ATTACK_FACING_COS_THRESHOLD;
    }

    /**
     * 电弧范围命中过滤：与共享索敌缓存（{@code ConstructGroupCache.getTargetSnapshot}）
     * 的筛选条件保持一致——排除自身、己方构造体、铁傀儡与玩家保护目标，只保留敌对目标。
     */
    private boolean canArcHit(LivingEntity owner, net.minecraft.world.entity.Entity entity) {
        if (!(entity instanceof LivingEntity living) || entity == owner) {
            return false;
        }
        if (!living.isAlive()) {
            return false;
        }
        if (living instanceof net.minecraft.world.entity.animal.AbstractGolem) {
            return false;
        }
        if (living instanceof com.gytrinket.gytrinket.core.entity.construct.IConstructEntity construct) {
            UUID constructOwner = construct.getOwnerUUID();
            if (constructOwner != null && constructOwner.equals(owner.getUUID())) {
                return false;
            }
        }
        net.minecraft.world.entity.player.Player player =
            owner instanceof net.minecraft.world.entity.player.Player p ? p : null;
        if (player != null
                && com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager
                        .isEntityProtectedByPlayer(living, player)) {
            return false;
        }
        return com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager
                .shouldAttackPlayer(living, player);
    }

    /**
     * 护盾修复：通过攻击行为触发，将伤害转化为归属者护盾恢复。
     * 转化率 = 伤害值 * SWARM_SHIELD_REPAIR_MULTIPLIER（默认5倍）。
     */
    private void executeShieldRepair(Entity swarm, LivingEntity owner) {
        if (this.level().isClientSide) return;
        if (this.attackCooldown > 0) return;

        double attackRange = getBaseAttackRange();
        double distance = swarm.distanceTo(owner);
        if (distance > attackRange) return;

        double damage = this.getAttributeValue(Attributes.ATTACK_DAMAGE);
        double restore = damage * Config.getSwarmShieldRepairMultiplier();

        ShieldManager.addShield(owner.getUUID(), restore);

        // 修复闪电：从蜂群发射点（半身高处）到玩家身高一半处，固定10段、无后半段、无分支
        if (this.level() instanceof ServerLevel serverLevel) {
            Vec3 swarmLaunchPos = swarm.position().add(0, swarm.getBbHeight() * 0.5, 0);
            Vec3 ownerMidPos = owner.position().add(0, owner.getBbHeight() * 0.5, 0);
            ElectricDischargeManager.generateAndSendSwarmRepairLightning(serverLevel, swarmLaunchPos, ownerMidPos);
        }

        this.level().playSound(null, owner.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                net.minecraft.sounds.SoundSource.NEUTRAL, 0.5f, 1.5f);

        double attackInterval = getBaseAttackInterval();
        int cooldown = (int) (attackInterval * 20.0 / this.attackSpeedMultiplier);
        this.attackCooldown = Math.max(1, cooldown);
    }

    /**
     * 攻击能量波：从蜂群前端沿发射瞬间的朝向发出并固定在原地，不再跟随蜂群转向或移动。
     */
    private void spawnAttackEnergyWave(Entity swarm) {
        if (!(this.level() instanceof ServerLevel serverLevel)) return;
        Vec3 lookDir = this.getLookAngle().normalize();
        Vec3 swarmLaunchPos = swarm.position()
                .add(0, swarm.getBbHeight() * 0.4, 0)
                .add(lookDir.scale(0.3));
        NetworkHandler.sendSwarmEnergyWaveToAll(serverLevel, -1, swarmLaunchPos, lookDir, false);
    }

    // ===== 属性和动画 =====

    public static AttributeSupplier.Builder createAttributes() {
        // 注册时使用默认值，实际值由 applyAttributeModifiers() 从 Config + 等阶覆盖
        return PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 1.6)
            .add(Attributes.FOLLOW_RANGE, 20.0)
            .add(Attributes.ATTACK_DAMAGE, 0.08);
    }

    // ===== NBT 钩子实现 =====

    @Override
    protected void addTypeSpecificSaveData(CompoundTag tag) {
        tag.putInt("tier", this.tier);
        String key = getInstanceKey();
        if (key != null) {
            tag.putString("instance_key", key);
        }
    }

    @Override
    protected void readTypeSpecificSaveData(CompoundTag tag) {
        if (tag.contains("tier")) {
            this.tier = tag.getInt("tier");
        }
        if (tag.contains("instance_key")) {
            setInstanceKey(tag.getString("instance_key"));
        }
    }

    // ===== 抽象方法实现 =====

    @Override
    public String getConstructTypeId() {
        return SwarmConstructTypes.SWARM;
    }

    @Override
    public Set<String> getInstanceTags() {
        Set<String> tags = super.getInstanceTags();
        if (this.swarmConstruct != null) {
            tags.addAll(this.swarmConstruct.getCurrentTags());
        }
        return tags;
    }

    @Override
    protected ConstructData createConstructDataForRegistration(ServerPlayer ownerPlayer) {
        SwarmConstructData newData = new SwarmConstructData(
            SwarmConstructTypes.SWARM,
            this.getUUID(),
            this.getBaseMaxHealth()
        );
        newData.setTier(this.tier);
        // 快照/注册数据必须携带实例键：实例化蜂群退出待机时 restore 依赖它重建，缺失会被拒绝恢复
        newData.setInstanceKey(this.getInstanceKey());
        return newData;
    }
}
