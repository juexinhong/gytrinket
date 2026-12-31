package com.gytrinket.gytrinket.core.entity.construct;

import com.gytrinket.shared.combat.ConstructFireRate;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModDamageSources;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.SelfDestructBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.PursuitBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.TargetMemory;
import com.gytrinket.gytrinket.core.sound.ModSounds;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 构造体实体抽象基类
 * <p>
 * 提取无人机构造体、僚机构造体、蜂群构造体的公共逻辑：
 * <ul>
 *   <li>归属者 UUID 管理（字段 + 同步数据 + getOwner）</li>
 *   <li>攻击冷却计数</li>
 *   <li>基础属性字段（maxHealth / attackDamage / attackSpeedMultiplier）</li>
 *   <li>朝向插值控制（facePositionWithInterpolation 等）</li>
 *   <li>友方构造体判定（isOwnConstruct）</li>
 *   <li>归属者攻击穿透（hurt）</li>
 *   <li>死亡清理（die + removeFromConstructManager 模板方法）</li>
 *   <li>管理器注册检查（checkManagerRegistration 模板方法）</li>
 *   <li>NBT 公共字段序列化（owner + health_ratio + 钩子）</li>
 *   <li>属性刷新（refreshConstructAttributes 模板方法）</li>
 *   <li>GeckoLib 动画缓存</li>
 * </ul>
 * <p>
 * 子类需实现：
 * <ul>
 *   <li>{@link #getConstructTypeId()} - 返回构造体类型 ID</li>
 *   <li>{@link #createConstructDataForRegistration(ServerPlayer)} - 创建注册用的构造体数据</li>
 * </ul>
 */
public abstract class AbstractConstructEntity extends PathfinderMob implements IConstructEntity, net.minecraft.world.entity.OwnableEntity {

    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER_UUID =
            SynchedEntityData.defineId(AbstractConstructEntity.class, EntityDataSerializers.OPTIONAL_UUID);

    /** 大小倍率（来自 construct_size 等属性，同步给客户端用于渲染缩放；碰撞箱经 getScale 缩放） */
    private static final EntityDataAccessor<Float> DATA_SIZE_MULTIPLIER =
            SynchedEntityData.defineId(AbstractConstructEntity.class, EntityDataSerializers.FLOAT);

    /**
     * 是否播放加入世界的机械拉伸变形入场动画：
     * 默认 {@code true}（首帧即处于收拢拉伸起点，无闪现跳变）；
     * 服务端在入场窗口结束后置为 {@code false} 并持久化，防止已部署构造体重新进入视距或读档时误播入场动画。
     */
    private static final EntityDataAccessor<Boolean> DATA_PLAY_SPAWN_ANIM =
            SynchedEntityData.defineId(AbstractConstructEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Long> DATA_IDLE_FADE =
            SynchedEntityData.defineId(AbstractConstructEntity.class, EntityDataSerializers.LONG);
    private final IdleFade idleFade = new IdleFade();

    private static final int SPAWN_ANIM_SYNC_WINDOW_TICKS =
            (int) ConstructAnimationMath.SPAWN_ANIM_DURATION_TICKS + 12;

    /** 客户端入场动画已播放刻数 */
    private int clientSpawnAnimTicks = 0;
    /** 客户端入场动画激活标记 */
    private boolean clientSpawnAnimActive = true;
    /** 服务端标记入场动画已完成（用于存档持久化） */
    private boolean spawnAnimDone = false;

    /** 归属者玩家 UUID */
    @Nullable
    protected UUID ownerUUID;

    /** 攻击冷却（tick） */
    protected int attackCooldown = 0;

    /** 基础最大生命值（不含属性修饰器） */
    protected double baseMaxHealth;

    /** 基础攻击伤害（不含属性修饰器） */
    protected double baseAttackDamage;

    /** 攻速倍率（来自 construct_attack_speed 属性），默认 1.0 */
    protected double attackSpeedMultiplier = 1.0;

    /** 武器攻速倍率（仅影响武器攻击，不影响爆破弹攻速），默认 1.0 */
    protected double weaponAttackSpeedMultiplier = 1.0;

    /** 移动速度倍率（来自 construct_move_speed 属性），默认 1.0 */
    protected double moveSpeedMultiplier = 1.0;

    /** 环绕/阵列转速倍率（来自 construct_orbit_speed 属性），默认 1.0 */
    protected double orbitSpeedMultiplier = 1.0;

    /** 自转/朝向旋转速度倍率（来自 construct_rotation_speed 属性），默认 1.0 */
    protected double rotationSpeedMultiplier = 1.0;

    /** 低血量攻速独立乘区倍率（炉心融解模块），默认 1.0 */
    protected double lowHpAttackSpeedMultiplier = 1.0;

    // ===== 索敌通用参数与状态 =====
    /** 玩家最大索敌距离限制：不可选择玩家此范围外的敌人 */
    protected static final float PLAYER_MAX_TARGET_RANGE = 35.0f;
    /** 目标记忆持续时间（tick），3秒=60tick */
    protected static final long TARGET_MEMORY_DURATION = 60L;
    /** 每个实体只追踪自己的一个目标。 */
    @Nullable private TargetMemory targetMemory;

    protected AbstractConstructEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.noPhysics = true;
        this.blocksBuilding = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_OWNER_UUID, Optional.empty());
        builder.define(DATA_SIZE_MULTIPLIER, 1.0F);
        builder.define(DATA_PLAY_SPAWN_ANIM, true);
        builder.define(DATA_IDLE_FADE, 0L);
    }

    protected void tickIdleFade(boolean idle) {
        if (!level().isClientSide) {
            long transition = idleFade.tick(idle, level().getGameTime());
            if (entityData.get(DATA_IDLE_FADE) != transition) {
                entityData.set(DATA_IDLE_FADE, transition);
            }
        }
    }

    public float getIdleOpacity(float partialTick) {
        return IdleFade.opacity(entityData.get(DATA_IDLE_FADE), level().getGameTime(), partialTick);
    }

    // ===== 归属者管理 =====

    @Nullable
    @Override
    public UUID getOwnerUUID() {
        // 优先从SynchedEntityData读取（客户端也能获取同步后的值）
        Optional<UUID> synced = entityData.get(DATA_OWNER_UUID);
        if (synced.isPresent()) return synced.get();
        return this.ownerUUID;
    }

    public void setOwnerUUID(@Nullable UUID uuid) {
        this.ownerUUID = uuid;
        this.entityData.set(DATA_OWNER_UUID, Optional.ofNullable(uuid));
    }

    @Override
    @Nullable
    public LivingEntity getOwner() {
        UUID uuid = this.getOwnerUUID();
        if (uuid == null) return null;
        // 仅按 UUID 查 Player，构造体归属者必为玩家
        Player player = this.level().getPlayerByUUID(uuid);
        return player != null ? (LivingEntity) player : null;
    }

    @Nullable
    protected LivingEntity followTarget() {
        return targetMemory == null ? null : targetMemory.target;
    }

    /** 玩家侧兜底与实体自身使用同一套距离限制，只有正在追击有效标记时延长。 */
    public final boolean shouldRecall(LivingEntity owner) {
        double distance = distanceToSqr(owner);
        if (!PursuitBehavior.shouldForceRecall(distance)) return false;
        LivingEntity target = followTarget();
        boolean marked = target != null && HostileTargetManager.withinMarkedFollowRange(owner, target)
                && HostileTargetManager.isMarkedBy(owner.getUUID(), target);
        return PursuitBehavior.shouldForceRecall(distance, marked);
    }

    protected void clearTargetMemory(LivingEntity owner) {
        targetMemory = null;
        ConstructGroupCache.getInstance().invalidateTargetCache(owner.getUUID());
    }

    /** 管理器在随行实体无法自行更新时调用。固定部署的构造体留在原位。 */
    protected void recallToOwner(LivingEntity owner) {}

    // ===== 攻击冷却 =====

    /** 普通武器每刻一次，双管炮台和拦截机独立武器按各自的实际发射上限结算。 */
    public final ConstructFireRate attackRate(double intervalSeconds, double modeSpeed, double capPerTick) {
        return ConstructFireRate.compute(intervalSeconds, getAttackSpeedMultiplier() * modeSpeed, capPerTick);
    }

    /** 一次取样同时确定本轮冷却和伤害，避免命中、换装或低血量变化后再次计算。 */
    protected final ConstructFireRate beginAttack(double intervalSeconds, double modeSpeed) {
        ConstructFireRate rate = attackRate(intervalSeconds, modeSpeed, 1.0D);
        attackCooldown = rate.cooldownTicks();
        return rate;
    }

    public int getAttackCooldown() {
        return this.attackCooldown;
    }

    public void setAttackCooldown(int cooldown) {
        this.attackCooldown = cooldown;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (this.attackCooldown > 0) {
            this.attackCooldown--;
        }
        tickSpawnAnimationState();
    }

    // ===== 入场变形与死亡碎裂动画状态 =====

    private void tickSpawnAnimationState() {
        if (!this.level().isClientSide) {
            if (!this.spawnAnimDone && (this.tickCount > SPAWN_ANIM_SYNC_WINDOW_TICKS || this.isDeadOrDying())) {
                this.spawnAnimDone = true;
                this.entityData.set(DATA_PLAY_SPAWN_ANIM, false);
            }
            return;
        }

        if (this.isDeadOrDying() || this.deathTime > 0 || !this.entityData.get(DATA_PLAY_SPAWN_ANIM)) {
            this.clientSpawnAnimActive = false;
            return;
        }

        if (!this.clientSpawnAnimActive) {
            return;
        }

        this.clientSpawnAnimTicks++;
        if (this.clientSpawnAnimTicks >= (int) ConstructAnimationMath.SPAWN_ANIM_DURATION_TICKS) {
            this.clientSpawnAnimActive = false;
        }
    }

    /** 客户端当前是否正处于入场机械拉伸变形动画阶段 */
    public boolean isSpawnAnimating() {
        return this.level().isClientSide
                && this.clientSpawnAnimActive
                && this.deathTime <= 0
                && !this.isDeadOrDying()
                && this.entityData.get(DATA_PLAY_SPAWN_ANIM)
                && this.clientSpawnAnimTicks < (int) ConstructAnimationMath.SPAWN_ANIM_DURATION_TICKS;
    }

    /** 获取归一化入场机械变形进度 {@code [0, 1]} */
    public float getSpawnAnimProgress(float partialTick) {
        if (!isSpawnAnimating()) {
            return 1.0F;
        }
        return ConstructAnimationMath.computeSpawnProgress(this.clientSpawnAnimTicks + partialTick);
    }

    /** 当前是否正处于死亡碎裂消散动画阶段 */
    public boolean isDeathAnimating() {
        return this.deathTime > 0;
    }

    /** 获取归一化死亡碎裂进度 {@code [0, 1]} */
    public float getDeathAnimProgress(float partialTick) {
        return ConstructAnimationMath.computeDeathProgress(this.deathTime, partialTick);
    }

    /** 确定性碎裂随机种子（同一实体整个死亡动画期间碎块方向与翻滚保持一致） */
    public long getConstructAnimSeed() {
        UUID uuid = this.getUUID();
        return uuid.getLeastSignificantBits() ^ uuid.getMostSignificantBits() ^ (this.getId() * 0x9E3779B97F4A7C15L);
    }

    /** 死亡碎裂是否采用较重的地面重力（炮台等地面构造体返回 {@code true}，悬浮构造体返回 {@code false}） */
    public boolean usesHeavyDeathGravity() {
        return false;
    }

    /** 死亡音效基础音调（不同构造体按体型错开，避免集群死亡音色单一） */
    protected float getConstructDeathSoundPitch() {
        return 1.0F;
    }

    /** 死亡音效音量 */
    protected float getConstructDeathSoundVolume() {
        return 0.78F;
    }

    private void spawnDeathShatterParticles(int currentDeathTick) {
        float s = Math.max(0.45F, this.getScale());
        double cx = this.getX();
        double cy = this.getY() + this.getBbHeight() * 0.5D;
        double cz = this.getZ();

        if (currentDeathTick == 1) {
            int sparkCount = Math.min(14, Math.max(6, Math.round(9.0F * s)));
            for (int i = 0; i < sparkCount; i++) {
                double vx = (this.random.nextDouble() - 0.5D) * 0.32D * s;
                double vy = (this.random.nextDouble() - 0.30D) * 0.28D * s;
                double vz = (this.random.nextDouble() - 0.5D) * 0.32D * s;
                this.level().addParticle(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, vx, vy, vz);
            }
            for (int i = 0; i < 4; i++) {
                double vx = (this.random.nextDouble() - 0.5D) * 0.14D * s;
                double vy = (this.random.nextDouble() - 0.35D) * 0.12D * s;
                double vz = (this.random.nextDouble() - 0.5D) * 0.14D * s;
                this.level().addParticle(ParticleTypes.SMOKE, cx, cy, cz, vx, vy, vz);
            }
        } else if (currentDeathTick >= 4 && currentDeathTick <= 16 && (currentDeathTick % 3 == 0)) {
            double spread = 0.45D * s * (currentDeathTick / 16.0D);
            double px = cx + (this.random.nextDouble() - 0.5D) * spread * 2.0D;
            double py = cy + (this.random.nextDouble() - 0.5D) * spread * 1.4D;
            double pz = cz + (this.random.nextDouble() - 0.5D) * spread * 2.0D;
            this.level().addParticle(
                    currentDeathTick <= 10 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SMOKE,
                    px, py, pz,
                    (this.random.nextDouble() - 0.5D) * 0.04D,
                    0.015D,
                    (this.random.nextDouble() - 0.5D) * 0.04D
            );
        }
    }

    // 仅隐藏原版火焰贴图，保留燃烧状态和伤害。
    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    // ===== 碰撞规则 =====

    /**
     * 构造体不阻挡玩家射线追踪，使玩家可以穿过构造体交互方块/攻击实体。
     * 弹射物仍可命中构造体（canBeHitByProjectile=true），玩家弹射物穿透由 ConstructPenetrationHandler 处理。
     */
    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean canBeHitByProjectile() {
        return true;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    // ===== 基础属性 =====

    @Override
    public double getBaseMaxHealth() {
        return baseMaxHealth;
    }

    public void setBaseMaxHealth(double baseMaxHealth) {
        this.baseMaxHealth = baseMaxHealth;
    }

    @Override
    public double getBaseAttackDamage() {
        return baseAttackDamage;
    }

    public void setBaseAttackDamage(double baseAttackDamage) {
        this.baseAttackDamage = baseAttackDamage;
    }

    @Override
    public double getAttackSpeedMultiplier() {
        return attackSpeedMultiplier * lowHpAttackSpeedMultiplier;
    }

    @Override
    public void setAttackSpeedMultiplier(double multiplier) {
        this.attackSpeedMultiplier = multiplier;
    }

    @Override
    public double getWeaponAttackSpeedMultiplier() {
        return weaponAttackSpeedMultiplier;
    }

    @Override
    public void setWeaponAttackSpeedMultiplier(double multiplier) {
        this.weaponAttackSpeedMultiplier = multiplier;
    }

    @Override
    public double getMoveSpeedMultiplier() {
        return moveSpeedMultiplier;
    }

    @Override
    public void setMoveSpeedMultiplier(double multiplier) {
        this.moveSpeedMultiplier = multiplier;
    }

    @Override
    public double getOrbitSpeedMultiplier() {
        return orbitSpeedMultiplier;
    }

    @Override
    public void setOrbitSpeedMultiplier(double multiplier) {
        this.orbitSpeedMultiplier = multiplier;
    }

    @Override
    public double getRotationSpeedMultiplier() {
        return rotationSpeedMultiplier;
    }

    @Override
    public void setRotationSpeedMultiplier(double multiplier) {
        this.rotationSpeedMultiplier = multiplier;
    }

    /** 设置低血量攻速独立乘区倍率（炉心融解模块） */
    @Override
    public void setLowHpAttackSpeedMultiplier(double multiplier) {
        this.lowHpAttackSpeedMultiplier = multiplier;
    }

    /** 获取低血量攻速独立乘区倍率（炉心融解模块） */
    @Override
    public double getLowHpAttackSpeedMultiplier() {
        return lowHpAttackSpeedMultiplier;
    }

    // ===== 大小倍率 =====

    @Override
    public double getSizeMultiplier() {
        return this.entityData.get(DATA_SIZE_MULTIPLIER);
    }

    @Override
    public void setSizeMultiplier(double multiplier) {
        // 钳制到安全范围，避免极端数值破坏碰撞箱/渲染
        float clamped = (float) Math.min(32.0, Math.max(0.05, multiplier));
        if (this.entityData.get(DATA_SIZE_MULTIPLIER) == clamped) {
            return;
        }
        this.entityData.set(DATA_SIZE_MULTIPLIER, clamped);
        // 服务端立即刷新碰撞箱
        if (!this.level().isClientSide) {
            this.refreshDimensions();
        }
    }

    /**
     * 大小属性缩放：原版 getDimensions 链路（getDefaultDimensions(...).scale(getScale())）
     * 自动应用此倍率，从而同步缩放碰撞箱、眼睛高度等。
     * 1.21.1 客户端 LivingEntityRenderer 亦自动应用 getScale 缩放模型；
     * GeckoLib 渲染器（无人机/蜂群）另行读取同步倍率缩放。
     */
    @Override
    public float getScale() {
        return (float) this.getSizeMultiplier();
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_SIZE_MULTIPLIER.equals(key)) {
            // 客户端同步到新大小倍率后刷新碰撞箱
            this.refreshDimensions();
        } else if (DATA_PLAY_SPAWN_ANIM.equals(key) && !this.entityData.get(DATA_PLAY_SPAWN_ANIM)) {
            this.clientSpawnAnimActive = false;
        }
    }

    // ===== 朝向控制 =====

    /**
     * 使用插值朝向指定位置（偏航角和俯仰角每刻最多转动 rotationSpeed 度）
     */
    public void facePositionWithInterpolation(Vec3 targetPos, float rotationSpeed) {
        facePositionWithInterpolation(targetPos, rotationSpeed, rotationSpeed);
    }

    /**
     * 使用插值朝向指定位置（可分别限制偏航角与俯仰角每刻最大转动角度）
     */
    public void facePositionWithInterpolation(Vec3 targetPos, float yawSpeed, float pitchSpeed) {
        Vec3 pos = this.position();

        double dx = targetPos.x - pos.x;
        double dy = targetPos.y - pos.y;
        double dz = targetPos.z - pos.z;

        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        float rotMult = (float) getRotationSpeedMultiplier();

        float currentYaw = this.getYRot();
        float newYaw = currentYaw;
        if (horizontalDistance > 1.0E-4) {
            float targetYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
            float deltaYaw = targetYaw - currentYaw;
            while (deltaYaw > 180.0f) deltaYaw -= 360.0f;
            while (deltaYaw < -180.0f) deltaYaw += 360.0f;

            float effectiveYawSpeed = yawSpeed * rotMult;
            float yawStep = Math.min(Math.abs(deltaYaw), effectiveYawSpeed);
            if (deltaYaw < 0) yawStep = -yawStep;
            newYaw = currentYaw + yawStep;
        }

        // 水平距离极近时限制俯仰分母下界，避免微小水平位移引起俯仰角剧烈抖动
        double stableHoriz = Math.max(horizontalDistance, 0.35);
        float targetPitch = Mth.clamp(-(float) (Math.atan2(dy, stableHoriz) * (180.0 / Math.PI)), -75.0f, 75.0f);
        float currentPitch = this.getXRot();
        float deltaPitch = targetPitch - currentPitch;
        float effectivePitchSpeed = pitchSpeed * rotMult;
        float pitchStep = Math.min(Math.abs(deltaPitch), effectivePitchSpeed);
        if (deltaPitch < 0) pitchStep = -pitchStep;
        float newPitch = currentPitch + pitchStep;

        this.setYRot(newYaw);
        this.setXRot(newPitch);
        this.setYHeadRot(newYaw);
        this.yBodyRot = newYaw;
        this.yHeadRot = newYaw;
    }

    /**
     * 使用固定插值朝向目标实体（偏航角每刻最多转动20度）
     */
    public void faceTargetWithInterpolation(LivingEntity target) {
        facePositionWithInterpolation(target.position().add(0, target.getEyeHeight() * 0.5, 0), 20.0f);
    }

    /**
     * 朝向玩家的朝向方向（用于追击阵列无目标时）
     */
    public void faceOwnerDirection(LivingEntity owner) {
        float ownerYaw = owner.getYRot();
        float currentYaw = this.getYRot();

        float deltaYaw = ownerYaw - currentYaw;
        while (deltaYaw > 180.0f) deltaYaw -= 360.0f;
        while (deltaYaw < -180.0f) deltaYaw += 360.0f;

        float rotationSpeed = 15.0f;
        float yawStep = Math.min(Math.abs(deltaYaw), rotationSpeed);
        if (deltaYaw < 0) yawStep = -yawStep;
        float newYaw = currentYaw + yawStep;

        this.setYRot(newYaw);
        this.setXRot(0);
        this.setYHeadRot(newYaw);
        this.yBodyRot = newYaw;
        this.yHeadRot = newYaw;
    }

    // ===== 友方构造体判定 =====

    /**
     * 判断实体是否为归属玩家的构造体（基于 IConstructEntity 接口统一判断，避免友伤）
     */
    protected boolean isOwnConstruct(LivingEntity entity, UUID ownerUUID) {
        if (entity instanceof IConstructEntity constructEntity) {
            UUID entOwner = constructEntity.getOwnerUUID();
            return entOwner != null && entOwner.equals(ownerUUID);
        }
        return false;
    }

    // ===== 索敌模板方法 =====

    /** 共享候选列表后仍按本机的 AABB 和距离选敌。等距时保持世界查询顺序。 */
    @Nullable
    protected LivingEntity findTarget(LivingEntity owner, float searchRange, List<LivingEntity> candidates,
                                      Predicate<LivingEntity> isValidTarget) {
        Vec3 pos = position();
        AABB box = new AABB(pos, pos).inflate(searchRange);
        long tick = level().getGameTime();
        double best = Double.POSITIVE_INFINITY;
        LivingEntity nearest = null;
        for (LivingEntity candidate : candidates) {
            double distance = pos.distanceToSqr(candidate.position());
            if (distance >= best || candidate.level() != level()) continue;
            if (!box.intersects(candidate.getBoundingBox()) && !HostileTargetManager.isMarkedBy(owner.getUUID(), candidate)) continue;
            if (!isValidTarget.test(candidate)) continue;
            nearest = candidate;
            best = distance;
        }
        if (nearest != null) {
            if (targetMemory == null) targetMemory = new TargetMemory(nearest, tick + TARGET_MEMORY_DURATION);
            else {
                targetMemory.target = nearest;
                targetMemory.endTick = tick + TARGET_MEMORY_DURATION;
            }
            return nearest;
        }
        if (targetMemory != null && tick < targetMemory.endTick
                && targetMemory.target.level() == level() && isValidTarget.test(targetMemory.target)) {
            return targetMemory.target;
        }
        targetMemory = null;
        return null;
    }

    /** 机械体在水中不进入扣氧、同步气量和生成溺水气泡的循环。其他流体遵从各自规则。 */
    @Override
    public boolean canDrownInFluidType(FluidType type) {
        return type != NeoForgeMod.WATER_TYPE.value() && super.canDrownInFluidType(type);
    }

    // ===== 伤害和死亡 =====

    /**
     * 近战攻击：使用守卫阵列仇恨集中机制决定伤害归属，并施加击退。
     */
    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        return doHurtTarget(target, 1.0D);
    }

    /** 倍率仅作用于这次近战，不改写实体属性或同时飞行的弹药。 */
    public final boolean doHurtTarget(net.minecraft.world.entity.Entity target, double damageMultiplier) {
        if (target instanceof LivingEntity livingTarget) {
            float damage = (float) Math.min(Float.MAX_VALUE, getAttributeValue(Attributes.ATTACK_DAMAGE) * damageMultiplier);
            net.minecraft.world.damagesource.DamageSource damageSource =
                    ModDamageSources.mobAttackWithGuardAggro(this, livingTarget);
            boolean hit = livingTarget.hurt(damageSource, damage);
            if (hit) {
                livingTarget.setLastHurtByMob(this);
                // 击退
                livingTarget.knockback(0.4F,
                        net.minecraft.util.Mth.sin(this.getYRot() * ((float) Math.PI / 180F)),
                        -net.minecraft.util.Mth.cos(this.getYRot() * ((float) Math.PI / 180F)));
            }
            return hit;
        }
        return super.doHurtTarget(target);
    }

    /**
     * 归属者攻击穿透自身构造体（不阻挡），其他伤害正常结算。
     * 免疫窒息、挤压与溺水伤害，60%爆炸伤害减免。
     * 子类可重写以添加额外逻辑（如无人机的特殊行为触发），但应调用 super.hurt。
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        // 免疫窒息伤害（卡在方块里）
        if ("inWall".equals(source.getMsgId())) {
            return false;
        }
        // 免疫挤压伤害（实体过多导致的伤害）
        if ("cramming".equals(source.getMsgId())) {
            return false;
        }
        // 免疫溺水伤害
        if ("drown".equals(source.getMsgId())) {
            return false;
        }
        // 60%爆炸伤害减免
        if (source.typeHolder().is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) {
            amount *= 0.4F;
        }
        Entity attacker = source.getEntity();
        if (attacker instanceof Player playerAttacker) {
            if (this.getOwnerUUID() != null && this.getOwnerUUID().equals(playerAttacker.getUUID())) {
                return false;
            }
        }
        return super.hurt(source, amount);
    }

    /**
     * 死亡时清理构造体管理器注册并播放构造体碎裂死亡音效。
     * 音效仅在 {@code super.die(source)} 实际确认死亡后播放一次，避免免死机制（如宽限协作）误播音效。
     * 子类可重写以添加额外逻辑（如无人机的特殊行为触发），但应调用 super.die。
     */
    @Override
    public void die(DamageSource source) {
        boolean wasDead = this.dead;
        triggerSelfDestructIfAvailable();
        super.die(source);
        this.clientSpawnAnimActive = false;
        if (!this.level().isClientSide && !wasDead && this.dead && !this.isSilent()) {
            this.spawnAnimDone = true;
            this.entityData.set(DATA_PLAY_SPAWN_ANIM, false);
            float pitch = getConstructDeathSoundPitch() * (0.94F + this.random.nextFloat() * 0.12F);
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    ModSounds.CONSTRUCT_DEATH.get(), SoundSource.NEUTRAL,
                    getConstructDeathSoundVolume(), pitch);
        }
        removeFromConstructManager();
    }

    /**
     * 构造体死亡碎裂过程：
     * <ul>
     *   <li>维持 20 tick 碎裂消散动画周期；</li>
     *   <li>悬浮构造体平滑减速，防止碎块飞离原位过远；</li>
     *   <li>取消原版死亡终末的白色烟雾团（byte 60），改为碎裂火花与能量消散粒子。</li>
     * </ul>
     */
    @Override
    protected void tickDeath() {
        this.deathTime++;
        if (this.isNoGravity()) {
            this.setDeltaMovement(this.getDeltaMovement().scale(0.84D));
        }
        if (this.level().isClientSide) {
            spawnDeathShatterParticles(this.deathTime);
        }
        if (this.deathTime >= (int) ConstructAnimationMath.DEATH_ANIM_DURATION_TICKS
                && !this.level().isClientSide()
                && !this.isRemoved()) {
            this.remove(Entity.RemovalReason.KILLED);
        }
    }

    /**
     * 自毁装置：当构造体死亡时触发爆炸。
     * 爆炸基础伤害为0，基础半径为0。每点最大生命值增加1点爆炸伤害和0.3格爆炸半径。
     * 仅当玩家光点核心中携有自毁装置物品时触发。
     * <p>
     * 子类需在死亡时进行额外判定（如宽限协作/最终指令），
     * 应在重写 die() 时先调用此方法，若返回则提前返回；
     * 之后再调用 super.die()，从而阻止自毁触发。
     */
    protected void triggerSelfDestructIfAvailable() {
        if (SelfDestructBehavior.hasRequiredItems(this)) {
            SelfDestructBehavior.triggerSelfDestructExplosion(this);
        }
    }

    /**
     * 从构造体管理器中移除本实体。
     * 子类可通过重写 {@link #onRemoveFromConstructManager()} 添加类型特定的清理逻辑。
     */
    protected void removeFromConstructManager() {
        if (this.ownerUUID != null && !this.level().isClientSide) {
            ConstructManager manager = ConstructManager.getInstance();
            manager.removeConstruct(this.ownerUUID, this.getUUID());
            manager.markConstructDead(this.ownerUUID, getConstructTypeId(), this.getUUID());
            manager.unregisterConstructEntity(this.ownerUUID, getConstructTypeId(), this.getUUID());
            onRemoveFromConstructManager();
        }
    }

    /** 死亡/移除时的类型特定清理钩子 */
    protected void onRemoveFromConstructManager() {}

    // ===== 管理器注册检查 =====

    /**
     * 定期检查实体是否已在构造体管理器中注册。
     * 若既不在活跃实体表也不在玩家构造体表中，则移除实体。
     * 若仅缺失一方，则补全注册。
     */
    protected void checkManagerRegistration() {
        UUID ownerUUID = this.getOwnerUUID();
        if (ownerUUID == null) {
            this.remove(RemovalReason.DISCARDED);
            return;
        }

        ConstructManager cm = ConstructManager.getInstance();

        Map<UUID, Entity> activeEntities = cm.activeEntityView(ownerUUID, getConstructTypeId());
        boolean inActiveEntities = activeEntities.containsKey(this.getUUID());

        boolean inPlayerConstructs = false;
        Map<String, List<ConstructData>> constructsMap = cm.getPlayerConstructs(ownerUUID);
        List<ConstructData> list = constructsMap.get(getConstructTypeId());
        if (list != null) {
            for (ConstructData data : list) {
                if (this.getUUID().equals(data.getEntityUUID())) {
                    inPlayerConstructs = true;
                    break;
                }
            }
        }

        if (!inActiveEntities && !inPlayerConstructs) {
            this.remove(RemovalReason.DISCARDED);
            return;
        }

        if (inActiveEntities && inPlayerConstructs) {
            return;
        }

        if (this.level().getServer() == null) {
            return;
        }

        ServerPlayer ownerPlayer = this.level().getServer().getPlayerList().getPlayer(ownerUUID);
        if (ownerPlayer == null) {
            this.remove(RemovalReason.DISCARDED);
            return;
        }

        if (!inActiveEntities) {
            cm.registerConstructEntity(ownerUUID, getConstructTypeId(), this);
        }

        if (!inPlayerConstructs) {
            ConstructData newData = createConstructDataForRegistration(ownerPlayer);
            float maxH = this.getMaxHealth();
            newData.setHealthRatio(maxH > 0 ? this.getHealth() / maxH : 1.0);
            cm.addConstruct(ownerPlayer, newData);
        }
    }

    // ===== NBT 序列化 =====

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.ownerUUID != null) {
            tag.putUUID("owner", this.ownerUUID);
        }
        addTypeSpecificSaveData(tag);
        // 保存生命值比例，避免读取时因 maxHealth 未应用修饰符导致 health 被截断
        float maxH = this.getMaxHealth();
        tag.putFloat("health_ratio", maxH > 0 ? this.getHealth() / maxH : 1.0f);
        tag.putBoolean("spawn_anim_done", this.spawnAnimDone || this.tickCount > SPAWN_ANIM_SYNC_WINDOW_TICKS);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("owner")) {
            this.ownerUUID = tag.getUUID("owner");
            this.entityData.set(DATA_OWNER_UUID, Optional.of(this.ownerUUID));
        }
        if (tag.getBoolean("spawn_anim_done")) {
            this.spawnAnimDone = true;
            this.entityData.set(DATA_PLAY_SPAWN_ANIM, false);
            this.clientSpawnAnimActive = false;
        }
        readTypeSpecificSaveData(tag);
        applyAttributeModifiers();
        onAttributesApplied();

        // 属性修饰符应用后，用保存的生命值比例恢复当前生命值
        // super.readAdditionalSaveData 中 setHealth 会被 maxHealth（此时仅基础值）截断，此处用正确比例覆盖
        if (tag.contains("health_ratio")) {
            float healthRatio = tag.getFloat("health_ratio");
            this.setHealth(this.getMaxHealth() * healthRatio);
        }
    }

    /** 子类保存类型特定字段到 NBT 的钩子 */
    protected void addTypeSpecificSaveData(CompoundTag tag) {}

    /** 子类从 NBT 读取类型特定字段的钩子 */
    protected void readTypeSpecificSaveData(CompoundTag tag) {}

    /** 属性修饰器应用完毕后的钩子（如无人机更新效果数据和刷新尺寸） */
    protected void onAttributesApplied() {}

    // ===== 属性应用 =====

    /**
     * 刷新构造体属性：构造体主动获取自身对应的属性。
     * <p>
     * 三种调用场景：
     * <ol>
     *   <li>构造体构建完毕</li>
     *   <li>玩家重登恢复</li>
     *   <li>待机阵列恢复</li>
     * </ol>
     * 通过 {@link ConstructAttributeApplier#fetchAttributesForConstruct} 从属性缓存或实时计算获取属性。
     */
    @Override
    public void refreshConstructAttributes() {
        ConstructAttributeApplier.fetchAttributesForConstruct(this, this);
    }

    /**
     * 应用属性修饰器：统一委托给 {@link #refreshConstructAttributes()}。
     * <p>
     * {@link ConstructAttributeApplier} 会在单次属性应用中统一同步
     * {@code MAX_HEALTH} / {@code ATTACK_DAMAGE} 基础值及全部修饰器，
     * 确保新建、恢复、读档与在线重算行为完全一致。
     */
    protected void applyAttributeModifiers() {
        refreshConstructAttributes();
    }

    // ===== 抽象方法 =====

    /** 返回构造体类型 ID（如 "drone"/"wingman"/"swarm"） */
    @Override
    public abstract String getConstructTypeId();

    /**
     * 获取实例标签（用于属性目标匹配，如突击/防御/指挥官等）。
     * 子类可覆写以添加实例特有标签。
     */
    @Override
    public Set<String> getInstanceTags() {
        return new java.util.HashSet<>();
    }

    /** 创建注册到构造体管理器用的数据对象（不含 healthRatio，由基类设置） */
    protected abstract ConstructData createConstructDataForRegistration(ServerPlayer ownerPlayer);

    /**
     * 从当前实体状态创建数据快照，用于待机保存或玩家退出保存。
     * <p>
     * 基类填充通用字段（healthRatio, position, dimension, active），
     * 子类覆写 {@link #populateTypeSpecificData(ConstructData)} 填充类型特有字段。
     *
     * @return 包含当前实体状态的 ConstructData 快照
     */
    public ConstructData snapshotToData() {
        ConstructData data = createConstructDataForRegistration(
                this.getOwner() instanceof ServerPlayer sp ? sp : null);
        if (data == null) return null;

        // 通用字段
        double currentMaxHealth = this.getMaxHealth();
        float currentHealth = this.getHealth();
        data.setHealthRatio(currentMaxHealth > 0 ? currentHealth / currentMaxHealth : 1.0);
        data.setSavedPos(this.getX(), this.getY(), this.getZ());
        data.setDimension(this.level().dimension().location().toString());
        data.setActive(true);

        // 类型特有字段
        populateTypeSpecificData(data);

        return data;
    }

    /**
     * 子类覆写此方法以填充类型特有的数据字段。
     * 默认实现为空。
     *
     * @param data 待填充的构造体数据
     */
    protected void populateTypeSpecificData(ConstructData data) {
        // 默认无类型特有字段
    }

    // ===== 名牌 =====

    /**
     * 构造体一律不渲染头顶名牌。
     * <p>
     * 原 GeckoLib 的渲染器在 {@code shouldShowName} 里对「没有自定义名的 Mob」
     * 返回 false，所以无人机/蜂群/僚机都没有名牌；换成原生渲染器后这条屏蔽
     * 没有了，因此统一在实体基类里关掉（渲染器里也各有一层兜底）。
     */
    @Override
    public boolean shouldShowName() {
        return false;
    }

    /**
     * 连「注视时显示自定义名」那个分支也屏蔽，旧存档里残留的 CustomName
     * 数据同样不会显示。
     */
    @Override
    public boolean hasCustomName() {
        return false;
    }

    // ===== 音效控制 =====

    /**
     * 所有构造体取消原版受击音效；
     * 死亡音效改由 {@link #die(DamageSource)} 确认真正死亡后统一播放 {@link ModSounds#CONSTRUCT_DEATH}，
     * 以免免死机制触发时提前误播。
     */
    @Nullable
    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return null;
    }

    @Nullable
    @Override
    protected SoundEvent getDeathSound() {
        return null;
    }

    @Override
    protected void playHurtSound(DamageSource source) {
        // 取消受击音效
    }

}
