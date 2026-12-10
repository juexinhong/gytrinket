package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.entity.construct.AbstractConstruct;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 炮台构造体逻辑类
 * <p>
 * 高阶构造体：部署在玩家位置并原地悬停，持续对立体空间内（俯仰角 ±45° 内）的敌人高速倾泻火力，
 * 同时自身持续受到固定生命流失（仿照新星漂移炮台机制）。
 */
public class TurretConstruct extends AbstractConstruct {

    /** 实例键（来源物品 ID），非实例化路径为 null */
    @Nullable
    private final String instanceKey;

    public TurretConstruct(String constructId, LivingEntity owner, double maxHealth) {
        this(constructId, owner, maxHealth, null);
    }

    public TurretConstruct(String constructId, LivingEntity owner, double maxHealth,
                           @Nullable String instanceKey) {
        super(constructId, owner, maxHealth);
        this.instanceKey = instanceKey;
    }

    @Nullable
    public String getInstanceKey() {
        return instanceKey;
    }

    @Override
    public ConstructData createData(UUID entityUUID) {
        TurretConstructData data = new TurretConstructData(constructId, entityUUID, maxHealth);
        data.setInstanceKey(instanceKey);
        if (owner != null) {
            data.setVariantFlags(TurretVariantManager.getVariantFlags(owner.getUUID()));
        }
        return data;
    }

    @Override
    protected void spawnEntity() {
        Level level = owner.getLevel();
        if (level.isClientSide) return;

        TurretConstructEntity turret = new TurretConstructEntity(level, owner.getUUID(), this);
        turret.setVariantFlags(TurretVariantManager.getVariantFlags(owner.getUUID()));

        placeAtBuildPosition(turret, owner);
        turret.refreshConstructAttributes();
        turret.setHealth(turret.getMaxHealth());

        turret.startDeploymentFall();
        level.addFreshEntity(turret);
        entityUUID = turret.getUUID();

        ConstructManager.getInstance().registerConstructEntity(owner.getUUID(), constructId, turret);
    }

    static void placeAtBuildPosition(TurretConstructEntity turret, LivingEntity owner) {
        // 部署在玩家身前略上方悬停（面向玩家当前水平朝向，俯仰归零）
        float ownerYaw = owner.getYRot();
        double yawRad = Math.toRadians(ownerYaw);
        Vec3 forward = new Vec3(-Math.sin(yawRad), 0.0, Math.cos(yawRad));
        Vec3 spawnPos = owner.position().add(forward.scale(1.2)).add(0.0, 1.0, 0.0);

        turret.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
        turret.setYRot(ownerYaw);
        turret.setXRot(0.0F);
        turret.setYHeadRot(ownerYaw);
        turret.yBodyRot = ownerYaw;
        turret.yHeadRot = ownerYaw;
    }
}
