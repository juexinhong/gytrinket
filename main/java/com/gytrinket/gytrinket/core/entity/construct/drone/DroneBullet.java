package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.gytrinket.bootstrap.GyBuses;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretCounterArtilleryManager;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityApplyEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 无人机子弹
 * <p>
 * 无人机发射的弹射物实体，对碰撞到的实体造成固定伤害。
 * 无物理模式：子弹穿过方块，每刻自行检测实体碰撞。
 */
public class DroneBullet extends ThrowableItemProjectile {
    /** 子弹基础伤害（实际值由物品级 base_damage 决定） */
    public static float getBaseDamage() {
        return (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "base_damage", 0.3);
    }

    // 伤害和来源只参与服务端结算与存档，无需随每发子弹同步到客户端。
    private float damage;
    private boolean fromDrone;

    /** 可选的发射者枢轴起点：首刻射线从该点起扫，覆盖「枢轴→炮口→下一刻」全链路，杜绝贴脸盲区 */
    @Nullable
    private Vec3 spawnOriginPos;

    public DroneBullet(EntityType<? extends DroneBullet> type, Level level) {
        super(type, level);
        this.damage = getBaseDamage();
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public DroneBullet(Level level, LivingEntity owner) {
        this(level, owner, getBaseDamage());
    }

    public DroneBullet(Level level, LivingEntity owner, float damage) {
        super(ModEntities.DRONE_BULLET.get(), owner, level);
        this.fromDrone = true;
        this.damage = damage;
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected Item getDefaultItem() {
        return net.minecraft.world.item.Items.IRON_NUGGET;
    }

    public void setDamage(float damage) {
        this.damage = damage;
    }

    public float getDamage() {
        return this.damage;
    }

    /**
     * 记录发射者的枢轴位置，用于子弹首刻补扫「枢轴→出弹口→下一刻」段。
     */
    public void setSpawnOrigin(@Nullable Vec3 origin) {
        this.spawnOriginPos = origin;
    }

    /**
     * 在生成瞬间立即沿 {@code from -> to} 做一次命中检测（含零距离重叠判定）。
     * <p>
     * 解决炮台与敌人紧贴/重叠时，出弹点落在目标碰撞箱边缘或下一刻目标位移导致子弹穿空的问题。
     *
     * @return 若已在生成瞬间命中并结算伤害（同时销毁子弹）则返回 {@code true}
     */
    public boolean tryImmediateSpawnHit(Vec3 from, Vec3 to) {
        if (this.getLevel().isClientSide || this.isRemoved()) {
            return false;
        }
        return tryHitOnPath(from, to);
    }

    private boolean tryHitOnPath(Vec3 from, Vec3 to) {
        if (TurretCounterArtilleryManager.tryInterceptOnBulletPath(this, from, to)) {
            return true;
        }
        MultipartHitScan.Hit hit = findTargetInPath(from, to);
        if (hit != null) {
            this.setPos(hit.position().x, hit.position().y, hit.position().z);
            dealDamageToTarget(hit);
            finishFlight();
            return true;
        }
        return false;
    }

    /** 删除包没有坐标。已生成的炮台子弹先向跟踪者同步终点，枢轴内瞬时命中无需发包。 */
    public void finishFlight() {
        if (isAddedToWorld() && getOwner() instanceof TurretConstructEntity && getLevel() instanceof ServerLevel server) {
            server.getChunkSource().broadcast(this, new ClientboundTeleportEntityPacket(this));
        }
        discard();
    }

    @Override
    protected boolean canHitEntity(Entity entity) {
        // 无物理模式：禁用原版实体碰撞，由自定义检测处理
        return false;
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        // noPhysics模式下不会触发，保留为空
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        // canHitEntity返回false不会触发，保留为空
    }

    @Override
    public void tick() {
        // 服务端：自定义实体碰撞检测（在移动前）
        if (!this.getLevel().isClientSide) {
            Vec3 currentPos = position();
            Vec3 scanStart = spawnOriginPos != null ? spawnOriginPos : currentPos;
            spawnOriginPos = null;
            if (tryHitOnPath(scanStart, currentPos.add(getDeltaMovement()))) return;
        }

        // 正常tick（noPhysics=true使子弹穿过方块）
        super.tick();

        // 3秒后销毁
        if (!this.getLevel().isClientSide && this.tickCount >= 60) {
            finishFlight();
        }

    }

    /**
     * 沿子弹路径寻找第一个可攻击的碰撞箱
     * <p>
     * 检测方式：射线从本刻位置到下一刻位置击中碰撞箱（路径预测；
     * 射线自本刻位置发出，天然覆盖本刻重叠情况）。
     * <p>
     * 多体节实体（末影龙/娜迦/九头蛇等）由 {@link MultipartHitScan} 逐个测体节：
     * 体节不注册进 level 实体列表，只测父实体 AABB 会打空伸出的头/颈/翅/尾/节段。
     */
    @Nullable
    private MultipartHitScan.Hit findTargetInPath(Vec3 currentPos, Vec3 nextPos) {
        return MultipartHitScan.findFirstOnPath(getLevel(), currentPos, nextPos,
                MultipartHitScan.DEFAULT_HITBOX_INFLATE, this::canDamageTarget);
    }

    // 仅当弹道实际相交时才查询构造体归属玩家和敌对关系。
    private boolean canDamageTarget(Entity target) {
        Entity owner = getOwner();
        if (target == owner) return false;
        if (owner instanceof AbstractConstructEntity construct && construct.getOwner() instanceof Player player) {
            return target != player && HostileTargetManager.shouldAttackPlayer(target, player);
        }
        return true;
    }

    /**
     * 对目标造成伤害（含指挥官易伤）
     * <p>
     * 命中体节时由体节自身结算（{@code hitbox.hurt}），保留各模组的体节倍率
     * （末影龙头部满伤、躯干/翼 1/4，娜迦节段 2/3 等）；父实体只用于记账
     * （伤害合并、击退标记、易伤）。
     * <p>
     * 伤害经次级伤害合并系统延迟施加（同类型伤害在时间窗口内累积合并，降低受击频率）。
     * 体节命中时合并键带上体节 ID，保证合并批次与施加时命中的碰撞箱一致
     * （同一头 boss 的不同体节不互相合并倍率）。
     */
    private void dealDamageToTarget(MultipartHitScan.Hit hit) {
        Entity owner = this.getOwner();
        LivingEntity target = hit.target();
        Entity hitbox = hit.hitbox();

        float damage = getDamage();
        String mergeType = hitbox == target
                ? "drone_bullet"
                : "drone_bullet:part:" + hitbox.getId();
        SecondaryDamageMerger.accumulate(target, mergeType, damage, (t, mergedDamage) -> {
            // 攻击前：清除无敌时间（清掉残留的原版无敌帧，保证本次伤害足额施加）
            t.invulnerableTime = 0;
            // 施加时攻击者恒为无人机本体（避免非致死时对玩家触发仇恨）：
            // 预估致死时由 ExecuteDamageHandler 取消原伤害并改用归属玩家的
            // 斩杀伤害源（execute_damage）完成最后一击
            LivingEntity droneCause = owner instanceof LivingEntity living ? living : null;
            DamageSource source = ModDamageSources.droneBullet(t.getLevel(), this, droneCause);
            KnockbackManager.withoutKnockback(t.getUUID(), () -> hitbox.hurt(source, mergedDamage));
            // 攻击后：清除无敌时间（清掉本次 hurt 写入的原版无敌帧，
            // 避免阻挡紧随其后的下一发子弹或玩家攻击）
            t.invulnerableTime = 0;

            if (owner instanceof DroneConstructEntity droneShooter && droneShooter.isCommanderDrone()) {
                GyBuses.INTERNAL.post(
                    new VulnerabilityApplyEvent(
                        "commander", Config.COMMANDER_VULNERABILITY.get().floatValue(), t, true
                    )
                );
            }
        });
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("fromDrone", this.fromDrone);
        tag.putFloat("damage", this.damage);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.fromDrone = tag.getBoolean("fromDrone");
        this.damage = tag.contains("damage") ? tag.getFloat("damage") : getBaseDamage();
        this.noPhysics = true;
        this.setNoGravity(true);
    }

}
