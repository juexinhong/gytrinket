package com.gy_mod.gy_trinket.core.damage;

import com.gy_mod.gy_trinket.config.Config;
import com.gy_mod.gy_trinket.core.shield.ShieldManager;
import com.gy_mod.gy_trinket.core.shield_transfer.ShieldTransferManager;
import com.gy_mod.gy_trinket.storage.PlayerStoreUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

public class BinaryProtocolHandler implements DamageHandler {

    private static final int PRIORITY = 90;

    @Override
    public void handle(DamageContext context) {
        Player player = context.getPlayer();
        LivingEntity damageTarget = context.getAttackedEntity();

        if (!hasBinaryProtocolItem(player)) {
            return;
        }

        if (ShieldManager.getCurrentShield(player.getUUID()) <= 0) {
            return;
        }

        if (context.getAttackedEntity() instanceof Player attackedPlayer) {
            if (!ShieldTransferManager.shouldProtectPlayer(attackedPlayer)) {
                return;
            }
        }

        ResourceKey<DamageType> damageType = context.getSource().typeHolder().unwrapKey().orElse(null);

        if (context.isProtocolSelfDamage()) {
            return;
        }

        float currentDamage = context.getCurrentDamage();
        if (currentDamage <= 0) {
            return;
        }
        float splitDamage = currentDamage / 2.0f;

        boolean isPlayerSelfDamage = (damageType == ModDamageTypes.PLAYER_SELF_DAMAGE);

        if (isPlayerSelfDamage) {
            double currentShield = ShieldManager.getCurrentShield(player.getUUID());
            float actualShieldDamage = (float) Math.min(splitDamage, Math.max(0.0, currentShield - 1.0));

            if (actualShieldDamage > 0) {
                player.hurt(ModDamageTypes.getProtocolShieldSelfDamageSource(player.level()), actualShieldDamage);
                context.recordShieldDamage(currentShield - ShieldManager.getCurrentShield(player.getUUID()));
            }

            hurtHealth(context, damageTarget, currentDamage - actualShieldDamage);

            context.setCanceled(true);
            return;
        }

        float actualProtocolDamage = Math.min(splitDamage, Math.max(0.0F, damageTarget.getHealth() - 1.0F));

        if (actualProtocolDamage > 0) {
            hurtHealth(context, player, actualProtocolDamage);
        }

        context.setCurrentDamage(currentDamage - actualProtocolDamage);
    }

    private static void hurtHealth(DamageContext context, LivingEntity target, float amount) {
        DamageSource source = ModDamageTypes.getProtocolPlayerSelfDamageSource(target.level());
        float before = target.getHealth();
        target.hurt(source, amount);
        if (target == context.getPlayer()) {
            context.recordProtocolHealthDamage(before - target.getHealth());
        }
    }

    private boolean hasBinaryProtocolItem(Player player) {
        return PlayerStoreUtils.hasActiveItem(player, Config::isBinaryProtocolItem);
    }

    @Override
    public int getPriority() {
        return PRIORITY;
    }
}

