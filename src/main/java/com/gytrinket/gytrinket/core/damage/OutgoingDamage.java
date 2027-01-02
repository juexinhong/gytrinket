package com.gytrinket.gytrinket.core.damage;

import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.InfuseManager;
import com.gytrinket.gytrinket.core.projectile.ConstructProjectile;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.ignite.IgniteManager;
import com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager;
import com.gytrinket.shared.combat.DamageModifiers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownTrident;

import java.util.UUID;

/** 玩家攻击先走通用攻击属性，再走近战或远程组。全局组只在受击者确定后计算。 */
public final class OutgoingDamage {
    private static final String TRIDENT_BASE = "gytrinket.ranged_base";
    private static final String TRIDENT_MULTIPLIER = "gytrinket.ranged_multiplier";

    private OutgoingDamage() {}

    /** 箭矢在发射时应用，其他间接伤害在命中时应用。近战的通用攻击力已经由原版属性提供。 */
    public static double ranged(UUID owner, double amount) {
        double attack = (amount + AttributeManager.getPlayerAttribute(owner, "attack_damage"))
                * AttributeManager.getGroupMultiplier(owner, "attack_damage");
        return AttributeManager.getDamageModifiers(owner).ranged(attack);
    }

    /** 原版投掷三叉戟在命中时自行计算固定伤害，不读取 AbstractArrow.baseDamage。 */
    public static void snapshotTrident(ThrownTrident trident, UUID owner) {
        DamageModifiers modifiers = AttributeManager.getDamageModifiers(owner);
        if (modifiers.rangedBase() == 0 && modifiers.rangedMultiplier() == 1) return;
        var tag = trident.getPersistentData();
        tag.putDouble(TRIDENT_BASE, modifiers.rangedBase());
        tag.putDouble(TRIDENT_MULTIPLIER, modifiers.rangedMultiplier());
    }

    private static boolean isForwardedOrSelf(DamageSource source) {
        var type = source.typeHolder().unwrapKey().orElse(null);
        return type == ModDamageTypes.FINAL_DAMAGE || type == ModDamageTypes.EXECUTE_DAMAGE
                || type == ModDamageTypes.CONSTRUCT_SELF_DAMAGE || type == ModDamageTypes.PLAYER_SELF_DAMAGE
                || type == ModDamageTypes.SHIELD_SELF_DAMAGE || type == ModDamageTypes.PROTOCOL_PLAYER_SELF_DAMAGE
                || type == ModDamageTypes.PROTOCOL_SHIELD_SELF_DAMAGE;
    }

    public static float specialize(Entity target, DamageSource source, float amount) {
        return InfuseManager.addDamage(target, source, weaponDamage(source, amount));
    }

    private static float weaponDamage(DamageSource source, float amount) {
        if (!(amount > 0) || !Float.isFinite(amount) || !(source.getEntity() instanceof ServerPlayer player)
                || isForwardedOrSelf(source) || source.is(DamageTypeTags.IS_EXPLOSION)) return amount;
        Entity direct = source.getDirectEntity();
        if (direct == player && source.is(DamageTypes.PLAYER_ATTACK)) {
            return AttributeManager.getDamageModifiers(player.getUUID()).melee(amount);
        }
        if (direct instanceof Player && !source.is(DamageTypeTags.IS_PROJECTILE)) return amount;
        if (direct instanceof Projectile projectile && ShieldTypeManager.isReflectedProjectile(projectile)) {
            return amount;
        }
        if (direct instanceof ThrownTrident trident) {
            var tag = trident.getPersistentData();
            if (!tag.contains(TRIDENT_MULTIPLIER)) return amount;
            return DamageModifiers.asDamage((amount + tag.getDouble(TRIDENT_BASE))
                    * tag.getDouble(TRIDENT_MULTIPLIER), amount);
        }
        if (direct instanceof AbstractArrow) return amount;
        return DamageModifiers.asDamage(ranged(player.getUUID(), amount), amount);
    }

    /** 构造体按所属玩家读取倍率，不把它的武器判作玩家自身的近战或远程。 */
    public static double globalMultiplier(Entity initiator) {
        UUID owner;
        if (initiator instanceof Player player) owner = player.getUUID();
        else if (initiator instanceof AbstractConstructEntity construct) owner = construct.getOwnerUUID();
        else return 1;
        if (owner == null) return 1;
        double multiplier = AttributeManager.getDamageModifiers(owner).globalMultiplier();
        return Double.isFinite(multiplier) ? Math.max(0, multiplier) : 1;
    }

    public static float global(Entity target, DamageSource source, float amount) {
        if (target instanceof Player || !(amount > 0) || !Float.isFinite(amount) || isForwardedOrSelf(source)) {
            return amount;
        }
        DamageSource original = source;
        Entity initiator = source.getEntity();
        if (target instanceof LivingEntity living) {
            // 模拟爆炸、能量波和虹吸会刻意隐去攻击者，归属窗口按目标和伤害源实例精确匹配。
            var attribution = DamageAttributionWindow.find(living, source);
            if (attribution != null) {
                initiator = attribution.player();
                original = attribution.original();
            } else if (initiator == null && source.is(ModDamageTypes.ON_FIRE_DAMAGE)) {
                initiator = IgniteManager.getCurrentIgniteInitiator(living);
            }
        }
        // 灼烧由 BurnData 按各来源的贡献分摊，两段无主伤害无需再乘。
        if ((initiator == null || initiator instanceof Projectile) && source.getDirectEntity() instanceof Projectile projectile) {
            initiator = projectile.getOwner();
        }
        double scale = globalMultiplier(initiator);
        if (original.getEntity() instanceof AbstractConstructEntity
                || original.getDirectEntity() instanceof ConstructProjectile
                || initiator instanceof AbstractConstructEntity) {
            scale *= SecondaryDamageMerger.constructMultiplier(target, source);
        }
        return DamageModifiers.asDamage(amount * scale, amount);
    }

    /** 供先于常规命中事件拦截的护盾和自行结算的非生物实体使用。 */
    public static float resolve(Entity target, DamageSource source, float amount) {
        return global(target, source, specialize(target, source, amount));
    }
}
