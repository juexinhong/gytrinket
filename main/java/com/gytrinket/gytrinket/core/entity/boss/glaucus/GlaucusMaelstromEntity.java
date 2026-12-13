package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityManager;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 蓝龙标志性的「追踪漩涡」（还原《新星漂移》{@code oGlaucusMaelstrom}）：
 * <ol>
 *   <li>蓄力期（{@code fade == false}，120 tick = 6.0 秒，对应原版 360 帧）：吸附在蓝龙口部前方，
 *       半径从极小值线性膨胀至满尺寸（{@link #MAX_RADIUS}），期间已具备牵引与领域伤害；</li>
 *   <li>释放衰减期（约 50 秒）：从蓝龙口部朝当前目标释放，保留部分飞行方向并持续追踪
 *       （{@code projectileHomingNoAngle}），尺寸按原版递增衰减率（{@code decayRate = 0.99995}、
 *       {@code decayAmount = 1.2e-7}、每 60fps 帧 {@code decayAmount *= 1.0015}）平滑且清晰地逐渐缩小直至消散（{@code sizeDestroy}，无终末自爆）；</li>
 *   <li>全程对范围内目标施加与当前尺寸成正比的向心牵引力，并以 10 Hz 高频静默伤害（{@code gytrinket:glaucus_aoe_damage}，
 *       对应原版 {@code oEnemyAoE}）持续灼烧护盾与生命。</li>
 * </ol>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class GlaucusMaelstromEntity extends GlaucusEffectEntity {

    private static final EntityDataAccessor<Float> DATA_RADIUS =
            SynchedEntityData.defineId(GlaucusMaelstromEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_RELEASED =
            SynchedEntityData.defineId(GlaucusMaelstromEntity.class, EntityDataSerializers.BOOLEAN);

    /** 蓄力时长：120 tick = 6.0s（对应原版 fadeCount = 360 @ 60fps） */
    public static final int CHARGE_TICKS = 120;
    /** 满充能时的漩涡半径（方块，在 6.24 格基础上增大 50% 至 9.36 格） */
    public static final float MAX_RADIUS = 9.36F;
    /** 消散缩放阈值（对应原版 sizeDestroy 的 0.025 / 2.341 ≈ 0.0107） */
    public static final float MIN_SCALE_THRESHOLD = 0.011F;
    /** 原版 60fps 初始衰减系数与步进增量（1 MC tick = 3 ND frames） */
    public static final double INITIAL_DECAY_RATE = 0.99995D;
    public static final double INITIAL_DECAY_AMOUNT = 1.2E-7D;
    public static final double DECAY_AMOUNT_GROWTH = 1.0015D;
    public static final int ND_FRAMES_PER_TICK = 3;

    /** 释放时严格按蓝龙朝向发射，飞行中限制转向速度以保留可躲避的弧线。 */
    private static final double HOMING_SPEED = GlaucusKinematics.MAELSTROM_HOMING_SPEED;
    private static final double HOMING_YAW_TURN_DEG = 4.0D;
    private static final double HOMING_PITCH_TURN_DEG = 3.0D;

    /** 高频静默伤害间隔（2 tick = 10 Hz）与满尺寸单跳伤害。 */
    private static final int SILENT_AOE_INTERVAL_TICKS = 2;
    private static final float BASE_TICK_DAMAGE = 1.80F;
    private static final String MELT_THROUGH_VULNERABILITY = "glaucus_melt_through";
    private static final float MELT_THROUGH_VULNERABILITY_PER_HIT = 0.01F;
    private static final int MELT_THROUGH_DURATION_TICKS = 20;
    private static final int RELEASE_BLEND_TICKS = 3;
    private static final int RELEASE_VISUAL_TRANSITION_TICKS = 18;
    private static final int OWNER_DEATH_DECAY_TICKS = 7;

    private float normalizedScale = 0.02F;
    private int chargeRemainingTicks = CHARGE_TICKS;
    private double decayRate = INITIAL_DECAY_RATE;
    private double decayAmount = INITIAL_DECAY_AMOUNT;
    private boolean ownerDied;
    private boolean clientReleaseInitialized;
    private boolean clientReleased;
    @Nullable
    private Vec3 lastAttachedCenter;
    private int lastAttachedTick;
    private int releaseVisualTick;
    private int releaseTransitionStartTick = -1;
    @Nullable
    private Vec3 releaseVisualOrigin;

    public GlaucusMaelstromEntity(EntityType<? extends GlaucusMaelstromEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    public static GlaucusMaelstromEntity createCharging(GlaucusBossEntity owner) {
        GlaucusMaelstromEntity orb = new GlaucusMaelstromEntity(ModEntities.GLAUCUS_MAELSTROM.get(), owner.level());
        orb.setOwner(owner);
        orb.setPos(owner.getMouthWorldPos());
        return orb;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_RADIUS, MAX_RADIUS * 0.02F);
        builder.define(DATA_RELEASED, false);
    }

    public float getRadius() {
        return this.entityData.get(DATA_RADIUS);
    }

    public void setRadius(float radius) {
        this.entityData.set(DATA_RADIUS, radius);
    }

    public boolean isReleased() {
        return this.entityData.get(DATA_RELEASED);
    }

    public void setReleased(boolean released) {
        this.entityData.set(DATA_RELEASED, released);
    }

    public float getRenderRadius(float partialTick) {
        return interpolateVisualSize(partialTick, getRadius());
    }

    @Nullable
    private GlaucusBossEntity getClientAnchor() {
        return this.level().getEntity(getOwnerNetworkId()) instanceof GlaucusBossEntity boss && boss.isChainInitialized()
                ? boss : null;
    }

    boolean isRenderReleased() {
        return this.clientReleaseInitialized ? this.clientReleased : isReleased();
    }

    /**
     * 平滑的蓄力->释放视觉过渡进度：蓄力期间为 0.0，释放后在 {@link #RELEASE_VISUAL_TRANSITION_TICKS} tick 内平滑过渡至 1.0，
     * 避免蓄力特效在发射瞬间突然消失。
     */
    float getReleaseTransition(float partialTick) {
        if (!isRenderReleased()) {
            return 0.0F;
        }
        if (this.releaseTransitionStartTick < 0) {
            return 1.0F;
        }
        return Mth.clamp((this.tickCount - this.releaseTransitionStartTick + partialTick)
                / (float) RELEASE_VISUAL_TRANSITION_TICKS, 0.0F, 1.0F);
    }

    Vec3 getRenderCenter(float partialTick) {
        if (!isRenderReleased()) {
            GlaucusBossEntity boss = getClientAnchor();
            if (boss != null) {
                return boss.getMouthRenderPos(partialTick);
            }
        }
        Vec3 center = this.getPosition(partialTick);
        if (this.releaseVisualOrigin != null) {
            float blend = Mth.clamp((this.tickCount - this.releaseVisualTick + partialTick) / RELEASE_BLEND_TICKS, 0.0F, 1.0F);
            return this.releaseVisualOrigin.lerp(center, blend);
        }
        return center;
    }

    void recordRenderedChargeCenter(Vec3 center) {
        this.lastAttachedCenter = center;
        this.lastAttachedTick = this.tickCount;
    }

    /** 蓄力完成、阶段中断或宿主死亡时释放：严格按蓝龙头部朝向发射。 */
    public void releaseFromOwner() {
        if (isReleased()) {
            return;
        }
        Entity owner = this.getOwner();
        double inheritedSpeed = this.getDeltaMovement().length();
        Vec3 forward = Vec3.directionFromRotation(this.getXRot(), this.getYRot());
        if (owner instanceof GlaucusBossEntity boss) {
            // Align again at release in case the dragon moved after the orb's last tick.
            this.setPos(boss.getMouthWorldPos());
            inheritedSpeed = boss.getDeltaMovement().length();
            forward = boss.getHeadForwardVec();
        }
        this.setDeltaMovement(GlaucusKinematics.computeMaelstromLaunchVelocity(forward, inheritedSpeed));
        setReleased(true);
        this.hasImpulse = true;
        this.playSound(SoundEvents.TRIDENT_THUNDER.value(), 1.25F, 1.35F);
    }

    void onOwnerDeath() {
        this.ownerDied = true;
        releaseFromOwner();
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            tickClient();
        } else if (isReleased()) {
            tickReleasedServer();
        } else {
            tickChargingServer();
        }
    }

    private void tickClient() {
        boolean released = isReleased();
        if (!this.clientReleaseInitialized) {
            if (released) {
                this.releaseTransitionStartTick = -1;
            }
        } else if (released && !this.clientReleased) {
            this.releaseTransitionStartTick = this.tickCount;
            if (this.lastAttachedCenter != null && this.tickCount - this.lastAttachedTick <= 2) {
                this.releaseVisualOrigin = this.lastAttachedCenter;
                this.releaseVisualTick = this.tickCount;
            }
        }
        this.clientReleased = released;
        this.clientReleaseInitialized = true;
        if (this.tickCount - this.releaseVisualTick >= RELEASE_BLEND_TICKS) {
            this.releaseVisualOrigin = null;
        }
        tickClientFlight(getRadius(), released);
        applyClientPlayerPull();
    }

    /**
     * 在客户端对本地控制的玩家（或其坐骑）施加纯增量牵引，避免服务端每 tick 通过 hurtMarked
     * 下发 ClientboundSetEntityMotionPacket 覆盖玩家本地速度并在 ServerPlayer 上无限累积。
     */
    private void applyClientPlayerPull() {
        float radius = getRadius();
        if (radius < 0.2F) {
            return;
        }
        float scale = Mth.clamp(radius / MAX_RADIUS, 0.02F, 1.0F);
        Vec3 pullCenter = !isRenderReleased() ? getRenderCenter(0.0F) : this.position();
        Entity owner = this.getOwner();
        for (Player player : this.level().players()) {
            if (player == owner || !player.isAlive() || player.isSpectator()) {
                continue;
            }
            Entity vehicle = player.getControlledVehicle();
            Entity target = vehicle != null && vehicle.isControlledByLocalInstance() ? vehicle : player;
            if (!target.isControlledByLocalInstance()) {
                continue;
            }
            boolean flyingPlayer = target == player && player.getAbilities().flying;
            boolean grounded = target.onGround() && !target.isNoGravity() && !target.isInWater() && !flyingPlayer;
            Vec3 impulse = GlaucusKinematics.computeMaelstromPullImpulse(
                    pullCenter, target.getBoundingBox().getCenter(), radius, scale, grounded, flyingPlayer);
            if (impulse.lengthSqr() > 1.0E-10D) {
                target.setDeltaMovement(target.getDeltaMovement().add(impulse));
            }
        }
    }

    private void tickChargingServer() {
        Entity owner = this.getOwner();
        if (!(owner instanceof GlaucusBossEntity boss)) {
            releaseFromOwner();
            return;
        }
        if (!boss.isAlive()) {
            onOwnerDeath();
            return;
        }

        this.setPos(boss.getMouthWorldPos());

        // 线性蓄力膨胀（0.02 -> 1.00，历时 120 tick = 6.0s）
        this.chargeRemainingTicks--;
        float chargeProgress = Mth.clamp(1.0F - (this.chargeRemainingTicks / (float) CHARGE_TICKS), 0.0F, 1.0F);
        this.normalizedScale = Mth.lerp(chargeProgress, 0.02F, 1.0F);
        float radius = MAX_RADIUS * this.normalizedScale;
        this.setRadius(radius);

        applyVortexField(radius, this.normalizedScale);

        if (this.tickCount % 25 == 0) {
            this.playSound(SoundEvents.BEACON_AMBIENT, 0.75F, 0.95F + chargeProgress * 0.55F);
        }

        if (this.chargeRemainingTicks <= 0) {
            releaseFromOwner();
        }
    }

    private void tickReleasedServer() {
        // 1. 追踪蓝龙当前的战斗目标。
        Vec3 vel = this.getDeltaMovement();
        GlaucusBossEntity boss = this.getOwner() instanceof GlaucusBossEntity owner ? owner : null;
        boolean ownerAlive = boss != null && boss.isAlive();
        LivingEntity target = null;
        if (ownerAlive) {
            target = boss.getCombatTarget();
        } else if (boss != null) {
            this.ownerDied = true;
        }
        if (target != null) {
            Vec3 aim = MultipartHitScan.closestHitboxCenter(target, this.position()).subtract(this.position());
            if (aim.lengthSqr() > 0.16D) {
                vel = GlaucusKinematics.steerVelocity3D(
                        vel, aim, HOMING_SPEED, HOMING_YAW_TURN_DEG, HOMING_PITCH_TURN_DEG, 0.08D);
            }
        } else if (ownerAlive) {
            double speed = vel.length();
            if (speed > 1.0E-5D) {
                vel = vel.scale(Mth.lerp(0.08D, speed, HOMING_SPEED) / speed);
            }
        } else {
            vel = vel.scale(0.96D);
        }
        this.setDeltaMovement(vel);
        this.setPos(this.getX() + vel.x, this.getY() + vel.y, this.getZ() + vel.z);

        // 2. 原版递增衰减缩小（约 50 秒从 100% 平滑缩小至 1.1% 后自然消散，不爆炸）
        int decayTicks = this.ownerDied ? OWNER_DEATH_DECAY_TICKS : 1;
        double[] next = GlaucusKinematics.stepMaelstromDecay(this.normalizedScale, this.decayRate, this.decayAmount, decayTicks);
        this.normalizedScale = (float) next[0];
        this.decayRate = next[1];
        this.decayAmount = next[2];

        if (this.normalizedScale <= MIN_SCALE_THRESHOLD) {
            this.discard();
            return;
        }

        float radius = MAX_RADIUS * this.normalizedScale;
        this.setRadius(radius);

        // 3. 持续牵引 + 10 Hz 高频静默伤害
        applyVortexField(radius, this.normalizedScale);

        if (this.tickCount % 30 == 0 && this.normalizedScale > 0.15F) {
            this.playSound(SoundEvents.BEACON_AMBIENT, 0.55F * this.normalizedScale, 1.1F + this.normalizedScale * 0.35F);
        }
    }

    private void applyVortexField(float radius, float scale) {
        if (radius < 0.2F) {
            return;
        }
        Entity owner = this.getOwner();
        LivingEntity livingOwner = owner instanceof LivingEntity living ? living : null;
        Vec3 center = this.position();
        double pullRadius = radius + 3.0D * Math.max(0.35D, scale);
        AABB pullBox = new AABB(center, center).inflate(pullRadius);
        // 牵引按空间范围生效，伤害仍使用蓝龙的受击生物过滤。
        List<LivingEntity> nearby = this.level().getEntitiesOfClass(LivingEntity.class, pullBox,
                entity -> entity != owner && entity.isAlive() && !entity.isSpectator());

        for (LivingEntity entity : nearby) {
            // 玩家（及其所控载具）由客户端 applyClientPlayerPull 做纯增量牵引，
            // 绝不在服务端调用 push + hurtMarked 覆写客户端速度。
            if (!(entity instanceof Player) && !(entity.getControllingPassenger() instanceof Player)) {
                boolean grounded = entity.onGround() && !entity.isNoGravity() && !entity.isInWater();
                Vec3 impulse = GlaucusKinematics.computeMaelstromPullImpulse(
                        center, entity.getBoundingBox().getCenter(), radius, scale, grounded, false);
                if (impulse.lengthSqr() > 1.0E-10D) {
                    entity.push(impulse.x, impulse.y, impulse.z);
                }
            }
        }

        if (this.tickCount % SILENT_AOE_INTERVAL_TICKS != 0) {
            return;
        }

        double damageRadius = radius + 0.35D;
        AABB damageBox = new AABB(center, center).inflate(damageRadius);
        List<MultipartHitScan.Hit> hits = MultipartHitScan.collectAllHitboxesInRegion(
                this.level(),
                damageBox,
                entity -> GlaucusBossEntity.isValidCombatTarget(entity, owner),
                hitbox -> GlaucusKinematics.isMaelstromHitboxInRange(center, radius, hitbox),
                true);
        if (hits.isEmpty()) {
            return;
        }

        float tickDamage = BASE_TICK_DAMAGE * (0.35F + 0.65F * scale);
        DamageSource aoeSource = ModDamageTypes.getGlaucusAoeDamageSource(this.level(), this, livingOwner);
        for (MultipartHitScan.Hit hit : hits) {
            if (hit.target().isAlive()) {
                hit.hitbox().hurt(aoeSource, tickDamage);
            }
        }
    }

    /** 熔穿在本次伤害结算后叠加，影响后续伤害。 */
    @SubscribeEvent
    public static void onMaelstromDamage(LivingDamageEvent.Post event) {
        DamageSource source = event.getSource();
        if (source.getDirectEntity() instanceof GlaucusMaelstromEntity
                && (source.is(ModDamageTypes.GLAUCUS_AOE_DAMAGE) || source.is(ModDamageTypes.FINAL_DAMAGE))
                && (event.getNewDamage() > 0.0F || event.getReduction(DamageContainer.Reduction.ABSORPTION) > 0.0F)) {
            VulnerabilityManager.addTimedStackingVulnerability(event.getEntity(), MELT_THROUGH_VULNERABILITY,
                    MELT_THROUGH_VULNERABILITY_PER_HIT, MELT_THROUGH_DURATION_TICKS);
        }
    }

    @Override
    public boolean isNoGravity() {
        return true;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        double extent = Math.max(1.5D, getRadius() * 1.45D);
        return this.getBoundingBox().inflate(extent);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("Radius", getRadius());
        tag.putFloat("Scale", this.normalizedScale);
        tag.putBoolean("Released", isReleased());
        tag.putInt("ChargeRemaining", this.chargeRemainingTicks);
        tag.putDouble("DecayRate", this.decayRate);
        tag.putDouble("DecayAmount", this.decayAmount);
        tag.putBoolean("OwnerDied", this.ownerDied);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Scale")) {
            this.normalizedScale = tag.getFloat("Scale");
        }
        if (tag.contains("Radius")) {
            setRadius(tag.getFloat("Radius"));
        }
        if (tag.contains("Released")) {
            setReleased(tag.getBoolean("Released"));
        }
        if (tag.contains("ChargeRemaining")) {
            this.chargeRemainingTicks = tag.getInt("ChargeRemaining");
        }
        if (tag.contains("DecayRate")) {
            this.decayRate = tag.getDouble("DecayRate");
        }
        if (tag.contains("DecayAmount")) {
            this.decayAmount = tag.getDouble("DecayAmount");
        }
        this.ownerDied = tag.getBoolean("OwnerDied");
    }
}
