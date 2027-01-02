package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.shared.display.DisplayOrder.Category;
import com.gytrinket.gytrinket.client.datacenter.ClientDataCenter;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.attribute.PanelStatSummary;
import com.gytrinket.gytrinket.core.level.ModLevelData;
import com.gytrinket.gytrinket.core.random_build.RandomBuildManager;
import com.gytrinket.gytrinket.network.packet.RandomBuildEquipPayload;
import com.gytrinket.gytrinket.network.packet.RequestConfigDataPayload;
import com.gytrinket.gytrinket.network.packet.RequestRandomBuildPayload;
import com.gytrinket.gytrinket.network.packet.RequestRefreshRandomPoolPayload;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 玩家主面板（统一蓝色系 · 蓝青动态流光边框 + 游玩模式特化）。
 * <p>
 * - 左栏：恢复按列纵向排列的 18×18 紧凑槽位；打开界面自动检测每个已装备物品是否凑齐升级材料，
 *   材料足够时高亮该物品槽位边框；左键点击任意可升级物品（材料不足也可点击）即可直接展开升级内容。
 * - 中栏：4 类属性筛选（攻击 / 护盾 / 生命 / 构造体），按 Nova Drift 属性展示方式汇总为固定条目。
 * - 右栏：仅构建池模式使用原版 2-3-2 切角方形槽（无多余提示框）；物品合成模式（轻/重）不显示右栏与升级追踪。
 * - 顶栏：白色加粗「玩家面板」标题 + 模式徽章 + 「配置」按钮（取消独立「升级」按钮）。
 */
public class PlayerPanelScreen extends AbstractPanelScreen {

    private static final int MAX_ITEMS_COLUMNS = 5;
    private static final int MIN_ATTRIBUTE_WIDTH = 96;
    private static final int PAGE_BUTTON_SIZE = 14;
    private static final int SLOT_SIZE = 18;
    private static final int SLOT_STEP = 20;
    private static final int ATTR_ROW_H = 12;
    private static final int TEXT_WHITE = 0xFFFFFFFF;

    private static final List<Category> STAT_TABS = List.of(
            Category.ATTACK, Category.SHIELD, Category.LIFE, Category.CONSTRUCT);

    private enum StatFormat { NUMBER, PERCENT, SIGNED_PERCENT, PERCENT_PER_SECOND, SECONDS }

    private record StatSpec(String labelKey, String valueKey, StatFormat format) {}

