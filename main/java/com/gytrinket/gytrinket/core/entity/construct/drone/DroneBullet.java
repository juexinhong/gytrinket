package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.gytrinket.core.projectile.ConstructFlightBoundary;
import com.gytrinket.gytrinket.bootstrap.GyBuses;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretCounterArtilleryManager;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import com.gytrinket.gytrinket.core.projectile.ConstructShot;
import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityApplyEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 无人机子弹
 * <p>
 * 无人机发射的弹射物实体，对碰撞到的实体造成固定伤害。
 * 无物理模式：子弹穿过方块，每刻自行检测实体碰撞。
 */
public class DroneBullet extends ConstructShot {
    /** 子弹基础伤害（实际值由物品级 base_damage 决定） */
    public static float getBaseDamage() {
        return (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "base_damage", 0.3);
    }

    // 伤害和来源只参与服务端结算与存档，无需随每发子弹同步到客户端。
    private float damage;
    private double burstScale;

    private boolean fromDrone;

    /** 可选的发射者枢轴起点：首刻射线从该点起扫，覆盖「枢轴→炮口→下一刻」全链路，杜绝贴脸盲区 */
    @Nullable
    private Vec3 spawnOriginPos;

    public DroneBullet(EntityType<? extends DroneBullet> type, Level level) {
        super(type, level);
        this.damage = getBaseDamage();
    }

    public DroneBullet(Level level, LivingEntity owner) {
        this(level, owner, getBaseDamage());
    }

    public DroneBullet(Level level, LivingEntity owner, float damage) {
        super(ModEntities.DRONE_BULLET.get(), owner, level);
        this.fromDrone = true;
        this.damage = damage;
    }

    @Override
    protected Item getDefaultItem() {
        return net.minecraft.world.item.Items.IRON_NUGGET;
    }

    public void setBurstScale(double scale) {
        this.burstScale = scale;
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
        if (getLevel() instanceof ServerLevel world) {
            double fraction = ConstructFlightBoundary.limit(world, from, to.subtract(from));
            var cache = ConstructShotBatch.muzzleCandidates(world, this);
            if (fraction < 1.0D) {
                if (fraction > 0 && tryHitOnPath(from, from.lerp(to, fraction), cache)) return true;
                discard();
                return false;
            }
            return tryHitOnPath(from, to, cache);
        }
        return false;
    }

    private boolean tryHitOnPath(Vec3 from, Vec3 to, @Nullable MultipartHitScan.PathCandidates cache) {
        if (TurretCounterArtilleryManager.tryInterceptOnBulletPath(this, from, to)) {
            return true;
        }
        MultipartHitScan.Hit hit = findTargetInPath(from, to, cache);
        if (hit != null) {
            this.setPos(hit.position().x, hit.position().y, hit.position().z);
            dealDamageToTarget(hit);
            finishFlight();
            return true;
        }
        return false;
    }

    /** 仅兼容旧存档中的炮台弹实体。批量弹由 ConstructShotBatch 统一通知终点。 */
    @Override
    public void finishFlight() {
        if (isAddedToWorld() && getOwner() instanceof TurretConstructEntity && getLevel() instanceof ServerLevel server) {
            server.getChunkSource().broadcast(this, new ClientboundTeleportEntityPacket(this));
        }
        discard();
    }

    @Override
    protected boolean hitOnPath(Vec3 end, @Nullable MultipartHitScan.PathCandidates cache) {
        Vec3 start = spawnOriginPos != null ? spawnOriginPos : position();
        spawnOriginPos = null;
        return tryHitOnPath(start, end, cache);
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
        boolean commander = owner instanceof DroneConstructEntity drone && drone.isCommanderDrone();
        String type = commander ? "commander_bullet" : owner instanceof TurretConstructEntity ? "turret_bullet" : "drone_bullet";
        String mergeType = hitbox == target ? type : type + ":part:" + hitbox.getId();
        SecondaryDamageMerger.accumulate(target, mergeType, damage, owner, burstScale, (t, mergedDamage) -> {
            // 攻击前：清除无敌时间（清掉残留的原版无敌帧，保证本次伤害足额施加）
            t.invulnerableTime = 0;
            // 施加时攻击者恒为无人机本体（避免非致死时对玩家触发仇恨）：
            // 仅在死亡结算时由 ExecuteDamageHandler 将击杀归属玩家。
            LivingEntity droneCause = owner instanceof LivingEntity living ? living : null;
            DamageSource source = ModDamageSources.droneBullet(t.getLevel(), this, droneCause);
            KnockbackManager.withoutKnockback(t.getUUID(), () -> SecondaryDamageMerger.hurt(hitbox, source, mergedDamage));
            // 攻击后：清除无敌时间（清掉本次 hurt 写入的原版无敌帧，
            // 避免阻挡紧随其后的下一发子弹或玩家攻击）
            t.invulnerableTime = 0;

            if (commander) {
                GyBuses.INTERNAL.post(
                    new VulnerabilityApplyEvent(
                        "commander", Config.COMMANDER_VULNERABILITY.get().floatValue(), t, true
                    )
                );
            }
        });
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
