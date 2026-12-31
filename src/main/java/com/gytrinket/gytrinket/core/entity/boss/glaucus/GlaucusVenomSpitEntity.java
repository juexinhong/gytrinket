package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 蓝龙蛇形火焰弹（对应《新星漂移》{@code oGlaucusSpit}，继承 {@code oEnemyAoE}）：
 * <p>
 * 承载实体继承自 {@link GlaucusEffectEntity}（非 {@code Projectile}），不会被炮火反制或反射护盾当作弹射物抵消。
 * 随机缩放 {@code [0.8, 1.75]}、无重力、沿正弦蛇形轨迹游动并带阻力减速，出生 7 tick 后持续缩小直至消散；
 * 命中生物时不销毁，每 2 tick（10 Hz）通过 {@code gytrinket:glaucus_aoe_damage} 施加随存活时间线性升温的高频静默伤害。
 */
public class GlaucusVenomSpitEntity extends GlaucusEffectEntity {

    private static final EntityDataAccessor<Float> DATA_SCALE =
            SynchedEntityData.defineId(GlaucusVenomSpitEntity.class, EntityDataSerializers.FLOAT);

    public static final float SPIT_SIZE_MULTIPLIER = 1.30F;
    public static final float SPIT_MIN_SCALE = 0.80F * SPIT_SIZE_MULTIPLIER;
    public static final float SPIT_MAX_SCALE = 1.75F * SPIT_SIZE_MULTIPLIER;
    public static final int SPIT_FADE_DELAY_TICKS = 7;            // 原版 alarm[2]=20 帧 ≈ 6.67 ticks
    public static final float SPIT_SCALE_DECAY_PER_TICK = 0.0225F * SPIT_SIZE_MULTIPLIER; // 随体型同比缩放以保持原存活时长
    public static final float SPIT_MIN_ALIVE_SCALE = 0.015F * SPIT_SIZE_MULTIPLIER;       // 随体型同比缩放的消散阈值
    public static final int SPIT_DAMAGE_RAMP_TICKS = 20;          // 原版 damageRampingTime=60 帧 = 20 ticks
    private static final int SPIT_AOE_INTERVAL_TICKS = 2;         // 10 Hz 高频静默伤害
    private static final float SPIT_DAMAGE_MULTIPLIER = 2.70F;
    private static final double SPIT_FRICTION_PER_TICK = 0.011D;
    private static final double SPIT_MIN_SPEED = 0.09D;

    private float baseDamage = 0.55F;
    private int maxLifeTicks = 120;

    private double waveAmplitudeDegPerFrame = 0.0D;
    private double waveFrequencyPerFrame = 0.0333D;
    private double wavePhase = 0.0D;
    private final double[] waveStep = new double[2];
    private Vec3 waveAxis = new Vec3(0.0D, 1.0D, 0.0D);

    public GlaucusVenomSpitEntity(EntityType<? extends GlaucusVenomSpitEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    public static GlaucusVenomSpitEntity create(Level level, GlaucusBossEntity owner,
                                                Vec3 spawnPos, Vec3 initialVelocity, float baseAoeTickDamage) {
        GlaucusVenomSpitEntity spit = new GlaucusVenomSpitEntity(ModEntities.GLAUCUS_VENOM_SPIT.get(), level);
        spit.setOwner(owner);
        float randomScale = Mth.lerp(level.random.nextFloat(), SPIT_MIN_SCALE, SPIT_MAX_SCALE);
        spit.setVisualScale(randomScale);
        spit.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
        spit.setDeltaMovement(initialVelocity);
        spit.baseDamage = baseAoeTickDamage;
        spit.maxLifeTicks = 120; // 实际由 scale <= SPIT_MIN_ALIVE_SCALE 提前消散（42~84 ticks）

        // 原版 amplitude ∈ [-2.5, 2.5] deg/frame，避开极近 0 区间确保每颗子弹肉眼可见蛇形走位
        double sign = level.random.nextBoolean() ? 1.0D : -1.0D;
        spit.waveAmplitudeDegPerFrame = sign * Mth.lerp(level.random.nextDouble(), 0.95D, 2.50D);
        // 原版 frequency = random_range(0.75, 1.25) * 0.0333
        spit.waveFrequencyPerFrame = Mth.lerp(level.random.nextDouble(), 0.75D, 1.25D) * 0.0333D;
        spit.wavePhase = level.random.nextDouble() * 0.35D;

        // 构造略微倾斜的蛇形旋转轴（以世界 Y 轴为主，使地面视角水平 S 形极其清晰，同时带轻微三维起伏）
        double tiltX = (level.random.nextDouble() - 0.5D) * 0.36D;
        double tiltZ = (level.random.nextDouble() - 0.5D) * 0.36D;
        spit.waveAxis = new Vec3(tiltX, 1.0D, tiltZ).normalize();
        return spit;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_SCALE, 1.0F);
    }

    public float getVisualScale() {
        return this.entityData.get(DATA_SCALE);
    }

    public void setVisualScale(float scale) {
        this.entityData.set(DATA_SCALE, Mth.clamp(scale, 0.01F, 3.0F));
    }

    public float getRenderScale(float partialTick) {
        return interpolateVisualSize(partialTick, getVisualScale());
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            tickClientFlight(getVisualScale(), true);
            return;
        }
        if (this.tickCount > this.maxLifeTicks) {
            this.discard();
            return;
        }

        Vec3 vel = this.getDeltaMovement();
        float scale = getVisualScale();

