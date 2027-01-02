package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.damage.ConstructDamageTiming;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.core.sound.ModSounds;
import com.gytrinket.shared.combat.TurretLineOfSight;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 炮台构造体实体类
 * <p>
 * 仿照新星漂移（Nova Drift）炮台机制：
 * <ul>
 *   <li>高阶构造体，开启物理碰撞，受完整重力影响。便携炮台只随重力下落，并推开归属者以外的接触生物。</li>
 *   <li>对立体空间内敌人索敌并高速射击（基础 6.5 发/秒，单发 0.35 伤害，基础生命 30）。</li>
 *   <li>俯仰角全向无限制（{@code [-90°, +90°]}），同时支持近距贴脸目标稳定命中。</li>
 *   <li>攻速封顶为每刻 2 发（左右炮管各每刻 1 发），超出射速上限的部分按 1:1 等价转化为子弹伤害倍率（不损失 DPS）。</li>
 *   <li>持续受到固定生命流失（基础 1.0 点/秒，对应新星漂移 5/秒 缩放 1/5，自然持续 30 秒；便携炮台免疫自伤）；死亡期间停止攻击。</li>
 * </ul>
 */
public class TurretConstructEntity extends AbstractConstructEntity {

    /** 炮台最大俯仰角（度）：全向无限制（±90°） */
    public static final float MAX_PITCH_DEGREES = TurretAimMath.MAX_PITCH_DEGREES;

    /** 炮台重力：原版重力（0.08 格/刻²）的 1/10 */
    public static final double TURRET_GRAVITY = 0.08D;
    private static final double COLLISION_PUSH_MULTIPLIER = 0.5D;

    /** 基础偏航旋转速度（度/刻） */
    private static final float BASE_YAW_TURN_SPEED = 16.0F;
    /** 基础俯仰旋转速度（度/刻） */
    private static final float BASE_PITCH_TURN_SPEED = 18.0F;
    /** 无目标时俯仰角归零速度（度/刻） */
    private static final float IDLE_PITCH_RETURN_SPEED = 5.0F;
    /** 常规距离开火准星允许误差角（度） */
    private static final float AIM_FIRE_TOLERANCE_DEGREES = 10.0F;
    /** 近距离贴脸时放宽准星误差角（度），防止目标微小位移导致来回甩头无法开火 */
    private static final float CLOSE_RANGE_AIM_TOLERANCE_DEGREES = 60.0F;
    /** 弹射物初速度（格/刻） */
    private static final float BULLET_SPEED = 1.8F;
    /** 机炮散布（0 = 无随机偏移，与无人机/僚机一致） */
    private static final float BULLET_SPREAD = 0.0F;
    /** 生命流失结算间隔（tick）：每 10 tick 结算 0.5 秒流失 */
    private static final int DEGEN_INTERVAL_TICKS = 10;

    /** 水平速度阻尼系数（每刻衰减） */
    private static final double HORIZONTAL_DRIFT_DAMPING = 0.86D;
    /** 垂直空气阻力系数（原版空气阻力 0.98） */
    private static final double VERTICAL_AIR_DRAG = 0.98D;
    /** 水平速度归零阈值 */
    private static final double DRIFT_STOP_EPSILON_SQR = 1.0E-5D;

    /** 炮台变种位掩码：战争机器（War Machine） */
    public static final int VARIANT_WAR_MACHINE = 1 << 0;
    /** 炮台变种位掩码：据点防守（Point Defense） */
    public static final int VARIANT_POINT_DEFENSE = 1 << 1;

    /** 实体事件字节：左/右炮管开火（驱动客户端实时后坐与抛洒弹壳动画，零额外网络包） */
    public static final byte EVENT_FIRE_LEFT = 60;
    public static final byte EVENT_FIRE_RIGHT = 61;

