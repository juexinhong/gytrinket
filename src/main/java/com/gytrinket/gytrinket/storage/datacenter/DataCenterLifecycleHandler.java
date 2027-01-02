package com.gytrinket.gytrinket.storage.datacenter;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.drone.*;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructData;
import com.gytrinket.gytrinket.core.entity.construct.wingman.InterceptorWeaponManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode.InterceptorAttackModeManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructData;
import com.gytrinket.gytrinket.core.level.ModLevelDataSlot;
import com.gytrinket.gytrinket.core.modifier.player.health.PlayerHealthManager;
import com.gytrinket.gytrinket.core.shield.ShieldData;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.storage.PlayerStore;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.gytrinket.gytrinket.core.upgrade.UpgradeDataSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.HealthDataSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.LightPointStoreSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.ShieldDataSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.ShieldTypeSlot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class DataCenterLifecycleHandler {

    private static final double MAX_SAVE_DISTANCE = 40.0;
    private static final LightPointStoreSlot LIGHT_POINT_STORE = new LightPointStoreSlot();
    private static boolean initialized = false;

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;

        PlayerDataCenter.registerSlot(LIGHT_POINT_STORE);
        PlayerDataCenter.registerSlot(new UpgradeDataSlot());
        PlayerDataCenter.registerSlot(new ShieldTypeSlot());
        PlayerDataCenter.registerSlot(new ShieldDataSlot());
        PlayerDataCenter.registerSlot(new HealthDataSlot());
        PlayerDataCenter.registerSlot(new ModLevelDataSlot());
        PlayerDataCenter.registerSlot(new com.gytrinket.gytrinket.core.random_build.RandomBuildDataSlot());

    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!initialized) {
            init();
        }

        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        migrateLegacyData(serverPlayer);

        // Phase 1: 加载基础数据（光点核心物品、护盾类型、护盾值）
        PlayerDataCenter.onLogin(player);

        // Phase 1.5: 暂存存档护盾快照（含实例明细）。
        // 必须先于 Phase 2 的属性重算：重算会重建实例并把「shield」槽覆盖成新实例的聚合值
        // （带冷却的物品新实例从 0 开始充能），读取/恢复晚于重算就只能读到 0。
        ShieldData savedShield = PlayerDataCenter.getData(player.getUUID(), "shield");
        if (savedShield != null) {
            ShieldManager.stageRestore(player.getUUID(), savedShield);
        }

        // Phase 2: 触发光点核心内容变化 → 属性重算（此时物品已加载，属性会正确计算；
        // 护盾实例在这一步重建，并按 identityKey 从 Phase 1.5 暂存的快照迁移池量/破盾/冷却）
        com.gytrinket.gytrinket.bootstrap.GyBuses.INTERNAL.post(
            new com.gytrinket.gytrinket.event.PlayerLightPointStoreChangedEvent(player.getUUID()));

        // Phase 3: 恢复当前血量（属性重算后 maxHealth 已恢复，此时可以安全设置）
        Double savedHealth = PlayerDataCenter.getData(player.getUUID(), "health");
        if (savedHealth != null && savedHealth > 0) {
            // 恢复血量同样受生命锁定软上限约束（最大生命本身不变）
            float healthCap = PlayerHealthManager.getPlayerHealthCap(serverPlayer);
            float restoredHealth = (float) Math.min(savedHealth, healthCap);
            serverPlayer.setHealth(restoredHealth);
        }

        String activeType = ShieldTypeSlot.determineActiveType(player.getUUID());
        PlayerDataCenter.setData(player.getUUID(), "active_shield_type", activeType);

        com.gytrinket.gytrinket.core.shield.DisableSystem.updateDisabledItems(player.getUUID());

        // Phase 4: 加载构造体/无人机数据（此时属性已重算，drone_count加成已生效）
        loadConstructAndDroneData(serverPlayer);

        // Phase 5: 加载护盾移植数据
        loadShieldTransferData(serverPlayer);

        com.gytrinket.gytrinket.event.LightPointStoreSyncHandler.sendDataSnapshotToClient(serverPlayer);

    }

    @SubscribeEvent
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID uuid = player.getUUID();
        // 登出清理后原版还会保存一次玩家，跳过以免重新创建已移除的玩家锁。
        if (!PlayerDataCenter.isPlayerLoaded(uuid)) return;
        PlayerStore store = PlayerStoreManager.getPlayerStore(uuid);
        if (store == null || store.getExpansionCount() <= 0) return;

        // 原版先保存玩家背包再保存世界，让扩容次数、核心内容和已消耗的凝光器一起落盘。
        PlayerDataStorage storage = PlayerDataStorage.get(player.getServer());
        CompoundTag previous = storage.getPlayerData(uuid);
        CompoundTag data = previous == null ? new CompoundTag() : previous.copy();
        CompoundTag core = data.getCompound(LIGHT_POINT_STORE.getKey());
        LIGHT_POINT_STORE.saveToNBT(core, store);
        data.put(LIGHT_POINT_STORE.getKey(), core);
        storage.putPlayerData(uuid, data);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        if (player.isInvulnerable()) {
            player.setInvulnerable(false);
        }
        InvincibilityMarkerManager.removeMarker(player);

        // Phase 1: 保存当前血量到数据中心
        PlayerDataCenter.setData(player.getUUID(), "health", (double) serverPlayer.getHealth());

        // Phase 2: 保存构造体/无人机/护盾移植数据到 SavedData
        saveConstructAndDroneData(serverPlayer);
        saveShieldTransferData(serverPlayer);

        // Phase 3: 保存基础数据并清理
        PlayerDataCenter.onLogout(player);

        ConstructManager.getInstance().clearPlayerData(player);
        DroneArrayManager.getInstance().removePlayerData(player);
        InterceptorWeaponManager.clearPlayerData(player.getUUID());
        InterceptorAttackModeManager.clearPlayerData(serverPlayer);

    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        PlayerDataCenter.onRespawn(event.getEntity());

        if (event.getEntity() instanceof ServerPlayer player) {
            UUID playerUUID = player.getUUID();
            // 防御性清理：重生时清理 PLAYER_DISABLED_ITEMS 并重建禁用系统，
            // 防止 AttributeManager.onPlayerRespawn 在之前执行时使用脏数据
            com.gytrinket.gytrinket.core.shield.DisableSystem.clearPlayerData(playerUUID);
            com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager.clearPlayerShieldTypes(playerUUID);
            com.gytrinket.gytrinket.core.shield.DisableSystem.updateDisabledItems(playerUUID);
        }
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) {
            return;
        }
        PlayerDataCenter.onClone(event.getOriginal(), event.getEntity());
    }

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!Config.isHardcoreModeEnabled()) {
            return;
        }

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        PlayerStore store = PlayerStoreManager.getPlayerStore(player);
        if (store == null) {
            return;
        }

        ItemStackHandler handler = store.getItemHandler();
        for (int i = 0; i < handler.getSlots(); i++) {
            handler.setStackInSlot(i, ItemStack.EMPTY);
        }

    }

    private static void saveConstructAndDroneData(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }

        PlayerDataStorage storage = PlayerDataStorage.get(server);
        CompoundTag existingData = storage.hasPlayerData(playerUUID)
            ? storage.getPlayerData(playerUUID) : new CompoundTag();

        // 保存构造体数据
        ConstructManager cm = ConstructManager.getInstance();
        DroneArrayManager dam = DroneArrayManager.getInstance();
        boolean isStandby = dam.isInStandby(playerUUID);
        ListTag constructsList = new ListTag();

        if (isStandby) {
            // 待机模式：直接序列化待机备份数据
            Map<String, List<ConstructData>> allBackups = dam.getAllStandbyBackups(playerUUID);
            for (Map.Entry<String, List<ConstructData>> entry : allBackups.entrySet()) {
                String typeId = entry.getKey();
                for (ConstructData data : entry.getValue()) {
                    CompoundTag constructTag = new CompoundTag();
                    constructTag.putString("typeId", typeId);
                    constructTag.put("data", data.saveToNBT());
                    constructsList.add(constructTag);
                }
            }
        } else {
            // 非待机模式：从活跃实体创建快照
            Map<String, List<ConstructData>> constructs = cm.getPlayerConstructs(playerUUID);
            for (Map.Entry<String, List<ConstructData>> entry : constructs.entrySet()) {
                String typeId = entry.getKey();
                Map<UUID, Entity> entities = cm.getActiveConstructEntities(playerUUID, typeId);
                for (ConstructData data : entry.getValue()) {
                    Entity entity = entities.get(data.getEntityUUID());
                    if (entity == null || !entity.isAlive()) continue;
                    if (entity.getLevel() != player.getLevel()) continue;
                    if (entity.distanceTo(player) > MAX_SAVE_DISTANCE) continue;

                    // 使用 snapshotToData 统一提取实体状态
                    if (entity instanceof AbstractConstructEntity constructEntity) {
                        ConstructData snapshot = constructEntity.snapshotToData();
                        if (snapshot != null) {
                            CompoundTag constructTag = new CompoundTag();
                            constructTag.putString("typeId", typeId);
                            constructTag.put("data", snapshot.saveToNBT());
                            constructsList.add(constructTag);
                        }
                    }
                }
            }
            cm.destroyAllConstructEntities(player);
        }

        if (!constructsList.isEmpty()) {
            CompoundTag constructManagerTag = new CompoundTag();
            constructManagerTag.put("constructs", constructsList);
            existingData.put("construct_manager", constructManagerTag);
        } else {
            existingData.remove("construct_manager");
        }

        // 保存无人机阵列数据
        CompoundTag arrayTag = new CompoundTag();
        DroneArrayManager.getInstance().saveToNBT(player, arrayTag);
        if (!arrayTag.isEmpty()) {
            existingData.put("drone_array", arrayTag);
        } else {
            existingData.remove("drone_array");
        }

        // 保存拦截机武器/攻击模式数据
        CompoundTag interceptorTag = InterceptorWeaponManager.saveToNBT(playerUUID);
        if (!interceptorTag.isEmpty()) {
            existingData.put("interceptor", interceptorTag);
        } else {
            existingData.remove("interceptor");
        }

        storage.putPlayerData(playerUUID, existingData);
    }

    private static void loadConstructAndDroneData(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }

        PlayerDataStorage storage = PlayerDataStorage.get(server);
        CompoundTag savedData = storage.getPlayerData(playerUUID);
        if (savedData == null) {
            return;
        }

        ConstructManager cm = ConstructManager.getInstance();
        DroneArrayManager dam = DroneArrayManager.getInstance();

        cm.clearPlayerData(player);
        dam.removePlayerData(player);

        // 加载无人机阵列数据
        if (savedData.contains("drone_array")) {
            CompoundTag arrayTag = savedData.getCompound("drone_array");
            dam.loadFromNBT(player, arrayTag);
        }

        // 加载拦截机武器/攻击模式数据
        if (savedData.contains("interceptor")) {
            CompoundTag interceptorTag = savedData.getCompound("interceptor");
            InterceptorWeaponManager.loadFromNBT(playerUUID, interceptorTag);
        }

        // 同步拦截机数据到客户端（UI界面需要）
        NetworkHandler.sendInterceptorWeaponToPlayer(player, InterceptorWeaponManager.getWeapon(playerUUID));
        NetworkHandler.sendInterceptorAttackModeToPlayer(player, InterceptorWeaponManager.getAttackMode(playerUUID));

        // 加载构造体数据
        if (savedData.contains("construct_manager")) {
            CompoundTag constructManagerTag = savedData.getCompound("construct_manager");
            ListTag constructsList = constructManagerTag.getList("constructs", 10);

            boolean isStandby = dam.isInStandby(playerUUID);

            // 按类型分组加载数据
            Map<String, List<ConstructData>> groupedData = new java.util.LinkedHashMap<>();
            for (int i = 0; i < constructsList.size(); i++) {
                CompoundTag constructTag = constructsList.getCompound(i);
                String typeId = constructTag.getString("typeId");
                CompoundTag dataTag = constructTag.getCompound("data");

                ConstructData data = loadConstructDataByType(typeId, dataTag);
                if (data != null) {
                    groupedData.computeIfAbsent(typeId, k -> new ArrayList<>()).add(data);
                }
            }

            if (isStandby) {
                // 待机模式：仅加载数据到管理器，设置待机备份
                for (Map.Entry<String, List<ConstructData>> entry : groupedData.entrySet()) {
                    String typeId = entry.getKey();
                    List<ConstructData> dataList = entry.getValue();

                    for (ConstructData data : dataList) {
                        cm.addConstruct(player, data);
                    }

                    // 设置待机备份
                    ConstructType constructType = cm.getConstructType(typeId);
                    if (constructType != null) {
                        dam.setStandbyBackup(playerUUID, typeId, dataList);
                    }
                }
                cm.setBuildingDisabled(player, true);
            } else {
                // 非待机模式：加载数据并恢复实体
                for (Map.Entry<String, List<ConstructData>> entry : groupedData.entrySet()) {
                    String typeId = entry.getKey();
                    List<ConstructData> dataList = entry.getValue();

                    ConstructType constructType = cm.getConstructType(typeId);
                    if (constructType == null || !constructType.hasEntityRestorer()) continue;

                    for (ConstructData data : dataList) {
                        cm.addConstruct(player, data);
                        Entity entity = constructType.getEntityRestorer().restore(player, data, player.getLevel());
                        if (entity != null) {
                            cm.registerConstructEntity(playerUUID, typeId, entity);
                        }
                    }
                }
            }
        }
    }

    /**
     * 根据 typeId 分发到正确的 loadFromNBT 方法
     */
    private static ConstructData loadConstructDataByType(String typeId, CompoundTag dataTag) {
        return switch (typeId) {
            case "drone" -> DroneConstructData.loadFromNBT(dataTag);
            case "wingman" -> WingmanConstructData.loadFromNBT(dataTag);
            case "swarm" -> SwarmConstructData.loadFromNBT(dataTag);
            default -> ConstructData.loadFromNBT(dataTag);
        };
    }

    private static void saveShieldTransferData(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }

        PlayerDataStorage storage = PlayerDataStorage.get(server);
        CompoundTag existingData = storage.hasPlayerData(playerUUID)
            ? storage.getPlayerData(playerUUID) : new CompoundTag();

        CompoundTag transferTag = new CompoundTag();
        ShieldTransferManager.saveTransfersToNBT(player, transferTag);
        if (!transferTag.isEmpty()) {
            existingData.put("shield_transfer", transferTag);
        } else {
            existingData.remove("shield_transfer");
        }

        storage.putPlayerData(playerUUID, existingData);
    }

    private static void loadShieldTransferData(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }

        PlayerDataStorage storage = PlayerDataStorage.get(server);
        CompoundTag savedData = storage.getPlayerData(playerUUID);
        if (savedData == null || !savedData.contains("shield_transfer")) {
            return;
        }

        CompoundTag transferTag = savedData.getCompound("shield_transfer");
        ShieldTransferManager.loadTransfersFromNBT(player, transferTag);

        com.gytrinket.gytrinket.bootstrap.GyBuses.INTERNAL.post(
            new com.gytrinket.gytrinket.core.shield_transfer.event.ShieldTransferRebuiltEvent(player));
    }

    private static void migrateLegacyData(ServerPlayer player) {
        var persistentData = player.getPersistentData();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }

        PlayerDataStorage storage = PlayerDataStorage.get(server);
        UUID uuid = player.getUUID();

        boolean migrated = false;
        CompoundTag existingData = storage.hasPlayerData(uuid) ? storage.getPlayerData(uuid) : new CompoundTag();

        if (persistentData.contains("gy_trinket.current_shield") || persistentData.contains("gy_trinket.max_shield")) {
            double currentShield = persistentData.contains("gy_trinket.current_shield") ? persistentData.getDouble("gy_trinket.current_shield") : 0;
            double maxShield = persistentData.contains("gy_trinket.max_shield") ? persistentData.getDouble("gy_trinket.max_shield") : 0;

            if (maxShield > 0) {
                CompoundTag shieldTag = new CompoundTag();
                shieldTag.putDouble("currentShield", currentShield);
                shieldTag.putDouble("maxShield", maxShield);
                existingData.put("shield", shieldTag);
                migrated = true;
            }

            persistentData.remove("gy_trinket.current_shield");
            persistentData.remove("gy_trinket.max_shield");
        }

        if (persistentData.contains("gy_trinket:light_point_store")) {
            CompoundTag core = persistentData.getCompound("gy_trinket:light_point_store");
            core.putUUID("playerUUID", uuid);
            existingData.put("light_point_store", core);
            persistentData.remove("gy_trinket:light_point_store");
            migrated = true;
        }

        if (persistentData.contains("gy_trinket:construct_manager")) {
            existingData.put("construct_manager", persistentData.getCompound("gy_trinket:construct_manager"));
            persistentData.remove("gy_trinket:construct_manager");
            migrated = true;
        }

        if (persistentData.contains("gy_trinket:drone_array")) {
            existingData.put("drone_array", persistentData.getCompound("gy_trinket:drone_array"));
            persistentData.remove("gy_trinket:drone_array");
            migrated = true;
        }

        if (persistentData.contains("gy_trinket:shield_transfer")) {
            existingData.put("shield_transfer", persistentData.getCompound("gy_trinket:shield_transfer"));
            persistentData.remove("gy_trinket:shield_transfer");
            migrated = true;
        }

        if (migrated) {
            storage.putPlayerData(uuid, existingData);
        }
    }
}
