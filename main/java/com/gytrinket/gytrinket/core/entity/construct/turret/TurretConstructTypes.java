package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.ConstructCategory;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.IEntityRestorer;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * 炮台构造体类型注册
 */
public class TurretConstructTypes {
    public static final String TURRET = "turret";

    public static void register() {
        ConstructManager manager = ConstructManager.getInstance();

        manager.registerConstructType(ConstructType.builder(TURRET)
                .name("炮台")
                .categories(ConstructCategory.createOtherCategories(ConstructCategory.Tier.ADVANCED))
                .tags(Set.of("turret"))
                .buildTime((int) MechanicValueDefs.defaultValueOf(
                        TurretInstanceParams.MECHANIC_SET,
                        TurretInstanceParams.KEY_BUILD_TIME,
                        TurretInstanceParams.DEFAULT_BUILD_TIME))
                .maxHealth(MechanicValueDefs.defaultValueOf(
                        TurretInstanceParams.MECHANIC_SET,
                        TurretInstanceParams.KEY_BASE_HEALTH,
                        TurretInstanceParams.DEFAULT_BASE_HEALTH))
                .maxCount((int) MechanicValueDefs.defaultValueOf(
                        TurretInstanceParams.MECHANIC_SET,
                        TurretInstanceParams.KEY_BASE_COUNT,
                        TurretInstanceParams.DEFAULT_BASE_COUNT))
                .constructFactory((player, type) -> createTurretConstruct(player, type, null))
                .entityRestorer(new TurretEntityRestorer())
                .build());
    }

    public static TurretConstruct createTurretConstruct(Player player,
                                                        @Nullable ConstructType type,
                                                        @Nullable String instanceKey) {
        double maxHealth = type != null ? type.getMaxHealth()
                : MechanicValueDefs.defaultValueOf(
                        TurretInstanceParams.MECHANIC_SET,
                        TurretInstanceParams.KEY_BASE_HEALTH,
                        TurretInstanceParams.DEFAULT_BASE_HEALTH);
        return new TurretConstruct(TURRET, player, maxHealth, instanceKey);
    }

    private static class TurretEntityRestorer implements IEntityRestorer {
        @Override
        public Entity restore(ServerPlayer player, ConstructData data, ServerLevel level) {
            if (!(data instanceof TurretConstructData turretData)) return null;

            String instanceKey = turretData.getInstanceKey();
            if (instanceKey == null) return null;

            TurretConstructEntity turretEntity = new TurretConstructEntity(ModEntities.TURRET_CONSTRUCT.get(), level);

            String currentDimension = player.getLevel().dimension().location().toString();
            if (turretData.hasPosition() && turretData.getDimension().equals(currentDimension)) {
                turretEntity.setPos(turretData.getPosX(), turretData.getPosY(), turretData.getPosZ());
            } else {
                // 待机期间新构建完成的炮台（无旧坐标）或跨维度恢复：部署在玩家身前略上方并对齐玩家朝向
                float ownerYaw = player.getYRot();
                double yawRad = Math.toRadians(ownerYaw);
                Vec3 forward = new Vec3(-Math.sin(yawRad), 0.0, Math.cos(yawRad));
                Vec3 spawnPos = player.position().add(forward.scale(1.2)).add(0.0, 1.0, 0.0);
                turretEntity.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
                turretEntity.setYRot(ownerYaw);
                turretEntity.setXRot(0.0F);
                turretEntity.setYHeadRot(ownerYaw);
                turretEntity.yBodyRot = ownerYaw;
                turretEntity.yHeadRot = ownerYaw;
            }

            turretEntity.setOwnerUUID(player.getUUID());
            turretEntity.setInstanceKey(instanceKey);
            boolean hasLiveFlags = TurretVariantManager.hasCachedVariantFlags(player.getUUID());
            int currentFlags = TurretVariantManager.getVariantFlags(player.getUUID());
            turretEntity.setVariantFlags(hasLiveFlags ? currentFlags : turretData.getVariantFlags());
            turretEntity.refreshConstructAttributes();

            float healthRatio = (float) turretData.getHealthRatio();
            float newMaxHealth = turretEntity.getMaxHealth();
            turretEntity.setHealth(newMaxHealth * healthRatio);

            level.addFreshEntity(turretEntity);
            turretData.setEntityUUID(turretEntity.getUUID());
            return turretEntity;
        }
    }
}