    private static final EntityDataAccessor<String> DATA_INSTANCE_KEY =
            SynchedEntityData.defineId(TurretConstructEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_VARIANT_FLAGS =
            SynchedEntityData.defineId(TurretConstructEntity.class, EntityDataSerializers.INT);
    /** 服务端精确同步的机身俯仰角（度，[-90, +90]），避免原版 1 字节角度压缩与 LookControl 归零导致视觉角度失真 */
    private static final EntityDataAccessor<Float> DATA_AIM_PITCH =
            SynchedEntityData.defineId(TurretConstructEntity.class, EntityDataSerializers.FLOAT);
    /** 固定四足底座的水平锚定偏航角（度）：部署后保持不动，上方回转转盘与炮台相对此角度旋转 */
    private static final EntityDataAccessor<Float> DATA_BASE_YAW =
            SynchedEntityData.defineId(TurretConstructEntity.class, EntityDataSerializers.FLOAT);
    /** 是否为便携炮台包装部署的独立便携炮台（不计入构造体上限、免疫自伤/重力/推挤、体型 +50%、免疫缔造与待机阵列） */
    private static final EntityDataAccessor<Boolean> DATA_PORTABLE =
            SynchedEntityData.defineId(TurretConstructEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_ETERNAL =
            SynchedEntityData.defineId(TurretConstructEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_WRECKED =
            SynchedEntityData.defineId(TurretConstructEntity.class, EntityDataSerializers.BOOLEAN);
    private int eternalRepairTicks;

    @Nullable
    private TurretConstruct turretConstruct;

    @Nullable
    private String instanceKey;

    /** 当前锁定目标（用于轻微目标黏性，减少等距目标间来回切靶） */
    @Nullable
    private LivingEntity currentTarget;

    /** 炮火反制当前追踪中的高危敌方弹射物（有效时 O(1) 复用，无需每刻全范围扫弹射物） */
    @Nullable
    private Projectile currentInterceptProj;

    /** 物品级实例参数缓存（每 20 刻或属性/实例键变更时刷新，避免每刻重复查询 DefsManager） */
    private boolean instanceParamsCached = false;
    private float cachedAttackInterval = (float) TurretInstanceParams.DEFAULT_ATTACK_INTERVAL;
    private static final int MAX_SHOTS_PER_TICK = 2; // 左右双管各一发
    private static final int DEPLOYMENT_FALL_TICKS = 60;
    private static final double DEPLOYMENT_FALL_SPEED = -1.0D;
    private int deploymentFallTicks;
    private double portableFallSpeed;
    private double redstoneEnergy;
    private int lastComparatorOutput;
    @Nullable
    private Vec3 lastComparatorPosition;
    private float cachedAttackRange = (float) TurretInstanceParams.DEFAULT_ATTACK_RANGE;
    private float cachedDegenPerSecond = (float) TurretInstanceParams.DEFAULT_DEGEN_PER_SECOND;
    private int cachedShotsPerBurst = TurretAimMath.DEFAULT_SHOTS_PER_BURST;
    private double cachedReloadDurationSeconds = TurretAimMath.DEFAULT_RELOAD_DURATION_SECONDS;

    /** 小数级射速累加器，确保 6.5 发/秒与任意攻速倍率精确兑现 */
    private double fireAccumulator = 0.0D;

    /** 双轨交替开火标记 */
    private boolean nextLeftBarrel = true;

    /** 射击与导弹发射音效节流时间戳（tick） */
    private int lastShootSoundTick = -100;
    private int lastMissileSoundTick = -100;
    final TurretLineOfSight.MissileCache missileSight = new TurretLineOfSight.MissileCache(this);
    final List<TurretMissileEntity.Search> missileSearches = new ArrayList<>();

    /** 客户端俯仰插值缓存（用于渲染层在 partialTick 间丝滑过渡） */
    private float clientPrevAimPitch = 0.0F;
    private float clientAimPitch = 0.0F;

    /** 固定底座偏航角是否已初始化（首刻/部署时锚定） */
    private boolean baseYawInitialized = false;

    /** 客户端开火后坐时间戳（tick）与独立动态抛洒弹壳池（高频连射不覆盖、每枚弹壳完整飞完） */
    private float clientLastShotLeftTick = -1000.0F;
    private float clientLastShotRightTick = -1000.0F;
    private final List<TurretAnimationPose.EjectedShell> clientEjectedShells = new ArrayList<>();

    /** 本轮连发已射击子弹数（达到 shots_per_burst 后进入装填等待期） */
    private int shotsFiredInBurst = 0;
    /** 装填停火剩余刻数（>0 时暂停机炮射击；若携带战争机器则在此期间齐射导弹） */
    private int reloadTicksRemaining = 0;
    /** 本次装填停火总刻数（用于战争机器在装填期内均匀分布导弹齐射） */
    private int reloadTotalTicks = 0;
    /** 本次装填期内已发射与总计划发射的战争机器导弹对数 */
    // 用最近两次开始装填之间的实际刻数覆盖完整的机炮+导弹周期。
    private int lastReloadTick = -1;
    private int burstPeriod;
    private double volleyScale = 1;
    private boolean checkingContacts;
    private int volleyFiredPairs = 0;
    private int volleyTotalPairs = 0;
    /** 当前齐射每枚导弹的爆炸伤害与爆炸半径 */
    private float volleyMissileDamage = (float) TurretInstanceParams.DEFAULT_BASE_DAMAGE;
    private double volleyMissileBlastRadius = TurretVariantManager.DEFAULT_WM_MISSILE_BLAST_RADIUS;

    public TurretConstructEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        // 禁止原版 LookControl 每刻将 xRot 重置为 0，确保炮台模型俯仰角可完整到达 ±45° 并与弹道完全一致
        this.lookControl = new LookControl(this) {
            @Override
            public void tick() {
                // 炮台完全由自身索敌逻辑控制偏航与俯仰
            }
        };
        // 炮台开启物理碰撞与原版重力
        this.noPhysics = false;
        this.setNoGravity(false);
        this.baseMaxHealth = MechanicValueDefs.defaultValueOf(
                TurretInstanceParams.MECHANIC_SET,
                TurretInstanceParams.KEY_BASE_HEALTH,
                TurretInstanceParams.DEFAULT_BASE_HEALTH);
        this.baseAttackDamage = MechanicValueDefs.defaultValueOf(
                TurretInstanceParams.MECHANIC_SET,
                TurretInstanceParams.KEY_BASE_DAMAGE,
                TurretInstanceParams.DEFAULT_BASE_DAMAGE);
    }

    public TurretConstructEntity(Level level, UUID ownerUUID, TurretConstruct turretConstruct) {
        this(ModEntities.TURRET_CONSTRUCT.get(), level);
        setOwnerUUID(ownerUUID);
        this.turretConstruct = turretConstruct;
        setInstanceKey(turretConstruct.getInstanceKey());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_INSTANCE_KEY, "");
        builder.define(DATA_VARIANT_FLAGS, 0);
        builder.define(DATA_AIM_PITCH, 0.0F);
        builder.define(DATA_BASE_YAW, 0.0F);
        builder.define(DATA_PORTABLE, false);
        builder.define(DATA_ETERNAL, false);
        builder.define(DATA_WRECKED, false);
    }

    public float getBaseYaw() {
        return this.entityData.get(DATA_BASE_YAW);
    }

    public void setBaseYaw(float yawDegrees) {
        float wrapped = Mth.wrapDegrees(yawDegrees);
        this.baseYawInitialized = true;
        if (!this.level().isClientSide) {
            this.entityData.set(DATA_BASE_YAW, wrapped);
        }
    }

    public boolean isPortable() {
        return this.entityData.get(DATA_PORTABLE);
    }

    public void setPortable(boolean portable) {
        boolean prev = this.entityData.get(DATA_PORTABLE);
        if (prev != portable) {
            this.entityData.set(DATA_PORTABLE, portable);
            if (!this.level().isClientSide) {
                this.refreshDimensions();
            }
        }
        if (portable) {
            this.setDeltaMovement(Vec3.ZERO);
            this.setPersistenceRequired();
        } else {
            this.redstoneEnergy = 0.0D;
            setEternal(false);
        }
    }

    public boolean isEternal() {
        return this.entityData.get(DATA_ETERNAL);
    }

    public void setEternal(boolean eternal) {
        this.entityData.set(DATA_ETERNAL, eternal && isPortable());
        if (!isEternal()) {
            this.entityData.set(DATA_WRECKED, false);
            eternalRepairTicks = 0;
        }
    }

    @Override
    protected Component getTypeName() {
        return isEternal() ? Component.translatable("item.gytrinket.eternal_turret") : super.getTypeName();
    }

    public boolean isWrecked() {
        return this.entityData.get(DATA_WRECKED);
    }

    private void enterWreckedState(int repairTicks) {
        clearCombatState();
        setTarget(null);
        setAimPitch(35.0F);
        eternalRepairTicks = Mth.clamp(repairTicks, 0, 19);
        this.entityData.set(DATA_WRECKED, true);
    }

    private void tickEternalRepair() {
        if (getHealth() < getMaxHealth() && ++eternalRepairTicks >= 20) {
            eternalRepairTicks = 0;
            setHealth(PortableTurretRepairMath.eternalRepairStep(getHealth(), getMaxHealth()));
        }
        if (getHealth() >= getMaxHealth()) {
            this.entityData.set(DATA_WRECKED, false);
            eternalRepairTicks = 0;
            setAimPitch(0.0F);
        }
    }

    public double getRedstoneEnergy() {
        return this.redstoneEnergy;
    }

    public void setRedstoneEnergy(double energy) {
        this.redstoneEnergy = this.isPortable() && Double.isFinite(energy)
                ? Mth.clamp(energy, 0.0D, PortableTurretRedstone.CAPACITY) : 0.0D;
    }

    private void repairWithRedstone() {
        float health = this.getHealth();
        if (this.redstoneEnergy <= 0.0D || health >= this.getMaxHealth()) {
            return;
        }
        double budget = Math.min(this.redstoneEnergy, 1.0D + this.redstoneEnergy * 0.01D);
        this.heal((float) Math.min(budget, this.getMaxHealth() - health));
        double restored = Math.max(0.0D, (double) this.getHealth() - health);
        this.setRedstoneEnergy(this.redstoneEnergy - restored);
    }

    private void updateRedstoneComparators(int output) {
        Vec3 position = output > 0 ? this.position() : null;
        Vec3 previousPosition = this.lastComparatorPosition;
        boolean moved = !Objects.equals(position, previousPosition);
        if (!moved && output == this.lastComparatorOutput) {
            return;
        }

        this.lastComparatorPosition = position;
        this.lastComparatorOutput = output;
        if (moved && previousPosition != null) {
            PortableTurretRedstone.notifyComparators(this.level(), previousPosition);
        }
        if (position != null) {
            PortableTurretRedstone.notifyComparators(this.level(), position);
        }
    }

    @Override
    public float getScale() {
        return PortableTurretRepairMath.computeEffectiveScale(this.getSizeMultiplier(), this.isPortable());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_PORTABLE.equals(key)) {
            this.refreshDimensions();
        }
    }

    public float getAimPitch() {
        return clampPitch(this.entityData.get(DATA_AIM_PITCH));
    }

