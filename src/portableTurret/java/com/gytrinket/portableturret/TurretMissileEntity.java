package com.gytrinket.portableturret;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * 战争机器炮台追踪导弹实体
 * <p>
 * <ul>
 *   <li>成对从炮台左右前掠导弹翼以低初速弹出展翼，随后点火呈新星漂移式「由慢变快」加速曲线并结合三维大圆惯性弧线追踪锁敌。</li>
 *   <li>若初始目标中途死亡，自动在附近重新锁定最近的有效敌对目标。</li>
 *   <li>命中目标或到达飞行寿命时触发 {@link SimulatedExplosion} 模拟爆炸，伤害受炮台攻击伤害加成，
 *       不破坏方块、不误伤玩家与己方构造体，并支持多体节实体精准命中与次级伤害合并。</li>
 * </ul>
 */
public class TurretMissileEntity extends ThrowableItemProjectile {

    /** 导弹最大飞行寿命（tick，约 4.5 秒，兼顾低初速起飞与远距追击） */
    private static final int MAX_LIFETIME_TICKS = 90;
    /** 目标丢失后重索敌半径（格） */
    private static final double REACQUIRE_RANGE = 25.0D;

    private float blastDamage = (float) PortableTurret.BASE_DAMAGE;
    private double blastRadius = 2.2D;
    /** 当前导弹机头朝向（单位向量，与惯性速度解耦以还原新星漂移弧线漂移感） */
    private Vec3 heading = Vec3.ZERO;
    @Nullable
    private UUID targetUuid;
    @Nullable
    private LivingEntity cachedTarget;

    public TurretMissileEntity(EntityType<? extends TurretMissileEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public TurretMissileEntity(Level level,
                               PortableTurret ownerTurret,
                               @Nullable LivingEntity target,
                               float blastDamage,
                               double blastRadius) {
        super(PortableTurretMod.MISSILE.get(), ownerTurret, level);
        this.noPhysics = true;
        this.setNoGravity(true);
        this.blastDamage = Math.max(0.0F, blastDamage);
        this.blastRadius = Math.max(0.5D, blastRadius);
        if (target != null && target.isAlive()) {
            this.targetUuid = target.getUUID();
            this.cachedTarget = target;
        }
    }

    public void initLaunchDirection(Vec3 launchDir) {
        Vec3 dir = launchDir.lengthSqr() > 1.0E-8D ? launchDir.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        this.heading = dir;
        this.setDeltaMovement(dir.scale(TurretAimMath.MISSILE_INITIAL_SPEED));
    }

    @Override
    protected Item getDefaultItem() {
        return Items.FIRE_CHARGE;
    }

    @Override
    protected boolean canHitEntity(Entity entity) {
        return false;
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        // 无物理穿墙模式，由自定义路径扫描判定命中
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        // canHitEntity=false，由 MultipartHitScan 统一判定
    }

    // 与空中完全相同的弹道。跳过原版流体推动、水阻和入水飞溅，保留正常的方块及传送门处理。
    @Override
    protected boolean updateInWaterStateAndDoFluidPushing() {
        wasTouchingWater = false;
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public void onAboveBubbleCol(boolean downwards) {}

    @Override
    public void onInsideBubbleColumn(boolean downwards) {}

    // 短寿命弹不随区块保存，旧版 NBT 仍能读取。
    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level() instanceof ServerLevel server) ProjectileLifecycle.track(server, this);
    }

    @Override
    public void tick() {
        if (isRemoved()) return;
        if (level() instanceof ServerLevel server) {
            Player ownerPlayer = getOwnerPlayer();
            updateHomingVelocity(ownerPlayer);

            Vec3 velocity = this.getDeltaMovement();
            Vec3 currentPos = this.position();
            // 先裁剪本刻扫掠段，保留边界内已命中的目标。越界前直接销毁，不走到期爆炸或原版方块射线。
            double limit = ConstructFlightBoundary.limit(server, currentPos, velocity);
            if (limit <= 0.0) {
                discard();
                return;
            }
            Vec3 nextPos = currentPos.add(limit < 1.0 ? velocity.scale(limit) : velocity);

            MultipartHitScan.Hit hit = findTargetInPath(currentPos, nextPos, ownerPlayer);
            if (hit != null) {
                this.setPos(hit.position().x, hit.position().y, hit.position().z);
                detonateAndDiscard();
                return;
            }
            if (limit < 1.0) {
                discard();
                return;
            }
        }

        super.tick();

        if (!isRemoved() && !level().isClientSide && tickCount >= MAX_LIFETIME_TICKS) {
            detonateAndDiscard();
        }
    }

    private void updateHomingVelocity(@Nullable Player ownerPlayer) {
        Vec3 vel = this.getDeltaMovement();
        if (this.heading.lengthSqr() < 1.0E-8D) {
            this.heading = vel.lengthSqr() > 1.0E-8D ? vel.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        }

        Vec3 toTarget = null;
        LivingEntity target = resolveTarget(ownerPlayer);
        if (target != null) {
            Vec3 targetPoint = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
            toTarget = targetPoint.subtract(this.position());
        }

        TurretAimMath.MissileKinematics next = TurretAimMath.stepNovaDriftMissile(
                this.heading, vel, toTarget, this.tickCount);
        this.heading = next.heading();
        this.setDeltaMovement(next.velocity());
    }

