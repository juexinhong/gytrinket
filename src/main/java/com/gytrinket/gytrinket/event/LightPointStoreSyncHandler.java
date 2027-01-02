package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.attack_mode.AttackModeManager;
import com.gytrinket.gytrinket.core.attack_mode.PlayerAttackLockManager;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.core.shield.ShieldData;
import com.gytrinket.gytrinket.core.shield.type.IShieldType;
import com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import com.gytrinket.gytrinket.storage.datacenter.PlayerDataCenter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.UUID;

@EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public class LightPointStoreSyncHandler {

    @SubscribeEvent
    public static void onLightPointStoreChanged(PlayerLightPointStoreChangedEvent event) {
        ServerPlayer player = ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayer(event.getPlayerUUID());
        if (player == null) {
            return;
        }

        var store = PlayerStoreManager.getPlayerStore(event.getPlayerUUID());
        if (store != null) {
            ListTag itemList = buildItemList(store, player);
            NetworkHandler.sendLightPointCoreSyncToClient(player, itemList, store.getItemHandler().getSlots());
        }

        sendDataSnapshotToClient(player);
    }

    // 核心变动会合并至下一刻重算，等禁用状态与属性更新完毕后再同步。
    @SubscribeEvent
    public static void onWingmanSplashChanged(PlayerAttributesCalculatedEvent event) {
        ServerPlayer player = event.getPlayer();
        if (player == null || player.connection == null) return;
        if (!event.isFullRecalculation() && !affectsExplosionRadius(event)) return;
        NetworkHandler.sendPlayerDataSnapshotToClient(player, wingmanSplashSnapshot(player));
    }

    private static boolean affectsExplosionRadius(PlayerAttributesCalculatedEvent event) {
        for (String name : event.getDirtyAttributes()) {
            var definition = AttributeManager.getAttributeDefinition(name);
            if (definition != null && "explosion_radius".equals(definition.getGroup())) return true;
        }
        return false;
    }

    public static CompoundTag wingmanSplashSnapshot(ServerPlayer player) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("wingmanShockwave", ExplosiveProjectile.hasShockwave(player));
        tag.putDouble("wingmanRadiusMultiplier", AttributeManager.getGroupAttribute(player.getUUID(), "explosion_radius"));
        return tag;
    }

    private static CompoundTag attackInputModes(ServerPlayer player) {
        var modes = AttackModeManager.getPlayerModes(player.getUUID());
        CompoundTag tag = new CompoundTag();
        // 督战者锁定期间，客户端仍要把普通左键交给原版攻击包，供服务端标记。
        boolean unlocked = !PlayerAttackLockManager.isLocked(player);
        tag.putBoolean("chargedAttackEnabled", unlocked && modes.hasChargedAttack());
        tag.putBoolean("assaultEnabled", unlocked && modes.hasAssault());
        return tag;
    }

    public static void sendAttackInputModes(ServerPlayer player) {
        NetworkHandler.sendPlayerDataSnapshotToClient(player, attackInputModes(player));
    }

    public static void sendDataSnapshotToClient(ServerPlayer player) {
        UUID uuid = player.getUUID();

        CompoundTag snapshot = attackInputModes(player);

        var store = PlayerStoreManager.getPlayerStore(uuid);
        if (store != null) {
            snapshot.put("items", buildItemList(store, player));
            snapshot.putInt("slotCount", store.getItemHandler().getSlots());
        }

        ShieldData shieldData = PlayerDataCenter.getData(uuid, "shield");
        if (shieldData != null) {
            snapshot.putDouble("currentShield", shieldData.getCurrentShield());
            snapshot.putDouble("maxShield", shieldData.getMaxShield());
        }

        String activeType = "none";
        var types = ShieldTypeManager.getPlayerShieldTypes(uuid);
        for (IShieldType.ShieldTypeData data : types) {
            if (data.active()) {
                activeType = data.type().getName();
                break;
            }
        }
        snapshot.putString("activeShieldType", activeType);
        PlayerDataCenter.setData(uuid, "active_shield_type", activeType);

        NetworkHandler.sendPlayerDataSnapshotToClient(player, snapshot);
    }

    /**
     * 构建物品列表 - 只保存非空物品，带Slot索引
     */
    private static ListTag buildItemList(com.gytrinket.gytrinket.storage.PlayerStore store, ServerPlayer player) {
        ListTag itemList = new ListTag();
        var handler = store.getItemHandler();
        for (int i = 0; i < handler.getSlots(); i++) {
            var stack = handler.getStackInSlot(i);
            if (!stack.isEmpty()) {
                CompoundTag itemTag = (CompoundTag) stack.save(player.registryAccess());
                itemTag.putByte("Slot", (byte) i);
                itemList.add(itemTag);
            }
        }
        return itemList;
    }
}