    public void setAimPitch(float pitchDegrees) {
        float clamped = clampPitch(pitchDegrees);
        this.setXRot(clamped);
        if (!this.level().isClientSide) {
            if (Math.abs(this.entityData.get(DATA_AIM_PITCH) - clamped) > 1.0E-3F) {
                this.entityData.set(DATA_AIM_PITCH, clamped);
            }
        }
    }

    public float getInterpolatedAimPitch(float partialTick) {
        return Mth.lerp(partialTick, this.clientPrevAimPitch, this.clientAimPitch);
    }

    // ===== 客户端开火后坐与抛洒弹壳状态（由服务端 broadcastEntityEvent 实时驱动） =====

    @Override
    public void handleEntityEvent(byte id) {
        if (id == EVENT_FIRE_LEFT) {
            recordClientShot(true);
            return;
        }
        if (id == EVENT_FIRE_RIGHT) {
            recordClientShot(false);
            return;
        }
        super.handleEntityEvent(id);
    }

    private void recordClientShot(boolean leftBarrel) {
        float now = (float) this.tickCount;
        if (leftBarrel) {
            this.clientLastShotLeftTick = now;
        } else {
            this.clientLastShotRightTick = now;
        }
        // 生成一枚完全独立的随机向身后抛洒弹壳（高速连射不覆盖任何飞行中弹壳）
        double sideSign = leftBarrel ? -1.0D : 1.0D;
        TurretAnimationPose.EjectedShell shell = TurretAnimationPose.createRandomizedBackwardShell(
                now,
                this.getYRot(),
                getAimPitch(),
                sideSign,
                this.getScale(),
                this.random.nextFloat(),
                this.random.nextFloat(),
                this.random.nextFloat(),
                this.random.nextFloat());
        if (this.clientEjectedShells.size() >= TurretAnimationPose.MAX_ACTIVE_SHELLS) {
            this.clientEjectedShells.remove(0);
        }
        this.clientEjectedShells.add(shell);
    }

    public float getTicksSinceLeftShot(float partialTick) {
        return (this.tickCount + partialTick) - this.clientLastShotLeftTick;
    }

    public float getTicksSinceRightShot(float partialTick) {
        return (this.tickCount + partialTick) - this.clientLastShotRightTick;
    }

    public List<TurretAnimationPose.EjectedShell> getClientEjectedShells() {
        return this.clientEjectedShells;
    }

    // ===== 炮台变种状态（基础 / 战争机器 / 据点防守 / 双模块满态） =====

    public int getVariantFlags() {
        return this.entityData.get(DATA_VARIANT_FLAGS);
    }

    public void setVariantFlags(int flags) {
        int masked = flags & (VARIANT_WAR_MACHINE | VARIANT_POINT_DEFENSE);
        int prev = this.entityData.get(DATA_VARIANT_FLAGS);
        if (prev != masked) {
            this.entityData.set(DATA_VARIANT_FLAGS, masked);
        }
    }

    public boolean hasWarMachine() {
        return (getVariantFlags() & VARIANT_WAR_MACHINE) != 0;
    }

    public boolean hasPointDefense() {
        return (getVariantFlags() & VARIANT_POINT_DEFENSE) != 0;
    }

    public boolean isMaxVariant() {
        return hasWarMachine() && hasPointDefense();
    }

    @Override
    public Set<String> getInstanceTags() {
        Set<String> tags = new HashSet<>(super.getInstanceTags());
        if (this.turretConstruct != null) {
            tags.addAll(this.turretConstruct.getCurrentTags());
        }
        if (hasWarMachine()) {
            tags.add("war_machine");
        }
        if (hasPointDefense()) {
            tags.add("point_defense");
        }
        return tags;
    }

    @Override
    protected void registerGoals() {
        // 炮台原地悬停/低重力驻留并自主索敌，不使用原版 AI Goal
    }

    // ===== 实例参数解析 =====

    @Nullable
    @Override
    public String getInstanceKey() {
        String synced = this.entityData.get(DATA_INSTANCE_KEY);
        return (synced != null && !synced.isEmpty()) ? synced : instanceKey;
    }

    public void setInstanceKey(@Nullable String instanceKey) {
        this.instanceKey = instanceKey;
        this.entityData.set(DATA_INSTANCE_KEY, instanceKey == null ? "" : instanceKey);
        this.instanceParamsCached = false;
    }

    private void refreshCachedInstanceParams() {
        double iv = resolveInstanceParam(TurretInstanceParams.KEY_ATTACK_INTERVAL,
                TurretInstanceParams.DEFAULT_ATTACK_INTERVAL);
        this.cachedAttackInterval = (float) (iv > 0.0D ? iv : TurretInstanceParams.DEFAULT_ATTACK_INTERVAL);

        double range = resolveInstanceParam(TurretInstanceParams.KEY_ATTACK_RANGE,
                TurretInstanceParams.DEFAULT_ATTACK_RANGE);
        this.cachedAttackRange = (float) (range > 0.0D ? range : TurretInstanceParams.DEFAULT_ATTACK_RANGE);

        double degen = resolveInstanceParam(TurretInstanceParams.KEY_DEGEN_PER_SECOND,
                TurretInstanceParams.DEFAULT_DEGEN_PER_SECOND);
        this.cachedDegenPerSecond = (float) Math.max(0.0D, degen);

        double shots = resolveInstanceParam(TurretInstanceParams.KEY_SHOTS_PER_BURST,
                TurretInstanceParams.DEFAULT_SHOTS_PER_BURST);
        this.cachedShotsPerBurst = Math.max(1, (int) Math.round(shots));

        double reloadSec = resolveInstanceParam(TurretInstanceParams.KEY_RELOAD_DURATION_SECONDS,
                TurretInstanceParams.DEFAULT_RELOAD_DURATION_SECONDS);
        this.cachedReloadDurationSeconds = Math.max(0.0D, reloadSec);

        this.instanceParamsCached = true;
    }

    private void ensureInstanceParamsCached() {
        if (!this.instanceParamsCached) {
            refreshCachedInstanceParams();
        }
    }

    private double resolveInstanceParam(String paramKey, double fallback) {
        String key = getInstanceKey();
        if (key == null) return fallback;
        if (this.level().isClientSide) {
            return TurretInstanceParams.resolveClient(this.level().registryAccess(), key, paramKey);
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || getOwnerUUID() == null) return fallback;
        return TurretInstanceParams.resolve(server, key, paramKey);
    }

    @Override
    public double getBaseMaxHealth() {
        return resolveInstanceParam(TurretInstanceParams.KEY_BASE_HEALTH, super.getBaseMaxHealth());
    }

    @Override
    public double getBaseAttackDamage() {
        return resolveInstanceParam(TurretInstanceParams.KEY_BASE_DAMAGE, super.getBaseAttackDamage());
    }

    public float getBaseAttackInterval() {
        ensureInstanceParamsCached();
        return this.cachedAttackInterval;
    }

    public float getBaseAttackRange() {
        ensureInstanceParamsCached();
        return this.cachedAttackRange;
    }

    public float getDegenPerSecond() {
        ensureInstanceParamsCached();
        return this.cachedDegenPerSecond;
    }

    public int getShotsPerBurst() {
        ensureInstanceParamsCached();
        return this.cachedShotsPerBurst;
    }

    public double getBaseReloadDurationSeconds() {
        ensureInstanceParamsCached();
        return this.cachedReloadDurationSeconds;
    }

    public boolean isReloading() {
        return this.reloadTicksRemaining > 0;
    }

    @Nullable
    public TurretConstruct getTurretConstruct() {
        return turretConstruct;
    }

    // ===== 3D 立体俯仰角数学工具（委托 TurretAimMath） =====