    @Nullable
    private LivingEntity resolveTarget(@Nullable Player ownerPlayer) {
        LivingEntity previous = cachedTarget;
        if (previous != null && canHomeOn(previous, ownerPlayer)) {
            return previous;
        }
        if (targetUuid != null && this.level() instanceof ServerLevel serverLevel) {
            // 读档或实体重新加载时允许同 UUID 的新实例，避免重复检查刚失效的实例。
            Entity found = serverLevel.getEntity(targetUuid);
            if (found instanceof LivingEntity living && living != previous) {
                if (canHomeOn(living, ownerPlayer)) {
                    cachedTarget = living;
                    return living;
                }
                previous = living;
            }
        }
        cachedTarget = null;
        targetUuid = null;

        // 原目标失效后每 4 刻尝试就近重索敌
        if (this.tickCount % 4 != 0) {
            return null;
        }

        AABB box = this.getBoundingBox().inflate(REACQUIRE_RANGE);
        // 先按距离筛选，仅对可能更近的目标检查敌我关系和视线。
        List<LivingEntity> candidates = this.level().getEntitiesOfClass(
                LivingEntity.class, box, LivingEntity::isAlive);
        if (ownerPlayer != null) {
            TurretTargets.includeMarkedTargets(this.level(), ownerPlayer, candidates);
        }
        LivingEntity nearest = null;
        double maxDistSqr = REACQUIRE_RANGE * REACQUIRE_RANGE;
        double bestDistSqr = Double.POSITIVE_INFINITY;
        for (LivingEntity c : candidates) {
            if (c == previous) continue;
            double d2 = this.distanceToSqr(c);
            if (d2 < bestDistSqr && (d2 < maxDistSqr || isMarked(c, ownerPlayer)) && canHomeOn(c, ownerPlayer)) {
                bestDistSqr = d2;
                nearest = c;
            }
        }
        if (nearest != null) {
            cachedTarget = nearest;
            targetUuid = nearest.getUUID();
        }
        return nearest;
    }

    private boolean canHomeOn(LivingEntity target, @Nullable Player ownerPlayer) {
        if (!isValidMissileTarget(target, ownerPlayer)) {
            return false;
        }
        if (isMarked(target, ownerPlayer)) {
            return true;
        }
        if (getOwner() instanceof PortableTurret turret && !turret.isRemoved()) {
            Vec3 pivot = turret.getMuzzlePivot();
            Vec3 aim = turret.resolveTargetAimPoint(pivot, target);
            return aim != null && turret.missileSight.canSee(pivot, aim);
        }
        Vec3 aim = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
        return TurretLineOfSight.canSee(this, this.position(), aim);
    }

    private boolean isMarked(LivingEntity target, @Nullable Player ownerPlayer) {
        return ownerPlayer != null && TurretTargets.isMarkedBy(ownerPlayer, target);
    }

    private boolean isValidMissileTarget(Entity candidate, @Nullable Player ownerPlayer) {
        if (!(candidate instanceof LivingEntity target) || target == getOwner()
                || !target.isAlive() || target.isRemoved() || target instanceof Player) {
            return false;
        }
        return ownerPlayer == null || TurretTargets.isHostile(target, ownerPlayer);
    }

    @Nullable
    private MultipartHitScan.Hit findTargetInPath(Vec3 currentPos, Vec3 nextPos, @Nullable Player ownerPlayer) {
        return MultipartHitScan.findFirstOnPath(this.level(), currentPos, nextPos,
                MultipartHitScan.DEFAULT_HITBOX_INFLATE,
                target -> isValidMissileTarget(target, ownerPlayer));
    }

    @Nullable
    private Player getOwnerPlayer() {
        Entity owner = getOwner();
        if (owner instanceof PortableTurret turret) {
            return turret.getOwner();
        }
        return owner instanceof Player player ? player : null;
    }

    private void detonateAndDiscard() {
        if (!level().isClientSide) {
            Player ownerPlayer = getOwnerPlayer();
            Entity owner = getOwner();
            DamageSource source = damageSources().explosion(this, owner);
            SimulatedExplosion.execute(level(), position(), blastRadius, blastDamage, source,
                    entity -> isValidMissileTarget(entity, ownerPlayer), true, ownerPlayer,
                    0.15D, "turret_missile_blast");
        }
        discard();
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Age", this.tickCount);
        tag.putFloat("blastDamage", this.blastDamage);
        tag.putDouble("blastRadius", this.blastRadius);
        tag.putDouble("headingX", this.heading.x);
        tag.putDouble("headingY", this.heading.y);
        tag.putDouble("headingZ", this.heading.z);
        if (this.targetUuid != null) {
            tag.putUUID("targetUuid", this.targetUuid);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.tickCount = tag.getInt("Age");
        if (tag.contains("blastDamage")) {
            this.blastDamage = tag.getFloat("blastDamage");
        }
        if (tag.contains("blastRadius")) {
            this.blastRadius = tag.getDouble("blastRadius");
        }
        if (tag.contains("headingX") && tag.contains("headingY") && tag.contains("headingZ")) {
            this.heading = new Vec3(tag.getDouble("headingX"), tag.getDouble("headingY"), tag.getDouble("headingZ"));
        }
        if (tag.hasUUID("targetUuid")) {
            this.targetUuid = tag.getUUID("targetUuid");
        }
        this.noPhysics = true;
        this.setNoGravity(true);
    }
}
