package com.gytrinket.gytrinket.core.damage;

import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import net.minecraft.world.entity.player.Player;

/** 在二元协议分流前应用已有装甲层。DamageManager 在整次受击完成后记录新增层。 */
public class AdaptiveArmorHandler implements DamageHandler {
    private static final int PRIORITY = 100;
    private final AdaptiveArmorManager armorManager;

    public AdaptiveArmorHandler() {
        this.armorManager = AdaptiveArmorManager.getInstance();
    }

    @Override
    public void handle(DamageContext context) {
        Player player = context.getPlayer();
        if (!armorManager.hasAdaptiveArmor(player)) {
            return;
        }

        if (context.isAnySelfDamage() || InvincibilityMarkerManager.hasMarker(context.getAttackedEntity())) {
            return;
        }

        double currentShield = ShieldManager.getCurrentShield(player.getUUID());
        if (currentShield <= 0) {
            return;
        }

        // 护盾已转移离体且受击目标是玩家本体：交由 AdaptiveArmorLastDamageHandler 统一在原版护甲后减伤并叠层
        if (!context.isShieldTransferred() && !ShieldTransferManager.shouldProtectPlayer(player)) {
            return;
        }

        context.setCurrentDamage(armorManager.reduceDamage(player, context.getCurrentDamage()));
    }

    @Override
    public int getPriority() {
        return PRIORITY;
    }
}
