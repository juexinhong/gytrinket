package com.gytrinket.gytrinket.storage.datacenter;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.IEntityRestorer;
import com.gytrinket.gytrinket.core.entity.construct.drone.*;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructData;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructData;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructData;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.wingman.InterceptorWeaponManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode.InterceptorAttackModeManager;
import com.gytrinket.gytrinket.core.modifier.player.health.PlayerHealthManager;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.core.shield.ShieldData;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.storage.PlayerStore;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.gytrinket.gytrinket.core.level.ModLevelDataSlot;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.core.upgrade.UpgradeDataSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.HealthDataSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.LightPointStoreSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.ShieldDataSlot;
import com.gytrinket.gytrinket.storage.datacenter.slot.ShieldTypeSlot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = gytrinket.MODID)
public class DataCenterLifecycleHandler {

    private static final double MAX_SAVE_DISTANCE = 40.0;
    private static boolean initialized = false;

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;

        PlayerDataCenter.registerSlot(new LightPointStoreSlot());
        PlayerDataCenter.registerSlot(new UpgradeDataSlot());
        PlayerDataCenter.registerSlot(new ModLevelDataSlot());
        PlayerDataCenter.registerSlot(new com.gytrinket.gytrinket.core.random_build.RandomBuildDataSlot());
        PlayerDataCenter.registerSlot(new ShieldTypeSlot());
        PlayerDataCenter.registerSlot(new ShieldDataSlot());
        PlayerDataCenter.registerSlot(new HealthDataSlot());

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

        // Phase 1: 加载基础数据（从Attachment自动加载，初始化默认值）
        PlayerDataCenter.onLogin(player);

        // Phase 1.5: 暂存存档护盾实例快照（必须先于 Phase 2 属性重算：重算会重建实例并把护盾槽位覆盖为 0，
        // 暂存过晚会导致恢复值丢失。实例重建时按 identityKey 迁移池量/破盾/冷却状态）
        ShieldData savedShield = PlayerDataCenter.getData(player.getUUID(), "shield");
        if (savedShield != null) {
            ShieldManager.stageRestore(player.getUUID(), savedShield);
        }

        // Phase 2: 触发光点核心内容变化 → 属性重算
        NeoForge.EVENT_BUS.post(
            new com.gytrinket.gytrinket.event.PlayerLightPointStoreChangedEvent(player.getUUID()));

        // Phase 3: 恢复当前血量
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

        // Phase 4: 加载构造体/无人机数据（从Attachment的extraNbt）
        loadConstructAndDroneData(serverPlayer);

        // Phase 5: 加载护盾移植数据（从Attachment的extraNbt）
        loadShieldTransferData(serverPlayer);

        com.gytrinket.gytrinket.event.LightPointStoreSyncHandler.sendDataSnapshotToClient(serverPlayer);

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

        // Phase 1: 保存当前血量
        PlayerDataCenter.setData(player.getUUID(), "health", (double) serverPlayer.getHealth());

        // Phase 2: 保存构造体/无人机/护盾移植数据到Attachment
        saveConstructAndDroneData(serverPlayer);
        saveShieldTransferData(serverPlayer);

        // Phase 3: 触发回调（数据自动随玩家实体保存）
        PlayerDataCenter.onLogout(player);

        ConstructManager.getInstance().clearPlayerData(player);
        DroneArrayManager.getInstance().removePlayerData(player);
        InterceptorWeaponManager.clearPlayerData(player.getUUID());
        InterceptorAttackModeManager.clearPlayerData(serverPlayer);

    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        PlayerDataCenter.onRespawn(player);

        // 重生后必须重建禁用系统状态：
        // - PLAYER_DISABLED_ITEMS 可能残留旧数据（DisableSystem 不监听 RespawnEvent）
        // - PLAYER_SHIELD_TYPES 可能残留旧实体数据
        // - updateDisabledItems 内部会先清理 PLAYER_SHIELD_TYPES 再重算
        // - 清理 PLAYER_DISABLED_ITEMS 确保即使 AttributeManager.onPlayerRespawn 先执行，
        //   也不会使用到脏数据
        com.gytrinket.gytrinket.core.shield.DisableSystem.clearPlayerData(player.getUUID());
        com.gytrinket.gytrinket.core.shield.DisableSystem.updateDisabledItems(player.getUUID());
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

