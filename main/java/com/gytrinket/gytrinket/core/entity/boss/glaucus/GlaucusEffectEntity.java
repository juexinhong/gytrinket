package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Non-projectile base entity for Glaucus persistent energy fields and flame waves (Maelstrom & Venom Spit),
 * so projectile-intercepting mechanics (e.g. counter-artillery, reflect shields) do not treat them as projectiles.
 */
abstract class GlaucusEffectEntity extends Entity implements TraceableEntity {
    @Nullable
    private UUID ownerUUID;
    @Nullable
    private Entity cachedOwner;
    private int ownerNetworkId;
    @Nullable
    private final GlaucusClientFlight visualFlight;

    protected GlaucusEffectEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.visualFlight = level.isClientSide ? new GlaucusClientFlight() : null;
    }

    public void setOwner(@Nullable Entity owner) {
        if (owner != null) {
            this.ownerUUID = owner.getUUID();
            this.cachedOwner = owner;
            this.ownerNetworkId = owner.getId();
        } else {
            this.ownerUUID = null;
            this.cachedOwner = null;
            this.ownerNetworkId = 0;
        }
    }

    @Override
    @Nullable
    public Entity getOwner() {
        if (this.cachedOwner != null && !this.cachedOwner.isRemoved()) {
            return this.cachedOwner;
        }
        if (this.ownerUUID != null && this.level() instanceof ServerLevel serverLevel) {
            this.cachedOwner = serverLevel.getEntity(this.ownerUUID);
            return this.cachedOwner;
        }
        if (this.ownerNetworkId != 0 && this.level().isClientSide) {
            Entity entity = this.level().getEntity(this.ownerNetworkId);
            if (entity != null) {
                this.cachedOwner = entity;
                return entity;
            }
        }
        return null;
    }

    protected int getOwnerNetworkId() {
        return this.ownerNetworkId;
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity entity) {
        Entity owner = this.getOwner();
        return new ClientboundAddEntityPacket(this, entity, owner == null ? 0 : owner.getId());
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        this.ownerNetworkId = packet.getData();
        Entity owner = this.level().getEntity(this.ownerNetworkId);
        if (owner != null) {
            this.setOwner(owner);
        }
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        if (this.visualFlight == null) {
            super.lerpTo(x, y, z, yaw, pitch, steps);
            return;
        }
        this.visualFlight.onLerpTo(x, y, z);
    }

    @Override
    public double lerpTargetX() {
        Vec3 pos = this.visualFlight != null ? this.visualFlight.networkPosition() : null;
        return pos != null ? pos.x : super.lerpTargetX();
    }

    @Override
    public double lerpTargetY() {
        Vec3 pos = this.visualFlight != null ? this.visualFlight.networkPosition() : null;
        return pos != null ? pos.y : super.lerpTargetY();
    }

    @Override
    public double lerpTargetZ() {
        Vec3 pos = this.visualFlight != null ? this.visualFlight.networkPosition() : null;
        return pos != null ? pos.z : super.lerpTargetZ();
    }

    protected final void tickClientFlight(float syncedSize, boolean moving) {
        if (this.visualFlight != null) {
            this.visualFlight.tick(this, syncedSize, moving, this::updateRotation);
        }
    }

    final Vec3 getRenderVelocity(float partialTick) {
        return this.visualFlight != null
                ? this.visualFlight.getRenderVelocity(this, partialTick) : this.getDeltaMovement();
    }

    protected final float interpolateVisualSize(float partialTick, float syncedSize) {
        return this.visualFlight != null
                ? this.visualFlight.interpolateVisualSize(partialTick, syncedSize) : syncedSize;
    }

    protected final void updateRotation() {
        GlaucusClientFlight.updateRotationFromVelocity(this);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUUID != null) {
            tag.putUUID("Owner", this.ownerUUID);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            this.ownerUUID = tag.getUUID("Owner");
            this.cachedOwner = null;
        }
    }
}
