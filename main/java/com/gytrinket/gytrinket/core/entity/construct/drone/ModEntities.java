package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossEntity;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusProjectileEntity;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusMaelstromEntity;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusVenomSpitEntity;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructEntity;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMissileEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(
            ForgeRegistries.ENTITY_TYPES, gytrinket.MODID
    );

    public static final RegistryObject<EntityType<DroneConstructEntity>> DRONE_CONSTRUCT = ENTITIES.register(
            "drone_construct",
            () -> EntityType.Builder.<DroneConstructEntity>of(DroneConstructEntity::new, MobCategory.CREATURE)
                    .sized(0.8f, 0.8f)
                    .clientTrackingRange(8)
                    .updateInterval(3)
                    .build("drone_construct")
    );

    public static final RegistryObject<EntityType<DroneBullet>> DRONE_BULLET = ENTITIES.register(
            "drone_bullet",
            () -> EntityType.Builder.<DroneBullet>of(DroneBullet::new, MobCategory.MISC)
                    .sized(0.3f, 0.3f)
                    // 子弹可见距离约 77 格。两端逐刻模拟飞行，仅定期校正位置和速度。
                    .clientTrackingRange(8)
                    .updateInterval(4)
                    .fireImmune()
                    .build("drone_bullet")
    );

    public static final RegistryObject<EntityType<TurretConstructEntity>> TURRET_CONSTRUCT = ENTITIES.register(
            "turret_construct",
            () -> EntityType.Builder.<TurretConstructEntity>of(TurretConstructEntity::new, MobCategory.CREATURE)
                    .sized(2.2f, 0.85f)
                    .clientTrackingRange(8)
                    .updateInterval(2)
                    .build("turret_construct")
    );

    public static final RegistryObject<EntityType<TurretMissileEntity>> TURRET_MISSILE = ENTITIES.register(
            "turret_missile",
            () -> EntityType.Builder.<TurretMissileEntity>of(TurretMissileEntity::new, MobCategory.MISC)
                    .sized(0.32f, 0.32f)
                    .clientTrackingRange(64)
                    .updateInterval(1)
                    .fireImmune()
                    .build("turret_missile")
    );

    public static final RegistryObject<EntityType<DroneBeamProjectile>> DRONE_BEAM = ENTITIES.register(
            "drone_beam",
            () -> EntityType.Builder.<DroneBeamProjectile>of(DroneBeamProjectile::new, MobCategory.MISC)
                    .sized(0.1f, 0.1f)
                    .clientTrackingRange(64)
                    .updateInterval(1)
                    .fireImmune()
                    .build("drone_beam")
    );

    public static final RegistryObject<EntityType<ArmorShardEntity>> ARMOR_SHARD = ENTITIES.register(
            "armor_shard",
            () -> EntityType.Builder.<ArmorShardEntity>of(ArmorShardEntity::new, MobCategory.MISC)
                    .sized(0.25f, 0.25f)
                    .clientTrackingRange(8)
                    .updateInterval(1)
                    .build("armor_shard")
    );

    public static final RegistryObject<EntityType<SwarmConstructEntity>> SWARM_CONSTRUCT = ENTITIES.register(
            "swarm_construct",
            () -> EntityType.Builder.<SwarmConstructEntity>of(SwarmConstructEntity::new, MobCategory.CREATURE)
                    .sized(0.6f, 0.6f)
                    .clientTrackingRange(8)
                    .updateInterval(3)
                    .build("swarm_construct")
    );

    public static final RegistryObject<EntityType<WingmanConstructEntity>> WINGMAN_CONSTRUCT = ENTITIES.register(
            "wingman_construct",
            () -> EntityType.Builder.<WingmanConstructEntity>of(WingmanConstructEntity::new, MobCategory.CREATURE)
                    .sized(0.8f, 0.8f)
                    .clientTrackingRange(8)
                    .updateInterval(3)
                    .build("wingman_construct")
    );

    public static final RegistryObject<EntityType<ExplosiveProjectile>> EXPLOSIVE_PROJECTILE = ENTITIES.register(
            "explosive_projectile",
            () -> EntityType.Builder.<ExplosiveProjectile>of(ExplosiveProjectile::new, MobCategory.MISC)
                    .sized(0.3f, 0.3f)
                    .clientTrackingRange(64)
                    .updateInterval(1)
                    .fireImmune()
                    .build("explosive_projectile")
    );

    public static final RegistryObject<EntityType<GlaucusBossEntity>> GLAUCUS = ENTITIES.register(
            "glaucus",
            () -> EntityType.Builder.<GlaucusBossEntity>of(GlaucusBossEntity::new, MobCategory.MONSTER)
                    .sized(4.068f, 2.712f)
                    .clientTrackingRange(16)
                    .updateInterval(1)
                    .fireImmune()
                    .build("glaucus")
    );

    public static final RegistryObject<EntityType<GlaucusProjectileEntity>> GLAUCUS_PROJECTILE = ENTITIES.register(
            "glaucus_projectile",
            () -> EntityType.Builder.<GlaucusProjectileEntity>of(GlaucusProjectileEntity::new, MobCategory.MISC)
                    .sized(0.45f, 0.45f)
                    .clientTrackingRange(64)
                    .updateInterval(1)
                    .fireImmune()
                    .build("glaucus_projectile")
    );

    public static final RegistryObject<EntityType<GlaucusVenomSpitEntity>> GLAUCUS_VENOM_SPIT = ENTITIES.register(
            "glaucus_venom_spit",
            () -> EntityType.Builder.<GlaucusVenomSpitEntity>of(GlaucusVenomSpitEntity::new, MobCategory.MISC)
                    .sized(0.585f, 0.585f)
                    .clientTrackingRange(64)
                    .updateInterval(1)
                    .fireImmune()
                    .build("glaucus_venom_spit")
    );

    public static final RegistryObject<EntityType<GlaucusMaelstromEntity>> GLAUCUS_MAELSTROM = ENTITIES.register(
            "glaucus_maelstrom",
            () -> EntityType.Builder.<GlaucusMaelstromEntity>of(GlaucusMaelstromEntity::new, MobCategory.MISC)
                    .sized(2.1f, 2.1f)
                    .clientTrackingRange(64)
                    .updateInterval(2)
                    .fireImmune()
                    .build("glaucus_maelstrom")
    );

    public static void register(IEventBus modEventBus) {
        ENTITIES.register(modEventBus);
    }
}