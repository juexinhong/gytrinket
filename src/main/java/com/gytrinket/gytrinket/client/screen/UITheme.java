package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.config.PlayModeManager;

/**
 * 全局多模式 UI 主题定义（统一蓝色系 · 蓝/青色相流光）。
 * <p>
 * 所有游玩模式均严格保持在深蓝、电蓝、天蓝、冰青色系内，通过明度、冷暖蓝青偏向、
 * 模式徽章与功能区布局实现清晰且和谐的模式特化。
 */
public enum UITheme {

    /** 升级点构建池模式：经典深蓝 + 电蓝/青流光 */
    BUILD_POOL(
            PlayModeManager.MODE_BUILD_POOL,
            "screen.gytrinket.mode_badge.build_pool",
            0xE60D1528, 0xF0080E1C,
            0xFF3D8BFF, 0xFF3EE0C8,
            0xFF3EE0C8,
            0xFF152038, 0xFF223458,
            0xFF1E3256, 0xFF273D63
    ),

    /** 物品合成模式（轻度）：清澈天蓝 + 冰青流光 */
    CRAFTING_LIGHT(
            PlayModeManager.MODE_CRAFTING_LIGHT,
            "screen.gytrinket.mode_badge.crafting_light",
            0xE60C182A, 0xF008101E,
            0xFF4CC3FF, 0xFF6CF2E8,
            0xFF5CEAD8,
            0xFF15243A, 0xFF21395C,
            0xFF1C3559, 0xFF28466B
    ),

    /** 物品合成模式（重度）：深邃钴蓝 + 钢蓝青光 */
    CRAFTING_HEAVY(
            PlayModeManager.MODE_CRAFTING_HEAVY,
            "screen.gytrinket.mode_badge.crafting_heavy",
            0xE60B1224, 0xF0070C18,
            0xFF2D6CE6, 0xFF4AA8FF,
            0xFF5CC4FF,
            0xFF131D34, 0xFF1E2F54,
            0xFF1A2C50, 0xFF253A62
    ),

    /** 构建池与合成混合模式：亮海蓝 + 青霓虹流光 */
    HYBRID(
            PlayModeManager.MODE_BUILD_POOL_AND_CRAFTING,
            "screen.gytrinket.mode_badge.hybrid",
            0xE60C1629, 0xF0080F1D,
            0xFF359BFF, 0xFF36E8DC,
            0xFF4BE8D8,
            0xFF15223B, 0xFF22365E,
            0xFF1D335A, 0xFF284169
    ),

    /** 点点光辉代币模式：澄澈晶蓝 + 冰白青辉 */
    TOKEN(
            0,
            "screen.gytrinket.mode_badge.token",
            0xE60F1A30, 0xF0091122,
            0xFF66C8FF, 0xFFA8F6FF,
            0xFF8CF0FF,
            0xFF182742, 0xFF253C66,
            0xFF203860, 0xFF2D4B75
    );

    public final int playModeId;
    public final String badgeTranslationKey;
    public final int bgTop;
    public final int bgBottom;
    public final int accent;
    public final int secondary;
    public final int valueColor;
    public final int slotFill;
    public final int slotHoverFill;
    public final int selectedRow;
    public final int dividerColor;

    private SolidUIRenderer cachedRenderer;

    UITheme(int playModeId, String badgeTranslationKey,
            int bgTop, int bgBottom,
            int accent, int secondary, int valueColor,
            int slotFill, int slotHoverFill, int selectedRow,
            int dividerColor) {
        this.playModeId = playModeId;
        this.badgeTranslationKey = badgeTranslationKey;
        this.bgTop = bgTop;
        this.bgBottom = bgBottom;
        this.accent = accent;
        this.secondary = secondary;
        this.valueColor = valueColor;
        this.slotFill = slotFill;
        this.slotHoverFill = slotHoverFill;
        this.selectedRow = selectedRow;
        this.dividerColor = dividerColor;
    }

    /** 根据当前客户端已同步配置解析游玩模式主题 */
    public static UITheme currentMode() {
        if (Config.isRandomBuildTokenEnabled()) {
            return TOKEN;
        }
        boolean poolEnabled = Config.isRandomBuildEnabled();
        boolean craftingOpen = Config.DISABLE_CRAFTING_MODE.get() == 0;
        boolean expensive = Config.areExpensiveRecipesEnabled();
        if (poolEnabled) {
            return craftingOpen ? HYBRID : BUILD_POOL;
        }
        return expensive ? CRAFTING_HEAVY : CRAFTING_LIGHT;
    }

    public static UITheme forPlayMode(int mode) {
        return switch (mode) {
            case PlayModeManager.MODE_CRAFTING_LIGHT -> CRAFTING_LIGHT;
            case PlayModeManager.MODE_CRAFTING_HEAVY -> CRAFTING_HEAVY;
            case PlayModeManager.MODE_BUILD_POOL_AND_CRAFTING -> HYBRID;
            default -> BUILD_POOL;
        };
    }

    public boolean isCraftingOnly() {
        return this == CRAFTING_LIGHT || this == CRAFTING_HEAVY;
    }

    public SolidUIRenderer renderer() {
        if (cachedRenderer == null) {
            cachedRenderer = SolidUIRenderer.builder()
                    .bgColor(bgTop)
                    .bgBottomColor(bgBottom)
                    .borderColor(accent)
                    .accentColor(accent)
                    .secondaryColor(secondary)
                    .slotColor(slotFill)
                    .slotHoverColor(slotHoverFill)
                    .selectedRowColor(selectedRow)
                    .valueColor(valueColor)
                    .dividerColor(dividerColor)
                    .scrollbarTrackColor(ScreenUtils.withAlpha(dividerColor, 130))
                    .scrollbarThumbColor(ThemeColors.ACCENT_COLOR)
                    .build();
        }
        return cachedRenderer;
    }
}
