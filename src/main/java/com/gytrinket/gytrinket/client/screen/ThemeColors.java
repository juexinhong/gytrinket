package com.gytrinket.gytrinket.client.screen;

/**
 * 全局 UI 主题基础色板（新星漂移 · 暗虚空霓虹矢量风）
 * <p>
 * 多模式动态主题色见 {@link UITheme}，本类提供通用基础色、语义状态色与默认回退值。
 */
public final class ThemeColors {
    private ThemeColors() {}

    // ===== 面板默认（深空暗虚空 + 电青） =====
    public static final int BG_COLOR = 0xDE060B18;
    public static final int BG_BOTTOM_COLOR = 0xEC040710;
    public static final int BORDER_COLOR = 0xFF29E3FF;
    public static final int SLOT_COLOR = 0xCC0B1324;
    public static final int SLOT_HOVER_COLOR = 0xE613223C;
    public static final int TEXT_COLOR = 0xFFE6F0FF;
    public static final int ACCENT_COLOR = 0xFF29E3FF;
    public static final int SECONDARY_COLOR = 0xFF3E8BFF;
    public static final int VALUE_COLOR = 0xFF3EF2C8;
    public static final int ATTR_CELL_COLOR = 0xCC0E172A;
    public static final int ATTR_CELL_HOVER = 0xE6172744;
    public static final int ATTR_DELETE_HOVER = 0xE63D1422;
    public static final int DELETE_COLOR = 0xFFFF5277;

    // ===== 语义状态色（统一蓝青色系） =====
    /** 正向/启用规则色（亮青） */
    public static final int POSITIVE_COLOR = 0xFF3EE0C8;
    /** 负向/禁用/告警色（柔和绯红） */
    public static final int NEGATIVE_COLOR = 0xFFFF5A66;
    /** 昂贵/特化提示色（冰天蓝） */
    public static final int WARNING_COLOR = 0xFF7AD8FF;
    /** 可升级高亮色（冰白青） */
    public static final int UPGRADE_READY_COLOR = 0xFFA8F7FF;

    // ===== 玩家面板 =====
    public static final int PANEL_BG_COLOR = BG_COLOR;
    public static final int PANEL_BORDER_COLOR = ACCENT_COLOR;
    public static final int PANEL_SLOT_COLOR = SLOT_COLOR;
    public static final int PANEL_SLOT_HOVER_COLOR = SLOT_HOVER_COLOR;
    public static final int PANEL_ACCENT_COLOR = ACCENT_COLOR;

    // ===== 升级面板 =====
    public static final int UPGRADE_BORDER_COLOR = ACCENT_COLOR;
    public static final int UPGRADE_SLOT_COLOR = SLOT_COLOR;
    public static final int UPGRADE_SLOT_HOVER_COLOR = SLOT_HOVER_COLOR;
    public static final int UPGRADE_ACCENT_COLOR = ACCENT_COLOR;

    // ===== 滚动条 =====
    public static final int SCROLLBAR_TRACK_COLOR = 0x88101C33;
    public static final int SCROLLBAR_THUMB_COLOR = ACCENT_COLOR;
    public static final int PANEL_SCROLLBAR_TRACK = SCROLLBAR_TRACK_COLOR;
    public static final int PANEL_SCROLLBAR_THUMB = ACCENT_COLOR;

    // ===== 通用 =====
    public static final int SELECTED_ROW_COLOR = 0xCC132642;
    public static final int DIVIDER_COLOR = 0xFF1D3456;
    public static final int HINT_COLOR = 0xFF7D94B8;

    // ===== 按钮 / 导航标签 =====
    public static final int BUTTON_COLOR = 0xC80A1120;
    public static final int BUTTON_HOVER_COLOR = 0xE8142440;
    public static final int BUTTON_TEXT_COLOR = 0xFFEAF2FF;
    /** 按钮禁用态底色（刷新点耗尽等场景） */
    public static final int BUTTON_DISABLED_COLOR = 0xAA080C15;
    /** 按钮禁用态边框（暗灰） */
    public static final int BUTTON_DISABLED_BORDER = 0xFF2E384D;
    public static final int TAB_ACTIVE_COLOR = 0xE6142440;
    public static final int TAB_INACTIVE_COLOR = 0xAA09101E;
}
