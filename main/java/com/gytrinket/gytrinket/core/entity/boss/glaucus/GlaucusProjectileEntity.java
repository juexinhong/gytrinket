package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

/**
 * 蓝龙半追踪飞镖弹射物（对应《新星漂移》{@code oGlaucusProjectile}）：
 * <p>
 * 三段式半追踪先慢后快飞镖——初段 0.75s 无追踪低速展开，中段 0.75s~1.5s 渐增转向率温和追踪，
 * 1.5s 后转向率迅速衰减至 0，同时速度按原版每帧 {@code *1.01} 指数加速。命中时结算一次静默弹射伤害。
 * 该实体保持为 {@code Projectile} 子类，可正常被炮火反制拦截与反射护盾反弹。
 */
public class GlaucusProjectileEntity extends GlaucusVisualProjectile {

    private static final EntityDataAccessor<Float> DATA_SCALE =
            SynchedEntityData.defineId(GlaucusProjectileEntity.class, EntityDataSerializers.FLOAT);

    public static final int BARRAGE_MAX_LIFE_TICKS = 120; // 6.0s
    public static final float BARRAGE_SIZE_MULTIPLIER = 0.60F;
    private static final float BARRAGE_DAMAGE_MULTIPLIER = 0.40F;
    private static final float BARRAGE_HIT_MARGIN = 0.30F * BARRAGE_SIZE_MULTIPLIER;

    // Keep the unscaled base in NBT so existing darts also use the current damage multiplier.
    private float baseDamage = 6.5F;
    private int maxLifeTicks = BARRAGE_MAX_LIFE_TICKS;
    private boolean legacyVenomSpit;

    // Barrage 三段式动态状态
    private final double[] barrageStep = new double[3];
    private double barrageSpeed = GlaucusKinematics.BARRAGE_INITIAL_SPEED;
    private double barrageRotDegPerFrame = 0.0D;

    public GlaucusProjectileEntity(EntityType<? extends GlaucusProjectileEntity> type, Level level) {
        super(type, level);
        this.refreshDimensions();
    }