    public static float computePitchDegrees(Vec3 from, Vec3 to) {
        return TurretAimMath.computePitchDegrees(from, to);
    }

    public static boolean isWithinPitchLimit(Vec3 from, Vec3 to) {
        return TurretAimMath.isWithinPitchLimit(from, to);
    }

    public static float clampPitch(float pitchDegrees) {
        return TurretAimMath.clampPitch(pitchDegrees);
    }

    public static Vec3 clampDirectionPitch(Vec3 direction) {
        return TurretAimMath.clampDirectionPitch(direction);
    }

    Vec3 getMuzzlePivot() {
        // 严格对齐模型耳轴俯仰枢轴高度（9.6 px × 0.9 / 16 × scale = 0.54 × scale）
        return this.position().add(0.0D, TurretAimMath.computePivotHeight(this.getScale()), 0.0D);
    }

    private double getCloseOverlapMargin() {
        return 0.55D * this.getScale();
    }

    @Nullable
    Vec3 resolveTargetAimPoint(Vec3 pivot, LivingEntity target) {
        return TurretAimMath.selectReachableAimPoint(pivot, target.getBoundingBox(), getCloseOverlapMargin());
    }

    // ===== 物理移动 =====

    public void startDeploymentFall() {
        this.deploymentFallTicks = DEPLOYMENT_FALL_TICKS;
    }

    @Override
    public void travel(Vec3 travelVector) {
        if (!this.isEffectiveAi() && !this.isControlledByLocalInstance()) {
            return;
        }
        boolean deploying = this.deploymentFallTicks > 0;
        if (deploying) {
            this.deploymentFallTicks--;
        }
        double gravity = this.getGravity();
        if (this.isPortable()) {
            // 只有本方法能移动便携炮台，外部位移和速度均不会影响下落。
            double downward = deploying ? DEPLOYMENT_FALL_SPEED : this.portableFallSpeed - gravity;
            super.move(MoverType.SELF, new Vec3(0.0D, downward, 0.0D));
            this.portableFallSpeed = deploying || this.onGround() ? 0.0D : downward * VERTICAL_AIR_DRAG;
            return;
        }

        Vec3 motion = this.getDeltaMovement();
        double verticalSpeed = deploying ? DEPLOYMENT_FALL_SPEED : motion.y - gravity;
        Vec3 vel = new Vec3(motion.x, verticalSpeed, motion.z);
        this.setDeltaMovement(vel);
        this.move(MoverType.SELF, vel);

        Vec3 post = this.getDeltaMovement();
        // 水平方向沿用新星漂移太空平滑阻尼（不被地面黏滞摩擦锁死，保证玩家推挤手感顺滑）
        double nx = post.x * HORIZONTAL_DRIFT_DAMPING;
        double nz = post.z * HORIZONTAL_DRIFT_DAMPING;
        if (nx * nx + nz * nz <= DRIFT_STOP_EPSILON_SQR) {
            nx = 0.0D;
            nz = 0.0D;
        }
        // 垂直方向着地清零，空中保留轻柔空气阻力
        double ny = (deploying || (this.onGround() && post.y < 0.0D)) ? 0.0D : post.y * VERTICAL_AIR_DRAG;
        this.setDeltaMovement(nx, ny, nz);
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        // 炮台着陆不受到摔落伤害
        return false;
    }

    // ===== 主循环 =====

    @Override
    public void tick() {
        this.noPhysics = false;
        this.setNoGravity(false);
        if (this.isPortable()) {
            this.setDeltaMovement(Vec3.ZERO);
        }
        missileSearches.clear();
        super.tick();
        this.fallDistance = 0.0F;
        if (this.isPortable()) {
            this.setDeltaMovement(Vec3.ZERO);
        }

        if (this.level().isClientSide) {
            this.yBodyRot = this.getYRot();
            this.yHeadRot = this.getYRot();
            this.clientPrevAimPitch = this.clientAimPitch;
            this.clientAimPitch = getAimPitch();
            if (isWrecked() && tickCount % 5 == 0) {
                this.level().addParticle(ParticleTypes.SMOKE, getX(), getY(0.85D), getZ(), 0.0D, 0.04D, 0.0D);
            }
            this.setXRot(this.clientAimPitch);
            if (!this.clientEjectedShells.isEmpty()) {
                float nowTick = (float) this.tickCount;
                this.clientEjectedShells.removeIf(shell -> shell.isExpired(nowTick));
            }
            return;
        }

        if (!this.baseYawInitialized) {
            setBaseYaw(this.getYRot());
        }

        // 死亡动画期间（含 deathTime > 0 / isDeadOrDying）严格禁止索敌与攻击
        if (!this.isAlive() || this.isDeadOrDying() || this.deathTime > 0) {
            updateRedstoneComparators(0);
            clearCombatState();
            return;
        }

        if (this.tickCount % 20 == 0) {
            refreshCachedInstanceParams();
            if (this.isPortable()) {
                PortableTurretManager.register(this);
                UUID ownerUuid = this.getOwnerUUID();
                if (ownerUuid != null) {
                    setVariantFlags(TurretVariantManager.getVariantFlags(ownerUuid));
                }
                if (!isWrecked()) repairWithRedstone();
            } else {
                checkManagerRegistration();
                if (this.isRemoved()) return;
            }
        } else if (!this.instanceParamsCached) {
            refreshCachedInstanceParams();
        }

        updateRedstoneComparators(this.isPortable() ? PortableTurretRedstone.comparatorOutput(this.redstoneEnergy) : 0);

        // 先修复再判断是否允许进入索敌、反制和导弹逻辑。离线时也能修复。
        if (isWrecked()) {
            tickEternalRepair();
            if (isWrecked()) return;
        }

        // 新星漂移炮台机制：持续生命流失（便携炮台免疫所有构造体自伤，跳过被动流失）
        if (!this.isPortable() && this.tickCount > 0 && this.tickCount % DEGEN_INTERVAL_TICKS == 0) {
            float degenPerSecond = getDegenPerSecond();
            if (degenPerSecond > 0.0F) {
                float stepDamage = degenPerSecond * (DEGEN_INTERVAL_TICKS / 20.0F);
                this.invulnerableTime = 0;
                this.hurt(ModDamageTypes.getConstructSelfDamageSource(this.level()), stepDamage);
                this.invulnerableTime = 0;
                if (!this.isAlive() || this.isDeadOrDying() || this.isRemoved()) {
                    clearCombatState();
                    return;
                }
            }
        }

        LivingEntity owner = this.getOwner();
        if (owner == null || !owner.isAlive()) {
            return;
        }

        // 立体空间索敌：若装备炮火反制，优先拦截逼近己方的高危敌方弹射物，否则瞄准敌对生物
        float attackRange = getBaseAttackRange();
        Vec3 pivot = getMuzzlePivot();

        // ===== 装填等待期（新星漂移原版节奏：打满单轮射击计数后暂停机炮开火；战争机器在此期间发射导弹） =====
        if (this.reloadTicksRemaining > 0) {
            this.fireAccumulator = 0.0D;

            // 等待期间继续保持瞄准追踪（不丢目标）
            Vec3 aimPoint = acquireTarget(owner, pivot, attackRange);
            if (aimPoint != null) {
                rotateTowardTarget(pivot, aimPoint);
            } else {
                returnPitchTowardIdle();
            }

            // 战争机器：装填等待期间均匀齐射本轮全部追踪导弹对
            tickWarMachineReloadMissiles(pivot, currentTarget);

            this.reloadTicksRemaining--;
            if (this.reloadTicksRemaining <= 0) {
                this.reloadTicksRemaining = 0;
                this.reloadTotalTicks = 0;
                this.shotsFiredInBurst = 0;
                this.volleyTotalPairs = 0;
                this.volleyFiredPairs = 0;
            }
        } else {
            Projectile interceptProj = acquireCachedPriorityProjectile(owner, pivot, attackRange);

            if (interceptProj != null) {
                Vec3 leadPoint = TurretAimMath.computeInterceptLeadPoint(
                        pivot,
                        interceptProj.position().add(0.0D, interceptProj.getBbHeight() * 0.5D, 0.0D),
                        interceptProj.getDeltaMovement(),
                        BULLET_SPEED);
                float aimErrorDeg = rotateTowardTarget(pivot, leadPoint);
                if (aimErrorDeg <= CLOSE_RANGE_AIM_TOLERANCE_DEGREES) {
                    fireBurstBullets(pivot, leadPoint);
                } else {
                    fireAccumulator = Math.min(fireAccumulator, 0.5D);
                }
            } else {
                Vec3 aimPoint = acquireTarget(owner, pivot, attackRange);
                if (aimPoint != null) {
                    // 平滑转向目标（偏航 360° 全向，俯仰严格限制在 ±45°）
                    float aimErrorDeg = rotateTowardTarget(pivot, aimPoint);

                    double distToTarget = pivot.distanceTo(aimPoint);
                    boolean faceHugging = currentTarget.getBoundingBox().inflate(getCloseOverlapMargin()).contains(pivot);
                    float allowedAimError = faceHugging
                            ? 180.0F
                            : (distToTarget <= 1.6D * this.getScale()
                                    ? CLOSE_RANGE_AIM_TOLERANCE_DEGREES
                                    : AIM_FIRE_TOLERANCE_DEGREES);

                    if (aimErrorDeg <= allowedAimError) {
                        fireBurstBullets(pivot, aimPoint);
                    } else {
                        fireAccumulator = Math.min(fireAccumulator, 0.5D);
                    }
                } else {
                    // 无有效目标时俯仰角平滑回正至 0°
                    returnPitchTowardIdle();
                    fireAccumulator = Math.min(fireAccumulator, 0.5D);
                }
            }
        }

        // 锁定身体/头部偏航同步，防止客户端朝向滞后
        this.yBodyRot = this.getYRot();
        this.yHeadRot = this.getYRot();
        this.setYHeadRot(this.getYRot());
    }

