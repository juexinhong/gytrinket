package com.gytrinket.gytrinket.client.datacenter;

import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.compat.ShieldEquipmentPolicy;
import com.gytrinket.gytrinket.client.storage.ClientPlayerStoreManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class ClientDataSnapshot {

    private ItemStack[] items = new ItemStack[0];
    /** Curios 饰品栏本地缓存（客户端本地刷新，服务端 NBT 同步不含饰品） */
    private ItemStack[] curiosItems = new ItemStack[0];
    private double currentShield = 0;
    private double maxShield = 0;
    private Boolean chargedAttackEnabled;
    private Boolean assaultEnabled;
    private boolean wingmanShockwave;
    private double wingmanRadiusMultiplier = 1.0D;
    private String activeShieldType = "none";
    private Map<String, Double> keyAttributes = new HashMap<>();

    public void loadFromNBT(CompoundTag tag) {
        if (tag.contains("chargedAttackEnabled")) chargedAttackEnabled = tag.getBoolean("chargedAttackEnabled");
        if (tag.contains("assaultEnabled")) assaultEnabled = tag.getBoolean("assaultEnabled");
        if (tag.contains("wingmanShockwave")) wingmanShockwave = tag.getBoolean("wingmanShockwave");
        if (tag.contains("wingmanRadiusMultiplier")) wingmanRadiusMultiplier = tag.getDouble("wingmanRadiusMultiplier");
        if (tag.contains("items")) {
            items = ClientPlayerStoreManager.readCoreItems(tag);
        }

        if (tag.contains("currentShield")) {
            currentShield = tag.getDouble("currentShield");
        }
        if (tag.contains("maxShield")) {
            maxShield = tag.getDouble("maxShield");
        }
        if (tag.contains("activeShieldType")) {
            activeShieldType = tag.getString("activeShieldType");
        }

        if (tag.contains("attributes")) {
            CompoundTag attrTag = tag.getCompound("attributes");
            Map<String, Double> attrs = new HashMap<>();
            for (String key : attrTag.getAllKeys()) {
                attrs.put(key, attrTag.getDouble(key));
            }
            keyAttributes = attrs;
        }
    }

    public boolean hasItem(Item item) {
        if (item == null || items == null) {
            return false;
        }
        for (ItemStack stack : items) {
            if (!stack.isEmpty() && ShieldEquipmentPolicy.canPlaceInCore(stack) && stack.getItem() == item) {
                return true;
            }
        }
        return false;
    }

    public boolean hasItem(ItemStack targetStack) {
        if (targetStack == null || targetStack.isEmpty() || items == null) {
            return false;
        }
        for (ItemStack stack : items) {
            if (!stack.isEmpty() && ShieldEquipmentPolicy.canPlaceInCore(stack) && ItemStack.isSameItem(stack, targetStack)) {
                return true;
            }
        }
        return false;
    }

    public ItemStack getItemInSlot(int slot) {
        if (items == null || slot < 0 || slot >= items.length) {
            return ItemStack.EMPTY;
        }
        return items[slot];
    }

    public int getSlotCount() {
        return items != null ? items.length : 0;
    }

    /** 客户端本地刷新 Curios 饰品栏缓存（含本模组效果的判定由读取方谓词负责） */
    public void updateCuriosItems(java.util.List<ItemStack> stacks) {
        curiosItems = stacks.toArray(new ItemStack[0]);
    }

    /** Curios 饰品栏缓存的槽位数 */
    public int getCuriosSlotCount() {
        return curiosItems != null ? curiosItems.length : 0;
    }

    /** 获取 Curios 饰品栏缓存中指定槽位的物品 */
    public ItemStack getCuriosItemInSlot(int slot) {
        if (curiosItems == null || slot < 0 || slot >= curiosItems.length) {
            return ItemStack.EMPTY;
        }
        return curiosItems[slot];
    }

    /** 光点核心是否已满（所有槽位都有物品，未加载数据时视为未满） */
    public boolean isCoreFull() {
        if (items == null || items.length == 0) return false;
        for (ItemStack stack : items) {
            if (stack == null || stack.isEmpty()) return false;
        }
        return true;
    }

    public double getCurrentShield() {
        return currentShield;
    }

    public double getMaxShield() {
        return maxShield;
    }

    public String getActiveShieldType() {
        return activeShieldType;
    }

    public Double getAttribute(String name) {
        return keyAttributes.get(name);
    }

    public Map<String, Double> getAttributes() {
        return Collections.unmodifiableMap(keyAttributes);
    }

    public Boolean chargedAttackEnabled() { return chargedAttackEnabled; }
    public Boolean assaultEnabled() { return assaultEnabled; }

    /** 服务端确认有效装备与范围属性，震撼弹倍率随同步配置实时更新。 */
    public double wingmanSplashLength() {
        double length = ExplosiveProjectile.splashLength(wingmanShockwave) * wingmanRadiusMultiplier;
        return Double.isFinite(length) ? Math.max(0.0D, length) : 0.0D;
    }


    public void reset() {
        chargedAttackEnabled = null;
        assaultEnabled = null;
        wingmanShockwave = false;
        wingmanRadiusMultiplier = 1.0D;
        items = new ItemStack[0];
        curiosItems = new ItemStack[0];
        currentShield = 0;
        maxShield = 0;
        activeShieldType = "none";
        keyAttributes.clear();
    }
}