    public static GlaucusProjectileEntity createBarrageDart(Level level, GlaucusBossEntity owner,
                                                            Vec3 spawnPos, Vec3 initialDir) {
        GlaucusProjectileEntity proj = new GlaucusProjectileEntity(ModEntities.GLAUCUS_PROJECTILE.get(), level);
        proj.setOwner(owner);
        proj.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
        Vec3 dir = initialDir.lengthSqr() > 1.0E-6D ? initialDir.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        proj.setDeltaMovement(dir.scale(GlaucusKinematics.BARRAGE_INITIAL_SPEED));
        return proj;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_SCALE, 1.0F);
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return super.getDimensions(pose).scale(BARRAGE_SIZE_MULTIPLIER);
    }

    public float getVisualScale() {
        return this.entityData.get(DATA_SCALE);
    }

    public void setVisualScale(float scale) {
        this.entityData.set(DATA_SCALE, Mth.clamp(scale, 0.01F, 2.5F));
    }

    public float getRenderScale(float partialTick) {
        return interpolateVisualSize(partialTick, getVisualScale()) * BARRAGE_SIZE_MULTIPLIER;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            tickClientFlight(getVisualScale(), true);
            return;
        }
        if (this.legacyVenomSpit || this.tickCount > this.maxLifeTicks) {
            this.discard();
            return;
        }
        tickBarrageDart();
    }

    private void tickBarrageDart() {
        Vec3 vel = stepBarrageVelocity(this.getDeltaMovement());
        this.setDeltaMovement(vel);
        Vec3 start = this.position();
        Vec3 end = start.add(vel);
        BlockHitResult blockHit = clipBlocks(start, end);
        Vec3 reach = blockHit.getLocation();
        EntityHitResult entityHit = findEntityHitOnPath(start, reach);
        if (entityHit != null) {
            if (!EventHooks.onProjectileImpact(this, entityHit)) {
                this.onHit(entityHit);
            }
        } else if (blockHit.getType() != HitResult.Type.MISS) {
            if (!EventHooks.onProjectileImpact(this, blockHit)) {
                this.onHit(blockHit);
            }
        }
        if (!this.isRemoved()) {
            moveAlong(vel);
        }
    }

    @Nullable
    private EntityHitResult findEntityHitOnPath(Vec3 start, Vec3 reach) {
        MultipartHitScan.Hit livingHit = MultipartHitScan.findFirstOnPath(
                this.level(), start, reach, BARRAGE_HIT_MARGIN, this::canHitLivingTarget);
        Vec3 nonLivingEnd = livingHit != null ? livingHit.position() : reach;
        EntityHitResult nonLivingHit = ProjectileUtil.getEntityHitResult(
                this.level(), this, start, nonLivingEnd,
                new AABB(start, nonLivingEnd).inflate(BARRAGE_HIT_MARGIN),
                this::canHitNonLivingEntity, BARRAGE_HIT_MARGIN);
        if (nonLivingHit != null) {
            return nonLivingHit;
        }
        return livingHit != null ? new EntityHitResult(livingHit.hitbox(), livingHit.position()) : null;
    }

    private Vec3 stepBarrageVelocity(Vec3 velocity) {
        GlaucusKinematics.stepBarrageDynamicsOneTick(
                this.tickCount - 1, this.barrageSpeed, this.barrageRotDegPerFrame, barrageStep);
        this.barrageSpeed = barrageStep[0];
        this.barrageRotDegPerFrame = barrageStep[1];
        double turnDeg = barrageStep[2];
        if (turnDeg > 1.0E-4D) {
            LivingEntity target = this.getOwner() instanceof GlaucusBossEntity boss ? boss.getCombatTarget() : null;
            if (target != null) {
                Vec3 aim = MultipartHitScan.closestHitboxCenter(target, this.position()).subtract(this.position());
                if (aim.lengthSqr() > 0.16D) {
                    return GlaucusKinematics.steerVelocity3D(
                            velocity, aim, this.barrageSpeed, turnDeg, turnDeg * 0.85D, 1.0D);
                }
            }
        }
        return velocity.lengthSqr() > 1.0E-6D ? velocity.normalize().scale(this.barrageSpeed) : velocity;
    }

    private BlockHitResult clipBlocks(Vec3 start, Vec3 end) {
        return this.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
    }

    private void moveAlong(Vec3 velocity) {
        this.setPos(this.getX() + velocity.x, this.getY() + velocity.y, this.getZ() + velocity.z);
        this.updateRotation();
    }

    private boolean canHitLivingTarget(Entity candidate) {
        if (!(candidate instanceof LivingEntity living) || !living.isAlive() || living.isSpectator()) {
            return false;
        }
        if (isExcludedTargetOrOwner(living)) {
            return false;
        }
        // 多体节父实体（如末影龙、蓝龙）自身可能 isPickable()==false，由 MultipartHitScan 逐体节校验可选中状态。
        Entity[] parts = living.getParts();
        if (living.isMultipartEntity() || (parts != null && parts.length > 0)) {
            return true;
        }
        return super.canHitEntity(living);
    }

    private boolean canHitNonLivingEntity(Entity candidate) {
        if (candidate instanceof LivingEntity) {
            return false;
        }
        if (candidate instanceof PartEntity<?> part && part.getParent() instanceof LivingEntity) {
            return false;
        }
        return canHitEntity(candidate);
    }

    private boolean isExcludedTargetOrOwner(Entity entity) {
        Entity owner = this.getOwner();
        if (owner != null && (entity == owner || entity.is(owner))) {
            return true;
        }
        return entity instanceof GlaucusProjectileEntity
                || entity instanceof GlaucusMaelstromEntity
                || entity instanceof GlaucusVenomSpitEntity;
    }

    @Override
    protected boolean canHitEntity(Entity entity) {
        if (!super.canHitEntity(entity)) {
            return false;
        }
        if (entity instanceof PartEntity<?> part) {
            Entity parent = part.getParent();
            if (parent == null || !parent.isAlive() || parent.isSpectator()) {
                return false;
            }
            return !isExcludedTargetOrOwner(parent);
        }
        return !isExcludedTargetOrOwner(entity);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (this.level().isClientSide) {
            return;
        }
        Entity hit = result.getEntity();
        Entity owner = this.getOwner();
        LivingEntity livingOwner = owner instanceof LivingEntity l ? l : null;
        float damage = this.baseDamage * BARRAGE_DAMAGE_MULTIPLIER;
        if (owner instanceof GlaucusBossEntity boss) {
            damage *= boss.getDamageOutputMultiplier();
        }
        if (damage > 0.0F) {
            hit.hurt(ModDamageTypes.getGlaucusDartDamageSource(this.level(), this, livingOwner), damage);
        }
        this.discard();
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (!this.level().isClientSide) {
            this.discard();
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
        tag.putDouble("BarrageSpeed", this.barrageSpeed);
        tag.putDouble("BarrageRot", this.barrageRotDegPerFrame);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Cleanly discard any legacy venom spit saved before venom spit was split out of GlaucusProjectileEntity.
        this.legacyVenomSpit = tag.contains("Kind") && tag.getInt("Kind") == 1;
        if (tag.contains("Scale")) {
            setVisualScale(tag.getFloat("Scale"));
        }
        if (tag.contains("Damage")) {
            this.baseDamage = tag.getFloat("Damage");
        }
        if (tag.contains("MaxLife")) {
            this.maxLifeTicks = tag.getInt("MaxLife");
        }
        if (tag.contains("BarrageSpeed")) {
            this.barrageSpeed = tag.getDouble("BarrageSpeed");
        }
        if (tag.contains("BarrageRot")) {
            this.barrageRotDegPerFrame = tag.getDouble("BarrageRot");
        }
    }

    public float getLifeRatio(float partialTick) {
        return Mth.clamp((this.tickCount + partialTick) / (float) Math.max(1, this.maxLifeTicks), 0.0F, 1.0F);
    }
}