    private static final StatSpec[] ATTACK_STATS = {
            new StatSpec("screen.gytrinket.stat.attack_damage", PanelStatSummary.ATTACK_DAMAGE, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.melee_damage_base", PanelStatSummary.MELEE_DAMAGE_BASE, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.melee_damage_bonus", PanelStatSummary.MELEE_DAMAGE_BONUS, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.ranged_damage_base", PanelStatSummary.RANGED_DAMAGE_BASE, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.ranged_damage_bonus", PanelStatSummary.RANGED_DAMAGE_BONUS, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.global_damage_bonus", PanelStatSummary.GLOBAL_DAMAGE_BONUS, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.attack_speed", PanelStatSummary.ATTACK_SPEED, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.combo", PanelStatSummary.COMBO, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.player_knockback_power", PanelStatSummary.PLAYER_KNOCKBACK_POWER, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.weapon_extra_damage", PanelStatSummary.WEAPON_EXTRA_DAMAGE, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.weapon_projectile_count", PanelStatSummary.WEAPON_PROJECTILE_COUNT, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.weapon_projectile_speed", PanelStatSummary.WEAPON_PROJECTILE_SPEED, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.weapon_projectile_size", PanelStatSummary.WEAPON_PROJECTILE_SIZE, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.weapon_spread_angle", PanelStatSummary.WEAPON_SPREAD_ANGLE, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.weapon_homing_angle", PanelStatSummary.WEAPON_HOMING_ANGLE, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.explosion_damage", PanelStatSummary.EXPLOSION_DAMAGE, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.explosion_radius", PanelStatSummary.EXPLOSION_RADIUS, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.weapon_explosion_radius", PanelStatSummary.WEAPON_EXPLOSION_RADIUS, StatFormat.SIGNED_PERCENT)
    };

    private static final StatSpec[] SHIELD_STATS = {
            new StatSpec("screen.gytrinket.stat.shield_value", PanelStatSummary.SHIELD_VALUE, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.shield_regen", PanelStatSummary.SHIELD_REGEN, StatFormat.PERCENT_PER_SECOND),
            new StatSpec("screen.gytrinket.stat.shield_damage_reduction", PanelStatSummary.SHIELD_DAMAGE_REDUCTION, StatFormat.PERCENT),
            new StatSpec("screen.gytrinket.stat.shield_self_damage_reduction", PanelStatSummary.SHIELD_SELF_DAMAGE_REDUCTION, StatFormat.PERCENT),
            new StatSpec("screen.gytrinket.stat.shield_effect_power", PanelStatSummary.SHIELD_EFFECT_POWER, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.shield_effect_radius", PanelStatSummary.SHIELD_EFFECT_RADIUS, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.shield_cooldown", PanelStatSummary.SHIELD_COOLDOWN, StatFormat.SECONDS)
    };

    private static final StatSpec[] LIFE_STATS = {
            new StatSpec("screen.gytrinket.stat.player_health", PanelStatSummary.PLAYER_HEALTH, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.player_regen", PanelStatSummary.PLAYER_REGEN, StatFormat.PERCENT_PER_SECOND),
            new StatSpec("screen.gytrinket.stat.player_damage_reduction", PanelStatSummary.PLAYER_DAMAGE_REDUCTION, StatFormat.PERCENT),
            new StatSpec("screen.gytrinket.stat.player_self_damage_reduction", PanelStatSummary.PLAYER_SELF_DAMAGE_REDUCTION, StatFormat.PERCENT),
            new StatSpec("screen.gytrinket.stat.player_coating", PanelStatSummary.PLAYER_COATING, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.player_adaptive_armor_duration", PanelStatSummary.PLAYER_ADAPTIVE_ARMOR_DURATION, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.player_knockback_resistance", PanelStatSummary.PLAYER_KNOCKBACK_RESISTANCE, StatFormat.PERCENT),
            new StatSpec("screen.gytrinket.stat.player_thrust", PanelStatSummary.PLAYER_THRUST, StatFormat.SIGNED_PERCENT)
    };

    private static final StatSpec[] CONSTRUCT_STATS = {
            new StatSpec("screen.gytrinket.stat.construct_hull_modifier", PanelStatSummary.CONSTRUCT_HULL_MODIFIER, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.construct_attack_speed_modifier", PanelStatSummary.CONSTRUCT_ATTACK_SPEED_MODIFIER, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.construct_build_speed_modifier", PanelStatSummary.CONSTRUCT_BUILD_SPEED_MODIFIER, StatFormat.SIGNED_PERCENT),
            new StatSpec("screen.gytrinket.stat.construct_turret_limit", PanelStatSummary.CONSTRUCT_TURRET_LIMIT, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.construct_drone_limit", PanelStatSummary.CONSTRUCT_DRONE_LIMIT, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.construct_wingman_limit", PanelStatSummary.CONSTRUCT_WINGMAN_LIMIT, StatFormat.NUMBER),
            new StatSpec("screen.gytrinket.stat.construct_swarm_limit", PanelStatSummary.CONSTRUCT_SWARM_LIMIT, StatFormat.NUMBER)
    };

    // 随机构建池：原版四边形槽位 2-3-2 排列
    private static final int POOL_SIZE = 18;
    private static final int POOL_STEP = 20;
    private static final int[] POOL_ROW_COLS = {2, 3, 2};
    private static final int POOL_GRID_W = 3 * POOL_STEP - 2; // 58
    private static final int POOL_SLOTS = 7;

    private Map<String, Double> attributes;
    private ItemStack[] equippedItems;
    private int[] shownSlots;
    private int shownCount;
    private int equipmentPage;
    private int[] upgradeReadySlots;
    private final Object2IntOpenHashMap<ResourceLocation> inventoryCounts = new Object2IntOpenHashMap<>();
    private int slotCount;
    private CompoundTag upgradeDataTag;
    private ListTag upgradeTargets;
    private int modLevel;
    private int upgradeExp;
    private int upgradePoints;
    private int randomPoints;
    private int tokenCount;
    private String[] disabledReasons = new String[0];

    private Category activeAttrFilter = Category.ATTACK;
    private StatSpec[] activeStatSpecs;
    private String[] formattedStats;
    private int attrVisibleLines;
    private Component hoveredText;
    private final ScrollBarComponent scrollBar = new ScrollBarComponent(3, 10);

    private ItemStack hoveredItem = ItemStack.EMPTY;
    private int hoveredRealSlot = -1;
    private List<CompoundTag> hoveredItemUpgrades = List.of();
    private boolean hoveredItemUpgradeReady = false;

    // 物品注册名 -> 对应可升级条目列表（每次打开/数据更新自动构建）
    private final Map<ResourceLocation, List<CompoundTag>> upgradesByBaseItem = new HashMap<>();

    // 随机构建随机池
    private List<String> randomPool = List.of();
    private int hoveredPoolIndex = -1;

    // 底部升级点悬停区域
    private int pointsHoverX, pointsHoverY, pointsHoverW;
    private boolean pointsPenalized;

    private UITheme activeTheme;
    private SciFiButton configButton;
    private SciFiButton refreshButton;

    public PlayerPanelScreen(Map<String, Double> attributes, ListTag items, int slotCount,
                             CompoundTag upgradeDataTag, ListTag upgradeTargets,
                             int modLevel, int upgradeExp, int upgradePoints, int randomPoints,
                             int tokenCount, String[] disabledReasons) {
        super(Component.translatable("screen.gytrinket.player_panel"), null, SolidUIRenderer.forCurrentMode());
        this.activeTheme = UITheme.currentMode();
        this.attributes = attributes != null ? attributes : Map.of();
        this.slotCount = slotCount;
        this.upgradeDataTag = upgradeDataTag != null ? upgradeDataTag : new CompoundTag();
        this.upgradeTargets = upgradeTargets != null ? upgradeTargets : new ListTag();
        this.modLevel = modLevel;
        this.upgradeExp = upgradeExp;
        this.upgradePoints = upgradePoints;
        this.randomPoints = randomPoints;
        this.tokenCount = tokenCount;
        this.disabledReasons = disabledReasons != null ? disabledReasons : new String[0];
        parseItems(items);
        rebuildUpgradeIndex();
        rebuildSortedAttrs();
    }

    // ===== 布局坐标 =====
    private int bodyTop() { return panelY + 25; }
    private int bodyBottom() { return panelY + panelHeight - 25; }
    private int footerY() { return panelY + panelHeight - 19; }

    private int equipGridTop() { return bodyTop() + 14; }

    /** 窄屏且开启随机构建时，给属性列和随机池留足空间。 */
    private int maxEquipmentColumns() {
        int available = attrColRight() - MIN_ATTRIBUTE_WIDTH - 10 - equipColX();
        return Math.max(2, Math.min(MAX_ITEMS_COLUMNS, available / SLOT_STEP));
    }

    private int itemsPerColumn() {
        int height = bodyBottom() - equipGridTop() + SLOT_STEP - SLOT_SIZE;
        if (shownCount > (height / SLOT_STEP) * maxEquipmentColumns()) {
            height -= PAGE_BUTTON_SIZE + 2;
        }
        return Math.max(1, height / SLOT_STEP);
    }

    private int equipColumns() {
        int rows = itemsPerColumn();
        return Math.min((shownCount + rows - 1) / rows, maxEquipmentColumns());
    }

    private int equipmentPages() {
        int capacity = itemsPerColumn() * maxEquipmentColumns();
        return Math.max(1, (shownCount + capacity - 1) / capacity);
    }

    private void turnEquipmentPage(int direction) {
        equipmentPage = Math.max(0, Math.min(equipmentPage + direction, equipmentPages() - 1));
        hoveredItem = ItemStack.EMPTY;
        hoveredItemUpgrades = List.of();
    }

    private int equipmentPageButtonAt(double mouseX, double mouseY) {
        if (mouseY < bodyBottom() - PAGE_BUTTON_SIZE || mouseY >= bodyBottom()) return 0;
        double x = mouseX - equipColX();
        if (x < 0 || x >= equipColWidth()) return 0;
        if (x < PAGE_BUTTON_SIZE) return -1;
        if (x >= equipColWidth() - PAGE_BUTTON_SIZE) return 1;
        return 0;
    }

    private int equipColX() { return panelX + 10; }
    private int equipColWidth() { return Math.max(54, equipColumns() * SLOT_STEP); }

    /** 右栏是否显示：仅随机构建池模式显示；物品合成模式（轻/重）均不显示右栏 */
    private boolean hasRightColumn() {
        return Config.isRandomBuildEnabled();
    }

    private int rightColWidth() {
        return hasRightColumn() ? Math.min(136, Math.max(114, panelWidth * 29 / 100)) : 0;
    }

    private int rightColX() { return panelX + panelWidth - 10 - rightColWidth(); }

    private int attrColX() { return equipColX() + equipColWidth() + 10; }
    private int attrColRight() { return hasRightColumn() ? rightColX() - 10 : panelX + panelWidth - 10; }
    private int attrColWidth() { return Math.max(MIN_ATTRIBUTE_WIDTH, attrColRight() - attrColX()); }
    private int attrListTop() { return bodyTop() + 25; }

    private int poolX0() { return rightColX() + (rightColWidth() - POOL_GRID_W) / 2; }
    private int poolY0() { return bodyTop() + 26; }
    private int refreshBtnY() { return poolY0() + POOL_ROW_COLS.length * POOL_STEP + 8; }

    private void parseItems(ListTag items) {
        int size = Math.max(0, slotCount);
        equippedItems = new ItemStack[size];
        shownSlots = new int[size];
        upgradeReadySlots = new int[size];
        shownCount = 0;
        Minecraft mc = Minecraft.getInstance();
        if (items == null || mc.level == null) return;
        for (int i = 0; i < items.size(); i++) {
            CompoundTag tag = items.getCompound(i);
            int slot = tag.contains("slot") ? tag.getInt("slot") : i;
            if (slot >= 0 && slot < slotCount && tag.contains("id")) {
                ItemStack stack = ItemStack.parse(mc.level.registryAccess(), tag).orElse(ItemStack.EMPTY);
                equippedItems[slot] = stack;
            }
        }
        // 同一槽位可能被覆盖，全部解析完毕后再按真实槽位顺序压紧显示列表。
        for (int slot = 0; slot < size; slot++) {
            if (equippedItems[slot] != null && !equippedItems[slot].isEmpty()) shownSlots[shownCount++] = slot;
        }
    }

    private void rebuildUpgradeIndex() {
        upgradesByBaseItem.clear();
        if (upgradeTargets == null) return;
        for (int i = 0; i < upgradeTargets.size(); i++) {
            CompoundTag tag = upgradeTargets.getCompound(i);
            ResourceLocation key = ResourceLocation.tryParse(tag.getString("baseItemKey"));
            if (key != null) {
                upgradesByBaseItem.computeIfAbsent(key, k -> new ArrayList<>()).add(tag);
            }
        }
    }

    public void updateData(Map<String, Double> attributes, ListTag items, int slotCount,
                           CompoundTag upgradeDataTag, ListTag upgradeTargets,
                           int modLevel, int upgradeExp, int upgradePoints, int randomPoints,
                           int tokenCount, String[] disabledReasons) {
        this.attributes = attributes != null ? attributes : Map.of();
        this.slotCount = slotCount;
        this.upgradeDataTag = upgradeDataTag != null ? upgradeDataTag : new CompoundTag();
        this.upgradeTargets = upgradeTargets != null ? upgradeTargets : new ListTag();
        this.modLevel = modLevel;
        this.upgradeExp = upgradeExp;
        this.upgradePoints = upgradePoints;
        this.randomPoints = randomPoints;
        this.tokenCount = tokenCount;
        this.disabledReasons = disabledReasons != null ? disabledReasons : new String[0];
        parseItems(items);
        rebuildUpgradeIndex();
        rebuildSortedAttrs();
    }

    public void updateRandomPool(List<String> pool) {
        this.randomPool = pool != null ? new ArrayList<>(pool) : List.of();
    }

    private void rebuildSortedAttrs() {
        this.activeStatSpecs = switch (activeAttrFilter) {
            case SHIELD -> SHIELD_STATS;
            case LIFE -> LIFE_STATS;
            case CONSTRUCT -> CONSTRUCT_STATS;
            default -> ATTACK_STATS;
        };
        formattedStats = new String[activeStatSpecs.length];
        scrollBar.updateMaxScroll(activeStatSpecs.length, Math.max(1, attrVisibleLines));
    }

    private String formatStatValue(StatSpec spec) {
        double value = attributes.getOrDefault(spec.valueKey(), 0.0);
        if (Math.abs(value) < 0.0005) {
            value = 0.0;
        }
        String number = formatStatNumber(value);
        return switch (spec.format()) {
            case NUMBER -> number;
            case PERCENT -> number + "%";
            case SIGNED_PERCENT -> (value > 0 ? "+" : "") + number + "%";
            case PERCENT_PER_SECOND -> number + "%/s";
            case SECONDS -> number + "s";
        };
    }

    private static String formatStatNumber(double value) {
        String formatted = String.format(Locale.ROOT, "%.2f", value);
        if (formatted.endsWith(".00")) return formatted.substring(0, formatted.length() - 3);
        if (formatted.endsWith("0")) return formatted.substring(0, formatted.length() - 1);
        return formatted;
    }

    /** 逐帧读取实际背包，避免依赖可能漏掉堆叠数量变化的槽位更新标记。 */
    private void snapshotInventoryCounts() {
        inventoryCounts.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Inventory inv = mc.player.getInventory();
        for (ItemStack stack : inv.items) {
            if (!stack.isEmpty()) {
                inventoryCounts.addTo(BuiltInRegistries.ITEM.getKey(stack.getItem()), stack.getCount());
            }
        }
    }

    private boolean hasEnoughMaterialsForTarget(CompoundTag targetTag) {
        ListTag ingredients = targetTag.getList("ingredients", 10);
        if (ingredients.isEmpty()) return false;
        for (int i = 0; i < ingredients.size(); i++) {
            CompoundTag ing = ingredients.getCompound(i);
            int required = ing.getInt("required");
            int collected = ing.getInt("collected");
            int remaining = Math.max(0, required - collected);
            if (remaining <= 0) continue;
            ResourceLocation key = ResourceLocation.tryParse(ing.getString("itemKey"));
            int owned = key != null ? inventoryCounts.getInt(key) : 0;
            if (owned < remaining) {
                return false;
            }
        }
        return true;
    }

    private boolean hasEnoughMaterialsForAny(List<CompoundTag> targets) {
        for (CompoundTag tag : targets) {
            if (hasEnoughMaterialsForTarget(tag)) {
                return true;
            }
        }
        return false;
    }

    private void openUpgradesForItem(List<CompoundTag> itemTargets) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || itemTargets == null || itemTargets.isEmpty()) return;
        if (itemTargets.size() == 1) {
            openUpgradeSelectScreen(itemTargets.get(0));
            return;
        }
        ListTag filtered = new ListTag();
        for (CompoundTag tag : itemTargets) {
            filtered.add(tag.copy());
        }
        mc.setScreen(new UpgradeTargetScreen(this, filtered));
    }

    private void openUpgradeSelectScreen(CompoundTag targetTag) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || targetTag == null) return;
        String baseItemKey = targetTag.getString("baseItemKey");
        String upgradedItemKey = targetTag.getString("upgradedItemKey");
        ListTag ingredients = targetTag.getList("ingredients", 10);
        mc.setScreen(new UpgradeSelectScreen(this, baseItemKey, upgradedItemKey, ingredients));
    }

    private void openConfigScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            PacketDistributor.sendToServer(new RequestConfigDataPayload());
        }
    }

    private void syncTheme() {
        UITheme current = UITheme.currentMode();
        if (current != this.activeTheme) {
            this.activeTheme = current;
            this.renderer = current.renderer();
        }
    }

    @Override
    protected void init() {
        super.init();
        this.activeTheme = UITheme.currentMode();
        this.renderer = activeTheme.renderer();
        initPanelSize(460, 250, 16, 14);

        // 顶部仅保留「配置」按钮（已取消独立「升级」按钮，改为直接点击左侧可升级物品展开）
        int tabH = 14;
        int tabY = panelY + 4;
        Component configLabel = Component.translatable("screen.gytrinket.config_button");
        int configWidth = Math.min(panelWidth / 4, Math.max(46, font.width(configLabel) + 12));
        int configX = panelX + panelWidth - 10 - configWidth;

        this.configButton = SciFiButton.create(
                configLabel,
                button -> openConfigScreen()
        ).bounds(configX, tabY, configWidth, tabH)
                .renderer(renderer)
                .build();
        this.addRenderableWidget(configButton);

        // 随机构建系统启用时请求随机池并创建刷新按钮
        this.refreshButton = null;
        if (Config.isRandomBuildEnabled()) {
            PacketDistributor.sendToServer(new RequestRandomBuildPayload());
            int btnW = rightColWidth() - 16;
            this.refreshButton = SciFiButton.create(
                    refreshButtonLabel(),
                    button -> PacketDistributor.sendToServer(new RequestRefreshRandomPoolPayload())
            ).bounds(rightColX() + 8, refreshBtnY(), btnW, 14)
                    .renderer(renderer)
                    .build();
            this.addRenderableWidget(refreshButton);
        }
    }

    private Component refreshButtonLabel() {
        return Component.translatable("screen.gytrinket.refresh_pool");
    }

    private boolean canAffordPool() {
        return Config.isRandomBuildTokenEnabled()
                ? tokenCount > 0
                : upgradePoints >= RandomBuildManager.getEquipUpgradePointCost();
    }

    private int poolIndexAt(double mouseX, double mouseY) {
        if (!Config.isRandomBuildEnabled()) return -1;
        int x0 = poolX0();
        int y0 = poolY0();
        int idx = 0;
        for (int row = 0; row < POOL_ROW_COLS.length; row++) {
            int cols = POOL_ROW_COLS[row];
            int rowX0 = x0 + (3 - cols) * POOL_STEP / 2;
            for (int col = 0; col < cols; col++) {
                if (idx >= randomPool.size() || idx >= POOL_SLOTS) return -1;
                int sx = rowX0 + col * POOL_STEP;
                int sy = y0 + row * POOL_STEP;
                if (mouseX >= sx && mouseX < sx + POOL_SIZE && mouseY >= sy && mouseY < sy + POOL_SIZE) {
                    return idx;
                }
                idx++;
            }
        }
        return -1;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalScroll, double verticalScroll) {
        if (equipmentPages() > 1 && mouseX >= equipColX() && mouseX < equipColX() + equipColWidth()
                && mouseY >= bodyTop() && mouseY < bodyBottom() && verticalScroll != 0) {
            turnEquipmentPage(verticalScroll < 0 ? 1 : -1);
            return true;
        }
        if (scrollBar.needsScrollbar()) {
            scrollBar.mouseScrolled(verticalScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalScroll, verticalScroll);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (equipmentPages() > 1) {
            int direction = equipmentPageButtonAt(mouseX, mouseY);
            if (direction != 0) {
                turnEquipmentPage(direction);
                return true;
            }
        }

        // 左栏已装备物品点击：任意拥有升级项的物品（无论材料是否足够）点击即展开对应升级内容
        if (!hoveredItem.isEmpty() && !hoveredItemUpgrades.isEmpty()) {
            openUpgradesForItem(hoveredItemUpgrades);
            return true;
        }

        Category tab = attributeTabAt(STAT_TABS, attrColX(), bodyTop() + 13, attrColWidth(), mouseX, mouseY);
        if (tab != null) {
            if (activeAttrFilter != tab) {
                activeAttrFilter = tab;
                scrollBar.setScrollOffset(0);
                rebuildSortedAttrs();
            }
            return true;
        }

        // 随机构建池四边形槽位点击兑换
        if (Config.isRandomBuildEnabled() && canAffordPool()) {
            int poolIndex = poolIndexAt(mouseX, mouseY);
            if (poolIndex >= 0 && poolIndex < randomPool.size()) {
                PacketDistributor.sendToServer(new RandomBuildEquipPayload(randomPool.get(poolIndex)));
                return true;
            }
        }

        // 属性栏滚动条
        if (scrollBar.needsScrollbar()) {
            int scrollBarX = attrColX() + attrColWidth() + 2;
            int scrollBarY = attrListTop();
            int scrollBarHeight = bodyBottom() - scrollBarY;
            if (scrollBar.mouseClicked(mouseX, mouseY, scrollBarX, scrollBarY, scrollBarHeight, attrVisibleLines, activeStatSpecs.length)) {
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (scrollBar.mouseReleased()) {
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (scrollBar.isDraggingScrollbar()) {
            int scrollBarY = attrListTop();
            int scrollBarHeight = bodyBottom() - scrollBarY;
            scrollBar.mouseDragged(mouseY, scrollBarY, scrollBarHeight, attrVisibleLines, activeStatSpecs.length);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        syncTheme();
        this.renderBackground(g, mouseX, mouseY, partialTick);
        renderPanelBackground(g, mouseX, mouseY, partialTick);

        renderHeader(g);

        hoveredText = null;
        hoveredPoolIndex = -1;

        renderEquipment(g, mouseX, mouseY);
        renderAttributes(g, mouseX, mouseY);
        if (Config.isRandomBuildEnabled()) {
            renderRandomPool(g, mouseX, mouseY);
        }

        // 分栏分隔线（纯合成模式无右栏，不绘制右侧分隔线）
        int divColor = ScreenUtils.withAlpha(activeTheme.dividerColor, 195);
        g.fill(attrColX() - 5, bodyTop(), attrColX() - 4, bodyBottom(), divColor);
        if (hasRightColumn()) {
            g.fill(rightColX() - 5, bodyTop(), rightColX() - 4, bodyBottom(), divColor);
        }

        renderFooterBar(g, mouseX, mouseY);

        for (var renderable : this.renderables) {
            renderable.render(g, mouseX, mouseY, partialTick);
        }
        renderTooltip(g, mouseX, mouseY);
    }

    private void renderHeader(GuiGraphics g) {
        int tx = panelX + 10;
        int ty = panelY + 7;

        // 青色加粗「玩家面板」（取消左侧高亮竖条）
        Component boldTitle = Component.literal(title.getString()).withStyle(ChatFormatting.BOLD);
        g.drawString(font, boldTitle, tx, ty, TEXT_WHITE, false);

        // 模式徽章（蓝色系）
        int badgeX = tx + font.width(boldTitle) + 8;
        String badgeText = translated(activeTheme.badgeTranslationKey);
        int maxBadgeW = (configButton != null ? configButton.getX() - badgeX - 8 : 110);
        if (maxBadgeW > 28) {
            String shownBadge = ScreenUtils.fitText(font, badgeText, maxBadgeW - 10);
            int bw = font.width(shownBadge) + 10;
            int by = panelY + 5;
            ScreenUtils.fillChamferRect(g, badgeX, by, bw, 12, 2, ScreenUtils.withAlpha(activeTheme.accent, 38));
            ScreenUtils.drawChamferRectUniform(g, badgeX, by, bw, 12, 2,
                    ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, 190), ScreenUtils.FLOW_SECONDARY);
            drawText(g, shownBadge, badgeX + 5, by + 2, activeTheme.valueColor);
        }

        // 顶部动态蓝青流动线
        renderer.drawPanelHeader(g, panelX + 1, panelY + 1, panelWidth - 2, 20);
    }

    /**
     * 左栏：恢复纵向按列排列（col = j / perColumn, row = j % perColumn）。
     * 自动检查每个已装备物品是否有足够材料升级，材料足够时高亮其边框。
     */
    private void renderEquipment(GuiGraphics g, int mouseX, int mouseY) {
        int x = equipColX();
        int colW = equipColWidth();
        int top = bodyTop();

        hoveredItem = ItemStack.EMPTY;
        hoveredRealSlot = -1;
        hoveredItemUpgrades = List.of();
        hoveredItemUpgradeReady = false;

        // 栏头始终显示当前已装备数量和总容量
        String header = translated("screen.gytrinket.equipped_short");
        String countStr = shownCount + "/" + Math.max(slotCount, shownCount);
        int countW = font.width(countStr);
        drawFittedText(g, header, x, top, Math.max(0, colW - countW - 4), activeTheme.accent);
        drawText(g, countStr, x + colW - countW, top, renderer.getHintColor());
        renderer.drawTitleUnderline(g, x, top + 10, colW);

        int pages = equipmentPages();
        equipmentPage = Math.min(equipmentPage, pages - 1);
        if (pages > 1) {
            int y = bodyBottom() - PAGE_BUTTON_SIZE;
            int hovered = equipmentPageButtonAt(mouseX, mouseY);
            int nextX = x + colW - PAGE_BUTTON_SIZE;
            renderer.drawSlot(g, x, y, PAGE_BUTTON_SIZE, PAGE_BUTTON_SIZE, hovered == -1 && equipmentPage > 0);
            renderer.drawSlot(g, nextX, y, PAGE_BUTTON_SIZE, PAGE_BUTTON_SIZE, hovered == 1 && equipmentPage + 1 < pages);
            drawText(g, "<", x + 4, y + 3, equipmentPage > 0 ? activeTheme.accent : renderer.getHintColor());
            drawText(g, ">", nextX + 4, y + 3, equipmentPage + 1 < pages ? activeTheme.accent : renderer.getHintColor());
            String page = (equipmentPage + 1) + "/" + pages;
            drawText(g, page, x + (colW - font.width(page)) / 2, y + 3, activeTheme.valueColor);
        }

        int gridTop = equipGridTop();
        if (shownCount == 0) {
            drawFittedText(g, translated("screen.gytrinket.no_equipped"),
                    x, gridTop + 4, colW, renderer.getHintColor());
            return;
        }

        int perColumn = itemsPerColumn();
        int displayLimit = perColumn * maxEquipmentColumns();
        int first = equipmentPage * displayLimit;
        int limit = Math.min(shownCount - first, displayLimit);
        int readyCount = 0;
        boolean inventoryRead = false;

        for (int j = 0; j < limit; j++) {
            int col = j / perColumn;
            int row = j % perColumn;
            int sx = x + col * SLOT_STEP;
            int sy = gridTop + row * SLOT_STEP;

            int realSlot = shownSlots[first + j];
            ItemStack stack = equippedItems[realSlot];
            boolean hovered = mouseX >= sx && mouseX < sx + SLOT_SIZE && mouseY >= sy && mouseY < sy + SLOT_SIZE;

            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            List<CompoundTag> itemTargets = upgradesByBaseItem.getOrDefault(itemId, List.of());
            if (!inventoryRead && !itemTargets.isEmpty()) {
                snapshotInventoryCounts();
                inventoryRead = true;
            }
            boolean upgradeReady = !itemTargets.isEmpty() && hasEnoughMaterialsForAny(itemTargets);

            if (upgradeReady) {
                // 材料足够升级：高亮槽位底色 + 配置同款蓝青流动边框
                int fill = hovered
                        ? ScreenUtils.mix(activeTheme.slotHoverFill, ThemeColors.UPGRADE_READY_COLOR, 0.45f)
                        : ScreenUtils.mix(activeTheme.slotFill, ThemeColors.UPGRADE_READY_COLOR, 0.32f);
                g.fill(sx, sy, sx + SLOT_SIZE, sy + SLOT_SIZE, fill);
                ScreenUtils.drawChamferRect(g, sx, sy, SLOT_SIZE, SLOT_SIZE, 2,
                        ScreenUtils.FLOW_BASE, ScreenUtils.FLOW_SECONDARY);
                upgradeReadySlots[readyCount++] = j;
            } else {
                renderer.drawSlot(g, sx, sy, SLOT_SIZE, SLOT_SIZE, hovered);
            }

            SuperModuleColors.listItem(g, stack, sx + 1, sy + 1, realSlot);

            String reason = realSlot >= 0 && realSlot < disabledReasons.length ? disabledReasons[realSlot] : null;
            if (reason != null && !reason.isEmpty()) {
                ScreenUtils.drawDisabledOverlay(g, sx, sy, SLOT_SIZE);
            }

            if (hovered) {
                hoveredItem = stack;
                hoveredRealSlot = realSlot;
                hoveredItemUpgrades = itemTargets;
                hoveredItemUpgradeReady = upgradeReady;
            }
        }

        // 可升级物品：额外周期性扩散提示框（尺寸渐大、透明度渐低）
        long now = System.currentTimeMillis();
        for (int i = 0; i < readyCount; i++) {
            int j = upgradeReadySlots[i];
            int sx = x + (j / perColumn) * SLOT_STEP;
            int sy = gridTop + (j % perColumn) * SLOT_STEP;
            ScreenUtils.drawPulseHighlight(g, sx, sy, SLOT_SIZE, SLOT_SIZE, 2,
                    ThemeColors.UPGRADE_READY_COLOR, now, 1500L, 4);
        }
    }

    /**
     * 中栏：4 分类筛选（攻击 / 护盾 / 生命 / 构造体）+ 配置界面同款悬停框。
     */
    private void renderAttributes(GuiGraphics g, int mouseX, int mouseY) {
        int colX = attrColX();
        int colW = attrColWidth();
        int top = bodyTop();

        String attrTitle = translated("screen.gytrinket.attributes");
        drawFittedText(g, attrTitle, colX, top, colW, activeTheme.accent);
        renderer.drawTitleUnderline(g, colX, top + 10, Math.min(56, colW));

        String tabHint = drawAttributeTabs(g, STAT_TABS, activeAttrFilter, colX, top + 13, colW, mouseX, mouseY);
        if (tabHint != null) hoveredText = Component.literal(tabHint);

        int listTop = attrListTop();
        int listBottom = bodyBottom();
        attrVisibleLines = Math.max(1, (listBottom - listTop) / ATTR_ROW_H);
        scrollBar.updateMaxScroll(activeStatSpecs.length, attrVisibleLines);
        scrollBar.setScrollOffset(Math.min(scrollBar.getScrollOffset(), scrollBar.getMaxScrollOffset()));

        int ay = listTop;
        g.enableScissor(colX, listTop, colX + colW + 3, listBottom);
        for (int i = scrollBar.getScrollOffset(); i < activeStatSpecs.length && ay + ATTR_ROW_H <= listBottom; i++) {
            StatSpec spec = activeStatSpecs[i];
            boolean rowHover = mouseX >= colX && mouseX < colX + colW && mouseY >= ay && mouseY < ay + ATTR_ROW_H;
            if (rowHover) {
                // 配置界面鼠标悬停同款样式
                renderer.drawSlot(g, colX, ay, colW, ATTR_ROW_H - 1, true);
            }

            String name = translated(spec.labelKey());
            if (formattedStats[i] == null) formattedStats[i] = formatStatValue(spec);
            String value = formattedStats[i];
            drawStatLine(g, name, value, colX + 4, ay + 2, colW - 8,
                    rowHover ? 0xFFFFFFFF : renderer.getTextColor(),
                    activeTheme.valueColor, mouseX, mouseY);
            ay += ATTR_ROW_H;
        }
        g.disableScissor();

        if (scrollBar.needsScrollbar()) {
            int scrollBarX = colX + colW + 2;
            scrollBar.render(g, renderer, scrollBarX, listTop, listBottom - listTop, attrVisibleLines, activeStatSpecs.length);
        }
    }

    /**
     * 右栏（构建池 / 混合 / 代币模式）：恢复原版 2-3-2 切角四边形槽位，取消下方多余提示文本。
     */
    private void renderRandomPool(GuiGraphics g, int mouseX, int mouseY) {
        int colX = rightColX();
        int colW = rightColWidth();
        int top = bodyTop();
        boolean tokenMode = Config.isRandomBuildTokenEnabled();
        boolean affordable = canAffordPool();

        if (refreshButton != null) {
            int pts = Math.max(0, ClientDataCenter.getRandomPoints());
            refreshButton.active = pts > 0;
        }

        if (tokenMode) {
            ItemStack tokenStack = resolveTokenStack();
            if (!tokenStack.isEmpty()) {
                g.pose().pushPose();
                g.pose().translate(colX, top - 3, 0);
                g.pose().scale(0.85f, 0.85f, 1.0f);
                g.renderItem(tokenStack, 0, 0);
                g.pose().popPose();
            }
            int labelX = tokenStack.isEmpty() ? colX : colX + 16;
            String tokenLabel = translated("screen.gytrinket.token");
            String costBadge = translated("screen.gytrinket.pool_cost_token");
            int badgeW = font.width(costBadge) + 6;
            int bx = colX + colW - badgeW;
            int badgeColor = affordable ? activeTheme.accent : ThemeColors.NEGATIVE_COLOR;
            ScreenUtils.fillChamferRect(g, bx, top - 1, badgeW, 10, 2, ScreenUtils.withAlpha(badgeColor, 34));
            ScreenUtils.drawChamferRectUniform(g, bx, top - 1, badgeW, 10, 2,
                    ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, 190), ScreenUtils.FLOW_SECONDARY);
            drawText(g, costBadge, bx + 3, top, badgeColor);

            String countText = "×" + tokenCount;
            int countX = bx - font.width(countText) - 4;
            drawText(g, countText, countX, top, affordable ? activeTheme.valueColor : ThemeColors.NEGATIVE_COLOR);
            drawFittedText(g, tokenLabel, labelX, top, Math.max(20, countX - labelX - 2), activeTheme.accent);
        } else {
            String poolTitle = translated("screen.gytrinket.random_pool");
            int cost = RandomBuildManager.getEquipUpgradePointCost();
            String costStr = Component.translatable("screen.gytrinket.pool_cost_points", cost).getString();
            int badgeW = font.width(costStr) + 6;
            int bx = colX + colW - badgeW;
            int badgeColor = affordable ? activeTheme.accent : ThemeColors.NEGATIVE_COLOR;
            ScreenUtils.fillChamferRect(g, bx, top - 1, badgeW, 10, 2, ScreenUtils.withAlpha(badgeColor, 34));
            ScreenUtils.drawChamferRectUniform(g, bx, top - 1, badgeW, 10, 2,
                    ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, 190), ScreenUtils.FLOW_SECONDARY);
            drawText(g, costStr, bx + 3, top, badgeColor);
            drawFittedText(g, poolTitle, colX, top, Math.max(24, bx - colX - 4), activeTheme.accent);
        }
        renderer.drawTitleUnderline(g, colX, top + 11, colW);

        // 2-3-2 原版四边形切角槽位
        int x0 = poolX0();
        int y0 = poolY0();
        hoveredPoolIndex = -1;
        int idx = 0;
        outer:
        for (int row = 0; row < POOL_ROW_COLS.length; row++) {
            int cols = POOL_ROW_COLS[row];
            int rowX0 = x0 + (3 - cols) * POOL_STEP / 2;
            for (int col = 0; col < cols; col++) {
                if (idx >= randomPool.size() || idx >= POOL_SLOTS) break outer;
                int sx = rowX0 + col * POOL_STEP;
                int sy = y0 + row * POOL_STEP;

                boolean hovered = mouseX >= sx && mouseX < sx + POOL_SIZE && mouseY >= sy && mouseY < sy + POOL_SIZE;
                if (!affordable && !hovered) {
                    g.fill(sx, sy, sx + POOL_SIZE, sy + POOL_SIZE,
                            ScreenUtils.darken(activeTheme.slotFill, 0.2f));
                    ScreenUtils.drawChamferRectStatic(g, sx, sy, POOL_SIZE, POOL_SIZE, 2,
                            ScreenUtils.withAlpha(activeTheme.accent, 55));
                } else {
                    renderer.drawSlot(g, sx, sy, POOL_SIZE, POOL_SIZE, hovered);
                }

                ItemStack icon = itemIcon(randomPool.get(idx));
                if (!icon.isEmpty()) SuperModuleColors.choice(g, icon, sx + 1, sy + 1, idx);
                if (hovered) hoveredPoolIndex = idx;
                idx++;
            }
        }
    }

    /**
     * 底部状态条：左侧 LV + 流动经验条，右侧按模式仅展示生效资源与规则。
     */
    private void renderFooterBar(GuiGraphics g, int mouseX, int mouseY) {
        int divY = panelY + panelHeight - 23;
        ScreenUtils.flowingHLine(g, panelX + 8, divY, panelWidth - 16,
                ScreenUtils.withAlpha(ScreenUtils.FLOW_BASE, 185), ScreenUtils.FLOW_SECONDARY, System.currentTimeMillis());

        int fy = footerY() + 2;
        int leftX = panelX + 10;

        String lvStr = "LV." + modLevel;
        drawText(g, lvStr, leftX, fy, activeTheme.valueColor);
        int barX = leftX + font.width(lvStr) + 6;
        int xpNeeded = ModLevelData.getXpNeededForNextLevel(modLevel);
        String expStr = upgradeExp + "/" + xpNeeded;
        int barW = Math.min(110, Math.max(52, panelWidth / 5));
        float progress = xpNeeded > 0 ? (float) upgradeExp / xpNeeded : 0.0f;
        renderer.drawProgressBar(g, barX, fy + 2, barW, 5, progress, ScreenUtils.FLOW_BASE);
        drawText(g, expStr, barX + barW + 5, fy, renderer.getHintColor());

        int rightEdge = panelX + panelWidth - 10;
        pointsHoverW = 0;
        pointsPenalized = false;

        if (activeTheme == UITheme.CRAFTING_HEAVY) {
            String freeTag = translated("screen.gytrinket.footer.quick_free");
            String expTag = translated("screen.gytrinket.footer.expensive_on");
            int w1 = font.width(freeTag);
            int x1 = rightEdge - w1;
            drawText(g, freeTag, x1, fy, activeTheme.valueColor);
            int w2 = font.width(expTag);
            drawText(g, expTag, x1 - 10 - w2, fy, activeTheme.accent);
            return;
        }

        if (activeTheme == UITheme.CRAFTING_LIGHT) {
            int equipCost = RandomBuildManager.getEquipUpgradePointCost();
            this.pointsPenalized = equipCost > 1;
            int shownPts = pointsPenalized ? upgradePoints / equipCost : upgradePoints;
            String ptsText = translated("screen.gytrinket.upgrade_points") + ": " + shownPts;
            int w1 = font.width(ptsText);
            int x1 = rightEdge - w1;
            drawText(g, ptsText, x1, fy, activeTheme.valueColor);
            this.pointsHoverX = x1;
            this.pointsHoverY = fy;
            this.pointsHoverW = w1;

            String stdTag = translated("screen.gytrinket.footer.standard_craft");
            int w2 = font.width(stdTag);
            drawText(g, stdTag, x1 - 10 - w2, fy, activeTheme.accent);
            return;
        }

        int randPts = Math.max(0, ClientDataCenter.getRandomPoints());
        String refreshStr = translated("screen.gytrinket.random_points") + ": " + randPts;
        int rw = font.width(refreshStr);
        int rx = rightEdge - rw;
        drawText(g, refreshStr, rx, fy, randPts > 0 ? activeTheme.valueColor : renderer.getHintColor());

        if (activeTheme == UITheme.TOKEN) {
            String ptsStr = translated("screen.gytrinket.upgrade_points") + ": " + upgradePoints;
            int pw = font.width(ptsStr);
            int px = rx - 10 - pw;
            drawText(g, ptsStr, px, fy, renderer.getHintColor());
            this.pointsHoverX = px;
            this.pointsHoverY = fy;
            this.pointsHoverW = pw;
        } else {
            int equipCost = RandomBuildManager.getEquipUpgradePointCost();
            this.pointsPenalized = equipCost > 1;
            int shownPts = pointsPenalized ? upgradePoints / equipCost : upgradePoints;
            String ptsLabel = Component.translatable(pointsPenalized
                    ? "screen.gytrinket.redeemable_count"
                    : "screen.gytrinket.upgrade_points").getString() + ": " + shownPts;
            int pw = font.width(ptsLabel);
            int px = rx - 10 - pw;
            drawText(g, ptsLabel, px, fy, shownPts > 0 ? activeTheme.accent : renderer.getHintColor());
            this.pointsHoverX = px;
            this.pointsHoverY = fy;
            this.pointsHoverW = pw;
        }
    }

    private ItemStack resolveTokenStack() {
        try {
            return itemIcon(Config.getRandomBuildTokenItemId());
        } catch (Exception ignored) {
        }
        return ItemStack.EMPTY;
    }

    private void drawStatLine(GuiGraphics g, String label, String value, int x, int y, int width,
                              int labelColor, int valueColor, int mouseX, int mouseY) {
        String shownValue = ScreenUtils.fitText(font, value, width * 2 / 3);
        int valueX = x + width - font.width(shownValue);
        String shownLabel = ScreenUtils.fitText(font, label, valueX - x - 4);
        drawText(g, shownLabel, x, y, labelColor);
        drawText(g, shownValue, valueX, y, valueColor);
        if ((!shownLabel.equals(label) || !shownValue.equals(value))
                && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + ATTR_ROW_H) {
            hoveredText = Component.literal(label + ": " + value);
        }
    }

    private void renderTooltip(GuiGraphics g, int mouseX, int mouseY) {
        if (!hoveredItem.isEmpty()) {
            List<Component> lines = new ArrayList<>(hoveredItem.getTooltipLines(
                    Item.TooltipContext.of(Minecraft.getInstance().level),
                    Minecraft.getInstance().player,
                    net.minecraft.world.item.TooltipFlag.Default.NORMAL));
            String reason = hoveredRealSlot >= 0 && hoveredRealSlot < disabledReasons.length
                    ? disabledReasons[hoveredRealSlot] : null;
            if (reason != null && !reason.isEmpty()) {
                lines.add(Component.literal(reason).withStyle(ChatFormatting.RED));
            }
            if (!hoveredItemUpgrades.isEmpty()) {
                if (hoveredItemUpgradeReady) {
                    lines.add(Component.translatable("screen.gytrinket.item_upgrade_ready_hint")
                            .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
                } else {
                    lines.add(Component.translatable("screen.gytrinket.item_upgrade_click_hint")
                            .withStyle(ChatFormatting.AQUA));
                }
            }
            g.renderTooltip(font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
        if (hoveredPoolIndex >= 0 && hoveredPoolIndex < randomPool.size()) {
            ItemStack stack = itemIcon(randomPool.get(hoveredPoolIndex));
            if (!stack.isEmpty()) {
                List<Component> lines = new ArrayList<>(stack.getTooltipLines(
                        Item.TooltipContext.of(Minecraft.getInstance().level),
                        Minecraft.getInstance().player,
                        net.minecraft.world.item.TooltipFlag.Default.NORMAL));
                if (!canAffordPool()) {
                    lines.add(Component.translatable(Config.isRandomBuildTokenEnabled()
                                    ? "screen.gytrinket.pool_need_token"
                                    : "screen.gytrinket.pool_need_points")
                            .withStyle(ChatFormatting.RED));
                }
                g.renderTooltip(font, lines, Optional.empty(), mouseX, mouseY);
            }
            return;
        }

        boolean pointsHovered = pointsHoverW > 0
                && mouseX >= pointsHoverX && mouseX < pointsHoverX + pointsHoverW
                && mouseY >= pointsHoverY - 1 && mouseY < pointsHoverY + 10
                && (pointsPenalized || activeTheme == UITheme.TOKEN);

        if (hoveredText == null && !pointsHovered) return;
        List<Component> textTooltip = new ArrayList<>();
        if (hoveredText != null) textTooltip.add(hoveredText);
        if (pointsHovered) {
            textTooltip.add(Component.translatable("screen.gytrinket.upgrade_points_real", upgradePoints));
            int cost = RandomBuildManager.getEquipUpgradePointCost();
            if (cost > 1 && activeTheme != UITheme.TOKEN) {
                textTooltip.add(Component.translatable("screen.gytrinket.upgrade_points_cost", cost)
                        .withStyle(ChatFormatting.GRAY));
            }
        }
        g.renderTooltip(font, textTooltip, Optional.empty(), mouseX, mouseY);
    }
}