    private void clearCombatState() {
        lastReloadTick = -1;
        burstPeriod = 0;
        this.currentTarget = null;
        this.currentInterceptProj = null;
        this.fireAccumulator = 0.0D;
        this.shotsFiredInBurst = 0;
        this.reloadTicksRemaining = 0;
        this.reloadTotalTicks = 0;
        this.volleyTotalPairs = 0;
        this.volleyFiredPairs = 0;
    }

    @Nullable
    private Projectile acquireCachedPriorityProjectile(LivingEntity owner, Vec3 pivot, float attackRange) {
        if (!TurretCounterArtilleryManager.hasCounterArtillery(this.getOwnerUUID())) {
            this.currentInterceptProj = null;
            return null;
        }
        if (this.currentInterceptProj != null
                && TurretCounterArtilleryManager.isStillValidPriorityProjectile(
                        this.currentInterceptProj, this, owner, pivot, attackRange)) {
            return this.currentInterceptProj;
        }
        this.currentInterceptProj = null;
        // 无锁定弹射物时按 2 tick 错峰扫描，降低大范围弹射物扫描开销
        if (((this.tickCount + this.getId()) & 1) != 0) {
            return null;
        }
        this.currentInterceptProj = TurretCounterArtilleryManager.acquirePriorityProjectileTarget(
                this, owner, pivot, attackRange);
        return this.currentInterceptProj;
    }

    private void returnPitchTowardIdle() {
        float curPitch = getAimPitch();
        if (Math.abs(curPitch) > 0.1F) {
            float step = IDLE_PITCH_RETURN_SPEED * (float) getRotationSpeedMultiplier();
            float nextPitch = Math.abs(curPitch) <= step ? 0.0F : curPitch - Math.copySign(step, curPitch);
            setAimPitch(nextPitch);
        } else if (curPitch != 0.0F) {
            setAimPitch(0.0F);
        }
    }

    /**
     * 按当前射速累加器发射本刻机炮子弹，并推进单轮射击计数；
     * 一旦打满 {@link #getShotsPerBurst()} 发，立即停止本轮剩余机炮开火并进入装填等待期。
     */
    private void fireBurstBullets(Vec3 pivot, Vec3 aimPoint) {
        var fireRate = attackRate(getBaseAttackInterval(), 1.0D, MAX_SHOTS_PER_TICK);
        // 封顶本刻新增的发射量，保留上一刻尚不足一发的小数进度。
        fireAccumulator += fireRate.effectiveShotsPerTick();
        int burstLimit = getShotsPerBurst();
        if (burstPeriod == 0) {
            // 首轮尚无装填历史，按封顶后的发射速率估算，避免把溢出转伤再算成额外发数。
            int reload = TurretAimMath.computeReloadDurationTicks(getBaseReloadDurationSeconds(), getAttackSpeedMultiplier());
            burstPeriod = (int) Math.min(Integer.MAX_VALUE, reload + Math.ceil(burstLimit / fireRate.effectiveShotsPerTick()));
        }
        double burstScale = ConstructDamageTiming.burstMultiplier(burstPeriod);
        int fired = 0;
        while (fireAccumulator >= 1.0D && fired < MAX_SHOTS_PER_TICK) {
            fireTurretBullet(pivot, aimPoint, fireRate.overflowDamageMultiplier(), burstScale);
            fireAccumulator -= 1.0D;
            fired++;
            this.shotsFiredInBurst++;
            if (this.shotsFiredInBurst >= burstLimit) {
                enterReloadPause();
                break;
            }
        }
    }

    /**
     * 达到单轮射击次数上限后进入装填等待期：
     * <ul>
     *   <li>等待时间受炮台攻击速度影响缩短；</li>
     *   <li>播放新星漂移原版炮台装填音效；</li>
     *   <li>若已升级为战争机器，计算本轮导弹齐射规模，并在装填等待期内依次齐射追踪导弹。</li>
     * </ul>
     */
    private void enterReloadPause() {
        this.shotsFiredInBurst = 0;
        this.fireAccumulator = 0.0D;

        int reloadTicks = TurretAimMath.computeReloadDurationTicks(
                getBaseReloadDurationSeconds(), getAttackSpeedMultiplier());
        if (reloadTicks <= 0) {
            this.reloadTicksRemaining = 0;
            this.reloadTotalTicks = 0;
            return;
        }

        if (lastReloadTick >= 0 && tickCount > lastReloadTick) burstPeriod = tickCount - lastReloadTick;
        lastReloadTick = tickCount;
        this.reloadTotalTicks = reloadTicks;
        this.reloadTicksRemaining = reloadTicks;
        this.volleyTotalPairs = 0;
        this.volleyFiredPairs = 0;

        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                ModSounds.TURRET_RELOAD.get(), SoundSource.NEUTRAL,
                0.52F, 0.96F + this.random.nextFloat() * 0.08F);

