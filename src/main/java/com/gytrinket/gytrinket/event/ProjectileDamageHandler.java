package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.InfuseManager;
import com.gytrinket.gytrinket.core.damage.OutgoingDamage;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackManager;
import com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * 箭矢只在新发射时结算通用攻击、远程专项和充能。点射的原始快照先于这里采集。
 * 全局倍率留到命中，穿透箭击中多个不同类型的目标时分别判断。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class ProjectileDamageHandler {

    // 点射先取原始快照，灌注再按实际加入世界的这一刻归组。读档不重复扣盾。
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onProjectileLaunch(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && !event.loadedFromDisk()
                && event.getEntity() instanceof Projectile projectile) {
            InfuseManager.launch(projectile);
        }
    }

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.loadedFromDisk()) {
            return;
        }

        if (!(event.getEntity() instanceof AbstractArrow arrow)) {
            return;
        }

        // 弹射物黑名单（末影珍珠等）：不被充能攻击增幅
        if (Config.isProjectileBlacklisted(arrow)) {
            return;
        }

        // 反射护盾反弹的弹射物：伤害已由护盾效果属性（shield_effect）增幅，
        // 不再叠加玩家伤害属性（attack_damage 系列）与充能增幅，避免双重增幅
        if (ShieldTypeManager.isReflectedProjectile(arrow)) {
            return;
        }

        Entity owner = arrow.getOwner();
        if (!(owner instanceof ServerPlayer player)) {
            return;
        }

        UUID playerUUID = player.getUUID();
        if (arrow instanceof ThrownTrident trident) OutgoingDamage.snapshotTrident(trident, playerUUID);
        double originalBaseDamage = arrow.getBaseDamage();
        double newBaseDamage = OutgoingDamage.ranged(playerUUID, originalBaseDamage);

        double chargeValue = ChargedAttackManager.getReleasingChargeValue(playerUUID);
        if (chargeValue > 0) {
            newBaseDamage *= ChargedAttackManager.computeDamageMultiplier(chargeValue);

            // 长按右键充能释放：对齐新星漂移射弹速度加成（1 + 0.2 * storedCharge）
            double speedMultiplier = 1.0 + chargeValue
                    * ChargedAttackManager.ND_PROJECTILE_VELOCITY_PER_CHARGE;
            arrow.setDeltaMovement(arrow.getDeltaMovement().scale(speedMultiplier));
        }

        // 仅在有加成时修改
        if (newBaseDamage != originalBaseDamage) {
            arrow.setBaseDamage(newBaseDamage);
        }
    }
}
