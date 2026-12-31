package com.gytrinket.portableturret;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

public final class TurretBullet extends ThrowableItemProjectile {
    static final ResourceKey<DamageType> TURRET_SHOT =
            ResourceKey.create(Registries.DAMAGE_TYPE, PortableTurretMod.id("turret_shot"));
    private static final int LIFETIME_TICKS = 60;

    private float damage = (float) PortableTurret.BASE_DAMAGE;
    @Nullable
    private Vec3 spawnOrigin;

    public TurretBullet(EntityType<? extends TurretBullet> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    TurretBullet(Level level, PortableTurret turret, float damage) {
        this(PortableTurretMod.BULLET.get(), level);
        setOwner(turret);
        this.damage = damage;
    }

    float getDamage() {
        return damage;
    }

    void setSpawnOrigin(Vec3 origin) {
        spawnOrigin = origin;
    }

    // 扫掠和原版位移必须使用同一速度，水流不能把已检查的路径推过区块边界。
    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public void onAboveBubbleCol(boolean downwards) {}

    @Override
    public void onInsideBubbleColumn(boolean downwards) {}

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level() instanceof ServerLevel server) ProjectileLifecycle.track(server, this);
    }

    boolean tryImmediateSpawnHit(Vec3 from, Vec3 to) {
        if (level() instanceof ServerLevel server) {
            double fraction = ConstructFlightBoundary.limit(server, from, to.subtract(from));
            if (fraction < 1.0D) {
                if (fraction <= 0 || !hitOnPath(from, from.lerp(to, fraction))) discard();
                return true;
            }
        }
        return hitOnPath(from, to);
    }

    private boolean hitOnPath(Vec3 from, Vec3 to) {
        if (TurretCounterArtilleryManager.tryInterceptOnBulletPath(this, from, to)) {
            return true;
        }
        Entity turret = getOwner();
        Player player = turret instanceof PortableTurret portableTurret ? portableTurret.getOwner() : null;
        MultipartHitScan.Hit hit = MultipartHitScan.findFirstOnPath(level(), from, to,
                MultipartHitScan.DEFAULT_HITBOX_INFLATE,
                entity -> entity instanceof LivingEntity target && TurretTargets.isTarget(target, player));
        if (hit == null) return false;

        setPos(hit.position());
        String mergeType = hit.hitbox() == hit.target() ? "turret_shot" : "turret_shot:part:" + hit.hitbox().getId();
        SecondaryDamageMerger.accumulate(hit.target(), mergeType, damage, turret, (target, mergedDamage) -> {
            target.invulnerableTime = 0;
            try {
                SecondaryDamageMerger.hurt(hit.hitbox(),
                        target.damageSources().source(TURRET_SHOT, this, turret), mergedDamage);
            } finally {
                target.invulnerableTime = 0;
            }
        });
        finishFlight();
        return true;
    }

    @Override
    protected Item getDefaultItem() {
        return Items.IRON_NUGGET;
    }

    /** 删除包没有坐标。已生成的炮台子弹先向跟踪者同步终点，枢轴内瞬时命中无需发包。 */
    public void finishFlight() {
        if (isAddedToLevel() && level() instanceof ServerLevel server) {
            server.getChunkSource().broadcast(this, new ClientboundTeleportEntityPacket(this));
        }
        discard();
    }

    @Override
    protected boolean canHitEntity(Entity entity) {
        return false;
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        // Sub-tick swept hits use the same wall-passing path as the original turret.
    }

    @Override
    public void tick() {
        if (!level().isClientSide) {
            Vec3 pos = position();
            Vec3 start = spawnOrigin == null ? pos : spawnOrigin;
            spawnOrigin = null;
            if (tryImmediateSpawnHit(start, pos.add(getDeltaMovement()))) return;
        }

        super.tick();
        if (!level().isClientSide && tickCount >= LIFETIME_TICKS) {
            finishFlight();
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("Damage", damage);
        tag.putInt("Age", tickCount);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Damage")) damage = tag.getFloat("Damage");
        tickCount = tag.getInt("Age");
        setNoGravity(true);
    }
}
