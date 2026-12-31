package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 炮台管理器
 * <p>
 * 负责炮台构建条件检测、实例化构建循环与卸载清理。
 */
@EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public class TurretManager {
    private static final TurretManager INSTANCE = new TurretManager();

    private static final Set<UUID> PLAYER_CAN_BUILD_TURRET = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Set<String>> PLAYER_TURRET_INSTANCE_ITEMS = new ConcurrentHashMap<>();

    private TurretManager() {
        ConstructManager.getInstance().registerBuildConditionChecker(
                TurretConstructTypes.TURRET,
                player -> PLAYER_CAN_BUILD_TURRET.contains(player.getUUID())
        );

        ConstructManager.getInstance().registerInstanceBaseCountProvider(
                TurretConstructTypes.TURRET,
                (player, instanceKey) -> TurretInstanceParams.getBaseCount(
                        ServerLifecycleHooks.getCurrentServer(), instanceKey)
        );
    }

    public static TurretManager getInstance() {
        return INSTANCE;
    }

    public void tickBuilds(Player player) {
        Set<String> instanceItems = PLAYER_TURRET_INSTANCE_ITEMS.get(player.getUUID());
        if (instanceItems == null || instanceItems.isEmpty()) {
            return;
        }
        ConstructType type = ConstructManager.getInstance().getConstructType(TurretConstructTypes.TURRET);
        if (type == null) {
            return;
        }
        ConstructManager constructManager = ConstructManager.getInstance();
        for (String instanceKey : instanceItems) {
            String storageKey = ConstructManager.storageKey(TurretConstructTypes.TURRET, instanceKey);
            if (constructManager.isBuildingStorage(player, storageKey)) {
                continue;
            }
            constructManager.startBuildingStorage(
                    player, new TurretInstanceBuilder(player, type, instanceKey), storageKey);
        }
    }

    public boolean canBuildTurretInternal(Player player) {
        return PLAYER_CAN_BUILD_TURRET.contains(player.getUUID());
    }

    @SubscribeEvent
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID playerUUID = event.getPlayerUUID();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();

        Set<String> instanceItems = new HashSet<>();
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (DisableSystem.isItemDisabled(playerUUID, stack)) continue;
            var item = stack.getItem();
            String itemId = BuiltInRegistries.ITEM.getKey(item).toString();

            if (Config.isTurretModuleItem(item)
                    || (server != null && DefsManager.getEffectiveSpecialMechanicSets(server, itemId)
                            .contains(TurretInstanceParams.MECHANIC_SET))) {
                instanceItems.add(itemId);
            }
        }

        boolean hasTurretModule = !instanceItems.isEmpty();
        boolean canBuildBefore = PLAYER_CAN_BUILD_TURRET.contains(playerUUID);

        if (hasTurretModule) {
            PLAYER_CAN_BUILD_TURRET.add(playerUUID);
        } else {
            PLAYER_CAN_BUILD_TURRET.remove(playerUUID);
            if (canBuildBefore) {
                ServerPlayer serverPlayer = event.getPlayer();
                if (serverPlayer != null) {
                    destroyAllTurrets(serverPlayer);
                }
            }
        }

        Set<String> previousItems = PLAYER_TURRET_INSTANCE_ITEMS.getOrDefault(playerUUID, Collections.emptySet());
        ServerPlayer playerForDiff = event.getPlayer();
        for (String removedItem : previousItems) {
            if (instanceItems.contains(removedItem) || playerForDiff == null) continue;
            String storageKey = ConstructManager.storageKey(TurretConstructTypes.TURRET, removedItem);
            ConstructManager.getInstance().cancelBuildingStorage(playerForDiff, storageKey);
            ConstructManager.getInstance().removeConstructsByInstance(playerForDiff, TurretConstructTypes.TURRET, removedItem);
        }
        PLAYER_TURRET_INSTANCE_ITEMS.put(playerUUID, instanceItems);

        if (!canBuildBefore && hasTurretModule) {
            ServerPlayer serverPlayer = event.getPlayer();
            if (serverPlayer != null) {
                TurretManager.getInstance().tickBuilds(serverPlayer);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID playerUUID = event.getEntity().getUUID();
        PLAYER_CAN_BUILD_TURRET.remove(playerUUID);
        PLAYER_TURRET_INSTANCE_ITEMS.remove(playerUUID);
    }

    private static void destroyAllTurrets(Player player) {
        ConstructManager.getInstance().cancelBuilding(player, TurretConstructTypes.TURRET);

        List<ConstructData> constructDataList =
                ConstructManager.getInstance().getPlayerConstructsByType(player, TurretConstructTypes.TURRET);
        Map<UUID, Entity> activeEntities =
                ConstructManager.getInstance().getActiveConstructEntities(player.getUUID(), TurretConstructTypes.TURRET);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();

        if (constructDataList != null && !constructDataList.isEmpty() && server != null) {
            for (ConstructData data : constructDataList) {
                UUID entityUUID = data.getEntityUUID();
                if (entityUUID == null) continue;

                if (!activeEntities.containsKey(entityUUID)) {
                    for (ServerLevel serverLevel : server.getAllLevels()) {
                        Entity entity = serverLevel.getEntity(entityUUID);
                        if (entity instanceof TurretConstructEntity turret && turret.isAlive()) {
                            turret.remove(Entity.RemovalReason.DISCARDED);
                        }
                    }
                }
            }
        }

        ConstructManager.getInstance().removeConstructsByType(player, TurretConstructTypes.TURRET);
    }
}
