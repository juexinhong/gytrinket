package com.gytrinket.gytrinket.core.entity.construct.swarm;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityApplyEvent;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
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
 * 蜂群追击时沿错开的绕飞轨道移动，近距离相互避让。
 * 攻击时发射电弧（范围伤害，单次伤害，施加可叠加易伤）。
 * 玩家护盾受损时部分蜂群转为修复模式（伤害转化为护盾恢复）；
 * 玩家护盾破裂时全员获得攻速/移速增益，且不修复护盾。
 * 单实例构建时有小概率提升等阶（标准/高阶），获得生命与伤害加成。
 * <p>
 * ConstructGroupCache 共享队伍位置、避让结果、索敌结果和护盾状态。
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
    /** 客户端使用服务端选中的目标平滑转向。 */
    private static final EntityDataAccessor<Integer> DATA_ATTACK_TARGET_ID =
            SynchedEntityData.defineId(SwarmConstructEntity.class, EntityDataSerializers.INT);
    private static final int NO_ATTACK_TARGET = -1;

    @Nullable
    private LivingEntity attackTarget;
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

    private final SwarmFlight.ClientMotion idleMotion = new SwarmFlight.ClientMotion();

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        int targetId = this.entityData.get(DATA_ATTACK_TARGET_ID);
        // 能在客户端定位目标时连续转向。目标超出客户端跟踪范围时使用服务端角度。
        boolean useServerRotation = targetId != NO_ATTACK_TARGET && this.level().getEntity(targetId) == null;
        super.lerpTo(x, y, z, useServerRotation ? yRot : this.getYRot(),
                useServerRotation ? xRot : this.getXRot(), steps);
    }
    /** 待机跟随高度（朝向玩家上方此高度处） */
    private static final float STANDBY_HEIGHT = 3.5f;
    private static final double STANDBY_RADIUS = 3.4D;
    private static final double RETURN_DISTANCE_SQUARED = 40.0D * 40.0D;
    private static final int TARGET_REFRESH_INTERVAL = 4;
    /** 护盾破裂时攻速倍率（攻击冷却减半） */
    private static final double SHIELD_BROKEN_ATTACK_SPEED_MULT = 2.0;
    /** 护盾破裂时移速倍率 */
    private static final double SHIELD_BROKEN_MOVE_SPEED_MULT = 1.5;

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
        builder.define(DATA_ATTACK_TARGET_ID, NO_ATTACK_TARGET);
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
        if (level().isClientSide) {
            if (entityData.get(DATA_REPAIR_MODE) || entityData.get(DATA_ATTACK_TARGET_ID) != NO_ATTACK_TARGET) {
                idleMotion.reset();
            } else if (lerpSteps > 0) {
                // 原版 lerpTo 已写入最新网络目标。消费后关闭本次原版插值，避免重复位移。
                idleMotion.accept(new Vec3(lerpX, lerpY, lerpZ), getDeltaMovement());
                lerpSteps = 0;
            }
        }
        super.tick();
        if (!this.isAlive()) {
            return;
        }

        LivingEntity owner = this.getOwner();
        if (this.level().isClientSide) {
            tickClientFacing(owner);
            return;
        }
        if (this.tickCount > 100 && this.tickCount % 20 == 0) {
            checkManagerRegistration();
        }
        if (owner == null || !owner.isAlive() || this.isRemoved()) {
            this.attackTarget = null;
            tickIdleFade(false);
            return;
        }

        UUID ownerId = owner.getUUID();
        ConstructGroupCache cache = ConstructGroupCache.getInstance();
        ConstructGroupCache.CachedShieldState shield = cache.getShieldState(ownerId, this.level());
        boolean repair = shield.canRepair && cache.getRepairAssignment(ownerId, this.level()).isAssigned(this.getUUID());
        LivingEntity target = repair ? null : findFlightTarget(owner, cache);
        this.attackTarget = target;
        tickIdleFade(!repair && target == null);
        this.entityData.set(DATA_REPAIR_MODE, repair);
        this.entityData.set(DATA_ATTACK_TARGET_ID, target == null ? NO_ATTACK_TARGET : target.getId());

        SwarmFlight.Member member = cache.getSwarmFlight(ownerId, this, this.level());
        double moveSpeed = Math.max(0.0D, Config.getSwarmMoveSpeed() * getMoveSpeedMultiplier());
        double speed = shield.broken ? moveSpeed * SHIELD_BROKEN_MOVE_SPEED_MULT : moveSpeed;
        if (repair) {
            float range = getBaseAttackRange();
            double radius = Math.min(2.2D, range * 0.62D);
            double height = Math.min(owner.getBbHeight() * 0.5D, range * 0.40D);
            flyAround(member, owner, height, radius, Math.min(0.7D, range * 0.14D), speed, false);
            faceRepairOwner(owner);
            executeShieldRepair(this, owner, range);
        } else if (target != null) {
            float range = getBaseAttackRange();
            double effectiveRange = range + (int) target.getBbWidth();
            double radius = Math.min(effectiveRange * 0.76D, target.getBbWidth() * 0.5D + 2.6D);
            double heightSpacing = Math.min(0.85D, effectiveRange * 0.16D);
            double height = Math.max(target.getBbHeight() * 0.7D, 0.1D + heightSpacing);
            flyAround(member, target, height, radius, heightSpacing, speed, false);
            faceFlightTarget(target);
            executeArcAttack(this, owner, target, range, shield.broken ? SHIELD_BROKEN_ATTACK_SPEED_MULT : 1.0D);
        } else {
            flyAround(member, owner, STANDBY_HEIGHT, STANDBY_RADIUS, 0.80D, speed, true);
            faceFlightDirection(this.getDeltaMovement());
        }
    }

    @Nullable
    private LivingEntity findFlightTarget(LivingEntity owner, ConstructGroupCache cache) {
        LivingEntity current = this.attackTarget;
        boolean lostTarget = current != null && (!current.isAlive() || current.level() != this.level());
        if (!lostTarget && (this.tickCount + this.getId()) % TARGET_REFRESH_INTERVAL != 0) {
            return current;
        }

        float searchRange = getBaseSearchRange();
        UUID ownerId = owner.getUUID();
        LivingEntity nearest = cache.findNearestTarget(ownerId, owner, this.position(), searchRange);
        if (nearest != null && current != null && nearest != current && !lostTarget) {
            double currentDistance = this.distanceToSqr(current);
            // 接近等距时沿用现有目标，以免多目标附近来回掉头。
            if (currentDistance <= this.distanceToSqr(nearest) * 1.25D
                    && (currentDistance <= (double) searchRange * searchRange || HostileTargetManager.isMarkedBy(ownerId, current))
                    && canArcHit(owner, current)) {
                return current;
            }
        }
        return nearest;
    }

    private void flyAround(SwarmFlight.Member member, LivingEntity anchor, double height,
                           double radius, double heightSpacing, double speed, boolean canReturnToOwner) {
        Vec3 center = anchor.position().add(0.0D, height, 0.0D);
        Vec3 offset = member.slot().offset(this.level().getGameTime(), radius, heightSpacing);
        if (canReturnToOwner && this.position().distanceToSqr(center) > RETURN_DISTANCE_SQUARED) {
            Vec3 returnPoint = center.add(offset);
            this.teleportTo(returnPoint.x, returnPoint.y, returnPoint.z);
            this.setDeltaMovement(Vec3.ZERO);
            return;
        }
        this.setDeltaMovement(SwarmFlight.steer(this.position(), this.getDeltaMovement(),
                center, anchor.getDeltaMovement(), offset, member.separation(), speed));
    }

    private void tickClientFacing(@Nullable LivingEntity owner) {
        int targetId = this.entityData.get(DATA_ATTACK_TARGET_ID);
        if (this.entityData.get(DATA_REPAIR_MODE)) {
            if (owner != null) {
                faceRepairOwner(owner);
            }
        } else if (targetId != NO_ATTACK_TARGET) {
            if (this.level().getEntity(targetId) instanceof LivingEntity target && target.isAlive()) {
                faceFlightTarget(target);
            } else {
                this.yBodyRot = this.getYRot();
            }
        } else {
            Vec3 current = position();
            Vec3 next = idleMotion.advance(current);
            setPos(next);
            if (current.distanceToSqr(next) > SwarmFlight.ClientMotion.SNAP_DISTANCE_SQR) setOldPosAndRot();
            faceFlightDirection(idleMotion.direction());
            this.yBodyRot = this.getYRot();
        }

        if (!visualPitchInitialized) {
            visualPitch = this.getXRot();
            visualPitchO = visualPitch;
            visualPitchInitialized = true;
        } else {
            visualPitchO = visualPitch;
            visualPitch += (this.getXRot() - visualPitch) * 0.45f;
        }
    }

    private void faceFlightTarget(LivingEntity target) {
        facePositionWithInterpolation(target.position().add(0.0D, target.getEyeHeight() * 0.5D, 0.0D),
                SWARM_YAW_TURN_SPEED, SWARM_PITCH_TURN_SPEED);
    }

    private void faceRepairOwner(LivingEntity owner) {
        facePositionWithInterpolation(owner.position().add(0.0D, owner.getBbHeight() * 0.5D, 0.0D),
                SWARM_YAW_TURN_SPEED, SWARM_PITCH_TURN_SPEED);
    }

    private void faceFlightDirection(Vec3 motion) {
        double squared = motion.lengthSqr();
        if (squared > 1.0E-4D && squared < 16.0D) {
            Vec3 direction = motion.scale(1.0D / Math.sqrt(squared));
            facePositionWithInterpolation(this.position().add(direction), SWARM_YAW_TURN_SPEED, SWARM_PITCH_TURN_SPEED);
        }
    }

    // ===== 攻击逻辑 =====

    /** 蜂群攻击朝向容差（度）：必须朝向目标 20° 以内才允许发动攻击 */
    private static final double ATTACK_FACING_TOLERANCE_DEGREES = 20.0;
    private static final double ATTACK_FACING_COS_THRESHOLD = Math.cos(Math.toRadians(ATTACK_FACING_TOLERANCE_DEGREES));

    /**
     * 电弧攻击（范围）：目标在攻击范围内且自身朝向目标（容差 20°）时，对范围内合法敌人造成单次伤害并施加可叠加易伤。
     */
    private void executeArcAttack(Entity swarm, LivingEntity owner, LivingEntity target,
                                  double baseAttackRange, double attackSpeedMult) {
        if (this.level().isClientSide) return;
        if (this.attackCooldown > 0) return;

        // 使用目标身高7/10处为检查点
        Vec3 targetCheckPos = target.position().add(0, target.getBbHeight() * 0.7, 0);
        // 大碰撞箱优化：目标碰撞箱宽度每有1格，攻击范围增加1格
        double effectiveAttackRange = baseAttackRange + (int) target.getBbWidth();

        double distance = swarm.position().distanceTo(targetCheckPos);
        boolean marked = HostileTargetManager.isMarkedBy(owner.getUUID(), target);
        if (distance > effectiveAttackRange && !marked) return;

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

        if (marked && canArcHit(owner, target) && hits.stream().noneMatch(hit -> hit.target() == target)) {
            hits.add(new MultipartHitScan.Hit(target, target, target.getBoundingBox().getCenter()));
        }

        boolean hitAny = false;
        for (MultipartHitScan.Hit hit : hits) {
            LivingEntity hitTarget = hit.target();
            Entity hitbox = hit.hitbox();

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
                KnockbackManager.withoutKnockback(t.getUUID(), () -> hitbox.hurt(source, mergedDamage));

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
        int cooldown = (int) (attackInterval * 20.0 / (attackSpeedMult * this.getAttackSpeedMultiplier()));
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
    private void executeShieldRepair(Entity swarm, LivingEntity owner, double attackRange) {
        if (this.level().isClientSide) return;
        if (this.attackCooldown > 0) return;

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
        int cooldown = (int) (attackInterval * 20.0 / this.getAttackSpeedMultiplier());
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

    @Override
    protected float getConstructDeathSoundPitch() {
        return 1.22F;
    }

    @Override
    protected float getConstructDeathSoundVolume() {
        return 0.60F;
    }
}
