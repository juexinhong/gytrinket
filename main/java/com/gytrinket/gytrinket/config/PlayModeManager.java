package com.gytrinket.gytrinket.config;

import com.gytrinket.shared.network.MessageValidation;

/**
 * 首次运行游玩模式选择。
 * <p>
 * 携带 {@link Config#FIRST_RUN_ENABLED} = true 进入游戏时，玩家必须先在本模组面板中
 * 选择一种游玩模式；选择后按模式写入对应配置并关闭首次运行标记。
 * 若启用了代币机制，则无视首次运行配置，不询问游玩模式。
 */
public final class PlayModeManager {

    private PlayModeManager() {}

    /** 1：升级点构建池模式 */
    public static final int MODE_BUILD_POOL = 1;
    /** 2：物品合成模式（轻度） */
    public static final int MODE_CRAFTING_LIGHT = 2;
    /** 3：物品合成模式（重度） */
    public static final int MODE_CRAFTING_HEAVY = 3;
    /** 4：构建池与物品合成模式 */
    public static final int MODE_BUILD_POOL_AND_CRAFTING = 4;

    /**
     * 需要消耗升级点的快速装备模式：实际消耗直接跟随构建池单次兑换消耗的升级点数量
     * （基础 1 点 × random_build.upgradePointsMultiplier，默认 8 点）。
     */
    public static final int QUICK_EQUIP_FOLLOW_BUILD_POOL_COST = 1;

    /**
     * 当前是否需要玩家先选择游玩模式。
     * 代币机制启用时无视首次运行配置变量。
     */
    public static boolean isSelectionRequired() {
        return Config.isFirstRunEnabled() && !Config.isRandomBuildTokenEnabled();
    }

    /**
     * 应用玩家选择的游玩模式并关闭首次运行标记。
     *
     * @return 模式有效且当前确实需要选择时返回 true
     */
    public static boolean applySelection(int mode) {
        if (!isSelectionRequired() || !MessageValidation.validPlayMode(mode)) {
            return false;
        }
        switch (mode) {
            case MODE_BUILD_POOL -> {
                // 升级点构建池模式：启用构建池兑换，合成禁用 = 1
                Config.RANDOM_BUILD_ENABLED.set(true);
                Config.DISABLE_CRAFTING_MODE.set(1);
                Config.QUICK_EQUIP_UPGRADE_POINTS_COST.set(QUICK_EQUIP_FOLLOW_BUILD_POOL_COST);
                Config.EXPENSIVE_RECIPES_ENABLED.set(false);
            }
            case MODE_CRAFTING_LIGHT -> {
                // 物品合成模式（轻度）：合成禁用 = 0，禁止构建池兑换，快速装备跟随构建池消耗
                Config.RANDOM_BUILD_ENABLED.set(false);
                Config.DISABLE_CRAFTING_MODE.set(0);
                Config.QUICK_EQUIP_UPGRADE_POINTS_COST.set(QUICK_EQUIP_FOLLOW_BUILD_POOL_COST);
                Config.EXPENSIVE_RECIPES_ENABLED.set(false);
            }
            case MODE_CRAFTING_HEAVY -> {
                // 物品合成模式（重度）：合成禁用 = 0，禁止构建池兑换，快速装备免费，配方昂贵
                Config.RANDOM_BUILD_ENABLED.set(false);
                Config.DISABLE_CRAFTING_MODE.set(0);
                Config.QUICK_EQUIP_UPGRADE_POINTS_COST.set(0);
                Config.EXPENSIVE_RECIPES_ENABLED.set(true);
            }
            case MODE_BUILD_POOL_AND_CRAFTING -> {
                // 构建池与物品合成模式：合成禁用 = 0，启用构建池兑换，快速装备跟随构建池消耗，配方昂贵
                Config.RANDOM_BUILD_ENABLED.set(true);
                Config.DISABLE_CRAFTING_MODE.set(0);
                Config.QUICK_EQUIP_UPGRADE_POINTS_COST.set(QUICK_EQUIP_FOLLOW_BUILD_POOL_COST);
                Config.EXPENSIVE_RECIPES_ENABLED.set(true);
            }
            default -> {
                return false;
            }
        }
        Config.FIRST_RUN_ENABLED.set(false);
        Config.SPEC.save();
        return true;
    }
}
