package com.gytrinket.portableturret;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class PortableTurret extends PathfinderMob implements OwnableEntity {
    static final double BASE_DAMAGE = 0.35D;
    static final double BASE_HEALTH = 30.0D;
    private static final float ATTACK_RANGE = 40.0F;
    private static final double BASE_ATTACK_INTERVAL = 1.0D / 6.5D;
    private static final float BASE_YAW_TURN_SPEED = 16.0F;
    private static final float BASE_PITCH_TURN_SPEED = 18.0F;
    private static final float IDLE_PITCH_RETURN_SPEED = 5.0F;
    private static final float AIM_FIRE_TOLERANCE_DEGREES = 10.0F;
    private static final float CLOSE_RANGE_AIM_TOLERANCE_DEGREES = 60.0F;
    private static final float BULLET_SPEED = 1.8F;
    private static final double MISSILE_BLAST_RADIUS = 2.2D;
    private static final int MISSILE_PAIRS = 15;
    private static final double COUNTER_ARTILLERY_BONUS = 0.10D;
    private static final double POINT_DEFENSE_HEALTH_BONUS = 0.50D;
    private static final double WAR_MACHINE_SPEED_BONUS = 0.30D;
    private static final double REDSTONE_DAMAGE = 0.03D;
    private static final float REGEN_PER_SECOND = 0.02F;

    static final int WAR_MACHINE = 1;
    static final int POINT_DEFENSE = 1 << 1;
    static final int COUNTER_ARTILLERY = 1 << 2;
    private static final int MODULE_FLAGS = WAR_MACHINE | POINT_DEFENSE | COUNTER_ARTILLERY;
    private static final byte EVENT_FIRE_LEFT = 60;
    private static final byte EVENT_FIRE_RIGHT = 61;

    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER =
            SynchedEntityData.defineId(PortableTurret.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Integer> DATA_VARIANT_FLAGS =
            SynchedEntityData.defineId(PortableTurret.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_AIM_PITCH =
            SynchedEntityData.defineId(PortableTurret.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BASE_YAW =
            SynchedEntityData.defineId(PortableTurret.class, EntityDataSerializers.FLOAT);

    private int redstoneBlocks;
    private double fallSpeed;
    private int copperBlocks;
    private boolean regeneration;
    @Nullable
    private LivingEntity currentTarget;
    @Nullable
    private Projectile currentInterceptProj;

    private boolean baseYawInitialized;
    private boolean nextLeftBarrel = true;
    private double fireAccumulator;
    private int shotsFiredInBurst;
    private int reloadTicksRemaining;
    private int reloadTotalTicks;
    private int volleyFiredPairs;
    private int volleyTotalPairs;
    private int lastShootSoundTick = -100;
    private int lastMissileSoundTick = -100;

    private float clientPrevAimPitch;
    private float clientAimPitch;
    private float clientLastShotLeftTick = -1000.0F;
    private float clientLastShotRightTick = -1000.0F;
    private final List<TurretAnimationPose.EjectedShell> clientEjectedShells = new ArrayList<>();

    public PortableTurret(EntityType<? extends PortableTurret> type, Level level) {
        super(type, level);
        this.lookControl = new LookControl(this) {
            @Override
            public void tick() {
                // The turret sets its own pitch and yaw.
            }
        };
        setNoGravity(false);
        setPersistenceRequired();
        refreshDimensions();
    }

    static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, BASE_HEALTH)
                .add(Attributes.ATTACK_DAMAGE, BASE_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, ATTACK_RANGE)
                .add(Attributes.SCALE, PortableTurretRepairMath.PORTABLE_SCALE_MULTIPLIER)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_OWNER, Optional.empty());
        builder.define(DATA_VARIANT_FLAGS, 0);
        builder.define(DATA_AIM_PITCH, 0.0F);
        builder.define(DATA_BASE_YAW, 0.0F);
    }

    @Override
    @Nullable
    public UUID getOwnerUUID() {
        return entityData.get(DATA_OWNER).orElse(null);
    }

    void setOwnerUUID(UUID uuid) {
        entityData.set(DATA_OWNER, Optional.of(uuid));
    }

    @Override
    @Nullable
    public Player getOwner() {
        UUID uuid = getOwnerUUID();
        return uuid == null ? null : level().getPlayerByUUID(uuid);
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        UUID owner = getOwnerUUID();
        if (owner != null) {
            Entity direct = source.getDirectEntity();
            if (belongsToOwner(source.getEntity(), owner)
                    || belongsToOwner(direct, owner)
                    || (direct instanceof Projectile projectile && belongsToOwner(projectile.getOwner(), owner))
                    || belongsToOwner(DamageAttributionWindow.get(this, source), owner)) {
                return true;
            }
        }
        return super.isInvulnerableTo(source);
    }

    private static boolean belongsToOwner(@Nullable Entity entity, UUID owner) {
        return entity != null && (owner.equals(entity.getUUID())
                || entity instanceof OwnableEntity ownable && owner.equals(ownable.getOwnerUUID()));
    }

    public float getBaseYaw() {
        return entityData.get(DATA_BASE_YAW);
    }

    void setBaseYaw(float yaw) {
        baseYawInitialized = true;
        entityData.set(DATA_BASE_YAW, Mth.wrapDegrees(yaw));
    }

    private float getAimPitch() {
        return entityData.get(DATA_AIM_PITCH);
    }

    private void setAimPitch(float pitch) {
        float clamped = TurretAimMath.clampPitch(pitch);
        setXRot(clamped);
        if (Math.abs(getAimPitch() - clamped) > 1.0E-3F) {
            entityData.set(DATA_AIM_PITCH, clamped);
        }
    }

    public float getInterpolatedAimPitch(float partialTick) {
        return Mth.lerp(partialTick, clientPrevAimPitch, clientAimPitch);
    }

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

    boolean hasWarMachine() {
        return hasModule(WAR_MACHINE);
    }

    boolean hasPointDefense() {
        return hasModule(POINT_DEFENSE);
    }

    boolean hasCounterArtillery() {
        return hasModule(COUNTER_ARTILLERY);
    }

    private boolean hasModule(int flag) {
        return (entityData.get(DATA_VARIANT_FLAGS) & flag) != 0;
    }

    private double getSpeedMultiplier() {
        return 1.0D + (hasWarMachine() ? WAR_MACHINE_SPEED_BONUS : 0.0D) + counterArtilleryBonus();
    }

    private double counterArtilleryBonus() {
        return hasCounterArtillery() ? COUNTER_ARTILLERY_BONUS : 0.0D;
    }

    private double upgradedMaxHealth(int copper) {
        double healthBonus = (hasPointDefense() ? POINT_DEFENSE_HEALTH_BONUS : 0.0D) + counterArtilleryBonus();
        return BASE_HEALTH * (1.0D + healthBonus) + copper;
    }

    private double upgradedBaseDamage(int redstone) {
        return (BASE_DAMAGE + redstone * REDSTONE_DAMAGE) * (1.0D + counterArtilleryBonus());
    }

    private void refreshUpgradeAttributes() {
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(upgradedMaxHealth(copperBlocks));
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(upgradedBaseDamage(redstoneBlocks));
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        int module = 0;
        if (held.is(PortableTurretMod.TURRET_WAR_MACHINE_MODULE.get())) {
            module = WAR_MACHINE;
        } else if (held.is(PortableTurretMod.TURRET_POINT_DEFENSE_MODULE.get())) {
            module = POINT_DEFENSE;
        } else if (held.is(PortableTurretMod.TURRET_COUNTER_ARTILLERY_MODULE.get())) {
            module = COUNTER_ARTILLERY;
        }
        boolean pack = held.is(PortableTurretMod.EMPTY_PORTABLE_TURRET_PACK.get());
        boolean redstone = held.is(Items.REDSTONE_BLOCK);
        boolean copper = held.is(Items.COPPER_BLOCK);
        boolean star = held.is(Items.NETHER_STAR);
        if (!isAlive() || (module == 0 && !pack && !redstone && !copper && !star)) {
            return super.mobInteract(player, hand);
        }
        if (level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        UUID owner = getOwnerUUID();
        if (owner != null && !owner.equals(player.getUUID()) && !player.isCreative()) {
            return report(player, "not_owner");
        }
        if (pack) {
            retrieve(player, hand, held);
            return InteractionResult.CONSUME;
        }
        if ((module != 0 && hasModule(module)) || (star && regeneration)) {
            return report(player, "already_installed");
        }
        double nextDamage = upgradedBaseDamage(redstoneBlocks + 1);
        double nextHealth = upgradedMaxHealth(copperBlocks + 1);
        if ((redstone && Attributes.ATTACK_DAMAGE.value().sanitizeValue(nextDamage) < nextDamage)
                || (copper && Attributes.MAX_HEALTH.value().sanitizeValue(nextHealth) < nextHealth)) {
            return report(player, "attribute_limit");
        }

        float oldMax = getMaxHealth();
        if (module != 0) {
            entityData.set(DATA_VARIANT_FLAGS, entityData.get(DATA_VARIANT_FLAGS) | module);
        } else if (redstone) {
            redstoneBlocks++;
        } else if (copper) {
            copperBlocks++;
        } else {
            regeneration = true;
        }
        refreshUpgradeAttributes();
        setHealth(getHealth() + getMaxHealth() - oldMax);
        held.shrink(1);
        level().playSound(null, blockPosition(), SoundEvents.COPPER_PLACE, SoundSource.PLAYERS, 0.8F, 1.2F);
        player.displayClientMessage(Component.translatable("message.portable_turret.upgraded",
                PortableTurretPackItem.formatHp(getHealth()), PortableTurretPackItem.formatHp(getMaxHealth()),
                PortableTurretPackItem.formatDamage(getAttributeValue(Attributes.ATTACK_DAMAGE))).withStyle(ChatFormatting.GOLD), true);
        return InteractionResult.CONSUME;
    }

    private InteractionResult report(Player player, String reason) {
        player.displayClientMessage(Component.translatable("message.portable_turret." + reason)
                .withStyle(ChatFormatting.RED), true);
        return InteractionResult.CONSUME;
    }

    private void retrieve(Player player, InteractionHand hand, ItemStack held) {
        ItemStack packed = PortableTurretPackItem.createFromTurret(this);
        PortableTurretPackItem.replaceHeldItem(player, hand, held, packed);
        level().playSound(null, blockPosition(), SoundEvents.PISTON_CONTRACT, SoundSource.PLAYERS, 0.7F, 1.15F);
        level().playSound(null, blockPosition(), SoundEvents.COPPER_BREAK, SoundSource.PLAYERS, 0.75F, 1.1F);
        player.displayClientMessage(Component.translatable("message.portable_turret.retrieved",
                PortableTurretPackItem.formatHp(getHealth()), PortableTurretPackItem.formatHp(getMaxHealth()))
                .withStyle(ChatFormatting.GREEN), true);
        discard();
    }

    CompoundTag saveUpgrades() {
        CompoundTag tag = new CompoundTag();
        int flags = entityData.get(DATA_VARIANT_FLAGS);
        if (flags != 0) tag.putInt("Modules", flags);
        if (redstoneBlocks > 0) tag.putInt("RedstoneBlocks", redstoneBlocks);
        if (copperBlocks > 0) tag.putInt("CopperBlocks", copperBlocks);
        if (regeneration) tag.putBoolean("Regeneration", true);
        return tag;
    }

    void loadUpgrades(CompoundTag tag) {
        entityData.set(DATA_VARIANT_FLAGS, tag.getInt("Modules") & MODULE_FLAGS);
        redstoneBlocks = Math.max(0, tag.getInt("RedstoneBlocks"));
        copperBlocks = Math.max(0, tag.getInt("CopperBlocks"));
        regeneration = tag.getBoolean("Regeneration");
        refreshUpgradeAttributes();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (getOwnerUUID() != null) tag.putUUID("Owner", getOwnerUUID());
        tag.put("Upgrades", saveUpgrades());
        tag.putFloat("BaseYaw", getBaseYaw());
        tag.putFloat("AimPitch", getAimPitch());
        tag.putInt("ShotsInBurst", shotsFiredInBurst);
        tag.putInt("ReloadRemaining", reloadTicksRemaining);
        tag.putInt("ReloadTotal", reloadTotalTicks);
        tag.putInt("VolleyFired", volleyFiredPairs);
        tag.putInt("VolleyTotal", volleyTotalPairs);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        var followRange = getAttribute(Attributes.FOLLOW_RANGE);
        if (followRange.getBaseValue() == 25.0D) {
            followRange.setBaseValue(ATTACK_RANGE);
        }
        if (tag.hasUUID("Owner")) setOwnerUUID(tag.getUUID("Owner"));
        loadUpgrades(tag.getCompound("Upgrades"));
        if (tag.contains("Health")) setHealth(tag.getFloat("Health"));
        if (tag.contains("BaseYaw")) setBaseYaw(tag.getFloat("BaseYaw"));
        setAimPitch(tag.getFloat("AimPitch"));
        shotsFiredInBurst = Mth.clamp(tag.getInt("ShotsInBurst"), 0, TurretAimMath.DEFAULT_SHOTS_PER_BURST - 1);
        reloadTicksRemaining = Math.max(0, tag.getInt("ReloadRemaining"));
        reloadTotalTicks = Math.max(reloadTicksRemaining, tag.getInt("ReloadTotal"));
        volleyTotalPairs = Mth.clamp(tag.getInt("VolleyTotal"), 0, MISSILE_PAIRS);
        volleyFiredPairs = Mth.clamp(tag.getInt("VolleyFired"), 0, volleyTotalPairs);
        setNoGravity(false);
        setPersistenceRequired();
    }

    @Override
    public void travel(Vec3 direction) {
        if (!isEffectiveAi() && !isControlledByLocalInstance()) {
            return;
        }
        // Gravity uses its own speed so external motion cannot move the turret.
        fallSpeed -= getGravity();
        super.move(MoverType.SELF, new Vec3(0.0D, fallSpeed, 0.0D));
        fallSpeed = onGround() ? 0.0D : fallSpeed * 0.98D;
    }

    @Override
    public void move(MoverType type, Vec3 movement) {
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity other) {
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    protected void pushEntities() {
        if (isAlive()) {
            UUID owner = getOwnerUUID();
            var pushable = EntitySelector.pushableBy(this);
            level().getEntitiesOfClass(LivingEntity.class, getBoundingBox(),
                    entity -> !entity.getUUID().equals(owner) && pushable.test(entity)).forEach(this::doPush);
        }
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return null;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return null;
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

    @Override
    public void tick() {
        setNoGravity(false);
        setDeltaMovement(Vec3.ZERO);
        super.tick();
        setDeltaMovement(Vec3.ZERO);
        if (level().isClientSide) {
            yBodyRot = getYRot();
            yHeadRot = getYRot();
            clientPrevAimPitch = clientAimPitch;
            clientAimPitch = getAimPitch();
            setXRot(clientAimPitch);
            clientEjectedShells.removeIf(shell -> shell.isExpired(tickCount));
            return;
        }
        if (!baseYawInitialized) {
            setBaseYaw(getYRot());
        }
        if (!isAlive()) {
            clearCombatState();
            return;
        }
        if (regeneration && tickCount % 20 == 0) {
            heal(getMaxHealth() * REGEN_PER_SECOND);
        }
        Player owner = getOwner();
        if (owner == null || !owner.isAlive()) {
            return;
        }

        // 立体空间索敌：若装备炮火反制，优先拦截逼近己方的高危敌方弹射物，否则瞄准敌对生物
        float attackRange = ATTACK_RANGE;
        Vec3 pivot = getMuzzlePivot();

        // ===== 装填等待期（新星漂移原版节奏：打满单轮射击计数后暂停机炮开火；战争机器在此期间发射导弹） =====
        if (this.reloadTicksRemaining > 0) {
            this.fireAccumulator = 0.0D;

            // 等待期间继续保持瞄准追踪（不丢目标）
            LivingEntity target = acquireTarget(owner, pivot);
            this.currentTarget = target;
            if (target != null) {
                Vec3 aimPoint = resolveTargetAimPoint(pivot, target);
                if (aimPoint != null) {
                    rotateTowardTarget(pivot, aimPoint);
                }
            } else {
                returnPitchTowardIdle();
            }

            // 战争机器：装填等待期间均匀齐射本轮全部追踪导弹对
            tickWarMachineReloadMissiles(target);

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
                LivingEntity target = acquireTarget(owner, pivot);
                this.currentTarget = target;

                if (target != null) {
                    Vec3 aimPoint = resolveTargetAimPoint(pivot, target);
                    if (aimPoint == null) {
                        this.currentTarget = null;
                        return;
                    }

                    // 平滑转向目标
                    float aimErrorDeg = rotateTowardTarget(pivot, aimPoint);

                    double distToTarget = pivot.distanceTo(aimPoint);
                    boolean faceHugging = target.getBoundingBox().inflate(getCloseOverlapMargin()).contains(pivot);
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
        if (!hasCounterArtillery()) {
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
            float step = IDLE_PITCH_RETURN_SPEED * (float) getSpeedMultiplier();
            float nextPitch = Math.abs(curPitch) <= step ? 0.0F : curPitch - Math.copySign(step, curPitch);
            setAimPitch(nextPitch);
        } else if (curPitch != 0.0F) {
            setAimPitch(0.0F);
        }
    }

    /**
     * 按当前射速累加器发射本刻机炮子弹，并推进单轮射击计数；
     * 一旦打满 {@link TurretAimMath#DEFAULT_SHOTS_PER_BURST} 发，立即停止本轮剩余机炮开火并进入装填等待期。
     */
    private void fireBurstBullets(Vec3 pivot, Vec3 aimPoint) {
        TurretAimMath.FireRateComputation fireRate = TurretAimMath.computeFireRateAndOverflowDamage(
                BASE_ATTACK_INTERVAL, getSpeedMultiplier());
        double shotsThisTick = fireRate.effectiveShotsPerTick();
        fireAccumulator = Math.min(TurretAimMath.MAX_SHOTS_PER_TICK, fireAccumulator + shotsThisTick);
        int burstLimit = TurretAimMath.DEFAULT_SHOTS_PER_BURST;
        int fired = 0;
        while (fireAccumulator >= 1.0D && fired < (int) TurretAimMath.MAX_SHOTS_PER_TICK) {
            fireTurretBullet(pivot, aimPoint, fireRate.overflowDamageMultiplier());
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
                TurretAimMath.DEFAULT_RELOAD_DURATION_SECONDS, getSpeedMultiplier());
        if (reloadTicks <= 0) {
            this.reloadTicksRemaining = 0;
            this.reloadTotalTicks = 0;
            return;
        }

        this.reloadTotalTicks = reloadTicks;
        this.reloadTicksRemaining = reloadTicks;
        this.volleyTotalPairs = 0;
        this.volleyFiredPairs = 0;

        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                PortableTurretMod.TURRET_RELOAD.get(), SoundSource.NEUTRAL,
                0.52F, 0.96F + this.random.nextFloat() * 0.08F);

        if (hasWarMachine()) {
            prepareWarMachineReloadVolley();
        }
    }

    @Nullable
    private LivingEntity acquireTarget(Player owner, Vec3 pivot) {
        double rangeSquared = ATTACK_RANGE * ATTACK_RANGE;
        boolean hadTarget = currentTarget != null;
        if (hadTarget && TurretTargets.isTarget(currentTarget, owner)) {
            Vec3 aim = resolveTargetAimPoint(pivot, currentTarget);
            if (aim != null && canEngageTarget(currentTarget, owner, pivot, aim, rangeSquared)) {
                return currentTarget;
            }
        }
        if (!hadTarget && ((tickCount + getId()) & 3) != 0) {
            return null;
        }
        List<LivingEntity> candidates = level().getEntitiesOfClass(LivingEntity.class,
                new AABB(pivot, pivot).inflate(ATTACK_RANGE), entity -> TurretTargets.isTarget(entity, owner));
        TurretTargets.includeMarkedTargets(level(), owner, candidates);

        LivingEntity best = null;
        double bestDistSquared = Double.POSITIVE_INFINITY;
        for (LivingEntity candidate : candidates) {
            Vec3 aim = resolveTargetAimPoint(pivot, candidate);
            if (aim == null) continue;
            double distance = pivot.distanceToSqr(aim);
            if (distance <= bestDistSquared && canEngageTarget(candidate, owner, pivot, aim, rangeSquared)) {
                bestDistSquared = distance;
                best = candidate;
            }
        }
        return best;
    }

    private boolean canEngageTarget(LivingEntity target, Player owner, Vec3 pivot, Vec3 aim, double rangeSquared) {
        return TurretTargets.isMarkedBy(owner, target)
                || (pivot.distanceToSqr(aim) <= rangeSquared && TurretLineOfSight.canSee(this, pivot, aim));
    }

    /**
     * 平滑转向目标点并返回转向后的综合角度误差（度）。
     */
    private float rotateTowardTarget(Vec3 pivot, Vec3 targetPos) {
        double dx = targetPos.x - pivot.x;
        double dz = targetPos.z - pivot.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);

        float rotMult = (float) getSpeedMultiplier();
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

        float targetPitch = TurretAimMath.clampPitch(TurretAimMath.computePitchDegrees(pivot, targetPos));
        float currentPitch = getAimPitch();
        float deltaPitch = targetPitch - currentPitch;
        float maxPitchStep = BASE_PITCH_TURN_SPEED * rotMult;
        float pitchStep = Mth.clamp(deltaPitch, -maxPitchStep, maxPitchStep);
        float newPitch = TurretAimMath.clampPitch(currentPitch + pitchStep);
        float remainingPitchErr = Math.abs(targetPitch - newPitch);

        this.setYRot(newYaw);
        setAimPitch(newPitch);
        this.setYHeadRot(newYaw);
        this.yBodyRot = newYaw;
        this.yHeadRot = newYaw;

        return Math.max(remainingYawErr, remainingPitchErr);
    }

    private void fireTurretBullet(Vec3 pivot, Vec3 aimPoint, double overflowDamageMultiplier) {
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
            direction = TurretAimMath.clampDirectionPitch(rawDir);
        }

        // 按模型真实像素坐标 + 渲染比例 (0.9/16) + 实体 scale + 实时三维俯仰角精确计算左右炮口世界位置
        Vec3 muzzlePos = TurretAimMath.computeCalibratedMuzzlePosition(
                this.position(), aimPoint, this.getYRot(), getAimPitch(), sideSign, scale);

        float damage = (float) (this.getAttributeValue(Attributes.ATTACK_DAMAGE) * overflowDamageMultiplier);
        TurretBullet bullet = new TurretBullet(this.level(), this, damage);
        bullet.setPos(muzzlePos.x, muzzlePos.y, muzzlePos.z);
        bullet.shoot(direction.x, direction.y, direction.z, BULLET_SPEED, 0.0F);
        bullet.setSpawnOrigin(pivot);

        // 播放新星漂移原版炮台射击音效（高射速时按 ≥2 tick 节流避免音轨爆音）
        if (this.tickCount - this.lastShootSoundTick >= 2) {
            this.lastShootSoundTick = this.tickCount;
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    PortableTurretMod.TURRET_SHOOT.get(), SoundSource.NEUTRAL,
                    0.55F, 0.94F + this.random.nextFloat() * 0.12F);
        }

        // 生成瞬间先检一次「枢轴→炮口（及近距延伸）」，贴脸/重叠敌人即刻必中
        Vec3 immediateEnd = muzzlePos.distanceToSqr(pivot) < 0.04D
                ? pivot.add(direction.scale(0.65D * Math.max(0.75D, scale)))
                : muzzlePos;
        if (bullet.tryImmediateSpawnHit(pivot, immediateEnd)) {
            return;
        }

        this.level().addFreshEntity(bullet);
    }

    private void prepareWarMachineReloadVolley() {
        volleyTotalPairs = MISSILE_PAIRS;
        volleyFiredPairs = 0;
        level().playSound(null, getX(), getY(), getZ(), PortableTurretMod.TURRET_MISSILE_VOLLEY.get(),
                SoundSource.NEUTRAL, 0.65F, 0.95F + random.nextFloat() * 0.10F);
    }

    /**
     * 在装填等待期的每一刻推进战争机器导弹齐射。
     */
    private void tickWarMachineReloadMissiles(@Nullable LivingEntity target) {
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
            fireMissilePair(target, this.volleyFiredPairs, Math.max(1, this.volleyTotalPairs));
            this.volleyFiredPairs++;
        }
    }

    private void fireMissilePair(@Nullable LivingEntity target, int pairIndex, int totalPairs) {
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
                    PortableTurretMod.TURRET_MISSILE_LAUNCH.get(), SoundSource.NEUTRAL,
                    0.42F, 0.92F + this.random.nextFloat() * 0.16F);
        }

        for (double side : new double[]{-1.0D, 1.0D}) {
            Vec3 spawnPos = TurretAimMath.computeWarMachineMissileSpawnPosition(
                    this.position(), yawDeg, pitchDeg, pairIndex, side, scale);

            Vec3 launchDir = basis.forward().scale(0.55D)
                    .add(basis.right().scale(side * lateralWeight))
                    .add(basis.up().scale(upwardWeight))
                    .normalize();

            TurretMissileEntity missile = new TurretMissileEntity(
                    this.level(), this, target, (float) getAttributeValue(Attributes.ATTACK_DAMAGE), MISSILE_BLAST_RADIUS);
            missile.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
            missile.initLaunchDirection(launchDir);
            this.level().addFreshEntity(missile);
        }
    }
}
