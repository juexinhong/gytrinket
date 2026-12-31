package com.gytrinket.gytrinket.event;
import com.gytrinket.gytrinket.core.defs.DefsQueries;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class PrecisionConstructEventHandler {

    private static final String NAMESPACE = "precision_construct";

    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        ServerPlayer player = event.getPlayer();
        if (player != null) {
            applyPrecisionConstructBonus(player);
        }
    }

    public static void applyPrecisionConstructBonus(ServerPlayer player) {
        UUID playerUUID = player.getUUID();

        if (!hasRequiredItem(playerUUID)) {
            AttributeManager.removeDynamicAttribute(playerUUID, NAMESPACE, "construct_build_speed_independent");
            return;
        }

        int level = Math.max(0, ModLevelManager.getModLevel(playerUUID));
        // 物品级数值覆盖：取首个生效物品的覆盖值，未覆盖回退 Config 默认
        double bonusPerLevel = DefsQueries.resolveMechanicValue(player.getServer(), playerUUID,
                "precision_construct_items", "bonus_per_level", MechanicValueDefs.defaultValueOf("precision_construct_items", "bonus_per_level", 0.0025));
        double bonus = level * bonusPerLevel;

        AttributeManager.setDynamicAttribute(playerUUID, NAMESPACE, "construct_build_speed_independent", bonus);
    }

    private static boolean hasRequiredItem(UUID playerUUID) {
        Set<String> requiredItems = DefsManager.getItemSet("precision_construct_items");
        if (requiredItems.isEmpty()) {
            return false;
        }

        // 已装备物品 = 光点核心存储 + Curios 饰品栏（光点核心内容扩展）
        Set<String> ownedItemIds = PlayerStoreUtils.getAllEquippedItemIds(playerUUID);

        for (String requiredId : requiredItems) {
            if (ownedItemIds.contains(requiredId)) {
                return true;
            }
        }

        return false;
    }
}