        if (hasWarMachine()) {
            prepareWarMachineReloadVolley();
        }
    }

    // 原版 canBeSeenAsEnemy 读取通用无敌状态；只拦截具体伤害源不会阻止索敌。
    // 直接复用同步的损毁状态，恢复时保留命令或其他模组设置的 Invulnerable。
    @Override
    public boolean isInvulnerable() {
        return isWrecked() || super.isInvulnerable();
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return isWrecked() || super.isInvulnerableTo(source);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isWrecked()) return false;
        if (this.isPortable() && source.is(ModDamageTypes.CONSTRUCT_SELF_DAMAGE)) {
            return false;
        }
        return super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource source) {
        // 在基类触发自毁、掉落与注销之前截断死亡，保留实体供空包装回收。
        if (isEternal()) {
            if (!isWrecked()) {
                setHealth(1.0F);
                enterWreckedState(0);
                PortableTurretManager.releaseAttackers(this);
            }
            return;
        }
        clearCombatState();
        super.die(source);
    }

    @Override
    protected void removeFromConstructManager() {
        if (this.isPortable()) {
            PortableTurretManager.unregister(this);
            return;
        }
        super.removeFromConstructManager();
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!this.level().isClientSide && this.isPortable()) {
            PortableTurretManager.register(this);
        }
    }

    @Override
    public void onRemovedFromLevel() {
        if (!this.level().isClientSide) {
            updateRedstoneComparators(0);
            if (this.isPortable()) {
                PortableTurretManager.unregister(this);
            }
        }
        super.onRemovedFromLevel();
    }

    /** 同时更新锁定目标并返回通过射界检查的瞄准点，供本刻直接使用。 */
    @Nullable
    private Vec3 acquireTarget(LivingEntity owner, Vec3 pivot, float searchRange) {
        double maxDistSqr = (double) searchRange * (double) searchRange;
        UUID ownerUuid = this.getOwnerUUID();
        Player ownerPlayer = owner instanceof Player p ? p : null;

        Predicate<LivingEntity> canTarget = target -> isBasicValidTurretCandidate(target, owner, ownerPlayer, ownerUuid);
        boolean hadTarget = this.currentTarget != null;
        if (hadTarget && canTarget.test(this.currentTarget)) {
            Vec3 aim = resolveTargetAimPoint(pivot, this.currentTarget);
            if (aim != null && canEngageTarget(this.currentTarget, ownerUuid, pivot, aim, maxDistSqr)) {
                return aim;
            }
        }

        // 待机时错峰索敌，丢失目标时立即搜索下一目标。
        if (!hadTarget && ((this.tickCount + this.getId()) & 3) != 0) {
            return null;
        }

        List<LivingEntity> candidates = this.level().getEntitiesOfClass(
                LivingEntity.class, new AABB(pivot, pivot).inflate(searchRange), canTarget);
        HostileTargetManager.includeMarkedTargets(this.level(), ownerUuid, candidates,
                t -> HostileTargetManager.withinMarkedTurretRange(this, t) && canTarget.test(t));

        LivingEntity best = null;
        Vec3 bestAim = null;
        double bestDistSqr = Double.POSITIVE_INFINITY;
        for (LivingEntity candidate : candidates) {
            Vec3 aim = resolveTargetAimPoint(pivot, candidate);
            if (aim == null) continue;
            double distSqr = pivot.distanceToSqr(aim);
            if (distSqr <= bestDistSqr && canEngageTarget(candidate, ownerUuid, pivot, aim, maxDistSqr)) {
                bestDistSqr = distSqr;
                best = candidate;
                bestAim = aim;
            }
        }
        currentTarget = best;
        return bestAim;
    }

    private boolean isBasicValidTurretCandidate(LivingEntity target,
                                                LivingEntity owner,
                                                @Nullable Player ownerPlayer,
                                                @Nullable UUID ownerUuid) {
        if (target == this || target == owner || target.level() != level() || !target.isAlive() || target.isRemoved()) {
            return false;
        }
        if (target instanceof Player) {
            return false;
        }
        if (ownerUuid != null && isOwnConstruct(target, ownerUuid)) {
            return false;
        }
        return ownerPlayer == null || HostileTargetManager.shouldAttackPlayer(target, ownerPlayer);
    }

    private boolean canEngageTarget(LivingEntity target, @Nullable UUID ownerUuid,
                                    Vec3 pivot, Vec3 aim, double maxDistSqr) {
        if (HostileTargetManager.isMarkedBy(ownerUuid, target)) {
            return HostileTargetManager.withinMarkedTurretRange(this, target);
        }
        return pivot.distanceToSqr(aim) <= maxDistSqr && TurretLineOfSight.canSee(this, pivot, aim);
    }

    /**
     * 平滑转向目标点并返回转向后的综合角度误差（度）。
     */
    private float rotateTowardTarget(Vec3 pivot, Vec3 targetPos) {
        double dx = targetPos.x - pivot.x;
        double dz = targetPos.z - pivot.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);

        float rotMult = Math.max(0.1F, (float) getRotationSpeedMultiplier());
        float currentYaw = this.getYRot();
        float newYaw = currentYaw;
        float remainingYawErr = 0.0F;

        if (horizontal > 1.0E-4D) {
            float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
            float deltaYaw = Mth.wrapDegrees(targetYaw - currentYaw);
            float maxYawStep = BASE_YAW_TURN_SPEED * rotMult;
            float yawStep = Mth.clamp(deltaYaw, -maxYawStep, maxYawStep);
            newYaw = currentYaw + yawStep;
            remainingYawErr = Math.abs(deltaYaw - yawStep);
        }

        float targetPitch = clampPitch(computePitchDegrees(pivot, targetPos));
        float currentPitch = getAimPitch();
        float deltaPitch = targetPitch - currentPitch;
        float maxPitchStep = BASE_PITCH_TURN_SPEED * rotMult;
        float pitchStep = Mth.clamp(deltaPitch, -maxPitchStep, maxPitchStep);
        float newPitch = clampPitch(currentPitch + pitchStep);
        float remainingPitchErr = Math.abs(targetPitch - newPitch);

        this.setYRot(newYaw);
        setAimPitch(newPitch);
        this.setYHeadRot(newYaw);
        this.yBodyRot = newYaw;
        this.yHeadRot = newYaw;

        return Math.max(remainingYawErr, remainingPitchErr);
    }

    private void fireTurretBullet(Vec3 pivot, Vec3 aimPoint, double overflowDamageMultiplier, double burstScale) {
        if (this.level().isClientSide || !this.isAlive() || this.isDeadOrDying()) {
            return;
        }

        float scale = this.getScale();
        boolean firedLeft = nextLeftBarrel;
        double sideSign = firedLeft ? -1.0D : 1.0D;
        nextLeftBarrel = !nextLeftBarrel;
        this.level().broadcastEntityEvent(this, firedLeft ? EVENT_FIRE_LEFT : EVENT_FIRE_RIGHT);

        // 保持左右双轨平行平射：两条弹道均沿炮台中心瞄准轴线方向（aimPoint - pivot）发射，不向内斜向交会
        Vec3 rawDir = aimPoint.subtract(pivot);
        Vec3 direction;
        if (rawDir.lengthSqr() < 1.0E-5D) {
            direction = TurretAimMath.computeTurretBasis(this.getYRot(), getAimPitch()).forward();
        } else {
            direction = clampDirectionPitch(rawDir);
        }

        // 按模型真实像素坐标 + 渲染比例 (0.9/16) + 实体 scale + 实时三维俯仰角精确计算左右炮口世界位置
        Vec3 muzzlePos = TurretAimMath.computeCalibratedMuzzlePosition(
                this.position(), aimPoint, this.getYRot(), getAimPitch(), sideSign, scale);

        float damage = (float) Math.min(Float.MAX_VALUE, getAttributeValue(Attributes.ATTACK_DAMAGE) * overflowDamageMultiplier);
        DroneBullet bullet = new DroneBullet(this.level(), this, damage);
        bullet.setPos(muzzlePos.x, muzzlePos.y, muzzlePos.z);
        bullet.shoot(direction.x, direction.y, direction.z, BULLET_SPEED, BULLET_SPREAD);
        bullet.setSpawnOrigin(pivot);
        bullet.setBurstScale(burstScale);

        // 播放新星漂移原版炮台射击音效（高射速时按 ≥2 tick 节流避免音轨爆音）
        if (this.tickCount - this.lastShootSoundTick >= 2) {
            this.lastShootSoundTick = this.tickCount;
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    ModSounds.TURRET_SHOOT.get(), SoundSource.NEUTRAL,
                    0.55F, 0.94F + this.random.nextFloat() * 0.12F);
        }

        // 生成瞬间先检一次「枢轴→炮口（及近距延伸）」，贴脸/重叠敌人即刻必中
        Vec3 immediateEnd = muzzlePos.distanceToSqr(pivot) < 0.04D
                ? pivot.add(direction.scale(0.65D * Math.max(0.75D, scale)))
                : muzzlePos;
        if (bullet.tryImmediateSpawnHit(pivot, immediateEnd)) {
            return;
        }

        bullet.launch();
    }

    /**
     * 战争机器装填期导弹齐射准备：
     * <ul>
     *   <li>仅在携带 {@link #VARIANT_WAR_MACHINE} 且炮台进入装填停火期时触发；</li>
     *   <li>齐射对数 = 保底 1 对 + 每 4 级光点等级 +1 对，上限 15 对，超出部分等价提升导弹伤害；</li>
     *   <li>导弹对数将在整个装填等待窗口内均匀打出，攻速越高装填越快、导弹轮转越频繁。</li>
     * </ul>
     */
    private void prepareWarMachineReloadVolley() {
        UUID ownerUuid = this.getOwnerUUID();
        if (ownerUuid == null) {
            return;
        }

        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        int modLevel = Math.max(0, ModLevelManager.getModLevel(ownerUuid));
        int basePairs = TurretVariantManager.getMissileBasePairs(server, ownerUuid);
        int levelsPerPair = TurretVariantManager.getMissileLevelsPerPair(server, ownerUuid);
        int maxPairs = TurretVariantManager.getMissileMaxPairs(server, ownerUuid);

        TurretAimMath.MissileVolleyComputation volley = TurretAimMath.computeWarMachineMissileVolley(
                modLevel, basePairs, levelsPerPair, maxPairs);
        if (volley.actualPairs() <= 0) {
            return;
        }

        double damageRatio = TurretVariantManager.getMissileDamageRatio(server, ownerUuid);
        double blastRadius = TurretVariantManager.getMissileBlastRadius(server, ownerUuid);

        // 基础单枚导弹伤害 = 炮台当前攻击伤害 × damageRatio（默认 1.0，即基础 0.35 = 新星漂移 35/100）× 超上限转化倍率
        this.volleyMissileDamage = (float) (this.getAttributeValue(Attributes.ATTACK_DAMAGE)
                * damageRatio * volley.overflowDamageMultiplier());
        this.volleyMissileBlastRadius = blastRadius;
        this.volleyScale = ConstructDamageTiming.burstMultiplier(burstPeriod);
        this.volleyTotalPairs = volley.actualPairs();
        this.volleyFiredPairs = 0;

        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                ModSounds.TURRET_MISSILE_VOLLEY.get(), SoundSource.NEUTRAL,
                0.65F, 0.95F + this.random.nextFloat() * 0.10F);
    }

    /**
     * 在装填等待期的每一刻推进战争机器导弹齐射。
     */
    private void tickWarMachineReloadMissiles(Vec3 pivot, @Nullable LivingEntity target) {
        if (!hasWarMachine() || !this.isAlive() || this.isDeadOrDying()) {
            this.volleyTotalPairs = 0;
            this.volleyFiredPairs = 0;
            return;
        }
        if (this.volleyFiredPairs >= this.volleyTotalPairs) {
            return;
        }
        int elapsed = Math.max(0, this.reloadTotalTicks - this.reloadTicksRemaining);
        int pairsThisTick = TurretAimMath.computeMissilePairsToFireThisTick(
                this.volleyTotalPairs, this.reloadTotalTicks, elapsed, this.volleyFiredPairs);
        for (int i = 0; i < pairsThisTick && this.volleyFiredPairs < this.volleyTotalPairs; i++) {
            fireMissilePair(pivot, target, this.volleyFiredPairs, Math.max(1, this.volleyTotalPairs));
            this.volleyFiredPairs++;
        }
    }

    private void fireMissilePair(Vec3 pivot, @Nullable LivingEntity target, int pairIndex, int totalPairs) {
        if (this.level().isClientSide || !this.isAlive() || this.isDeadOrDying()) {
            return;
        }
        float scale = this.getScale();
        float yawDeg = this.getYRot();
        float pitchDeg = getAimPitch();
        TurretAimMath.TurretBasis basis = TurretAimMath.computeTurretBasis(yawDeg, pitchDeg);

        // 沿双前掠导弹翼以新星漂移式大外展角慢速弹出，并结合实时俯仰三维正交基微抬扇形仰角
        double spreadRatio = totalPairs > 1 ? ((double) pairIndex / (double) (totalPairs - 1)) : 0.35D;
        double lateralWeight = 0.78D + spreadRatio * 0.55D;
        double upwardWeight = 0.22D + (pairIndex % 3) * 0.14D;

        if (pairIndex > 0 && this.tickCount - this.lastMissileSoundTick >= 2) {
            this.lastMissileSoundTick = this.tickCount;
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    ModSounds.TURRET_MISSILE_LAUNCH.get(), SoundSource.NEUTRAL,
                    0.42F, 0.92F + this.random.nextFloat() * 0.16F);
        }

        for (int side = -1; side <= 1; side += 2) {
            Vec3 spawnPos = TurretAimMath.computeWarMachineMissileSpawnPosition(
                    this.position(), yawDeg, pitchDeg, pairIndex, side, scale);

            Vec3 launchDir = basis.forward().scale(0.55D)
                    .add(basis.right().scale(side * lateralWeight))
                    .add(basis.up().scale(upwardWeight))
                    .normalize();

            TurretMissileEntity missile = new TurretMissileEntity(
                    this.level(), this, target, this.volleyMissileDamage, this.volleyMissileBlastRadius);
            missile.setVolleyScale(volleyScale);
            missile.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
            missile.initLaunchDirection(launchDir);
            missile.shareLaunchTrail(this, target, side);
            this.level().addFreshEntity(missile);
        }
    }

    // ===== 基类模板实现 =====

    @Override
    public String getConstructTypeId() {
        return TurretConstructTypes.TURRET;
    }

    @Override
    protected ConstructData createConstructDataForRegistration(ServerPlayer ownerPlayer) {
        TurretConstructData data = new TurretConstructData(
                TurretConstructTypes.TURRET,
                this.getUUID(),
                this.getBaseMaxHealth());
        data.setInstanceKey(this.getInstanceKey());
        data.setVariantFlags(this.getVariantFlags());
        return data;
    }

    @Override
    public void onConstructAttributesRefreshed() {
        this.instanceParamsCached = false;
    }

    @Override
    protected void addTypeSpecificSaveData(CompoundTag tag) {
        if (this.instanceKey != null) {
            tag.putString("instanceKey", this.instanceKey);
        }
        tag.putInt("variantFlags", this.getVariantFlags());
        tag.putInt("shotsFiredInBurst", this.shotsFiredInBurst);
        tag.putInt("reloadTicksRemaining", this.reloadTicksRemaining);
        tag.putInt("reloadTotalTicks", this.reloadTotalTicks);
        if (reloadTicksRemaining > 0 && volleyFiredPairs < volleyTotalPairs) {
            tag.putInt("volleyPairs", volleyTotalPairs);
            tag.putInt("volleyFired", volleyFiredPairs);
            tag.putFloat("volleyDamage", volleyMissileDamage);
            tag.putDouble("volleyRadius", volleyMissileBlastRadius);
            tag.putDouble("volleyScale", volleyScale);
        }
        if (this.baseYawInitialized) {
            tag.putFloat("baseYaw", this.getBaseYaw());
        }
        if (this.isPortable()) {
            tag.putBoolean("portable", true);
            tag.putDouble("redstoneEnergy", this.redstoneEnergy);
            if (isEternal()) tag.putBoolean("eternal", true);
            if (isWrecked()) tag.putInt("eternalRepairTicks", eternalRepairTicks);
        }
    }

    private void restoreVolley(CompoundTag tag) {
        lastReloadTick = -1;
        burstPeriod = volleyTotalPairs = volleyFiredPairs = 0;
        // 老存档无法判断已发多少对，不从头补发。异常数据也不能触发无界的发射循环。
        if (reloadTicksRemaining <= 0 || !hasWarMachine() || !tag.contains("volleyFired")
                || !tag.contains("volleyDamage") || getOwnerUUID() == null) return;
        int pairs = tag.getInt("volleyPairs");
        int fired = tag.getInt("volleyFired");
        float damage = tag.getFloat("volleyDamage");
        double radius = tag.getDouble("volleyRadius");
        double scale = tag.getDouble("volleyScale");
        if (fired < 0 || fired >= pairs || !Float.isFinite(damage) || damage < 0
                || !Double.isFinite(radius) || radius < 0.5 || !Double.isFinite(scale) || scale <= 0 || scale > 4
                || pairs > TurretVariantManager.getMissileMaxPairs(ServerLifecycleHooks.getCurrentServer(), getOwnerUUID())) return;
        volleyTotalPairs = pairs;
        volleyFiredPairs = fired;
        volleyMissileDamage = damage;
        volleyMissileBlastRadius = radius;
        volleyScale = scale;
    }

    @Override
    protected void readTypeSpecificSaveData(CompoundTag tag) {
        if (tag.contains("instanceKey")) {
            setInstanceKey(tag.getString("instanceKey"));
        }
        if (tag.contains("variantFlags")) {
            setVariantFlags(tag.getInt("variantFlags"));
        }
        if (tag.contains("shotsFiredInBurst")) {
            this.shotsFiredInBurst = Math.max(0, tag.getInt("shotsFiredInBurst"));
        }
        if (tag.contains("reloadTicksRemaining")) {
            this.reloadTicksRemaining = Math.max(0, tag.getInt("reloadTicksRemaining"));
        }
        if (tag.contains("reloadTotalTicks")) {
            this.reloadTotalTicks = Math.max(this.reloadTicksRemaining, tag.getInt("reloadTotalTicks"));
        }
        restoreVolley(tag);
        if (tag.contains("baseYaw")) {
            setBaseYaw(tag.getFloat("baseYaw"));
        }
        boolean portable = tag.getBoolean("portable");
        setPortable(portable);
        setEternal(tag.getBoolean("eternal"));
        if (isEternal() && tag.contains("eternalRepairTicks")) {
            enterWreckedState(tag.getInt("eternalRepairTicks"));
        }
        setRedstoneEnergy(tag.getDouble("redstoneEnergy"));
        this.noPhysics = false;
        this.setNoGravity(false);
        var gravity = this.getAttribute(Attributes.GRAVITY);
        if (gravity != null && gravity.getBaseValue() == 0.008D) {
            gravity.setBaseValue(TURRET_GRAVITY);
        }
    }

    @Override
    protected void populateTypeSpecificData(ConstructData data) {
        data.setInstanceKey(this.getInstanceKey());
        if (data instanceof TurretConstructData turretData) {
            turretData.setVariantFlags(this.getVariantFlags());
        }
    }

    // ===== 实体碰撞规则：便携炮台免受推移，普通炮台受到一半推挤 =====

    @Override
    public boolean isPushable() {
        return !this.isPortable() && this.isAlive();
    }

    @Override
    public void push(Entity entity) {
        if (this.isPortable()) {
            return;
        }
        if (!entity.getUUID().equals(this.getOwnerUUID())) {
            super.push(entity);
            return;
        }
        // 原版碰撞会将冲量施加给双方。归属者的碰撞只对炮台施加冲量。
        if (!this.isPushable() || this.isVehicle() || this.noPhysics || entity.noPhysics
                || this.isPassengerOfSameVehicle(entity)) {
            return;
        }
        double dx = this.getX() - entity.getX();
        double dz = this.getZ() - entity.getZ();
        double maxOffset = Mth.absMax(dx, dz);
        if (maxOffset >= 0.01F) {
            double root = Math.sqrt(maxOffset);
            double scale = 0.05F * Math.min(1.0D, 1.0D / root) / root;
            this.push(dx * scale, 0.0D, dz * scale);
        }
    }

    @Override
    protected void doPush(Entity entity) {
        if (entity.getUUID().equals(this.getOwnerUUID())) {
            this.push(entity);
        } else {
            super.doPush(entity);
        }
    }

    @Override
    public void push(double x, double y, double z) {
        if (this.isPortable()) {
            return;
        }
        super.push(x * COLLISION_PUSH_MULTIPLIER, y, z * COLLISION_PUSH_MULTIPLIER);
    }

    /** 仅在原版运动或推挤查询期间复用附近实体。索敌、拦截等调用仍可查询弹射物。 */
    public boolean isCheckingContacts() {
        return checkingContacts;
    }

    @Override
    protected void pushEntities() {
        if (!this.isPortable()) {
            checkingContacts = true;
            try {
                super.pushEntities();
            } finally {
                checkingContacts = false;
            }
        } else if (this.isAlive()) {
            UUID ownerId = this.getOwnerUUID();
            var pushable = EntitySelector.pushableBy(this);
            this.level().getEntitiesOfClass(LivingEntity.class, this.getBoundingBox(),
                            entity -> !entity.getUUID().equals(ownerId) && pushable.test(entity))
                    .forEach(this::doPush);
        }
    }

    @Override
    public void knockback(double strength, double x, double z) {
        if (this.isPortable()) {
            return;
        }
        super.knockback(strength, x, z);
    }

    @Override
    public void move(MoverType type, Vec3 pos) {
        if (this.isPortable()) {
            return;
        }
        checkingContacts = true;
        try {
            super.move(type, pos);
        } finally {
            checkingContacts = false;
        }
    }

    @Override
    public boolean isPushedByFluid() {
        return !this.isPortable() && super.isPushedByFluid();
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return this.isPortable() ? PushReaction.IGNORE : super.getPistonPushReaction();
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return !this.isPortable() && super.removeWhenFarAway(distanceToClosestPlayer);
    }

    @Override
    public boolean usesHeavyDeathGravity() {
        return true;
    }

    @Override
    protected float getConstructDeathSoundPitch() {
        return 0.80F;
    }

    @Override
    protected float getConstructDeathSoundVolume() {
        return 0.92F;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, TurretInstanceParams.DEFAULT_BASE_HEALTH)
                .add(Attributes.FOLLOW_RANGE, TurretInstanceParams.DEFAULT_ATTACK_RANGE)
                .add(Attributes.ATTACK_DAMAGE, TurretInstanceParams.DEFAULT_BASE_DAMAGE)
                .add(Attributes.GRAVITY, TURRET_GRAVITY)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }
}
