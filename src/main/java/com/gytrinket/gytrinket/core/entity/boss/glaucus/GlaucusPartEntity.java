package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 蓝龙（Glaucus）多体节碰撞箱部件。
 * <p>
 * 通过 NeoForge {@link PartEntity} 暴露头部（弱点）与全长体节的精确三维受击箱，
 * 原生兼容原版近战/弓箭以及本模组的 {@code MultipartHitScan}（无人机/僚机/炮台/范围爆破）。
 */
public class GlaucusPartEntity extends PartEntity<GlaucusBossEntity> {

    public final String partName;
    /** 部位类别（头部 / 体节 / 悬浮鳍盘 / 悬浮鳍刺） */
    public final GlaucusKinematics.PartKind partKind;
    /** 对应体节索引；-1 表示头部，鳍盘/鳍刺为其所附着的体节索引（seg_2 / seg_8） */
    public final int segmentIndex;
    private final EntityDimensions dimensions;

    public GlaucusPartEntity(GlaucusBossEntity parent, String partName,
                             GlaucusKinematics.PartKind partKind, int segmentIndex,
                             float width, float height) {
        super(parent);
        this.partName = partName;
        this.partKind = partKind;
        this.segmentIndex = segmentIndex;
        this.dimensions = EntityDimensions.scalable(width, height);
        this.refreshDimensions();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    @Nullable
    public ItemStack getPickResult() {
        return this.getParent().getPickResult();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !this.isInvulnerableTo(source) && this.getParent().hurtFromPart(this, source, amount);
    }

    @Override
    public boolean is(Entity entity) {
        return this == entity || this.getParent() == entity;
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return this.dimensions;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