        // 1. 蛇形正弦游动 + 无重力阻力减速
        GlaucusKinematics.stepSpitSerpentineOneTick(
                this.wavePhase, this.waveFrequencyPerFrame, this.waveAmplitudeDegPerFrame, waveStep);
        this.wavePhase = waveStep[0];
        double deltaRad = Math.toRadians(waveStep[1]);
        double curSpeed = vel.length();
        if (curSpeed > 1.0E-5D) {
            Vec3 rotatedDir = GlaucusKinematics.rotateAroundAxis(vel.scale(1.0D / curSpeed), this.waveAxis, deltaRad).normalize();
            double nextSpeed = Math.max(SPIT_MIN_SPEED, curSpeed - SPIT_FRICTION_PER_TICK);
            vel = rotatedDir.scale(nextSpeed);
            this.setDeltaMovement(vel);
        }

        // 2. 出生 7 tick 后开始持续缩小直至消散（原版 alarm[2]=20 -> scale -= 0.0075/帧）
        if (this.tickCount >= SPIT_FADE_DELAY_TICKS) {
            scale -= SPIT_SCALE_DECAY_PER_TICK;
            if (scale <= SPIT_MIN_ALIVE_SCALE) {
                this.discard();
                return;
            }
            setVisualScale(scale);
        }

        // 3. 火焰穿透生物，遇到实心方块时消散。
        BlockHitResult blockHit = this.level().clip(new ClipContext(
                this.position(), this.position().add(vel), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (blockHit.getType() != HitResult.Type.MISS) {
            this.discard();
            return;
        }

        this.setPos(this.getX() + vel.x, this.getY() + vel.y, this.getZ() + vel.z);
        this.updateRotation();

        // 4. 每 2 tick 结算一次，每枚火焰各自对范围内生物施伤。
        if (this.tickCount % SPIT_AOE_INTERVAL_TICKS == 0) {
            applyVenomSilentAoeDamage(scale);
        }
    }

    private void applyVenomSilentAoeDamage(float scale) {
        Entity owner = this.getOwner();
        float damageScale = owner instanceof GlaucusBossEntity boss ? boss.getDamageOutputMultiplier() : 1.0F;
        if (damageScale <= 0.0F) {
            return;
        }
        double hitRadius = Math.max(0.28D, 0.46D * scale);
        AABB box = new AABB(
                this.getX() - hitRadius, this.getY() - hitRadius, this.getZ() - hitRadius,
                this.getX() + hitRadius, this.getY() + hitRadius, this.getZ() + hitRadius
        );
        LivingEntity livingOwner = owner instanceof LivingEntity l ? l : null;
        List<MultipartHitScan.Hit> hits = MultipartHitScan.collectInRegion(
                this.level(),
                box,
                this.position(),
                e -> GlaucusBossEntity.isValidCombatTarget(e, owner),
                box::intersects,
                true);
        if (hits.isEmpty()) {
            return;
        }
        float ramp = Mth.clamp(this.tickCount / (float) SPIT_DAMAGE_RAMP_TICKS, 0.12F, 1.0F);
        float scaleFactor = Mth.clamp(0.55F + 0.45F * (scale / SPIT_SIZE_MULTIPLIER), 0.45F, 1.40F);
        float tickDamage = Math.max(0.15F, this.baseDamage * ramp * scaleFactor) * SPIT_DAMAGE_MULTIPLIER * damageScale;
        DamageSource source = ModDamageTypes.getGlaucusAoeDamageSource(this.level(), this, livingOwner);
        for (MultipartHitScan.Hit hit : hits) {
            if (hit.target().isAlive()) {
                hit.hitbox().hurt(source, tickDamage);
            }
        }
    }

    @Override
    public boolean isNoGravity() {
        return true;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("Scale", getVisualScale());
        tag.putFloat("Damage", this.baseDamage);
        tag.putInt("MaxLife", this.maxLifeTicks);
        tag.putDouble("WaveAmp", this.waveAmplitudeDegPerFrame);
        tag.putDouble("WaveFreq", this.waveFrequencyPerFrame);
        tag.putDouble("WavePhase", this.wavePhase);
        tag.putDouble("WaveAxisX", this.waveAxis.x);
        tag.putDouble("WaveAxisY", this.waveAxis.y);
        tag.putDouble("WaveAxisZ", this.waveAxis.z);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Scale")) {
            setVisualScale(tag.getFloat("Scale"));
        }
        if (tag.contains("Damage")) {
            this.baseDamage = tag.getFloat("Damage");
        }
        if (tag.contains("MaxLife")) {
            this.maxLifeTicks = tag.getInt("MaxLife");
        }
        if (tag.contains("WaveAmp")) {
            this.waveAmplitudeDegPerFrame = tag.getDouble("WaveAmp");
        }
        if (tag.contains("WaveFreq")) {
            this.waveFrequencyPerFrame = tag.getDouble("WaveFreq");
        }
        if (tag.contains("WavePhase")) {
            this.wavePhase = tag.getDouble("WavePhase");
        }
        if (tag.contains("WaveAxisX")) {
            Vec3 axis = new Vec3(tag.getDouble("WaveAxisX"), tag.getDouble("WaveAxisY"), tag.getDouble("WaveAxisZ"));
            this.waveAxis = axis.lengthSqr() > 1.0E-4D ? axis.normalize() : new Vec3(0.0D, 1.0D, 0.0D);
        }
    }

    public float getLifeRatio(float partialTick) {
        return Mth.clamp((this.tickCount + partialTick) / (float) Math.max(1, this.maxLifeTicks), 0.0F, 1.0F);
    }
}
