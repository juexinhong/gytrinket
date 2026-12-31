package com.gytrinket.gytrinket.client.network;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.config.ConfigValueRegistry;
import com.gytrinket.gytrinket.config.PlayModeManager;
import com.gytrinket.gytrinket.client.screen.AbstractPanelScreen;
import com.gytrinket.gytrinket.client.screen.ConfigEntriesScreen;
import com.gytrinket.gytrinket.client.screen.ConfigPanelScreen;
import com.gytrinket.gytrinket.client.screen.FirstRunModeScreen;
import com.gytrinket.gytrinket.client.screen.PlayerPanelScreen;
import com.gytrinket.gytrinket.client.screen.UpgradeSelectScreen;
import com.gytrinket.gytrinket.client.screen.UpgradeTargetScreen;
import com.gytrinket.gytrinket.client.ClientItemAttributes;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.network.packet.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.HashMap;
import java.util.Map;

public final class ClientPacketHandler {
    private ClientPacketHandler() {}

    public static void handleProjectileScale(ProjectileScalePayload msg) {
        // payload.handle 已在 enqueueWork 主线程执行
        com.gytrinket.gytrinket.client.projectile.ClientProjectileScaleCache.put(msg.entityId(), msg.scale());
    }

    public static void handleSyncModLevel(SyncModLevelPayload msg) {
        com.gytrinket.gytrinket.client.datacenter.ClientDataCenter.updateModLevel(
            msg.modLevel(), msg.upgradeExp(), msg.upgradePoints(), msg.randomPoints());
    }

    public static void handleSyncTokenCount(SyncTokenCountPayload msg) {
        com.gytrinket.gytrinket.client.datacenter.ClientDataCenter.updateTokenCount(msg.tokenCount());
    }

    public static void handleSyncDisabledReasons(SyncDisabledReasonsPayload msg) {
        com.gytrinket.gytrinket.client.datacenter.ClientDataCenter.updateDisabledReasons(msg.reasons());
    }

