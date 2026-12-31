package com.gytrinket.gytrinket.core.projectile;

import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** 原版 Owner 记录发射实体。另存发射时的玩家，避免炮台卸载、换主或玩家离线后误伤。 */
public abstract class ConstructProjectile extends ThrowableItemProjectile {
    @Nullable
    private UUID commander;

    protected ConstructProjectile(EntityType<? extends ConstructProjectile> type, Level level) {
        super(type, level);
    }

    protected ConstructProjectile(EntityType<? extends ConstructProjectile> type, LivingEntity shooter, Level level) {
        super(type, shooter, level);
        if (shooter instanceof AbstractConstructEntity construct) commander = construct.getOwnerUUID();
    }

    @Nullable
    protected final Player getOwnerPlayer() {
        if (commander == null) {
            // 兼容没有玩家字段的旧弹体及由指令设置的发射者。
            Entity shooter = getOwner();
            if (shooter instanceof Player player) return player;
            if (shooter instanceof AbstractConstructEntity construct) commander = construct.getOwnerUUID();
        }
        return commander == null ? null : getLevel().getPlayerByUUID(commander);
    }

    /** 发射时记录的玩家，同一次弹幕中的不同玩家不能互相过滤掉对方的构造体。 */
    @Nullable
    final UUID commanderId() {
        return commander;
    }

    protected final boolean hasCommander() {
        return commander != null;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (commander != null) tag.putUUID("gytrinketCommander", commander);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        commander = tag.hasUUID("gytrinketCommander") ? tag.getUUID("gytrinketCommander") : null;
    }
}
