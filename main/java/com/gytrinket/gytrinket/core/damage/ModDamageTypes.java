package com.gytrinket.gytrinket.core.damage;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 模组自定义伤害类型注册表
 * <p>
 * 该类负责定义和注册模组的所有自定义伤害类型。
 * 伤害类型用于区分不同的伤害来源，影响伤害的计算、处理和显示方式。
 * <p>
 * 已注册的伤害类型：
 * <ul>
 *   <li>{@link #SHIELD_SELF_DAMAGE} - 护盾自伤</li>
 *   <li>{@link #PLAYER_SELF_DAMAGE} - 玩家自伤</li>
 *   <li>{@link #FINAL_DAMAGE} - 最终伤害（用于绕过护盾的伤害）</li>
 *   <li>{@link #BURN_DAMAGE} - 灼烧伤害</li>
 *   <li>{@link #ON_FIRE_DAMAGE} - 点燃伤害</li>
 *   <li>{@link #INSTANT_DAMAGE} - 瞬时伤害</li>
 *   <li>{@link #PROTOCOL_SHIELD_SELF_DAMAGE} - 协议护盾自伤</li>
 *   <li>{@link #PROTOCOL_PLAYER_SELF_DAMAGE} - 协议玩家自伤</li>
 *   <li>{@link #SWARM_DAMAGE} - 蜂群电弧伤害</li>
 *   <li>{@link #EXECUTE_DAMAGE} - 斩杀伤害（致命一击，归属玩家，穿透护甲/魔法保护/抗性）</li>
 * </ul>
 * <p>
 * 每个伤害类型都需要对应的JSON数据文件，位于：
 * {@code resources/data/gytrinket/damage_type/}
 *
 * @see DamageSource
 */
public class ModDamageTypes {

    /** 命名空间，用于资源定位 */
    public static final String NAMESPACE = "gytrinket";

    // ==================== 伤害类型注册 ====================

    /** 护盾自伤 */
    public static final ResourceKey<DamageType> SHIELD_SELF_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "shield_self_damage")
    );

    /** 玩家自伤 */
    public static final ResourceKey<DamageType> PLAYER_SELF_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "player_self_damage")
    );

    /** 最终伤害（用于绕过护盾等特殊处理的伤害） */
    public static final ResourceKey<DamageType> FINAL_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "final_damage")
    );

    /** 灼烧伤害 */
    public static final ResourceKey<DamageType> BURN_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "burn_damage")
    );

    /** 点燃伤害 */
    public static final ResourceKey<DamageType> ON_FIRE_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "on_fire_damage")
    );

    /** 瞬时伤害 */
    public static final ResourceKey<DamageType> INSTANT_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "instant_damage")
    );

    /** 协议护盾自伤 */
    public static final ResourceKey<DamageType> PROTOCOL_SHIELD_SELF_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "protocol_shield_self_damage")
    );

    /** 协议玩家自伤 */
    public static final ResourceKey<DamageType> PROTOCOL_PLAYER_SELF_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "protocol_player_self_damage")
    );

    /** 无人机子弹伤害 */
    public static final ResourceKey<DamageType> DRONE_BULLET = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "drone_bullet")
    );

    /** 虹吸伤害 */
    public static final ResourceKey<DamageType> SIPHON_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "siphon_damage")
    );

    /** 构造体自伤（炉心融解模块） */
    public static final ResourceKey<DamageType> CONSTRUCT_SELF_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "construct_self_damage")
    );

    /** 蜂群电弧伤害 */
    public static final ResourceKey<DamageType> SWARM_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "swarm_damage")
    );

    /** 斩杀伤害（致命一击，归属玩家，穿透护甲/魔法保护/抗性） */
    public static final ResourceKey<DamageType> EXECUTE_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "execute_damage")
    );

    /** 陨石撞击伤害（玩家/生物被陨石撞到，以及陨石自身受到的碰撞伤害） */
    public static final ResourceKey<DamageType> METEOR_IMPACT = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "meteor_impact")
    );

    /** 蓝龙持续领域高频静默伤害（追踪漩涡 / 蛇形火焰弹，无受击音效/红闪/镜头抖动/击退，绕过原版无敌帧） */
    public static final ResourceKey<DamageType> GLAUCUS_AOE_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "glaucus_aoe_damage")
    );

    public static final ResourceKey<DamageType> GLAUCUS_DART_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(NAMESPACE, "glaucus_dart_damage")
    );

    // ==================== 伤害来源创建方法 ====================

    /**
     * 创建护盾自伤伤害来源
     *
     * @param level 世界
     * @return 护盾自伤伤害来源
     */
    public static DamageSource getShieldSelfDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SHIELD_SELF_DAMAGE)
        );
    }

    /**
     * 创建玩家自伤伤害来源
     *
     * @param level 世界
     * @return 玩家自伤伤害来源
     */
    public static DamageSource getPlayerSelfDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(PLAYER_SELF_DAMAGE)
        );
    }

    /**
     * 创建最终伤害来源（无直接实体）
     *
     * @param level 世界
     * @return 最终伤害来源
     */
    public static DamageSource getFinalDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(FINAL_DAMAGE)
        );
    }

    /**
     * 创建最终伤害来源（带直接实体）
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体（如弹射物）
     * @return 最终伤害来源
     */
    public static DamageSource getFinalDamageSource(Level level, @Nullable Entity directEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(FINAL_DAMAGE),
                directEntity
        );
    }

    /**
     * 创建最终伤害来源（带直接实体和攻击实体）
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体（如弹射物）
     * @param causingEntity 攻击实体（如发射者）
     * @return 最终伤害来源
     */
    public static DamageSource getFinalDamageSource(Level level, @Nullable Entity directEntity, @Nullable Entity causingEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(FINAL_DAMAGE),
                directEntity,
                causingEntity
        );
    }

    /**
     * 创建灼烧伤害来源
     *
     * @param level 世界
     * @return 灼烧伤害来源
     */
    public static DamageSource getBurnDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(BURN_DAMAGE)
        );
    }

    /**
     * 创建灼烧伤害来源（带直接实体）
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体
     * @return 灼烧伤害来源
     */
    public static DamageSource getBurnDamageSource(Level level, @Nullable Entity directEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(BURN_DAMAGE),
                directEntity
        );
    }

    /**
     * 创建点燃伤害来源
     *
     * @param level 世界
     * @return 点燃伤害来源
     */
    public static DamageSource getOnFireDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ON_FIRE_DAMAGE)
        );
    }

    /**
     * 创建点燃伤害来源（带直接实体）
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体
     * @return 点燃伤害来源
     */
    public static DamageSource getOnFireDamageSource(Level level, @Nullable Entity directEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ON_FIRE_DAMAGE),
                directEntity
        );
    }

    /**
     * 创建瞬时伤害来源
     *
     * @param level 世界
     * @return 瞬时伤害来源
     */
    public static DamageSource getInstantDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(INSTANT_DAMAGE)
        );
    }

    /**
     * 创建瞬时伤害来源（带直接实体）
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体
     * @return 瞬时伤害来源
     */
    public static DamageSource getInstantDamageSource(Level level, @Nullable Entity directEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(INSTANT_DAMAGE),
                directEntity
        );
    }

    /**
     * 创建协议护盾自伤伤害来源
     *
     * @param level 世界
     * @return 协议护盾自伤伤害来源
     */
    public static DamageSource getProtocolShieldSelfDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(PROTOCOL_SHIELD_SELF_DAMAGE)
        );
    }

    /**
     * 创建协议护盾自伤伤害来源（带直接实体）
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体
     * @return 协议护盾自伤伤害来源
     */
    public static DamageSource getProtocolShieldSelfDamageSource(Level level, @Nullable Entity directEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(PROTOCOL_SHIELD_SELF_DAMAGE),
                directEntity
        );
    }

    /**
     * 创建协议玩家自伤伤害来源
     *
     * @param level 世界
     * @return 协议玩家自伤伤害来源
     */
    public static DamageSource getProtocolPlayerSelfDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(PROTOCOL_PLAYER_SELF_DAMAGE)
        );
    }

    /**
     * 创建协议玩家自伤伤害来源（带直接实体）
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体
     * @return 协议玩家自伤伤害来源
     */
    public static DamageSource getProtocolPlayerSelfDamageSource(Level level, @Nullable Entity directEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(PROTOCOL_PLAYER_SELF_DAMAGE),
                directEntity
        );
    }

    /**
     * 创建无人机子弹伤害来源
     *
     * @param level 世界
     * @param directEntity 直接造成伤害的实体（子弹）
     * @param causingEntity 攻击实体（无人机）
     * @return 无人机子弹伤害来源
     */
    public static DamageSource getDroneBulletDamageSource(Level level, @Nullable Entity directEntity, @Nullable Entity causingEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DRONE_BULLET),
                directEntity,
                causingEntity
        );
    }

    public static DamageSource getSiphonDamageSource(Level level, @Nullable Entity causingEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SIPHON_DAMAGE),
                causingEntity,
                causingEntity
        );
    }

    /**
     * 创建构造体自伤伤害来源（炉心融解模块，无直接攻击者）
     */
    public static DamageSource getConstructSelfDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(CONSTRUCT_SELF_DAMAGE)
        );
    }

    /**
     * 创建蜂群电弧伤害来源（直接实体与攻击实体均为蜂群构造体）
     *
     * @param level         世界
     * @param causingEntity 蜂群构造体实体
     * @return 蜂群电弧伤害来源
     */
    public static DamageSource getSwarmDamageSource(Level level, Entity causingEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SWARM_DAMAGE),
                causingEntity,
                causingEntity
        );
    }

    /**
     * 创建斩杀伤害来源（直接实体与攻击实体均为归属玩家）
     * <p>
     * {@link DamageSource#getEntity()} 返回归属玩家，供其他模组的
     * "玩家击杀"判定使用；伤害类型加入 bypasses_armor / bypasses_resistance /
     * bypasses_enchantments 标签，穿透护甲、魔法保护（附魔保护）与抗性效果。
     *
     * @param level  世界
     * @param player 归属玩家
     * @return 斩杀伤害来源
     */
    public static DamageSource getExecuteDamageSource(Level level, Player player) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(EXECUTE_DAMAGE),
                player,
                player
        );
    }

    /**
     * 创建陨石撞击伤害来源。
     * <p>
     * 直接实体与攻击实体都用陨石本身，以便死亡消息显示“被陨石撞击”。
     */
    public static DamageSource getMeteorImpactDamageSource(Level level, Entity meteor) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(METEOR_IMPACT),
                meteor,
                meteor
        );
    }

    /**
     * 创建蓝龙持续领域高频静默伤害来源（漩涡与蛇形火焰共用，对应《新星漂移》oEnemyAoE）。
     */
    public static DamageSource getGlaucusAoeDamageSource(Level level, @Nullable Entity directEntity, @Nullable Entity causingEntity) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(GLAUCUS_AOE_DAMAGE),
                directEntity,
                causingEntity
        );
    }

    public static DamageSource getGlaucusDartDamageSource(Level level, Entity projectile, @Nullable Entity owner) {
        return new DamageSource(
                level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(GLAUCUS_DART_DAMAGE),
                projectile,
                owner
        );
    }
}
