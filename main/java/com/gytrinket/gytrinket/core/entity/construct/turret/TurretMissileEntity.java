package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.explosion.SimulatedExplosion;
import com.gytrinket.gytrinket.core.projectile.ConstructFlightBoundary;
import com.gytrinket.gytrinket.core.projectile.ConstructProjectile;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import com.gytrinket.shared.combat.TurretLineOfSight;
import com.gytrinket.gytrinket.mixin.ProjectileOwnerAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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
 *   <li>命中目标或到达飞行寿命时触发 {@link SimulatedExplosion} 模拟爆炸，伤害受全局爆炸属性与炮台攻击伤害加成，
 *       不破坏方块、不误伤玩家与己方构造体，并支持多体节实体精准命中与次级伤害合并。</li>
 * </ul>
 */
public class TurretMissileEntity extends ConstructProjectile {

    /** 导弹最大飞行寿命（tick，约 4.5 秒，兼顾低初速起飞与远距追击） */
    private static final int MAX_LIFETIME_TICKS = 90;
    /** 目标丢失后重索敌半径（格） */
    private static final double REACQUIRE_RANGE = 25.0D;

    private float blastDamage = (float) TurretInstanceParams.DEFAULT_BASE_DAMAGE;
    private double blastRadius = 2.2D;
    private double volleyScale;
    @Nullable
    private TurretMissileEntity sharedTrail;

    /** 当前导弹机头朝向（单位向量，与惯性速度解耦以还原新星漂移弧线漂移感） */
    private Vec3 heading = Vec3.ZERO;
    @Nullable
    private UUID targetUuid;
    @Nullable
    private LivingEntity cachedTarget;

    public TurretMissileEntity(EntityType<? extends TurretMissileEntity> type, Level level) {
        super(type, level);
        configureFlight();
    }

    public TurretMissileEntity(Level level,
                               TurretConstructEntity ownerTurret,
                               @Nullable LivingEntity target,
                               float blastDamage,
                               double blastRadius) {
        super(ModEntities.TURRET_MISSILE.get(), ownerTurret, level);
        configureFlight();
        this.blastDamage = Math.max(0.0F, blastDamage);
        this.blastRadius = Math.max(0.5D, blastRadius);
        if (target != null && target.isAlive()) {
            this.targetUuid = target.getUUID();
            this.cachedTarget = target;
        }
    }

    private void configureFlight() {
        this.noPhysics = true;
        this.setNoGravity(true);
        // canHitEntity 固定返回 false，命中和友军排除由本类处理。无需逐枚扫描周围实体
        // 来判断是否已经离开发射者。保留 vanilla owner、射击事件及正常方块处理。
        if (getClass() == TurretMissileEntity.class && this instanceof ProjectileOwnerAccessor access) {
            access.gytrinket$setLeftOwner(true);
        }
    }

    void setVolleyScale(double scale) {
        this.volleyScale = scale;
    }

    /** 服务端实体、碰撞及爆炸不受共享轨迹影响。未锁定、普通散射和子类沿用原版跟踪。 */
    void shareLaunchTrail(TurretConstructEntity turret, @Nullable LivingEntity target, int side) {
        if (getClass() == TurretMissileEntity.class && level() instanceof ServerLevel server) {
            sharedTrail = ConstructShotBatch.salvo(server).matchingLaunch(this, turret.getOwnerUUID(), target, side);
        }
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer viewer) {
        return sharedTrail == null && super.broadcastToPlayer(viewer);
    }

    public static double getInitialSpeed() {
        return TurretAimMath.MISSILE_INITIAL_SPEED;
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

            MultipartHitScan.Hit hit = ownerPlayer == null && hasCommander() ? null
                    : findTargetInPath(currentPos, nextPos, ownerPlayer);
            if (hit != null) {
                this.setPos(hit.position().x, hit.position().y, hit.position().z);
                detonateAndDiscard();
                return;
            }
            if (limit < 1.0) {
                discard();
                return;
            }
            if (sharedTrail != null) checkSharedTrail(server, nextPos);
        }

        super.tick();