    public static void handleResponseRandomBuild(ResponseRandomBuildPayload msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PlayerPanelScreen ps) {
            ps.updateRandomPool(msg.itemIds());
        }
    }

    public static void handleFirstRunModeRequired() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof FirstRunModeScreen) {
            return;
        }
        if (mc.screen == null) {
            mc.setScreen(new FirstRunModeScreen());
        }
    }

    public static void handleResponsePanelData(ResponsePanelDataPayload msg) {
        com.gytrinket.gytrinket.client.datacenter.ClientDataCenter.updateModLevel(
            msg.modLevel(), msg.upgradeExp(), msg.upgradePoints(), msg.randomPoints());
        com.gytrinket.gytrinket.client.datacenter.ClientDataCenter.updateTokenCount(msg.tokenCount());
        Minecraft mc = Minecraft.getInstance();
        Screen currentScreen = mc.screen;
        PlayerPanelScreen panelScreen = null;

        if (currentScreen instanceof UpgradeSelectScreen selectScreen) {
            if (selectScreen.getParentScreen() instanceof PlayerPanelScreen ps) {
                panelScreen = ps;
            }
            String baseKey = selectScreen.getBaseItemKey();
            String upgradedKey = selectScreen.getUpgradedItemKey();
            boolean stillValid = false;
            ListTag matchedIngredients = null;
            for (int i = 0; i < msg.upgradeTargets().size(); i++) {
                CompoundTag targetTag = msg.upgradeTargets().getCompound(i);
                if (targetTag.getString("baseItemKey").equals(baseKey)
                        && targetTag.getString("upgradedItemKey").equals(upgradedKey)) {
                    stillValid = true;
                    matchedIngredients = targetTag.getList("ingredients", 10);
                    break;
                }
            }
            if (!stillValid) {
                mc.setScreen(panelScreen);
                currentScreen = panelScreen;
            } else if (matchedIngredients != null) {
                selectScreen.updateIngredients(matchedIngredients);
            }
        } else if (currentScreen instanceof UpgradeTargetScreen targetScreen) {
            if (targetScreen.getParentScreen() instanceof PlayerPanelScreen ps) {
                panelScreen = ps;
            }
        }

        if (currentScreen instanceof PlayerPanelScreen ps) {
            ps.updateData(msg.attributes(), msg.items(), msg.slotCount(), msg.upgradeData(), msg.upgradeTargets(),
                    msg.modLevel(), msg.upgradeExp(), msg.upgradePoints(), msg.randomPoints(), msg.tokenCount(), msg.disabledReasons());
        } else if (panelScreen != null) {
            panelScreen.updateData(msg.attributes(), msg.items(), msg.slotCount(), msg.upgradeData(), msg.upgradeTargets(),
                    msg.modLevel(), msg.upgradeExp(), msg.upgradePoints(), msg.randomPoints(), msg.tokenCount(), msg.disabledReasons());
        } else {
            mc.setScreen(new PlayerPanelScreen(
                msg.attributes(), msg.items(), msg.slotCount(), msg.upgradeData(), msg.upgradeTargets(),
                msg.modLevel(), msg.upgradeExp(), msg.upgradePoints(), msg.randomPoints(), msg.tokenCount(), msg.disabledReasons()));
        }
    }

    public static void handleResponseConfigData(ResponseConfigDataPayload msg) {
        syncItemAttributes(msg.itemConfigData());

        Minecraft mc = Minecraft.getInstance();
        Screen currentScreen = mc.screen;
        if (currentScreen instanceof ConfigPanelScreen configScreen) {
            configScreen.updateData(msg.itemConfigData(), msg.allAttributeNames());
        } else if (msg.openScreen()) {
            Screen parent = findParentPanel(currentScreen);
            mc.setScreen(new ConfigPanelScreen(parent, msg.itemConfigData(), msg.allAttributeNames()));
        }
    }

    public static void handleConfigValuesSync(ConfigValuesSyncPayload msg) {
        ConfigValueRegistry.applyClientSync(msg.ids(), msg.values());
        com.gytrinket.gytrinket.client.ClientRecipeDisplayHandler.onConfigValuesSynced();
        Minecraft mc = Minecraft.getInstance();
        Screen currentScreen = mc.screen;
        // 其他玩家已完成首次运行选择（或代币模式已开启）时，关闭已失效的首次运行选择界面
        if (currentScreen instanceof FirstRunModeScreen && !PlayModeManager.isSelectionRequired()) {
            mc.setScreen(null);
            currentScreen = null;
        }
        if (currentScreen instanceof ConfigEntriesScreen entriesScreen) {
            entriesScreen.refreshRows();
        } else if (msg.openScreen()) {
            Screen parent = findParentPanel(currentScreen);
            mc.setScreen(new ConfigEntriesScreen(parent));
        }
    }

    private static Screen findParentPanel(Screen screen) {
        if (screen instanceof PlayerPanelScreen) return screen;
        if (screen instanceof AbstractPanelScreen aps) {
            Screen parent = findParentPanel(aps.getParentScreen());
            if (parent instanceof PlayerPanelScreen) return parent;
        }
        return screen;
    }

    private static void syncItemAttributes(ListTag itemConfigData) {
        Map<String, Map<String, Double>> items = new HashMap<>();

        for (int i = 0; i < itemConfigData.size(); i++) {
            CompoundTag itemTag = itemConfigData.getCompound(i);
            String itemId = itemTag.getString("itemId");
            ListTag attrsTag = itemTag.getList("attributes", 10);
            Map<String, Double> attrs = new HashMap<>();
            for (int j = 0; j < attrsTag.size(); j++) {
                CompoundTag attrTag = attrsTag.getCompound(j);
                attrs.put(attrTag.getString("name"), attrTag.getDouble("value"));
            }
            if (!attrs.isEmpty()) {
                items.put(itemId, attrs);
            }
        }
        ClientItemAttributes.replace(items);
    }
}