        ModLevelManager.resetData(player.getUUID());
    }

    // ===== 构造体/无人机数据保存/加载（使用Attachment替代SavedData） =====

    private static void saveConstructAndDroneData(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        PlayerDataAttachment attachment = player.getData(ModAttachments.PLAYER_DATA);

        // 保存构造体数据
        ConstructManager cm = ConstructManager.getInstance();
        DroneArrayManager dam = DroneArrayManager.getInstance();
        boolean isStandby = dam.isInStandby(playerUUID);
        ListTag constructsList = new ListTag();

        if (isStandby) {
            Map<String, List<ConstructData>> allBackups = dam.getAllStandbyBackups(playerUUID);
            for (Map.Entry<String, List<ConstructData>> entry : allBackups.entrySet()) {
                for (ConstructData data : entry.getValue()) {
                    CompoundTag constructTag = new CompoundTag();
                    constructTag.putString("typeId", data.getConstructId());
                    constructTag.put("data", data.saveToNBT());
                    constructsList.add(constructTag);
                }
            }
        } else {
            Map<String, List<ConstructData>> constructs = cm.getPlayerConstructs(playerUUID);
            for (Map.Entry<String, List<ConstructData>> entry : constructs.entrySet()) {
                String typeId = entry.getKey();
                Map<UUID, Entity> entities = cm.getActiveConstructEntities(playerUUID, typeId);
                for (ConstructData data : entry.getValue()) {
                    Entity entity = entities.get(data.getEntityUUID());
                    if (entity == null || !entity.isAlive()) continue;
                    if (entity.level() != player.level()) continue;
                    if (entity.distanceTo(player) > MAX_SAVE_DISTANCE) continue;

                    if (entity instanceof AbstractConstructEntity constructEntity) {
                        ConstructData snapshot = constructEntity.snapshotToData();
                        // 保留原有 entityUUID
                        snapshot.setEntityUUID(data.getEntityUUID());
                        data = snapshot;
                    } else if (entity instanceof net.minecraft.world.entity.LivingEntity livingEntity) {
                        data.setHealth(livingEntity.getHealth());
                    }
                    data.setSavedPos(entity.getX(), entity.getY(), entity.getZ());
                    data.setDimension(entity.level().dimension().location().toString());

                    CompoundTag constructTag = new CompoundTag();
                    constructTag.putString("typeId", typeId);
                    constructTag.put("data", data.saveToNBT());
                    constructsList.add(constructTag);
                }
            }
            cm.destroyAllConstructEntities(player);
        }

        if (!constructsList.isEmpty()) {
            CompoundTag constructManagerTag = new CompoundTag();
            constructManagerTag.put("constructs", constructsList);
            attachment.setExtraData("construct_manager", constructManagerTag);
        } else {
            attachment.removeExtraData("construct_manager");
        }

        // 保存无人机阵列数据
        CompoundTag arrayTag = new CompoundTag();
        DroneArrayManager.getInstance().saveToNBT(player, arrayTag);
        if (!arrayTag.isEmpty()) {
            attachment.setExtraData("drone_array", arrayTag);
        } else {
            attachment.removeExtraData("drone_array");
        }

        // 保存拦截机武器/攻击模式数据
        CompoundTag interceptorTag = InterceptorWeaponManager.saveToNBT(playerUUID);
        if (!interceptorTag.isEmpty()) {
            attachment.setExtraData("interceptor", interceptorTag);
        } else {
            attachment.removeExtraData("interceptor");
        }
    }

    private static void loadConstructAndDroneData(ServerPlayer player) {
        UUID playerUUID = player.getUUID();
        PlayerDataAttachment attachment = player.getData(ModAttachments.PLAYER_DATA);

        ConstructManager cm = ConstructManager.getInstance();
        DroneArrayManager dam = DroneArrayManager.getInstance();

        cm.clearPlayerData(player);
        dam.removePlayerData(player);

        // 加载无人机阵列数据
        if (attachment.hasExtraData("drone_array")) {
            CompoundTag arrayTag = attachment.getExtraData("drone_array");
            dam.loadFromNBT(player, arrayTag);
        }
        // 待机阵列登录时无论是否存有构造体备份，均同步开启构建禁用态（高阶构造体仍可在待机下继续构建并暂存）
        if (dam.isInStandby(playerUUID)) {
            cm.setBuildingDisabled(player, true);
        }

        // 加载拦截机武器/攻击模式数据
        if (attachment.hasExtraData("interceptor")) {
            CompoundTag interceptorTag = attachment.getExtraData("interceptor");
            InterceptorWeaponManager.loadFromNBT(playerUUID, interceptorTag);
        }

        // 同步拦截机数据到客户端（UI界面需要）
        NetworkHandler.sendInterceptorWeaponToPlayer(player, InterceptorWeaponManager.getWeapon(playerUUID));
        NetworkHandler.sendInterceptorAttackModeToPlayer(player, InterceptorWeaponManager.getAttackMode(playerUUID));

        // 刷新所有已有僚机实体的拦截机数据（僚机可能在世界加载时已恢复，此时Manager才刚加载数据）
        InterceptorWeaponManager.refreshAllWingmen(player);

        // 加载构造体数据
        if (attachment.hasExtraData("construct_manager")) {
            CompoundTag constructManagerTag = attachment.getExtraData("construct_manager");
            ListTag constructsList = constructManagerTag.getList("constructs", 10);

            boolean isStandby = dam.isInStandby(playerUUID);

            List<ConstructData> allData = new ArrayList<>();
            for (int i = 0; i < constructsList.size(); i++) {
                CompoundTag constructTag = constructsList.getCompound(i);
                String typeId = constructTag.getString("typeId");
                CompoundTag dataTag = constructTag.getCompound("data");

                ConstructData data;
                if ("drone".equals(typeId)) {
                    data = DroneConstructData.loadFromNBT(dataTag);
                } else if ("wingman".equals(typeId)) {
                    data = WingmanConstructData.loadFromNBT(dataTag);
                } else if ("swarm".equals(typeId)) {
                    data = SwarmConstructData.loadFromNBT(dataTag);
                } else if ("turret".equals(typeId)) {
                    data = TurretConstructData.loadFromNBT(dataTag);
                } else {
                    data = ConstructData.loadFromNBT(dataTag);
                }
                allData.add(data);
            }

            if (isStandby) {
                Map<String, List<ConstructData>> backups = new HashMap<>();
                for (ConstructData data : allData) {
                    backups.computeIfAbsent(data.getConstructId(), k -> new ArrayList<>()).add(data);
                }
                for (Map.Entry<String, List<ConstructData>> entry : backups.entrySet()) {
                    dam.setStandbyBackup(playerUUID, entry.getKey(), entry.getValue());
                }
                cm.setBuildingDisabled(player, true);
            } else {
                for (ConstructData data : allData) {
                    cm.addConstruct(player, data);
                }

                DroneArrayType arrayType = dam.getPlayerArrayType(player);
                if (arrayType == null) {
                    arrayType = DroneArrayType.Types.ORBIT;
                }

                loadConstructDataByType(player, DroneConstructTypes.DRONE, arrayType);
                loadConstructDataByType(player, WingmanConstructTypes.WINGMAN, arrayType);
                loadConstructDataByType(player, SwarmConstructTypes.SWARM, arrayType);
                loadConstructDataByType(player, TurretConstructTypes.TURRET, arrayType);
            }
        }
    }

    /**
     * 使用 IEntityRestorer 从存档数据恢复指定类型的所有构造体实体
     */
    private static void loadConstructDataByType(ServerPlayer player, String typeId, DroneArrayType arrayType) {
        ConstructManager cm = ConstructManager.getInstance();
        List<ConstructData> dataList = cm.getPlayerConstructsByType(player, typeId);
        if (dataList.isEmpty()) return;

        ConstructType constructType = cm.getConstructType(typeId);
        if (constructType == null || !constructType.hasEntityRestorer()) return;

        IEntityRestorer restorer = constructType.getEntityRestorer();
        ServerLevel serverLevel = player.serverLevel();

        for (ConstructData data : dataList) {
            Entity restoredEntity = restorer.restore(player, data, serverLevel);
            if (restoredEntity == null) continue;

            if (restoredEntity instanceof AbstractConstructEntity constructEntity) {
                // 无人机特有：设置阵列类型和模块
                if (constructEntity instanceof DroneConstructEntity droneEntity && data instanceof DroneConstructData droneData) {
                    droneEntity.setArrayType(arrayType);
                    if (droneData.hasAssaultModule()) {
                        droneEntity.addEffectTag(DroneConstructEntity.DroneEffectTag.ASSAULT);
                    }
                    if (droneData.hasDefenseModule()) {
                        droneEntity.addEffectTag(DroneConstructEntity.DroneEffectTag.DEFENSE);
                    }
                    if (!droneData.hasAssaultModule() && !droneData.hasDefenseModule()) {
                        droneEntity.refreshConstructAttributes();
                    }
                }

                // 用保存的生命值比例恢复当前生命值
                float healthRatio = (float) data.getHealthRatio();
                float newMaxHealth = constructEntity.getMaxHealth();
                constructEntity.setHealth(newMaxHealth * healthRatio);

                data.setEntityUUID(constructEntity.getUUID());
                cm.registerConstructEntity(player.getUUID(), typeId, constructEntity);
            }
        }
    }

    // ===== 护盾移植数据保存/加载（使用Attachment替代SavedData） =====

    private static void saveShieldTransferData(ServerPlayer player) {
        PlayerDataAttachment attachment = player.getData(ModAttachments.PLAYER_DATA);

        CompoundTag transferTag = new CompoundTag();
        ShieldTransferManager.saveTransfersToNBT(player, transferTag);
        if (!transferTag.isEmpty()) {
            attachment.setExtraData("shield_transfer", transferTag);
        } else {
            attachment.removeExtraData("shield_transfer");
        }
    }

    private static void loadShieldTransferData(ServerPlayer player) {
        PlayerDataAttachment attachment = player.getData(ModAttachments.PLAYER_DATA);

        if (!attachment.hasExtraData("shield_transfer")) {
            return;
        }

        CompoundTag transferTag = attachment.getExtraData("shield_transfer");
        ShieldTransferManager.loadTransfersFromNBT(player, transferTag);

        NeoForge.EVENT_BUS.post(
            new com.gytrinket.gytrinket.core.shield_transfer.event.ShieldTransferRebuiltEvent(player));
    }
}