        if (!isRemoved() && !this.level().isClientSide && this.tickCount >= MAX_LIFETIME_TICKS) {
            detonateAndDiscard();
        }
    }

    /** 同一区段的静止观察者不会每刻重查可见性。分叉时仅重建本弹的网络跟踪一次。 */
    private void checkSharedTrail(ServerLevel server, Vec3 nextPos) {
        TurretMissileEntity leader = sharedTrail;
        if (leader == null) return;
        if (leader.isRemoved()) {
            // 同一爆点先后命中时保留短暂的尾迹淡出，避免临终再发一组生成和移除包。
            if (tickCount - leader.tickCount < 2) return;
        } else if (leader.cachedTarget == cachedTarget) {
            // 先更新的弹已前进一刻，比较同一时点的位置。
            Vec3 here = leader.tickCount > tickCount ? nextPos : position();
            if (here.distanceToSqr(leader.position()) <= 2.25) return;
        }
        sharedTrail = null;
        if (server.getEntity(getId()) == this) {
            var chunks = server.getChunkSource();
            chunks.removeEntity(this);
            chunks.addEntity(this);
        }
    }

    private void updateHomingVelocity(@Nullable Player ownerPlayer) {
        Vec3 vel = this.getDeltaMovement();
        if (this.heading.lengthSqr() < 1.0E-8D) {
            this.heading = vel.lengthSqr() > 1.0E-8D ? vel.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        }

        Vec3 toTarget = null;
        LivingEntity target = ownerPlayer == null && hasCommander() ? null : resolveTarget(ownerPlayer);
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
        List<LivingEntity> candidates = findCandidates(box, ownerPlayer);
        LivingEntity nearest = null;
        double maxDistSqr = REACQUIRE_RANGE * REACQUIRE_RANGE;
        double bestDistSqr = Double.POSITIVE_INFINITY;
        for (LivingEntity c : candidates) {
            if (c == previous || c.isRemoved()) continue;
            if (!box.intersects(c.getBoundingBox()) && !isMarked(c, ownerPlayer)) continue;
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

    /** 同一炮台、同一刻、相近发射位置只做一次大范围查询。精确距离和视线仍逐弹确认。 */
    record Search(long time, @Nullable UUID owner, AABB bounds, List<LivingEntity> targets) {}

    private List<LivingEntity> findCandidates(AABB box, @Nullable Player ownerPlayer) {
        Level level = level();
        UUID owner = ownerPlayer == null ? null : ownerPlayer.getUUID();
        TurretConstructEntity turret = getOwner() instanceof TurretConstructEntity t && !t.isRemoved() ? t : null;
        long now = level.getGameTime();
        if (turret != null) {
            for (Search search : turret.missileSearches) {
                AABB area = search.bounds();
                if (search.time() == now && java.util.Objects.equals(owner, search.owner())
                        && area.minX <= box.minX && area.maxX >= box.maxX
                        && area.minY <= box.minY && area.maxY >= box.maxY
                        && area.minZ <= box.minZ && area.maxZ >= box.maxZ) {
                    return search.targets();
                }
            }
        }
        AABB area = turret == null ? box : box.inflate(4.0);
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, area, LivingEntity::isAlive);
        if (owner != null) {
            HostileTargetManager.includeMarkedTargets(level, owner, targets, this::withinMarkedRange);
        }
        if (turret != null) turret.missileSearches.add(new Search(now, owner, area, targets));
        return targets;
    }

    private boolean canHomeOn(LivingEntity target, @Nullable Player ownerPlayer) {
        if (!isValidMissileTarget(target, ownerPlayer)) {
            return false;
        }
        if (isMarked(target, ownerPlayer)) {
            return withinMarkedRange(target);
        }
        if (getOwner() instanceof TurretConstructEntity turret && !turret.isRemoved()) {
            Vec3 pivot = turret.getMuzzlePivot();
            Vec3 aim = turret.resolveTargetAimPoint(pivot, target);
            return aim != null && turret.missileSight.canSee(pivot, aim);
        }
        Vec3 aim = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
        return TurretLineOfSight.canSee(this, this.position(), aim);
    }

    private boolean withinMarkedRange(LivingEntity target) {
        Entity origin = getOwner() instanceof TurretConstructEntity turret ? turret : this;
        return HostileTargetManager.withinMarkedTurretRange(origin, target);
    }

    private boolean isMarked(LivingEntity target, @Nullable Player ownerPlayer) {
        return ownerPlayer != null && HostileTargetManager.isMarkedBy(ownerPlayer.getUUID(), target);
    }

    private boolean isValidMissileTarget(Entity candidate, @Nullable Player ownerPlayer) {
        if (!(candidate instanceof LivingEntity target) || target == this.getOwner() || !target.isAlive() || target.isRemoved()) {
            return false;
        }
        if (target instanceof Player) {
            return false;
        }
        if (ownerPlayer != null) {
            if (target instanceof AbstractConstructEntity construct
                    && ownerPlayer.getUUID().equals(construct.getOwnerUUID())) {
                return false;
            }
            return HostileTargetManager.shouldAttackPlayer(target, ownerPlayer);
        }
        return !hasCommander();
    }

    @Nullable
    private MultipartHitScan.Hit findTargetInPath(Vec3 currentPos, Vec3 nextPos, @Nullable Player ownerPlayer) {
        return MultipartHitScan.findFirstOnPath(this.level(), currentPos, nextPos,
                MultipartHitScan.DEFAULT_HITBOX_INFLATE,
                target -> isValidMissileTarget(target, ownerPlayer),
                this.level() instanceof ServerLevel server ? ConstructShotBatch.salvo(server)
                        .missilePaths(ownerPlayer == null ? null : ownerPlayer.getUUID()) : null);
    }

    private void detonateAndDiscard() {
        if (!this.level().isClientSide) {
            Vec3 center = this.position();
            Player ownerPlayer = getOwnerPlayer();
            Entity owner = this.getOwner();
            DamageSource damageSource = (owner instanceof LivingEntity livingOwner)
                    ? this.damageSources().explosion(this, livingOwner)
                    : this.damageSources().explosion(this, owner);

            SimulatedExplosion.execute(
                    this.level(),
                    center,
                    this.blastRadius,
                    this.blastDamage,
                    damageSource,
                    entity -> isValidMissileTarget(entity, ownerPlayer),
                    true,
                    ownerPlayer,
                    0.15D,
                    "turret_missile_blast", java.util.Set.of(),
                    this.level() instanceof ServerLevel server ? ConstructShotBatch.salvo(server)
                            .missileBlasts(ownerPlayer == null ? null : ownerPlayer.getUUID()) : null, volleyScale
            );
        }
        this.discard();
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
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
        if (tag.contains("blastDamage")) {
            this.blastDamage = tag.getFloat("blastDamage");
        }
        if (tag.contains("blastRadius")) {
            this.blastRadius = tag.getDouble("blastRadius");
        }
        if (tag.contains("headingX") && tag.contains("headingY") && tag.contains("headingZ")) {
            this.heading = new Vec3(tag.getDouble("headingX"), tag.getDouble("headingY"), tag.getDouble("headingZ"));
        }
        this.cachedTarget = null;
        this.targetUuid = tag.hasUUID("targetUuid") ? tag.getUUID("targetUuid") : null;
        configureFlight();
    }
}
