package com.gy_mod.gy_trinket.core.special_effect.explosive_shield;

import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretVariantManager;
import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.defs.MechanicValueDefs;
import com.gy_mod.gy_trinket.core.attribute.AttributeManager;
import com.gy_mod.gy_trinket.core.shield.DisableSystem;
import com.gy_mod.gy_trinket.core.explosion.SimulatedExplosion;
import com.gy_mod.gy_trinket.core.entity.construct.HostileTargetManager;
import com.gy_mod.gy_trinket.core.defs.DefsManager;
import com.gy_mod.gy_trinket.core.shield_transfer.ShieldTransferManager;
import com.gy_mod.gy_trinket.event.ShieldBreakEvent;
import com.gy_mod.gy_trinket.gytrinket;
import com.gy_mod.gy_trinket.network.NetworkHandler;
import com.gy_mod.gy_trinket.storage.PlayerStoreUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class ExplosiveShieldEffect {

    @SubscribeEvent
    public static void onShieldBreak(ShieldBreakEvent event) {
        Player player = event.getPlayer();

        if (!hasExplosiveShieldItem(player)) {
            return;
        }

        List<LivingEntity> effectCenters;
        if (ShieldTransferManager.isShieldTransferEnabled(player.getUUID())) {
            // 护盾移植模式：在被保护实体位置触发（无受保护实体时玩家自身不触发）
            effectCenters = ShieldTransferManager.getProtectedEntities(player.getUUID(), player.level());
        } else {
            effectCenters = List.of(player);
        }

        double shieldEffectRadius = AttributeManager.getGroupAttribute(player.getUUID(), "shield_effect_radius");
        double baseRadius = DefsManager.resolveMechanicValue(player.getServer(), player.getUUID(),
                "explosive_shield_items", "radius", MechanicValueDefs.defaultValueOf("explosive_shield_items", "radius", 4));
        double radius = baseRadius * shieldEffectRadius;

        double shieldEffect = AttributeManager.getGroupAttribute(player.getUUID(), "shield_effect");
        double baseDamage = DefsManager.resolveMechanicValue(player.getServer(), player.getUUID(),
                "explosive_shield_items", "base_damage", MechanicValueDefs.defaultValueOf("explosive_shield_items", "base_damage", 10));
        float damage = (float)(baseDamage * shieldEffect);

        for (LivingEntity effectCenter : effectCenters) {
            if (effectCenter == null || !effectCenter.isAlive()) {
                continue;
            }

            if (effectCenter.level() instanceof ServerLevel serverLevel) {
                NetworkHandler.sendExplosiveShieldFlashToAll(serverLevel, effectCenter);
            }

            DamageSource damageSource = effectCenter.damageSources().explosion(effectCenter, player);

            var defense = TurretVariantManager.pointDefenseShield(effectCenter);
            double centerRadius = radius * defense.radius();
            float centerDamage = (float) (damage * defense.power());
            SimulatedExplosion.execute(
                    effectCenter.level(),
                    effectCenter.position(),
                    centerRadius,
                    centerDamage,
                    damageSource,
                    entity -> entity instanceof Mob mob && !mob.isDeadOrDying()
                            && HostileTargetManager.shouldAttackPlayer(mob, player),
                    false,
                    player
            );
        }
    }

    private static boolean hasExplosiveShieldItem(Player player) {
        // 已装备物品 = 光点核心存储 + Curios 饰品栏（光点核心内容扩展）
        for (ItemStack stack : PlayerStoreUtils.getAllEquippedStacks(player)) {
            if (!stack.isEmpty()) {
                if (!DisableSystem.isItemDisabled(player.getUUID(), stack) && Config.isExplosiveShieldItem(stack.getItem())) {
                    return true;
                }
            }
        }
        return false;
    }
}