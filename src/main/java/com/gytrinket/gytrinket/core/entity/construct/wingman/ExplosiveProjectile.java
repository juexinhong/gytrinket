package com.gytrinket.gytrinket.core.entity.construct.wingman;

import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.SecondaryDamageMerger;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModDamageSources;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.explosion.EnergyWaveExplosion;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import com.gytrinket.gytrinket.core.projectile.ConstructShot;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 爆破弹实体
 * <p>
 * 僚机发射的弹射物，命中实体造成伤害。
 * 销毁时沿飞行方向产生能量波。
 * 无物理模式：穿墙，自行实现碰撞检测。
 */
public class ExplosiveProjectile extends ConstructShot {

    private static final double BASE_SPLASH_LENGTH = 1.5D;

    private float damage;
    private double overflowDamageMultiplier = 1.0D;

    public ExplosiveProjectile(EntityType<? extends ExplosiveProjectile> type, Level level) {
        super(type, level);
        this.damage = (float) MechanicValueDefs.defaultValueOf("wingman_module_items", "base_damage", 0.5);
    }

    public ExplosiveProjectile(Level level, LivingEntity owner, float damage) {
        this(level, owner, damage, 1.0D);
    }

    /** 直击与爆炸有不同的基础伤害，共享发射时的攻速溢出倍率。 */
    public ExplosiveProjectile(Level level, LivingEntity owner, float baseDamage, double overflow) {
        super(ModEntities.EXPLOSIVE_PROJECTILE.get(), owner, level);
        overflowDamageMultiplier = overflow;
        damage = (float) Math.min(Float.MAX_VALUE, baseDamage * overflow);
    }

    @Override
    protected Item getDefaultItem() {
        return net.minecraft.world.item.Items.FIRE_CHARGE;
    }

    public static boolean hasShockwave(@Nullable Player owner) {
        return owner != null && PlayerStoreUtils.hasActiveItem(owner, Config::isShockwaveModuleItem);
    }

    /** 能量波应用玩家爆炸范围属性前的溅射长度，物品提示共用此计算。 */
    public static double splashLength(boolean shockwave) {
        return shockwave ? BASE_SPLASH_LENGTH * Config.getWingmanShockwaveSplashLengthMultiplier()
                : BASE_SPLASH_LENGTH;
    }

    public float getDamage() {
        return damage;
    }

    public void setDamage(float damage) {
        this.damage = damage;
    }

    /**
     * 创建带有守卫阵列仇恨集中的伤害源
     */
    private DamageSource createDamageSourceWithGuardAggro() {
        Entity owner = this.getOwner();
        if (owner instanceof LivingEntity livingOwner) {
            return ModDamageSources.droneBulletWithGuardAggro(this.level(), this, livingOwner);
        }
        return this.damageSources().thrown(this, owner);
    }

    @Override
    protected boolean hitOnPath(Vec3 end, @Nullable MultipartHitScan.PathCandidates cache) {
        MultipartHitScan.Hit hit = findTargetInPath(position(), end, cache);
        if (hit == null) return false;
        setPos(hit.position());
        dealDamageToTarget(hit);
        finishFlight();
        return true;
    }

    /**
     * 对目标造成伤害，并移除无敌时间以确保多枚爆破弹都能命中。
     * <p>
     * 命中体节时由体节自身结算（{@code hitbox.hurt}），保留各模组的体节倍率
     * （末影龙头部满伤、躯干/翼 1/4，娜迦节段 2/3 等）；父实体只用于记账。
     * 合并键带上体节 ID，保证合并批次与施加时命中的碰撞箱一致。
     */
    private void dealDamageToTarget(MultipartHitScan.Hit hit) {
        LivingEntity target = hit.target();
        Entity hitbox = hit.hitbox();

        DamageSource source = createDamageSourceWithGuardAggro();
        String mergeType = hitbox == target
                ? "explosive_shell"
                : "explosive_shell:part:" + hitbox.getId();
        SecondaryDamageMerger.accumulate(target, mergeType, damage, getOwner(), (t, mergedDamage) -> {
            t.invulnerableTime = 0;
            KnockbackManager.withoutKnockback(t.getUUID(), () -> SecondaryDamageMerger.hurt(hitbox, source, mergedDamage));
            t.invulnerableTime = 0;
        });
    }

    /**
     * 销毁时产生能量波爆炸（方向为爆破弹飞行方向，溅射长度1.5格）
     * 若玩家拥有震撼弹模块，伤害和溅射长度提升
     */
    @Override
    public void finishFlight() {
        if (!this.level().isClientSide) {
            Vec3 explosionCenter = this.position();
            double explosionDamage = Config.getWingmanExplosionDamage() * overflowDamageMultiplier;
            Vec3 splashDirection = this.getDeltaMovement();

            Player ownerPlayer = getOwnerPlayer();

            boolean shockwave = hasShockwave(ownerPlayer);
            if (shockwave) {
                explosionDamage *= Config.getWingmanShockwaveDamageMultiplier();
            }
            double splashLength = splashLength(shockwave);

            // 爆炸伤害归属僚机（非斩杀时）；斩杀时由 EnergyWaveExplosion 内部切换为玩家归属
            Entity owner = this.getOwner();
            DamageSource damageSource;
            if (owner instanceof LivingEntity livingOwner) {
                damageSource = this.damageSources().explosion(this, livingOwner);
            } else {
                damageSource = this.damageSources().explosion(this, owner);
            }

            EnergyWaveExplosion.execute(
                this.level(),
                explosionCenter,
                splashDirection,
                splashLength,
                (float) Math.min(Float.MAX_VALUE, explosionDamage),
                damageSource,
                entity -> entity.isAlive()
                        && !(entity instanceof Player)
                        && entity instanceof LivingEntity
                        && !(entity instanceof DroneConstructEntity)
                        && !(entity instanceof WingmanConstructEntity)
                        && (ownerPlayer != null ? HostileTargetManager.shouldAttackPlayer(entity, ownerPlayer) : !hasCommander()),
                true,
                ownerPlayer,
                null,
                true,
                0.0,
                "energy_wave"
            );
        }

        this.discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("damage", this.damage);
        tag.putDouble("overflowDamageMultiplier", overflowDamageMultiplier);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.damage = tag.getFloat("damage");
        double overflow = tag.getDouble("overflowDamageMultiplier");
        overflowDamageMultiplier = Double.isFinite(overflow) && overflow >= 1.0D ? overflow : 1.0D;
        this.noPhysics = true;
        this.setNoGravity(true);
    }
}
