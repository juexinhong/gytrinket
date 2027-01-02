package com.gytrinket.gytrinket.client.screen;

import com.gytrinket.shared.display.DisplayOrder;
import com.gytrinket.shared.display.DisplayOrder.Category;
import com.gytrinket.gytrinket.core.attack_cooldown.EfficiencyEffects;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.DefsManager.ParamValue;
import com.gytrinket.gytrinket.core.defs.MechanicNames;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs.ParamDef;
import com.gytrinket.gytrinket.core.defs.ShieldValueDefs;
import com.gytrinket.gytrinket.network.packet.*;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.*;

public class ConfigPanelScreen extends AbstractPanelScreen {

    private static final int BASE_ROW_HEIGHT = 18;
    private static final int ATTR_LINE_HEIGHT = 12;

    /** 特殊机制选择器 overlay 布局常量 */
    private static final int MECHANIC_OVERLAY_W = 220;
    private static final int MECHANIC_OVERLAY_H = 170;
    private static final int MECHANIC_LIST_TOP = 18;
    /** 列表底边距 overlay 底边的距离（给底部提示文本留空间，避免重叠） */
    private static final int MECHANIC_LIST_BOTTOM_MARGIN = 18;
    private static final int MECHANIC_ROW_HEIGHT = 11;

    /** 特殊机制数值编辑器 overlay 布局常量 */
    private static final int MECHANIC_VALUES_OVERLAY_W = 250;
    private static final int MECHANIC_VALUES_OVERLAY_H = 180;
    private static final int MECHANIC_VALUES_TAB_Y = 16;
    private static final int MECHANIC_VALUES_PARAMS_TOP = 30;
    private static final int MECHANIC_PARAM_LIST_TOP = MECHANIC_VALUES_PARAMS_TOP + 19;
    private static final int MECHANIC_VALUES_ROW_H = 12;
    /** 保存按钮距 overlay 底边的距离 */
    private static final int MECHANIC_VALUES_SAVE_FROM_BOTTOM = 26;
    /** 参数列表底部预留高度：保存按钮 + 提示文本区域（行区不得进入，防止重叠） */
    private static final int MECHANIC_VALUES_LIST_BOTTOM_MARGIN = 34;
    private static final int MECHANIC_PARAM_HEIGHT = MECHANIC_VALUES_OVERLAY_H - MECHANIC_PARAM_LIST_TOP
            - MECHANIC_VALUES_LIST_BOTTOM_MARGIN;
    private static final int MECHANIC_PARAM_ROWS = Math.max(1, MECHANIC_PARAM_HEIGHT / MECHANIC_VALUES_ROW_H);

    private static final int ATTR_PICKER_W = 216;
    private static final int ATTR_PICKER_H = 152;
    private static final int ATTR_PICKER_TOP = 30;
    private static final int ATTR_PICKER_ROWS = (ATTR_PICKER_H - ATTR_PICKER_TOP - 10) / 10;

    private final ListTag itemConfigData = new ListTag();
    private final List<String> registeredAttributes = new ArrayList<>();
    private final List<String> allAttributeNames = new ArrayList<>();
    private final List<Category> attributeTabs = new ArrayList<>();
    private final Map<Category, Integer> firstAttribute = new EnumMap<>(Category.class);
    private final Set<String> existingAttrs = new HashSet<>();

    private final ScrollBarComponent scrollBar = new ScrollBarComponent();

    private int hoveredItemIndex = -1;
    private int hoveredAttrIndex = -1;
    private boolean hoveredDelete = false;
    private boolean hoveredAddBtn = false;
    private boolean hoveredRemoveBtn = false;
    private ItemStack hoveredItemStack = ItemStack.EMPTY;
    private String hoveredText;

    private int selectedItemIndex = -1;
    private String editingAttrName = null;
    private String editingValue = "";
    private boolean isEditing = false;
    private boolean isNewAttribute = false;

    private boolean isSelectingAttr = false;
    private int selectAttrScrollOffset = 0;

    private boolean isDeletingAttr = false;

    private boolean isAddingItem = false;
    private String addingItemId = "";
    /** 添加物品输入框（复用原版 EditBox：光标/选择/粘贴/IME） */
    private net.minecraft.client.gui.components.EditBox addingItemEditBox = null;
    /** 添加物品输入补全建议列表（物品注册名实时匹配） */
    private final List<String> addingSuggestions = new ArrayList<>();
    /** 当前高亮的建议项索引 */
    private int addingSuggestionIndex = 0;
    /** 物品注册名缓存（首次使用后构建，避免每次按键全量遍历注册表） */
    private List<String> cachedItemIds = null;

    /** 护盾类型选择器 overlay 状态 */
    private boolean isSelectingShieldTypes = false;
    private final List<String> shieldTypeSelection = new ArrayList<>();
    /** 选中行状态行上的护盾类型文本悬停标记 */
    private boolean hoveredShieldTypeBtn = false;
    /** 特殊机制选择器 overlay 状态（true=添加列表，false=移除列表） */
    private boolean isSelectingMechanic = false;
    private boolean selectingMechanicAdd = true;
    private final List<String> mechanicPickList = new ArrayList<>();
    private final List<String> mechanicPickNames = new ArrayList<>();
    /** 特殊机制选择器滚轮偏移（行数） */
    private int mechanicScrollOffset = 0;
    /** 特殊机制选择器滑块（像素单位，与 mechanicScrollOffset 同步） */
    private final ScrollBarComponent mechanicScrollBar = new ScrollBarComponent();

    /** 特殊机制数值编辑器 overlay 状态 */
    private boolean isEditingMechanicValues = false;
    private EditBox mechanicAliasBox;
    private String originalMechanicAlias = "";
    private String aliasBeforeFocus = "";
    private MechanicDraft initialMechanicDraft;
    /** 正在编辑数值的物品 ID */
    private String mechanicValuesItemId = "";
    /** 当前编辑的机制集合（物品声明多个机制时通过 tab 行切换） */
    private String mechanicValuesSet = "";
    /** 固定参数按注册顺序展示，效率的自选属性追加在其后。 */
    private final List<ParamDef> mechanicParams = new ArrayList<>();
    private Map<String, ParamValue> mechanicDefaults = Map.of();
    /** 参数草稿文本。效率与灌注弹按集合整体保存，包含未修改的数据包参数。 */
    private final Map<String, String> mechanicValuesDraft = new LinkedHashMap<>();
    /** 标记哪些行允许重置到数据包默认值。 */
    private final Set<String> mechanicValuesOverridden = new HashSet<>();
    /** 草稿叠加标志。新增效率属性默认不叠加。 */
    private final Map<String, Boolean> mechanicValuesStackable = new LinkedHashMap<>();
    /** 当前正在输入的参数行索引（-1 = 无） */
    private int mechanicValueEditIndex = -1;
    /** 当前输入缓冲 */
    private String mechanicValueEditBuffer = "";
    /** 机制数值编辑器 overlay 的参数行悬停标记（渲染与点击共用） */
    private int hoveredMechanicValueRow = -1;
    /** 机制数值编辑器滑块（像素单位，与 mechanicValuesScrollRow 同步） */
    private final ScrollBarComponent mechanicValuesScrollBar = new ScrollBarComponent();
    /** 机制数值编辑器参数列表滚动行号（参数行过多时滚动显示） */
    private int mechanicValuesScrollRow = 0;
    /** 状态行机制文本悬停标记（点击打开数值编辑器） */
    private boolean hoveredMechanicValuesBtn = false;

    /** 护盾类型数值编辑器 overlay 状态（布局复用 MECHANIC_VALUES_* 常量） */
    private boolean isEditingShieldValues = false;
    /** 正在编辑数值的物品 ID */
    private String shieldValuesItemId = "";
    /** 当前编辑的护盾类型（物品声明多个类型时通过 tab 行切换） */
    private String shieldValuesType = "";
    /** 类型 tab 优先列表（从类型选择器"编辑数值"进入时携带刚保存的本地选择，避免服务端同步未到时 tab 缺失） */
    private final List<String> shieldValuesPreferredTypes = new ArrayList<>();
    /** 当前护盾类型的参数键顺序（与 ShieldValueDefs 注册顺序一致） */
    private final List<String> shieldValuesParamKeys = new ArrayList<>();
    /** 参数草稿文本（paramKey → 用户输入；仅在覆盖时非空） */
    private final Map<String, String> shieldValuesDraft = new LinkedHashMap<>();
    /** 已覆盖参数集合（仅这些参数会随保存发送覆盖值） */
    private final Set<String> shieldValuesOverridden = new HashSet<>();
    /** 穿盾开关：护盾耗尽时溢出伤害是否作用于玩家（pierce_through 覆盖，默认不穿盾） */
    private boolean shieldValuesPierce = false;
    /** 当前正在输入的参数行索引（-1 = 无） */
    private int shieldValueEditIndex = -1;
    /** 当前输入缓冲 */
    private String shieldValueEditBuffer = "";
    /** 护盾数值编辑器 overlay 的参数行悬停标记（渲染与点击共用） */
    private int hoveredShieldValueRow = -1;
    /** 护盾数值编辑器滑块（像素单位，与 shieldValuesScrollRow 同步） */
    private final ScrollBarComponent shieldValuesScrollBar = new ScrollBarComponent();
    /** 护盾数值编辑器列表滚动行号（参数行+穿盾行总数超出可视区时滚动显示） */
    private int shieldValuesScrollRow = 0;
    /** 护盾类型选择器底部"编辑数值"按钮悬停标记 */
    private boolean hoveredShieldValuesBtn = false;
    /** 护盾类型选择器底部"保存"按钮悬停标记（应用类型/兼容选择，与数值编辑器的保存操作统一） */
    private boolean hoveredShieldTypeSaveBtn = false;

    private boolean isDraggingItem = false;
    private int dragFromIndex = -1;
    private int dragTargetIndex = -1;
    private int lastMouseY = 0;

    public ConfigPanelScreen(Screen parentScreen, ListTag itemConfigData, List<String> allAttributeNames) {
        super(Component.translatable("screen.gytrinket.config_panel"), resolveParent(parentScreen), SolidUIRenderer.CONFIG);
        updateData(itemConfigData, allAttributeNames);
    }

    private static Screen resolveParent(Screen parentScreen) {
        Screen actualParent = parentScreen;
        while (actualParent instanceof ConfigPanelScreen cps) {
            actualParent = cps.getParentScreen();
        }
        return actualParent;
    }

    @Override
    protected void init() {
        super.init();
        initPanelSize(400, 300, 20, 46);
        if (isEditingMechanicValues) {
            mechanicAliasBox = createMechanicAliasBox(mechanicAliasBox.getValue(), mechanicAliasBox.isFocused());
        }

        int btnY = panelY + panelHeight + 5;
        List<Component> labels = List.of(Component.translatable("screen.gytrinket.add_item"),
                Component.translatable("screen.gytrinket.reset_defaults"),
                Component.translatable("screen.gytrinket.config_entries"), Component.translatable("screen.gytrinket.back"));
        List<net.minecraft.client.gui.components.Button.OnPress> actions = List.of(
                button -> openAddItemInput(), button -> PacketDistributor.sendToServer(new ConfigResetPayload()),
                button -> PacketDistributor.sendToServer(new ConfigValuesRequestPayload()),
                button -> Minecraft.getInstance().setScreen(parentScreen));
        int[] preferredWidths = labels.stream().mapToInt(label -> Math.max(48, font.width(label) + 8)).toArray();
        int total = Arrays.stream(preferredWidths).sum();
        int budget = panelWidth - 25;
        int x = panelX + 5;
        for (int i = 0; i < labels.size(); i++) {
            int width = total > budget ? preferredWidths[i] * budget / total : preferredWidths[i];
            int buttonX = i == labels.size() - 1 ? panelX + panelWidth - 5 - width : x;
            this.addRenderableWidget(SciFiButton.create(labels.get(i), actions.get(i))
                    .bounds(buttonX, btnY, width, 16).renderer(renderer).build());
            x += width + 5;
        }
    }

    /** 打开护盾类型选择器：以当前物品的护盾类型为初始选择 */
    private void openShieldTypeSelector() {
        if (selectedItemIndex < 0 || selectedItemIndex >= itemConfigData.size()) {
            return;
        }
        String itemId = itemConfigData.getCompound(selectedItemIndex).getString("itemId");
        shieldTypeSelection.clear();
        shieldTypeSelection.addAll(DefsManager.clientItemShieldTypes(getClientRegistryAccess(), itemId));
        isSelectingShieldTypes = true;
    }

    private net.minecraft.core.RegistryAccess getClientRegistryAccess() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null ? mc.level.registryAccess() : null;
    }

    /** 打开特殊机制选择器：add=true 列出可添加的机制，add=false 列出该物品当前的机制 */
    private void openMechanicSelector(boolean add) {
        if (selectedItemIndex < 0 || selectedItemIndex >= itemConfigData.size()) {
            return;
        }
        String itemId = itemConfigData.getCompound(selectedItemIndex).getString("itemId");
        var access = getClientRegistryAccess();
        mechanicPickList.clear();
        mechanicPickNames.clear();
        if (add) {
            List<String> currentSets = DefsManager.clientSpecialMechanicSets(access, itemId);
            // 数据包声明的集合之外，并入已注册数值参数的机制集合（如环绕阵列无数据包声明，也允许为物品添加）
            java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>(DefsManager.clientAllMechanicSets(access));
            candidates.addAll(MechanicValueDefs.allSets());
            for (String set : candidates) {
                if (!currentSets.contains(set)) {
                    mechanicPickList.add(set);
                    mechanicPickNames.add(DefsManager.clientMechanicDisplayName(access, set));
                }
            }
        } else {
            for (String set : DefsManager.clientSpecialMechanicSets(access, itemId)) {
                mechanicPickList.add(set);
                mechanicPickNames.add(mechanicConfigLabel(itemId, set));
            }
        }
        selectingMechanicAdd = add;
        mechanicScrollOffset = 0;
        mechanicScrollBar.setScrollOffset(0);
        isSelectingMechanic = true;
    }

    /** 特殊机制选择器一屏可见行数 */
    private int mechanicVisibleRows() {
        int listBottom = MECHANIC_OVERLAY_H - MECHANIC_LIST_BOTTOM_MARGIN;
        return Math.max(1, (listBottom - MECHANIC_LIST_TOP) / MECHANIC_ROW_HEIGHT);
    }

    /** 打开特殊机制数值编辑器：默认选中物品声明的第一个机制集合 */
    private void openMechanicValuesEditor(String itemId) {
        List<String> sets = DefsManager.clientSpecialMechanicSets(getClientRegistryAccess(), itemId);
        if (sets.isEmpty()) {
            return;
        }
        mechanicValuesItemId = itemId;
        isEditingMechanicValues = true;
        rebuildMechanicValuesDraft(sets.get(0));
    }

    /** 切换/重建当前机制集合的参数草稿：既有覆盖值填入草稿，未覆盖参数显示默认值 */
    private void rebuildMechanicValuesDraft(String set) {
        cancelMechanicValueEdit();
        mechanicValuesSet = set;
        mechanicValuesScrollRow = 0;
        mechanicValuesScrollBar.setScrollOffset(0);
        mechanicParams.clear();
        mechanicDefaults = Map.of();
        mechanicValuesDraft.clear();
        mechanicValuesOverridden.clear();
        mechanicValuesStackable.clear();
        mechanicParams.addAll(MechanicValueDefs.getParams(set));
        DefsManager.SpecialMechanicOverride ov = DefsManager.getClientSpecialMechanicOverride(mechanicValuesItemId);
        Map<String, ParamValue> existing = ov == null || ov.removed() || ov.values() == null
                ? null : ov.values().get(set);
        if (isEfficiencyEditor()) {
            // 服务器按机制整体替换数据包参数。草稿需包含完整生效值，保存一项时才不会丢失其余属性。
            mechanicDefaults = efficiencyParams(DefsManager.clientMechanicParamDefaults(
                    getClientRegistryAccess(), mechanicValuesItemId, set));
            var params = efficiencyParams(DefsManager.clientMechanicParamsForItem(
                    getClientRegistryAccess(), mechanicValuesItemId, set));
            var keys = new LinkedHashSet<>(params.keySet());
            keys.addAll(mechanicDefaults.keySet());
            keys.stream().filter(k -> k.startsWith(EfficiencyEffects.ATTRIBUTE_PREFIX))
                    .sorted(Comparator.comparing(ConfigPanelScreen::efficiencyAttribute, DisplayOrder.ATTRIBUTES))
                    .forEach(this::addEfficiencyRow);
            params.forEach(this::setDraftParam);
            if (existing != null) mechanicValuesOverridden.addAll(keys);
        } else if (isInfuseEditor()) {
            mechanicDefaults = DefsManager.clientMechanicParamDefaults(getClientRegistryAccess(), mechanicValuesItemId, set);
            DefsManager.clientMechanicParamsForItem(getClientRegistryAccess(), mechanicValuesItemId, set).forEach(this::setDraftParam);
            if (existing != null) mechanicValuesOverridden.addAll(existing.keySet());
        } else if (existing != null) {
            for (ParamDef def : mechanicParams) {
                ParamValue param = existing.get(def.key());
                if (param == null) continue;
                mechanicValuesDraft.put(def.key(), formatValue(param.value()));
                mechanicValuesOverridden.add(def.key());
                mechanicValuesStackable.put(def.key(), param.stackable());
            }
        }
        initialMechanicDraft = mechanicDraft();
        originalMechanicAlias = MechanicNames.clientAlias(mechanicValuesItemId, set);
        mechanicAliasBox = createMechanicAliasBox(originalMechanicAlias, false);
    }

    private EditBox createMechanicAliasBox(String value, boolean focused) {
        int overlayW = mechanicValuesOverlayWidth();
        int overlayX = panelX + panelWidth / 2 - overlayW / 2;
        int overlayY = panelY + panelHeight / 2 - MECHANIC_VALUES_OVERLAY_H / 2;
        Component label = Component.translatable("gui.gytrinket.mechanic_alias");
        int offset = 14 + Math.min(font.width(label), overlayW / 3);
        EditBox box = new EditBox(font, overlayX + offset, overlayY + MECHANIC_VALUES_PARAMS_TOP,
                overlayW - offset - 8, 15, label);
        box.setMaxLength(MechanicNames.MAX_LENGTH);
        box.setFilter(MechanicNames::valid);
        box.setValue(value);
        box.setFocused(focused);
        return box;
    }

    private boolean isEfficiencyEditor() {
        return EfficiencyEffects.SET.equals(mechanicValuesSet);
    }

    private boolean isInfuseEditor() {
        return "infuse_items".equals(mechanicValuesSet);
    }

    private boolean usesItemDefaults() {
        return isEfficiencyEditor() || isInfuseEditor();
    }

    private boolean isEfficiencyTrigger(String key) {
        return isEfficiencyEditor() && EfficiencyEffects.TRIGGER.equals(key);
    }

    private boolean canStackMechanicValue(String key) {
        return !isEfficiencyTrigger(key) && !MechanicValueDefs.isInstanceSet(mechanicValuesSet);
    }

    private static String efficiencyAttribute(String key) {
        return key.substring(EfficiencyEffects.ATTRIBUTE_PREFIX.length());
    }

    private static final Map<String, String> EFFICIENCY_ALIASES = Map.of(
            "recovery_efficiency_independent", "recovery_efficiency",
            "shield_cooldown_reduction_independent", "shield_cooldown_reduction");

    /** 两个旧属性始终只显示一次。长键转换为短键时，保留原先的自定义模式。 */
    private static Map<String, ParamValue> efficiencyParams(Map<String, ParamValue> source) {
        Map<String, ParamValue> result = new LinkedHashMap<>(source);
        EFFICIENCY_ALIASES.forEach((name, shortKey) -> {
            ParamValue value = result.remove(EfficiencyEffects.ATTRIBUTE_PREFIX + name);
            if (value != null) result.put(shortKey, value);
        });
        if (!EfficiencyEffects.legacy(source) && EfficiencyEffects.legacyKeys(result.keySet())) {
            result.put(EfficiencyEffects.TRIGGER, new ParamValue(0, false));
        }
        return result;
    }

    private void setDraftParam(String key, ParamValue param) {
        if (!Double.isFinite(param.value())) return;
        // 未编辑的属性不得被显示用的三位小数格式截断。
        mechanicValuesDraft.put(key, java.math.BigDecimal.valueOf(param.value()).stripTrailingZeros().toPlainString());
        mechanicValuesStackable.put(key, !isEfficiencyTrigger(key) && param.stackable());
    }

    private void addEfficiencyRow(String key) {
        mechanicParams.add(new ParamDef(key, "tooltip.gytrinket.attr." + efficiencyAttribute(key), () -> 0));
    }

    private void selectEfficiencyAttribute(String name) {
        String key = EfficiencyEffects.ATTRIBUTE_PREFIX + name;
        addEfficiencyRow(key);
        mechanicValueEditIndex = mechanicParams.size() - 1;
        mechanicValueEditBuffer = "";
        int visibleRows = MECHANIC_PARAM_ROWS;
        mechanicValuesScrollRow = Math.max(0, mechanicParams.size() - visibleRows);
    }

    private boolean efficiencyAttacking() {
        return "1".equals(mechanicValuesDraft.get(EfficiencyEffects.TRIGGER));
    }

    private String efficiencyValueText(ParamDef def) {
        if (isEfficiencyTrigger(def.key())) {
            String trigger = mechanicValuesDraft.getOrDefault(def.key(), "0");
            if (!EfficiencyEffects.validTrigger(Double.parseDouble(trigger))) return "[" + trigger + " ?]";
            String label = efficiencyAttacking() ? "when_attacking" : "when_idle";
            return "[" + translated("gui.gytrinket.mechanic_value.attack_cooldown_efficiency." + label) + "]";
        }
        double fallback = EfficiencyEffects.legacyKeys(mechanicValuesDraft.keySet()) ? def.defaultValue() : 0;
        return mechanicValuesDraft.getOrDefault(def.key(), formatValue(fallback));
    }

    /** 确认当前参数行输入：合法数值写入草稿并标记覆盖；空/非法输入放弃本次编辑 */
    private void confirmMechanicValueEdit() {
        if (mechanicValueEditIndex < 0 || mechanicValueEditIndex >= mechanicParams.size()) {
            mechanicValueEditIndex = -1;
            mechanicValueEditBuffer = "";
            return;
        }
        String key = mechanicParams.get(mechanicValueEditIndex).key();
        String buffer = mechanicValueEditBuffer.trim();
        if (!buffer.isEmpty()) {
            try {
                double v = Double.parseDouble(buffer);
                if (MechanicValueDefs.validEdit(mechanicValuesSet, key, v)) {
                    if (usesItemDefaults()) {
                        setDraftParam(key, new ParamValue(v, mechanicValuesStackable.getOrDefault(key, false)));
                    } else {
                        mechanicValuesDraft.put(key, formatValue(v));
                        mechanicValuesStackable.putIfAbsent(key, Boolean.TRUE);
                    }
                    mechanicValuesOverridden.add(key);
                }
            } catch (NumberFormatException ignored) {
                // 非法数值：保持原状
            }
        }
        cancelMechanicValueEdit();
    }

    /** 切换参数的叠加标志：true = 多物品求和（叠），false = 各物品独立比对取最大（单） */
    private void toggleMechanicValueStackable(String paramKey) {
        if (!mechanicValuesOverridden.contains(paramKey)) {
            return;
        }
        mechanicValuesStackable.put(paramKey, !mechanicValuesStackable.getOrDefault(paramKey, Boolean.TRUE));
    }

    /** 取消当前参数行的输入（不动草稿） */
    private void cancelMechanicValueEdit() {
        if (isEfficiencyEditor() && mechanicValueEditIndex >= 0 && mechanicValueEditIndex < mechanicParams.size()) {
            String key = mechanicParams.get(mechanicValueEditIndex).key();
            if (key.startsWith(EfficiencyEffects.ATTRIBUTE_PREFIX)
                    && !mechanicValuesDraft.containsKey(key) && !mechanicDefaults.containsKey(key)) {
                mechanicParams.remove(mechanicValueEditIndex);
            }
        }
        mechanicValueEditIndex = -1;
        mechanicValueEditBuffer = "";
    }

    /** 重置参数：移除覆盖标记，回退物品定义 / 类型默认值显示 */
    private void resetMechanicValue(String paramKey) {
        if (mechanicValueEditIndex >= 0 && mechanicValueEditIndex < mechanicParams.size()
                && mechanicParams.get(mechanicValueEditIndex).key().equals(paramKey)) {
            cancelMechanicValueEdit();
        }
        mechanicValuesDraft.remove(paramKey);
        mechanicValuesOverridden.remove(paramKey);
        mechanicValuesStackable.remove(paramKey);
        if (usesItemDefaults()) {
            ParamValue base = mechanicDefaults.get(paramKey);
            if (base != null) {
                setDraftParam(paramKey, base);
            } else if (paramKey.startsWith(EfficiencyEffects.ATTRIBUTE_PREFIX)) {
                confirmMechanicValueEdit();
                mechanicParams.removeIf(def -> def.key().equals(paramKey));
            }
        }
    }

    private record MechanicDraft(Map<String, Double> values, Map<String, Boolean> stackables) {}

    private MechanicDraft mechanicDraft() {
        Map<String, Double> values = new LinkedHashMap<>();
        Map<String, Boolean> stackables = new LinkedHashMap<>();
        Set<String> toSave = usesItemDefaults() && !mechanicValuesOverridden.isEmpty()
                ? mechanicValuesDraft.keySet() : mechanicValuesOverridden;
        for (String key : toSave) {
            String draft = mechanicValuesDraft.get(key);
            if (draft == null || draft.isEmpty()) continue;
            try {
                values.put(key, Double.parseDouble(draft));
                stackables.put(key, !isEfficiencyTrigger(key) && mechanicValuesStackable.getOrDefault(key, Boolean.TRUE));
            } catch (NumberFormatException ignored) {
            }
        }
        return new MechanicDraft(values, stackables);
    }

    private void saveMechanicValues() {
        confirmMechanicValueEdit();
        if (!mechanicValuesItemId.isEmpty() && !mechanicValuesSet.isEmpty()) {
            MechanicDraft draft = mechanicDraft();
            String alias = mechanicAliasBox.getValue().strip();
            if (alias.equals(originalMechanicAlias)) alias = null;
            // 仅改名时不回写界面格式化后的数值，也不创建或清空任何数值覆盖。
            if (!draft.equals(initialMechanicDraft)) {
                PacketDistributor.sendToServer(new ConfigMechanicValuesPayload(
                        mechanicValuesItemId, mechanicValuesSet, draft.values(), draft.stackables(), alias));
            } else if (alias != null) {
                PacketDistributor.sendToServer(new ConfigMechanicValuesPayload(
                        mechanicValuesItemId, mechanicValuesSet, alias));
            }
        }
        closeMechanicValuesEditor();
    }

    /** 关闭机制数值编辑器并清空状态 */
    private void closeMechanicValuesEditor() {
        isEditingMechanicValues = false;
        mechanicAliasBox = null;
        initialMechanicDraft = null;
        mechanicValuesScrollRow = 0;
        mechanicValuesScrollBar.setScrollOffset(0);
        mechanicValuesItemId = "";
        mechanicValuesSet = "";
        mechanicParams.clear();
        mechanicDefaults = Map.of();
        mechanicValuesDraft.clear();
        mechanicValuesOverridden.clear();
        mechanicValuesStackable.clear();
        cancelMechanicValueEdit();
        hoveredMechanicValueRow = -1;
    }

    /** 机制参数显示名（翻译缺失时回退参数键） */
    private String mechanicValueDisplayName(ParamDef def) {
        if (isEfficiencyEditor() && def.key().startsWith(EfficiencyEffects.ATTRIBUTE_PREFIX)) {
            return attributeName(efficiencyAttribute(def.key()));
        }
        String translated = Component.translatable(def.nameKey()).getString();
        return translated.equals(def.nameKey()) ? def.key() : translated;
    }

    /** 打开护盾类型数值编辑器：默认选中物品声明的第一个护盾类型 */
    private void openShieldValuesEditor(String itemId) {
        openShieldValuesEditor(itemId, null);
    }

    /** 打开护盾类型数值编辑器；preferredTypes 非空时优先用作类型 tab（刚保存类型后服务端同步未到时避免 tab 缺失） */
    private void openShieldValuesEditor(String itemId, List<String> preferredTypes) {
        List<String> types = (preferredTypes != null && !preferredTypes.isEmpty())
                ? preferredTypes : DefsManager.clientItemShieldTypes(getClientRegistryAccess(), itemId);
        if (types.isEmpty()) {
            return;
        }
        shieldValuesPreferredTypes.clear();
        if (preferredTypes != null) {
            shieldValuesPreferredTypes.addAll(preferredTypes);
        }
        shieldValuesItemId = itemId;
        isEditingShieldValues = true;
        rebuildShieldValuesDraft(types.get(0));
    }

    /** 数值编辑器类型 tab 列表：优先本地选择列表，回退客户端生效声明 */
    private List<String> shieldValuesTabTypes() {
        return !shieldValuesPreferredTypes.isEmpty()
                ? shieldValuesPreferredTypes : DefsManager.clientItemShieldTypes(getClientRegistryAccess(), shieldValuesItemId);
    }

    /** 切换/重建当前护盾类型的参数草稿：既有覆盖值填入草稿，未覆盖参数显示默认值 */
    private void rebuildShieldValuesDraft(String type) {
        cancelShieldValueEdit();
        shieldValuesType = type;
        shieldValuesScrollRow = 0;
        shieldValuesScrollBar.setScrollOffset(0);
        shieldValuesParamKeys.clear();
        shieldValuesDraft.clear();
        shieldValuesOverridden.clear();
        shieldValuesPierce = false;
        for (ShieldValueDefs.ParamDef def : ShieldValueDefs.getParams(type)) {
            shieldValuesParamKeys.add(def.key());
        }
        DefsManager.ShieldTypeOverride ov = DefsManager.getClientShieldTypeOverride(shieldValuesItemId);
        if (ov != null && ov.values() != null) {
            Map<String, DefsManager.ParamValue> existing = ov.values().get(type);
            if (existing != null) {
                for (Map.Entry<String, DefsManager.ParamValue> e : existing.entrySet()) {
                    if (shieldValuesParamKeys.contains(e.getKey()) && e.getValue() != null) {
                        shieldValuesDraft.put(e.getKey(), formatValue(e.getValue().value()));
                        shieldValuesOverridden.add(e.getKey());
                    }
                }
                // 穿盾开关独立于数值参数行（pierce_through 不在 ShieldValueDefs 注册表中）
                DefsManager.ParamValue pierce = existing.get("pierce_through");
                shieldValuesPierce = pierce != null && pierce.value() >= 0.5;
            }
        }
    }

    /** 确认当前参数行输入：合法数值写入草稿并标记覆盖；空/非法输入放弃本次编辑 */
    private void confirmShieldValueEdit() {
        if (shieldValueEditIndex < 0 || shieldValueEditIndex >= shieldValuesParamKeys.size()) {
            shieldValueEditIndex = -1;
            shieldValueEditBuffer = "";
            return;
        }
        String key = shieldValuesParamKeys.get(shieldValueEditIndex);
        String buffer = shieldValueEditBuffer.trim();
        if (!buffer.isEmpty()) {
            try {
                double v = Double.parseDouble(buffer);
                shieldValuesDraft.put(key, formatValue(v));
                shieldValuesOverridden.add(key);
            } catch (NumberFormatException ignored) {
                // 非法数值：保持原状
            }
        }
        cancelShieldValueEdit();
    }

    /** 取消当前参数行的输入（不动草稿） */
    private void cancelShieldValueEdit() {
        shieldValueEditIndex = -1;
        shieldValueEditBuffer = "";
    }

    /** 重置参数：移除覆盖标记，回退物品定义 / 类型默认值显示 */
    private void resetShieldValue(String paramKey) {
        if (shieldValueEditIndex >= 0 && shieldValueEditIndex < shieldValuesParamKeys.size()
                && shieldValuesParamKeys.get(shieldValueEditIndex).equals(paramKey)) {
            cancelShieldValueEdit();
        }
        shieldValuesDraft.remove(paramKey);
        shieldValuesOverridden.remove(paramKey);
    }

    /** 保存当前护盾类型的数值覆盖并发送到服务端（无覆盖 = 清除该护盾类型的物品级数值） */
    private void saveShieldValues() {
        Map<String, Double> values = new LinkedHashMap<>();
        for (String key : shieldValuesOverridden) {
            String draft = shieldValuesDraft.get(key);
            if (draft == null || draft.isEmpty()) continue;
            try {
                values.put(key, Double.parseDouble(draft));
            } catch (NumberFormatException ignored) {
            }
        }
        // 穿盾开启时附带覆盖标记；关闭时不放键（回退默认不穿盾）
        if (shieldValuesPierce) {
            values.put("pierce_through", 1.0);
        }
        if (!shieldValuesItemId.isEmpty() && !shieldValuesType.isEmpty()) {
            PacketDistributor.sendToServer(new ConfigShieldValuesPayload(
                    shieldValuesItemId, shieldValuesType, values));
        }
        closeShieldValuesEditor();
    }

    /** 关闭护盾数值编辑器并清空状态 */
    private void closeShieldValuesEditor() {
        isEditingShieldValues = false;
        shieldValuesItemId = "";
        shieldValuesType = "";
        shieldValuesPierce = false;
        shieldValuesScrollRow = 0;
        shieldValuesScrollBar.setScrollOffset(0);
        shieldValuesPreferredTypes.clear();
        shieldValuesParamKeys.clear();
        shieldValuesDraft.clear();
        shieldValuesOverridden.clear();
        cancelShieldValueEdit();
        hoveredShieldValueRow = -1;
    }

    /** 护盾参数显示名（翻译缺失时回退参数键） */
    private String shieldValueDisplayName(ShieldValueDefs.ParamDef def) {
        String translated = Component.translatable(def.nameKey()).getString();
        return translated.equals(def.nameKey()) ? def.key() : translated;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (isAddingItem) {
            if (keyCode == 257 || keyCode == 335) { // Enter：确认添加
                finishAddingItem();
                return true;
            } else if (keyCode == 256) { // Esc：取消
                closeAddItemInput();
                return true;
            } else if (keyCode == 258) { // Tab：补全当前高亮建议
                if (!addingSuggestions.isEmpty() && addingSuggestionIndex < addingSuggestions.size()) {
                    addingItemId = addingSuggestions.get(addingSuggestionIndex);
                    addingItemEditBox.setValue(addingItemId);
                    addingItemEditBox.moveCursorToEnd(false);
                    updateAddingSuggestions();
                }
                return true;
            } else if (keyCode == 264) { // 下箭头：下一个建议
                if (!addingSuggestions.isEmpty()) {
                    addingSuggestionIndex = Math.min(addingSuggestions.size() - 1, addingSuggestionIndex + 1);
                }
                return true;
            } else if (keyCode == 265) { // 上箭头：上一个建议
                if (!addingSuggestions.isEmpty()) {
                    addingSuggestionIndex = Math.max(0, addingSuggestionIndex - 1);
                }
                return true;
            } else if (keyCode == 86 && Screen.hasControlDown() && !Screen.hasShiftDown() && !Screen.hasAltDown()) {
                // 【粘贴修复】原版 EditBox 的 filter 是整串语义：insertText 把剪贴板文本拼进
                // 完整内容后调用 filter.test(整串)，不通过则静默跳过赋值。本界面的 filter 是
                // 「不允许空格」，剪贴板文本拼入后只要含一个空格（如复制时带尾随空格/换行），
                // 整个粘贴就被拒绝——表现为「打字正常、Ctrl+V 无效」。
                // 改为自管粘贴：先清理空格/不可见字符再交给 EditBox，保留「物品ID无空格」的原意。
                String clipboard = this.minecraft != null ? this.minecraft.keyboardHandler.getClipboard() : "";
                if (clipboard != null && addingItemEditBox != null) {
                    String cleaned = clipboard.replace(" ", "").replace("\t", "")
                            .replace("\n", "").replace("\r", "");
                    if (!cleaned.isEmpty()) {
                        addingItemEditBox.insertText(cleaned);
                    }
                }
                return true;
            }
            // 其余键（字符/Backspace/Delete/方向/Home/End 等）交给原版 EditBox 处理
            if (addingItemEditBox != null) {
                // 兜底：输入框打开期间强制保持焦点，防止点击 overlay 空白导致 EditBox
                // 静默失焦后 keyPressed/charTyped 全部拒绝处理（粘贴/打字失效）
                addingItemEditBox.setFocused(true);
                addingItemEditBox.keyPressed(keyCode, scanCode, modifiers);
            }
            return true;
        }
        if (isEditing) {
            if (keyCode == 257 || keyCode == 335) {
                finishEditing();
                return true;
            } else if (keyCode == 256) {
                cancelEditing();
                return true;
            } else if (keyCode == 259) {
                if (!editingValue.isEmpty()) {
                    editingValue = editingValue.substring(0, editingValue.length() - 1);
                }
                return true;
            }
            return true;
        }
        if (isSelectingAttr) {
            if (keyCode == 256) {
                isSelectingAttr = false;
                return true;
            }
            return true;
        }
        if (isDeletingAttr) {
            if (keyCode == 256) {
                isDeletingAttr = false;
                return true;
            }
            return true;
        }
        if (isSelectingShieldTypes) {
            if (keyCode == 256) { // Esc：取消
                isSelectingShieldTypes = false;
                shieldTypeSelection.clear();
                return true;
            } else if (keyCode == 257 || keyCode == 335) { // Enter：应用
                applyShieldTypeSelection();
                return true;
            }
            return true;
        }
        if (isSelectingMechanic) {
            if (keyCode == 256) { // Esc：取消
                isSelectingMechanic = false;
                return true;
            }
            return true;
        }
        if (isEditingMechanicValues) {
            if (mechanicAliasBox.isFocused()) {
                if (keyCode == 256) {
                    mechanicAliasBox.setValue(aliasBeforeFocus);
                    mechanicAliasBox.setFocused(false);
                } else if (keyCode == 257 || keyCode == 335 || keyCode == 258) {
                    mechanicAliasBox.setFocused(false);
                } else {
                    mechanicAliasBox.keyPressed(keyCode, scanCode, modifiers);
                }
                return true;
            }
            if (keyCode == 257 || keyCode == 335) { // Enter：确认当前参数行输入
                confirmMechanicValueEdit();
                return true;
            } else if (keyCode == 256) { // Esc：编辑中先取消该行，否则关闭编辑器
                if (mechanicValueEditIndex >= 0) {
                    cancelMechanicValueEdit();
                } else {
                    closeMechanicValuesEditor();
                }
                return true;
            } else if (keyCode == 259 && mechanicValueEditIndex >= 0) { // Backspace：删尾字符
                if (!mechanicValueEditBuffer.isEmpty()) {
                    mechanicValueEditBuffer = mechanicValueEditBuffer.substring(0, mechanicValueEditBuffer.length() - 1);
                }
                return true;
            }
            return true;
        }
        if (isEditingShieldValues) {
            if (keyCode == 257 || keyCode == 335) { // Enter：确认当前参数行输入
                confirmShieldValueEdit();
                return true;
            } else if (keyCode == 256) { // Esc：编辑中先取消该行，否则关闭编辑器
                if (shieldValueEditIndex >= 0) {
                    cancelShieldValueEdit();
                } else {
                    closeShieldValuesEditor();
                }
                return true;
            } else if (keyCode == 259 && shieldValueEditIndex >= 0) { // Backspace：删尾字符
                if (!shieldValueEditBuffer.isEmpty()) {
                    shieldValueEditBuffer = shieldValueEditBuffer.substring(0, shieldValueEditBuffer.length() - 1);
                }
                return true;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 应用护盾类型选择并发送到服务端（护盾全部按实例生效，无独占/兼容设置） */
    private void applyShieldTypeSelection() {
        if (selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()) {
            String itemId = itemConfigData.getCompound(selectedItemIndex).getString("itemId");
            PacketDistributor.sendToServer(new ConfigShieldTypesPayload(
                    itemId, new ArrayList<>(shieldTypeSelection)));
        }
        isSelectingShieldTypes = false;
        shieldTypeSelection.clear();
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (isAddingItem) {
            if (addingItemEditBox != null) {
                addingItemEditBox.charTyped(codePoint, modifiers);
            }
            return true;
        }
        if (isEditing) {
            if (codePoint == '-' || codePoint == '.' || (codePoint >= '0' && codePoint <= '9')) {
                editingValue += codePoint;
            }
            return true;
        }
        if (isEditingMechanicValues) {
            if (mechanicAliasBox.isFocused()) {
                mechanicAliasBox.charTyped(codePoint, modifiers);
                return true;
            }
            if (mechanicValueEditIndex >= 0
                    && (codePoint == '-' || codePoint == '.' || (codePoint >= '0' && codePoint <= '9'))) {
                mechanicValueEditBuffer += codePoint;
            }
            return true;
        }
        if (isEditingShieldValues) {
            if (shieldValueEditIndex >= 0
                    && (codePoint == '-' || codePoint == '.' || (codePoint >= '0' && codePoint <= '9'))) {
                shieldValueEditBuffer += codePoint;
            }
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    private void finishAddingItem() {
        if (!addingItemId.isEmpty() && !addingItemId.equals("minecraft:air")) {
            boolean alreadyExists = false;
            for (int i = 0; i < itemConfigData.size(); i++) {
                if (itemConfigData.getCompound(i).getString("itemId").equals(addingItemId)) {
                    alreadyExists = true;
                    break;
                }
            }
            if (!alreadyExists) {
                CompoundTag newItem = new CompoundTag();
                newItem.putString("itemId", addingItemId);
                newItem.put("attributes", new ListTag());
                // 新物品插入默认位置，保留本次界面拖拽过的其他物品的相对顺序。
                int index = 0;
                while (index < itemConfigData.size()
                        && DisplayOrder.ITEMS.compare(itemConfigData.getCompound(index).getString("itemId"), addingItemId) < 0) {
                    index++;
                }
                itemConfigData.add(index, newItem);
                if (selectedItemIndex >= index) selectedItemIndex++;

                PacketDistributor.sendToServer(
                    new ConfigAddItemPayload(addingItemId));
            }
        }
        closeAddItemInput();
    }

    /** 打开添加物品输入框（复用原版 EditBox，实时匹配物品注册名补全） */
    private void openAddItemInput() {
        isAddingItem = true;
        addingItemId = "";
        int overlayW = 240;
        int overlayH = 150;
        int overlayX = panelX + panelWidth / 2 - overlayW / 2;
        int overlayY = panelY + panelHeight / 2 - overlayH / 2;
        addingItemEditBox = new net.minecraft.client.gui.components.EditBox(font,
                overlayX + 8, overlayY + 26, overlayW - 16, 14,
                Component.translatable("screen.gytrinket.add_item_prompt"));
        addingItemEditBox.setMaxLength(64);
        // 物品注册名不含空格，阻止空格输入
        addingItemEditBox.setFilter(text -> !text.contains(" "));
        addingItemEditBox.setResponder(text -> {
            addingItemId = text.trim();
            updateAddingSuggestions();
        });
        addingItemEditBox.setValue("");
        addingItemEditBox.setFocused(true);
        updateAddingSuggestions();
    }

    /** 关闭添加物品输入框 */
    private void closeAddItemInput() {
        isAddingItem = false;
        addingItemId = "";
        if (addingItemEditBox != null) {
            addingItemEditBox.setFocused(false);
        }
        addingItemEditBox = null;
        addingSuggestions.clear();
        addingSuggestionIndex = 0;
    }

    /** 全部物品注册名（惰性缓存；注册表在进入世界后稳定） */
    private List<String> allItemIds() {
        if (cachedItemIds == null) {
            cachedItemIds = new ArrayList<>();
            for (net.minecraft.resources.ResourceLocation key : BuiltInRegistries.ITEM.keySet()) {
                cachedItemIds.add(key.toString());
            }
        }
        return cachedItemIds;
    }

    /** 根据当前输入实时匹配物品注册名（BuiltInRegistries 原版物品表） */
    private void updateAddingSuggestions() {
        addingSuggestions.clear();
        String input = addingItemId.toLowerCase(java.util.Locale.ROOT);
        for (String id : allItemIds()) {
            if (input.isEmpty() || id.toLowerCase(java.util.Locale.ROOT).contains(input)) {
                addingSuggestions.add(id);
                if (addingSuggestions.size() >= 10) {
                    break;
                }
            }
        }
        addingSuggestionIndex = 0;
    }

    private void finishEditing() {
        if (selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size() && editingAttrName != null) {
            CompoundTag itemTag = itemConfigData.getCompound(selectedItemIndex);
            ListTag attrs = itemTag.getList("attributes", 10);
            int editingAttrIndex = findAttrIndex(attrs, editingAttrName);

            if (editingAttrIndex >= 0 && editingAttrIndex < attrs.size()) {
                try {
                    double val = editingValue.isEmpty() ? 0 : Double.parseDouble(editingValue);
                    CompoundTag attr = attrs.getCompound(editingAttrIndex);
                    attr.putDouble("value", val);
                    PacketDistributor.sendToServer(
                        new ConfigUpdatePayload(itemTag.getString("itemId"), attr.getString("name"), val));
                } catch (NumberFormatException ignored) {}
            }
        }
        isEditing = false;
        isNewAttribute = false;
        editingAttrName = null;
        editingValue = "";
    }

    private void cancelEditing() {
        if (isNewAttribute && editingAttrName != null && selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()) {
            CompoundTag itemTag = itemConfigData.getCompound(selectedItemIndex);
            ListTag attrs = itemTag.getList("attributes", 10);
            int editingAttrIndex = findAttrIndex(attrs, editingAttrName);
            if (editingAttrIndex >= 0 && editingAttrIndex < attrs.size()) {
                String itemId = itemTag.getString("itemId");
                attrs.remove(editingAttrIndex);
                itemTag.put("attributes", attrs);
                PacketDistributor.sendToServer(
                    new ConfigRemoveAttrPayload(itemId, editingAttrName));
            }
        }
        isEditing = false;
        isNewAttribute = false;
        editingAttrName = null;
        editingValue = "";
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalScroll, double verticalScroll) {
        if (isSelectingMechanic) {
            int step = (int) (verticalScroll * 8);
            int maxOffset = Math.max(0, mechanicPickList.size() - mechanicVisibleRows());
            mechanicScrollOffset = Math.max(0, Math.min(mechanicScrollOffset - step, maxOffset));
            mechanicScrollBar.setScrollOffset(mechanicScrollOffset * MECHANIC_ROW_HEIGHT);
        } else if (isEditingMechanicValues && !isSelectingAttr) {
            int step = (int) (verticalScroll * 8);
            int visibleRows = MECHANIC_PARAM_ROWS;
            int maxRow = Math.max(0, mechanicParams.size() - visibleRows);
            mechanicValuesScrollRow = Math.max(0, Math.min(mechanicValuesScrollRow - step, maxRow));
            mechanicValuesScrollBar.setScrollOffset(mechanicValuesScrollRow * MECHANIC_VALUES_ROW_H);
        } else if (isEditingShieldValues) {
            int step = (int) (verticalScroll * 8);
            int visibleRows = Math.max(1, (MECHANIC_VALUES_OVERLAY_H - MECHANIC_VALUES_PARAMS_TOP
                    - MECHANIC_VALUES_LIST_BOTTOM_MARGIN) / MECHANIC_VALUES_ROW_H);
            int maxRow = Math.max(0, shieldValuesTotalRows() - visibleRows);
            shieldValuesScrollRow = Math.max(0, Math.min(shieldValuesScrollRow - step, maxRow));
            shieldValuesScrollBar.setScrollOffset(shieldValuesScrollRow * MECHANIC_VALUES_ROW_H);
        } else if (isSelectingAttr) {
            int step = (int) (verticalScroll * 8);
            scrollAttributesTo(selectAttrScrollOffset - step);
        } else {
            scrollBar.mouseScrolled(verticalScroll);
        }
        return true;
    }

    private void scrollAttributesTo(int offset) {
        // 最后一组即使不满一页，也能通过标签定位到其首行。
        int lastGroup = attributeTabs.isEmpty() ? 0 : firstAttribute.get(attributeTabs.get(attributeTabs.size() - 1));
        int limit = Math.max(lastGroup, allAttributeNames.size() - ATTR_PICKER_ROWS);
        selectAttrScrollOffset = Math.max(0, Math.min(offset, limit));
    }

    private void openAttributePicker() {
        isSelectingAttr = true;
        selectAttrScrollOffset = 0;
        refreshAttributePicker();
    }

    private void refreshAttributePicker() {
        allAttributeNames.clear();
        for (String name : registeredAttributes) {
            if (isEfficiencyEditor() && (EFFICIENCY_ALIASES.containsKey(name)
                    || EfficiencyEffects.VULNERABILITY.equals(name))) continue;
            allAttributeNames.add(name);
        }
        firstAttribute.clear();
        for (int i = 0; i < allAttributeNames.size(); i++) {
            Category category = DisplayOrder.category(allAttributeNames.get(i));
            firstAttribute.putIfAbsent(category, i);
        }
        attributeTabs.clear();
        attributeTabs.addAll(firstAttribute.keySet());
        scrollAttributesTo(selectAttrScrollOffset);
        refreshExistingAttrs();
    }

    private void refreshExistingAttrs() {
        existingAttrs.clear();
        if (isEfficiencyEditor()) {
            for (ParamDef def : mechanicParams) {
                if (def.key().startsWith(EfficiencyEffects.ATTRIBUTE_PREFIX)) existingAttrs.add(efficiencyAttribute(def.key()));
            }
            return;
        }
        if (selectedItemIndex < 0 || selectedItemIndex >= itemConfigData.size()) return;
        ListTag attrs = itemConfigData.getCompound(selectedItemIndex).getList("attributes", 10);
        for (int j = 0; j < attrs.size(); j++) {
            existingAttrs.add(attrs.getCompound(j).getString("name"));
        }
    }

    private String attributeName(String name) {
        String key = "tooltip.gytrinket.attr." + name;
        String label = translated(key);
        return key.equals(label) ? name : label;
    }

    /** 状态行特殊机制文本（多个机制名排列；未声明时返回"未声明"文案） */
    private String buildStatusMechanicText(String itemId, boolean isMechanic) {
        if (!isMechanic) {
            return Component.translatable("screen.gytrinket.status_mechanic_undeclared").getString();
        }
        List<String> names = DefsManager.clientSpecialMechanicSets(getClientRegistryAccess(), itemId).stream()
                .map(set -> mechanicConfigLabel(itemId, set)).toList();
        return names.isEmpty() ? Component.translatable("screen.gytrinket.status_mechanic_declared").getString()
                : String.join("  ", names);
    }

    /** 状态行护盾类型文本（"护盾类型:xxx,yyy"） */
    private String buildShieldTypeText(String itemId) {
        String text = Component.translatable("screen.gytrinket.shield_types").getString();
        List<String> currentShieldTypes = DefsManager.clientItemShieldTypes(getClientRegistryAccess(), itemId);
        if (!currentShieldTypes.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String t : currentShieldTypes) {
                if (sb.length() > 0) sb.append(",");
                sb.append(getShieldTypeDisplayName(t));
            }
            text += ":" + sb;
        }
        return text;
    }

    private int attributeRight() {
        return panelX + panelWidth - 27;
    }

    /** 文本超宽时按宽度截断并追加省略号（防止机制文本自身溢出到滑块区域） */
    private String truncateToWidth(String text, int maxWidth) {
        return ScreenUtils.fitText(font, text, maxWidth);
    }

    private String attributeCellText(CompoundTag attr) {
        String name = attr.getString("name");
        String value = isEditing && name.equals(editingAttrName) ? editingValue + "_" : formatValue(attr.getDouble("value"));
        return attributeName(name) + "=" + value;
    }

    // 每次布局只测量一次展开行，滚动范围、拖拽和绘制共用。下次布局仍读取最新的编辑值和翻译。
    private final ExpandedRow expanded = new ExpandedRow();

    private final class ExpandedRow {
        boolean mechanic;
        String status, shield;
        int statusWidth;
        boolean wrap;
        int height;
        int count;
        String[] texts = new String[0];
        int[] widths = new int[0];

        void measure(CompoundTag item) {
            String id = item.getString("itemId");
            mechanic = DefsManager.clientIsSpecialMechanic(getClientRegistryAccess(), id);
            status = buildStatusMechanicText(id, mechanic);
            shield = buildShieldTypeText(id);
            statusWidth = font.width(status);
            int maxWidth = attributeRight() - (panelX + 28);
            wrap = statusWidth + 12 + font.width(shield) > maxWidth;

            ListTag attrs = item.getList("attributes", 10);
            count = attrs.size();
            if (texts.length < count) {
                texts = new String[count];
                widths = new int[count];
            }
            int used = 0;
            int lines = 1;
            for (int j = 0; j < count; j++) {
                texts[j] = attributeCellText(attrs.getCompound(j));
                widths[j] = font.width(texts[j]);
                int cellWidth = Math.min(maxWidth, widths[j] + 8);
                if (used + cellWidth > maxWidth) {
                    used = 0;
                    lines++;
                }
                used += cellWidth + 2;
            }
            height = BASE_ROW_HEIGHT + ((wrap ? 2 : 1) + lines + 1) * ATTR_LINE_HEIGHT;
        }
    }

    private int calcRowHeight(int index) {
        return index == selectedItemIndex && index >= 0 && index < itemConfigData.size()
                ? expanded.height : BASE_ROW_HEIGHT;
    }

    private int calcTotalHeight() {
        int total = itemConfigData.size() * BASE_ROW_HEIGHT;
        if (selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()) {
            expanded.measure(itemConfigData.getCompound(selectedItemIndex));
            total += expanded.height - BASE_ROW_HEIGHT;
        }
        return total;
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
        renderPanelBackground(guiGraphics, mouseX, mouseY, partialTick);
        hoveredText = null;

        boolean showHint = isDeletingAttr || isDraggingItem;
        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.config_panel_title").getString(),
                panelX + 8, panelY + 6, (showHint ? panelWidth / 2 : panelWidth) - 16, renderer.getAccentColor());
        if (showHint) {
            String key = isDraggingItem ? "screen.gytrinket.reorder_hint" : "screen.gytrinket.delete_attr_hint";
            drawFittedText(guiGraphics, Component.translatable(key).getString(), panelX + panelWidth / 2,
                    panelY + 6, panelWidth / 2 - 8, isDraggingItem ? renderer.getAccentColor() : renderer.getDeleteColor());
        }

        boolean hasOverlay = isSelectingAttr || isAddingItem || isSelectingShieldTypes || isSelectingMechanic
                || isEditingMechanicValues || isEditingShieldValues;

        if (!hasOverlay) {
            renderContent(guiGraphics, mouseX, mouseY);
        }

        for (var renderable : this.renderables) {
            renderable.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        if (isSelectingAttr) {
            renderSelectAttrOverlay(guiGraphics, mouseX, mouseY);
        }

        if (isAddingItem) {
            renderAddItemOverlay(guiGraphics);
        }

        if (isSelectingShieldTypes) {
            renderShieldTypeOverlay(guiGraphics, mouseX, mouseY);
        }

        if (isSelectingMechanic) {
            renderMechanicOverlay(guiGraphics, mouseX, mouseY);
        }

        if (isEditingMechanicValues && !isSelectingAttr) {
            renderMechanicValuesOverlay(guiGraphics, mouseX, mouseY);
        }

        if (isEditingShieldValues) {
            renderShieldValuesOverlay(guiGraphics, mouseX, mouseY);
        }

        if (!hoveredItemStack.isEmpty() && !hasOverlay) {
            guiGraphics.renderTooltip(font, hoveredItemStack, mouseX, mouseY);
        } else if (hoveredText != null) {
            guiGraphics.renderTooltip(font, List.of(Component.literal(hoveredText)), Optional.empty(), mouseX, mouseY);
        }
    }

    private void renderContent(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int contentY = panelY + 20;
        int contentBottom = panelY + panelHeight - 6;
        int totalHeight = calcTotalHeight();
        int visibleHeight = contentBottom - contentY;
        scrollBar.updateMaxScroll(totalHeight, visibleHeight);

        hoveredItemIndex = -1;
        hoveredAttrIndex = -1;
        hoveredDelete = false;
        hoveredAddBtn = false;
        hoveredRemoveBtn = false;
        hoveredShieldTypeBtn = false;
        hoveredMechanicValuesBtn = false;
        hoveredMechanicValueRow = -1;
        hoveredItemStack = ItemStack.EMPTY;

        lastMouseY = mouseY;

        // 鼠标是否在内容裁剪区内：列表渲染有 scissor 截断，但 hover/点击判定不会自动裁剪——
        // 部分可见的展开行会延伸到面板外底部按钮区域（恢复默认等），不裁剪会误触发列表交互
        boolean mouseInClip = mouseY >= contentY && mouseY < contentBottom;

        if (isDraggingItem && dragFromIndex >= 0 && dragFromIndex < itemConfigData.size()) {
            dragTargetIndex = calcDragTargetIndex(mouseY, contentY);
        }

        guiGraphics.enableScissor(panelX + 1, contentY, panelX + panelWidth - 1, contentBottom);

        int offset = scrollBar.getScrollOffset();
        int first = 0;
        int y = contentY - offset;
        if (!isDraggingItem) {
            // 只有一行高度可变。保留恰好贴住裁剪上沿的行，拖拽时仍按原顺序处理插入占位。
            int extra = totalHeight - itemConfigData.size() * BASE_ROW_HEIGHT;
            int skip = Math.max(0, offset - 1);
            if (extra > 0 && skip >= selectedItemIndex * BASE_ROW_HEIGHT) {
                skip = Math.max(selectedItemIndex * BASE_ROW_HEIGHT, skip - extra);
            }
            first = skip / BASE_ROW_HEIGHT;
            y += first * BASE_ROW_HEIGHT + (first > selectedItemIndex ? extra : 0);
        }
        for (int i = first; i < itemConfigData.size(); i++) {
            if (isDraggingItem && i == dragFromIndex) {
                y += calcRowHeight(i);
                continue;
            }

            if (isDraggingItem && i == dragTargetIndex) {
                int dragRowHeight = calcRowHeight(dragFromIndex);
                guiGraphics.fill(panelX + 5, y, panelX + panelWidth - 5, y + 2, renderer.getAccentColor());
                y += dragRowHeight;
            }

            int rowHeight = calcRowHeight(i);
            if (y + rowHeight < contentY) { y += rowHeight; continue; }
            if (y >= contentBottom) break;

            CompoundTag itemTag = itemConfigData.getCompound(i);
            String itemId = itemTag.getString("itemId");
            boolean isSelected = (i == selectedItemIndex);

            boolean itemHovered = mouseInClip
                    && mouseX >= panelX + 5 && mouseX < panelX + panelWidth - 5
                    && mouseY >= y && mouseY < y + rowHeight;

            if (isSelected) {
                renderer.drawSelectedRow(guiGraphics, panelX + 5, y, panelWidth - 10, rowHeight);
            } else if (itemHovered && !isDraggingItem) {
                renderer.drawSlot(guiGraphics, panelX + 5, y, panelWidth - 10, rowHeight, true);
                hoveredItemIndex = i;
            }

            int delX = panelX + panelWidth - 22;
            ItemStack itemStack = itemIcon(itemId);
            boolean uiDisabled = itemTag.getBoolean("uiDisabled");
            String disabledLabel = uiDisabled ? " " + translated("screen.gytrinket.item_disabled") : "";
            if (itemStack != ItemStack.EMPTY) {
                SuperModuleColors.listItem(guiGraphics, itemStack, panelX + 10, y + 1, i);
                String itemName = itemStack.getHoverName().getString();
                drawFittedText(guiGraphics, itemName + disabledLabel, panelX + 28, y + 3, delX - panelX - 32,
                        uiDisabled ? renderer.getHintColor() : renderer.getTextColor());
                if (mouseInClip && mouseX >= panelX + 10 && mouseX < panelX + 26 && mouseY >= y + 1 && mouseY < y + 17) {
                    hoveredItemStack = itemStack;
                }
            } else {
                drawFittedText(guiGraphics, itemId + disabledLabel, panelX + 10, y + 3, delX - panelX - 14,
                        uiDisabled ? renderer.getHintColor() : renderer.getTextColor());
            }

            boolean delHovered = mouseInClip && mouseX >= delX && mouseX < delX + 16
                    && mouseY >= y + 1 && mouseY < y + 13;
            if (delHovered && !isDraggingItem) {
                hoveredDelete = true;
                hoveredItemIndex = i;
            }
            guiGraphics.drawString(font, "X", delX + 4, y + 3, delHovered ? renderer.getDeleteColor() : renderer.getHintColor());

            if (isSelected) {
                int attrX = panelX + 28;
                int attrY = y + BASE_ROW_HEIGHT;
                int attrCellMaxWidth = panelWidth - 55;

                // 状态行：左侧特殊机制名称（多个排列），右侧护盾类型按钮（显示当前类型，可点击编辑）
                // 超宽时自动换行：护盾类型按钮移到状态行下一行
                boolean isMechanic = expanded.mechanic;
                String statusText = expanded.status;
                int statusColor = isMechanic ? renderer.getValueColor() : renderer.getHintColor();
                String shieldTypeText = expanded.shield;
                int statusW = expanded.statusWidth;
                boolean statusWrap = expanded.wrap;
                int shieldTypeX;
                int shieldTypeY = attrY;
                if (statusWrap) {
                    shieldTypeX = attrX;
                    shieldTypeY = attrY + ATTR_LINE_HEIGHT;
                } else {
                    shieldTypeX = attrX + statusW + 12;
                }

                // 换行时机制文本可能仍超宽（单独顶到滑块），按可用宽度截断加省略号
                String displayStatus = truncateToWidth(statusText, attributeRight() - attrX);
                String displayShield = truncateToWidth(shieldTypeText, attributeRight() - shieldTypeX);
                int shieldTextW = font.width(displayShield);

                // 机制文本悬停可点击（打开该物品的机制数值编辑器）
                boolean mechBtnHovered = isMechanic && mouseInClip
                        && mouseX >= attrX - 2 && mouseX < attrX + font.width(displayStatus) + 2
                        && mouseY >= attrY && mouseY < attrY + ATTR_LINE_HEIGHT - 1;
                guiGraphics.drawString(font, displayStatus, attrX, attrY + 2,
                        mechBtnHovered ? renderer.getAccentColor() : statusColor);
                if (mechBtnHovered) {
                    hoveredMechanicValuesBtn = true;
                    hoveredItemIndex = i;
                    if (!displayStatus.equals(statusText)) hoveredText = statusText;
                }

                // 护盾类型文本（悬停可点击打开选择器，无按钮样式）
                int btnH = ATTR_LINE_HEIGHT - 1;
                boolean typeBtnHovered = mouseInClip
                        && mouseX >= shieldTypeX - 2 && mouseX < shieldTypeX + shieldTextW + 2
                        && mouseY >= shieldTypeY && mouseY < shieldTypeY + btnH;
                guiGraphics.drawString(font, displayShield, shieldTypeX, shieldTypeY + 2,
                        typeBtnHovered ? renderer.getAccentColor() : renderer.getHintColor());
                if (typeBtnHovered) {
                    hoveredShieldTypeBtn = true;
                    hoveredItemIndex = i;
                    if (!displayShield.equals(shieldTypeText)) hoveredText = shieldTypeText;
                }

                // 状态行占位：换行时占 2 行（护盾类型按钮在下一行），后续属性区从状态行之后开始
                attrY += statusWrap ? 2 * ATTR_LINE_HEIGHT : ATTR_LINE_HEIGHT;

                if (expanded.count == 0) {
                    if (!isEditing && !isDeletingAttr) {
                        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.no_attributes").getString(),
                                attrX, attrY + 2, attrCellMaxWidth, renderer.getHintColor());
                    }
                }
                for (int j = 0; j < expanded.count && attrY < contentBottom; j++) {
                    String attrText = expanded.texts[j];
                    int cellWidth = Math.min(attrCellMaxWidth, expanded.widths[j] + 8);
                    if (attrX + cellWidth > attributeRight()) {
                        attrX = panelX + 28;
                        attrY += ATTR_LINE_HEIGHT;
                        if (attrY >= contentBottom) break;
                    }

                    boolean attrHovered = mouseInClip && mouseX >= attrX && mouseX < attrX + cellWidth
                            && mouseY >= attrY && mouseY < attrY + ATTR_LINE_HEIGHT - 1;
                    renderer.drawAttrCell(guiGraphics, attrX, attrY, cellWidth, ATTR_LINE_HEIGHT - 1, attrHovered, isDeletingAttr);
                    if (attrHovered) {
                        hoveredAttrIndex = j;
                        hoveredItemIndex = i;
                        if (expanded.widths[j] > cellWidth - 8) hoveredText = attrText;
                    }

                    int color = isDeletingAttr ? (attrHovered ? renderer.getDeleteColor() : renderer.getHintColor())
                            : renderer.getValueColor();
                    String shownText = attrText;
                    if (expanded.widths[j] > cellWidth - 8) {
                        int separator = attrText.lastIndexOf('=');
                        String shownValue = font.plainSubstrByWidth(attrText.substring(separator), (cellWidth - 8) * 2 / 3, true);
                        shownText = truncateToWidth(attrText.substring(0, separator), cellWidth - 8 - font.width(shownValue)) + shownValue;
                    }
                    drawText(guiGraphics, shownText, attrX + 4, attrY + 2, color);
                    attrX += cellWidth + 2;
                }

                int actionY = attrY + ATTR_LINE_HEIGHT;
                if (!isSelectingAttr && !isEditing && !isDeletingAttr && actionY < contentBottom) {
                    renderAttributeActions(guiGraphics, i, panelX + 28, actionY, attrCellMaxWidth, mouseX, mouseY, mouseInClip);
                }
            }

            y += rowHeight;
        }

        if (isDraggingItem && dragTargetIndex >= itemConfigData.size()) {
            guiGraphics.fill(panelX + 5, y, panelX + panelWidth - 5, y + 2, renderer.getAccentColor());
        }

        if (itemConfigData.isEmpty()) {
            drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.no_config_items").getString(),
                    panelX + 15, contentY, panelWidth - 30, renderer.getHintColor());
        }

        guiGraphics.disableScissor();

        if (scrollBar.needsScrollbar()) {
            int scrollBarX = panelX + panelWidth - 6;
            int scrollBarHeight = contentBottom - contentY;
            scrollBar.render(guiGraphics, renderer, scrollBarX, contentY, scrollBarHeight, visibleHeight, totalHeight);
        }

        if (isDraggingItem && dragFromIndex >= 0 && dragFromIndex < itemConfigData.size()) {
            renderDraggedRow(guiGraphics, mouseX, mouseY, contentY, contentBottom);
        }
    }

    private int calcDragTargetIndex(int mouseY, int contentY) {
        int y = contentY - scrollBar.getScrollOffset();
        int targetIdx = itemConfigData.size();
        for (int i = 0; i < itemConfigData.size(); i++) {
            int rowHeight = (i == dragFromIndex) ? 0 : calcRowHeight(i);
            int midY = y + rowHeight / 2;
            if (mouseY < midY) {
                targetIdx = i;
                break;
            }
            y += rowHeight;
        }
        if (targetIdx > dragFromIndex) targetIdx--;
        return Math.max(0, Math.min(targetIdx, itemConfigData.size() - 1));
    }

    private void renderAttributeActions(GuiGraphics graphics, int itemIndex, int x, int y, int width,
                                        int mouseX, int mouseY, boolean mouseInClip) {
        boolean shift = hasShiftDown();
        String addLabel = shift ? Component.translatable("screen.gytrinket.add_mechanic").getString() : "[+]";
        String removeLabel = shift ? Component.translatable("screen.gytrinket.remove_mechanic").getString() : "[-]";
        String add = truncateToWidth(addLabel, (width - 8) / 2);
        String remove = truncateToWidth(removeLabel, width - 8 - font.width(add));
        int removeX = x + font.width(add) + 8;
        boolean onLine = mouseInClip && mouseY >= y && mouseY < y + ATTR_LINE_HEIGHT - 1;
        boolean addHovered = onLine && mouseX >= x - 2 && mouseX < x + font.width(add) + 2;
        boolean removeHovered = onLine && mouseX >= removeX - 2 && mouseX < removeX + font.width(remove) + 2;
        drawText(graphics, add, x, y + 2, addHovered ? renderer.getAccentColor() : renderer.getHintColor());
        drawText(graphics, remove, removeX, y + 2, removeHovered ? renderer.getDeleteColor() : renderer.getHintColor());
        if (addHovered || removeHovered) {
            hoveredAddBtn = addHovered;
            hoveredRemoveBtn = removeHovered;
            hoveredItemIndex = itemIndex;
            if (addHovered && !add.equals(addLabel)) hoveredText = addLabel;
            if (removeHovered && !remove.equals(removeLabel)) hoveredText = removeLabel;
        }
    }

    private void renderDraggedRow(GuiGraphics guiGraphics, int mouseX, int mouseY, int contentY, int contentBottom) {
        CompoundTag itemTag = itemConfigData.getCompound(dragFromIndex);
        String itemId = itemTag.getString("itemId");
        int rowHeight = calcRowHeight(dragFromIndex);

        int dragY = mouseY - rowHeight / 2;
        dragY = Math.max(contentY, Math.min(dragY, contentBottom - rowHeight));

        guiGraphics.fill(panelX + 5, dragY, panelX + panelWidth - 5, dragY + rowHeight, 0xE6283D66);

        ItemStack itemStack = itemIcon(itemId);
        if (itemStack != ItemStack.EMPTY) {
            SuperModuleColors.listItem(guiGraphics, itemStack, panelX + 10, dragY + 1, dragFromIndex);
            String itemName = itemStack.getHoverName().getString();
            drawFittedText(guiGraphics, itemName, panelX + 28, dragY + 3, panelWidth - 36, renderer.getTextColor());
        } else {
            drawFittedText(guiGraphics, itemId, panelX + 10, dragY + 3, panelWidth - 18, renderer.getTextColor());
        }

        guiGraphics.fill(panelX + 5, dragY, panelX + panelWidth - 5, dragY + 2, renderer.getAccentColor());
        guiGraphics.fill(panelX + 5, dragY + rowHeight - 2, panelX + panelWidth - 5, dragY + rowHeight, renderer.getAccentColor());
    }

    private void renderSelectAttrOverlay(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int overlayW = ATTR_PICKER_W;
        int overlayH = ATTR_PICKER_H;
        int overlayX = panelX + panelWidth / 2 - overlayW / 2;
        int overlayY = panelY + panelHeight / 2 - overlayH / 2;

        renderer.drawOverlayBackground(guiGraphics, overlayX, overlayY, overlayW, overlayH);
        renderer.drawOverlayBorder(guiGraphics, overlayX, overlayY, overlayW, overlayH);

        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.select_attribute").getString(),
                overlayX + 5, overlayY + 5, overlayW - 10, renderer.getAccentColor());

        Category active = allAttributeNames.isEmpty() ? null : DisplayOrder.category(allAttributeNames.get(selectAttrScrollOffset));
        hoveredText = drawAttributeTabs(guiGraphics, attributeTabs, active, overlayX + 5, overlayY + 17,
                overlayW - 10, mouseX, mouseY);

        int listY = overlayY + ATTR_PICKER_TOP;
        int listBottom = overlayY + overlayH - 10;

        // 只绘制完整行：与点击判定（y+10 <= listBottom）保持一致，
        // 否则底部被裁剪的半行画得出但点不到（点击会直接关闭 overlay 且不添加属性）
        for (int i = selectAttrScrollOffset; i < allAttributeNames.size() && listY + 10 <= listBottom; i++) {
            String attrName = allAttributeNames.get(i);
            String displayName = attributeName(attrName);
            boolean alreadyHas = existingAttrs.contains(attrName);
            boolean hovered = mouseX >= overlayX + 5 && mouseX < overlayX + overlayW - 5
                    && mouseY >= listY && mouseY < listY + 10;

            String marker = alreadyHas && hovered ? " *" : "";
            String shownName = truncateToWidth(displayName, overlayW - 16 - font.width(marker));
            drawText(guiGraphics, shownName + marker, overlayX + 8, listY,
                    alreadyHas ? renderer.getHintColor() : (hovered ? renderer.getValueColor() : renderer.getTextColor()));
            if (hovered && !shownName.equals(displayName)) hoveredText = displayName;
            listY += 10;
        }

        if (allAttributeNames.isEmpty()) {
            drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.no_attributes_registered").getString(),
                    overlayX + 8, listY, overlayW - 16, renderer.getHintColor());
        }
    }

    private void renderAddItemOverlay(GuiGraphics guiGraphics) {
        int overlayW = 240;
        int overlayH = 150;
        int overlayX = panelX + panelWidth / 2 - overlayW / 2;
        int overlayY = panelY + panelHeight / 2 - overlayH / 2;

        renderer.drawOverlayBackground(guiGraphics, overlayX, overlayY, overlayW, overlayH);
        renderer.drawOverlayBorder(guiGraphics, overlayX, overlayY, overlayW, overlayH);

        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.add_item_prompt").getString(),
                overlayX + 8, overlayY + 8, overlayW - 16, renderer.getAccentColor());
        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.add_item_hint").getString(),
                overlayX + 8, overlayY + overlayH - 10, overlayW - 16, renderer.getHintColor());

        if (addingItemEditBox != null) {
            addingItemEditBox.render(guiGraphics, 0, 0, 0);
        }

        // 物品注册名实时匹配建议列表（参考原版命令补全交互：Tab/↑↓/点击）
        int listX = overlayX + 8;
        int listY = overlayY + 44;
        for (int i = 0; i < addingSuggestions.size(); i++) {
            boolean selected = i == addingSuggestionIndex;
            guiGraphics.fill(listX - 2, listY + i * 9 - 1, listX + overlayW - 18, listY + i * 9 + 8,
                    selected ? 0xFF2A4A8A : 0x80121A2E);
            drawFittedText(guiGraphics, addingSuggestions.get(i), listX, listY + i * 9, overlayW - 16,
                    selected ? renderer.getValueColor() : renderer.getTextColor());
        }
    }

    /** 护盾类型选择器 overlay：多选；兼容类型可共存，独占（不兼容）类型独占选中；已选行右侧按钮切换兼容/独占 */
    private void renderShieldTypeOverlay(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int overlayW = 250;
        int overlayH = 160;
        int overlayX = panelX + panelWidth / 2 - overlayW / 2;
        int overlayY = panelY + panelHeight / 2 - overlayH / 2;

        renderer.drawOverlayBackground(guiGraphics, overlayX, overlayY, overlayW, overlayH);
        renderer.drawOverlayBorder(guiGraphics, overlayX, overlayY, overlayW, overlayH);

        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.select_shield_types").getString(),
                overlayX + 5, overlayY + 5, overlayW - 10, renderer.getAccentColor());

        Map<String, Boolean> allTypes = DefsManager.clientShieldTypes(getClientRegistryAccess());
        int listY = overlayY + 18;
        int listBottom = overlayY + overlayH - 26; // 底部给"编辑数值"按钮留空间
        for (Map.Entry<String, Boolean> e : allTypes.entrySet()) {
            if (listY + 10 > listBottom) break;
            String typeName = e.getKey();
            boolean selected = shieldTypeSelection.contains(typeName);
            boolean hovered = mouseX >= overlayX + 5 && mouseX < overlayX + overlayW - 5
                    && mouseY >= listY && mouseY < listY + 10;

            String displayName = getShieldTypeDisplayName(typeName);
            String text = (selected ? "[√] " : "[ ] ") + displayName;

            drawFittedText(guiGraphics, text, overlayX + 8, listY, overlayW - 16,
                    hovered ? renderer.getValueColor() : (selected ? renderer.getValueColor() : renderer.getTextColor()));

            listY += 11;
        }
        if (allTypes.isEmpty()) {
            drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.no_shield_types").getString(),
                    overlayX + 8, listY, overlayW - 16, renderer.getHintColor());
        }

        // 底部"编辑数值"按钮：进入所选护盾类型的物品级数值编辑器（未选中任何类型时置灰）
        String saveText = truncateToWidth(Component.translatable("screen.gytrinket.shield_types_save").getString(), (overlayW - 22) / 2);
        int saveX = overlayX + overlayW - 8 - font.width(saveText);
        String editText = truncateToWidth(Component.translatable("screen.gytrinket.shield_types_edit_values").getString(),
                saveX - overlayX - 14);
        int editX = overlayX + 8;
        int editY = overlayY + overlayH - 24;
        boolean canEdit = !shieldTypeSelection.isEmpty();
        hoveredShieldValuesBtn = canEdit && mouseX >= editX - 2 && mouseX < editX + font.width(editText) + 2
                && mouseY >= editY - 2 && mouseY < editY + 11;
        guiGraphics.drawString(font, editText, editX, editY,
                canEdit ? (hoveredShieldValuesBtn ? renderer.getAccentColor() : renderer.getValueColor())
                        : renderer.getHintColor());

        // 底部"保存"按钮：应用类型/兼容选择（与数值编辑器的保存操作统一；Enter 等效）

        hoveredShieldTypeSaveBtn = mouseX >= saveX - 2 && mouseX < saveX + font.width(saveText) + 2
                && mouseY >= editY - 2 && mouseY < editY + 11;
        guiGraphics.drawString(font, saveText, saveX, editY,
                hoveredShieldTypeSaveBtn ? renderer.getAccentColor() : renderer.getValueColor());

        guiGraphics.drawString(font, truncateToWidth(
                Component.translatable("screen.gytrinket.shield_types_hint").getString(), overlayW - 16),
                overlayX + 8, overlayY + overlayH - 12, renderer.getHintColor());
    }

    private int mechanicValuesOverlayWidth() {
        return valueOverlayWidth(DefsManager.clientSpecialMechanicSets(getClientRegistryAccess(), mechanicValuesItemId), false);
    }

    private int valueOverlayWidth(List<String> keys, boolean shield) {
        int tabsWidth = 10;
        for (String key : keys) {
            tabsWidth += font.width(valueTabLabel(key, shield)) + 4;
        }
        return Math.min(Math.max(MECHANIC_VALUES_OVERLAY_W, tabsWidth), this.width - 12);
    }

    private String mechanicConfigLabel(String itemId, String set) {
        String original = DefsManager.clientMechanicDisplayName(getClientRegistryAccess(), set);
        return MechanicNames.label(original, MechanicNames.clientAlias(itemId, set));
    }

    private String valueTabLabel(String key, boolean shield) {
        String name = shield ? getShieldTypeDisplayName(key) : mechanicConfigLabel(mechanicValuesItemId, key);
        return "[" + name + "]";
    }

    private List<ValueTab> valueTabs(List<String> keys, boolean shield, int overlayX, int overlayWidth) {
        List<ValueTab> tabs = new ArrayList<>();
        int x = overlayX + 5;
        int gap = Math.min(4, (overlayWidth - 10) / Math.max(1, 2 * keys.size()));
        int remaining = overlayWidth - 10 - Math.max(0, keys.size() - 1) * gap;
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            String label = valueTabLabel(key, shield);
            int width = Math.min(font.width(label), remaining / (keys.size() - i));
            tabs.add(new ValueTab(key, label, x, width));
            x += width + gap;
            remaining -= width;
        }
        return tabs;
    }

    private void renderValueTabs(GuiGraphics graphics, List<ValueTab> tabs, String selected, int y, int mouseX, int mouseY) {
        for (ValueTab tab : tabs) {
            boolean hovered = tab.contains(y, mouseX, mouseY);
            String shown = truncateToWidth(tab.label(), tab.width());
            drawText(graphics, shown, tab.x(), y, tab.key().equals(selected) ? renderer.getValueColor()
                    : (hovered ? renderer.getAccentColor() : renderer.getHintColor()));
            if (hovered && !shown.equals(tab.label())) hoveredText = tab.label();
        }
    }

    private record ValueTab(String key, String label, int x, int width) {
        boolean contains(int y, double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + 11;
        }
    }

    private String efficiencyAddLabel(int width, String saveText) {
        return truncateToWidth("[+] " + translated("screen.gytrinket.select_attribute"), width - 28 - font.width(saveText));
    }

    private void renderMechanicValuesOverlay(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int overlayW = mechanicValuesOverlayWidth();
        int overlayH = MECHANIC_VALUES_OVERLAY_H;
        int overlayX = panelX + panelWidth / 2 - overlayW / 2;
        int overlayY = panelY + panelHeight / 2 - overlayH / 2;

        renderer.drawOverlayBackground(guiGraphics, overlayX, overlayY, overlayW, overlayH);
        renderer.drawOverlayBorder(guiGraphics, overlayX, overlayY, overlayW, overlayH);

        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.mechanic_values_title").getString(),
                overlayX + 5, overlayY + 5, overlayW - 10, renderer.getAccentColor());

        // 机制集合 tab 行：物品声明的多个机制，点击切换编辑目标（各机制的数值互相独立）
        List<String> sets = DefsManager.clientSpecialMechanicSets(getClientRegistryAccess(), mechanicValuesItemId);
        renderValueTabs(guiGraphics, valueTabs(sets, false, overlayX, overlayW),
                mechanicValuesSet, overlayY + MECHANIC_VALUES_TAB_Y, mouseX, mouseY);

        drawFittedText(guiGraphics, translated("gui.gytrinket.mechanic_alias"), overlayX + 8,
                overlayY + MECHANIC_VALUES_PARAMS_TOP + 4, overlayW / 3, renderer.getTextColor());
        String hint = translated("gui.gytrinket.mechanic_alias_hint");
        int nameWidth = mechanicAliasBox.getWidth() - 10;
        String alias = mechanicAliasBox.getValue();
        mechanicAliasBox.setSuggestion(alias.isEmpty() ? truncateToWidth(hint, nameWidth) : null);
        mechanicAliasBox.render(guiGraphics, mouseX, mouseY, 0);
        if (!mechanicAliasBox.isFocused() && mechanicAliasBox.isMouseOver(mouseX, mouseY)) {
            String full = alias.isEmpty() ? hint : alias;
            if (font.width(full) > nameWidth) hoveredText = full;
        }

        // 参数行：覆盖值高亮；未覆盖显示物品定义默认值（带"默认"标记）；行数过多时滚动显示，底部为保存/提示预留区
        List<ParamDef> defs = mechanicParams;
        int listTop = overlayY + MECHANIC_PARAM_LIST_TOP;
        int listBottom = listTop + MECHANIC_PARAM_HEIGHT;
        int visibleRows = MECHANIC_PARAM_ROWS;
        int maxScrollRow = Math.max(0, defs.size() - visibleRows);
        if (mechanicValuesScrollRow > maxScrollRow) {
            mechanicValuesScrollRow = maxScrollRow;
        }
        int listHeight = listBottom - listTop;
        int totalPx = defs.size() * MECHANIC_VALUES_ROW_H;
        int visiblePx = visibleRows * MECHANIC_VALUES_ROW_H;
        mechanicValuesScrollBar.setScrollOffset(mechanicValuesScrollRow * MECHANIC_VALUES_ROW_H);
        mechanicValuesScrollBar.updateMaxScroll(totalPx, visiblePx);
        // 滑块占位宽度（显示滑块时行文本/悬停区右侧让位）
        int scrollReserve = mechanicValuesScrollBar.needsScrollbar() ? 10 : 0;

        int rowY = listTop;
        if (defs.isEmpty()) {
            // 该机制未注册数值参数：明确提示，避免误以为点击无效
            drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.mechanic_values_no_params").getString(),
                    overlayX + 8, rowY + 4, overlayW - 16, renderer.getHintColor());
        }
        for (int idx = mechanicValuesScrollRow; idx < defs.size(); idx++) {
            if (rowY + MECHANIC_VALUES_ROW_H > listBottom) break;
            ParamDef def = defs.get(idx);
            String name = mechanicValueDisplayName(def);
            String valueText;
            int valueColor;
            if (idx == mechanicValueEditIndex) {
                valueText = mechanicValueEditBuffer + "_";
                valueColor = renderer.getAccentColor();
            } else if (usesItemDefaults()) {
                boolean overridden = mechanicValuesOverridden.contains(def.key());
                valueText = isEfficiencyEditor() ? efficiencyValueText(def)
                        : mechanicValuesDraft.getOrDefault(def.key(), formatValue(def.defaultValue()));
                if (!overridden) valueText += translated("screen.gytrinket.mechanic_value_default_tag");
                valueColor = overridden || isEfficiencyTrigger(def.key()) ? renderer.getValueColor() : renderer.getHintColor();
            } else if (mechanicValuesOverridden.contains(def.key())) {
                valueText = mechanicValuesDraft.getOrDefault(def.key(), "");
                valueColor = renderer.getValueColor();
            } else {
                valueText = formatValue(DefsManager.clientMechanicValueDefault(getClientRegistryAccess(),
                        mechanicValuesItemId, mechanicValuesSet, def.key(), def.defaultValue()))
                        + Component.translatable("screen.gytrinket.mechanic_value_default_tag").getString();
                valueColor = renderer.getHintColor();
            }

            // 行尾按钮让位宽度（覆盖行计算；实例化机制无叠/单切换，仅 [重置]）
            int buttonZone = 0;
            if (mechanicValuesOverridden.contains(def.key())) {
                buttonZone = font.width(Component.translatable("screen.gytrinket.mechanic_value_reset_btn").getString());
                if (canStackMechanicValue(def.key())) {
                    buttonZone += font.width(stackableLabel(def.key())) + 6;
                }
            }

            boolean rowHovered = mouseX >= overlayX + 5 && mouseX < overlayX + overlayW - 5 - scrollReserve
                    && mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H;
            if (rowHovered) {
                hoveredMechanicValueRow = idx;
                guiGraphics.fill(overlayX + 4, rowY - 1, overlayX + overlayW - 4 - scrollReserve,
                        rowY + MECHANIC_VALUES_ROW_H - 1, 0xFF2A4A8A);
            }
            drawParameterText(guiGraphics, name, valueText, overlayX + 8, rowY + 2,
                    overlayW - 22 - scrollReserve - buttonZone, valueColor, rowHovered, idx == mechanicValueEditIndex);

            if (rowHovered && isEfficiencyTrigger(def.key())) {
                hoveredText = translated(efficiencyAttacking()
                        ? "tooltip.gytrinket.efficiency_when_attacking" : "tooltip.gytrinket.efficiency_when_idle");
            }

            // 行尾 [叠/单] 切换 + [重置]：仅已覆盖参数显示（叠 = 多物品求和，单 = 各物品独立比对取最大）
            // 实例化机制（反射护盾/无人机模块）参数按物品独立解析，叠/单无意义，仅显示 [重置]
            if (mechanicValuesOverridden.contains(def.key())) {
                String resetText = Component.translatable("screen.gytrinket.mechanic_value_reset_btn").getString();
                int resetW = font.width(resetText);
                int resetX = overlayX + overlayW - 8 - resetW;
                if (canStackMechanicValue(def.key())) {
                    boolean stackable = mechanicValuesStackable.getOrDefault(def.key(), Boolean.TRUE);
                    String stackText = stackableLabel(def.key());
                    int stackX = resetX - font.width(stackText) - 6;
                    boolean stackHovered = mouseX >= stackX - 1 && mouseX < stackX + font.width(stackText) + 1
                            && mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H;
                    guiGraphics.drawString(font, stackText, stackX, rowY + 2,
                            stackHovered ? renderer.getAccentColor() : (stackable ? renderer.getValueColor() : renderer.getHintColor()));
                }
                boolean resetHovered = mouseX >= resetX - 1 && mouseX < resetX + resetW + 1
                        && mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H;
                guiGraphics.drawString(font, resetText, resetX, rowY + 2,
                        resetHovered ? renderer.getDeleteColor() : renderer.getHintColor());
            }
            rowY += MECHANIC_VALUES_ROW_H;
        }

        // 右侧滑块（参数行超出可视区时显示，支持拖动与滚轮）
        if (mechanicValuesScrollBar.needsScrollbar()) {
            mechanicValuesScrollBar.render(guiGraphics, renderer,
                    overlayX + overlayW - 6, listTop, listHeight, visiblePx, totalPx);
        }

        // 底部保存按钮 + 提示
        String saveText = Component.translatable("screen.gytrinket.mechanic_values_save").getString();
        int saveX = overlayX + 8;
        int saveY = overlayY + overlayH - MECHANIC_VALUES_SAVE_FROM_BOTTOM;
        boolean saveHovered = mouseX >= saveX - 2 && mouseX < saveX + font.width(saveText) + 2
                && mouseY >= saveY - 2 && mouseY < saveY + 11;
        guiGraphics.drawString(font, saveText, saveX, saveY,
                saveHovered ? renderer.getAccentColor() : renderer.getValueColor());

        if (isEfficiencyEditor()) {
            String add = efficiencyAddLabel(overlayW, saveText);
            int addX = overlayX + overlayW - 8 - font.width(add);
            boolean hover = mouseX >= addX - 2 && mouseX < addX + font.width(add) + 2
                    && mouseY >= saveY - 2 && mouseY < saveY + 11;
            drawText(guiGraphics, add, addX, saveY, hover ? renderer.getAccentColor() : renderer.getValueColor());
        }

        // 提示按机制类型区分：实例化机制无叠/单切换
        String hintKey = MechanicValueDefs.isInstanceSet(mechanicValuesSet)
                ? "screen.gytrinket.mechanic_values_hint_instance" : "screen.gytrinket.mechanic_values_hint";
        guiGraphics.drawString(font, truncateToWidth(
                Component.translatable(hintKey).getString(), overlayW - 16),
                overlayX + 8, overlayY + overlayH - 12, renderer.getHintColor());
    }

    /** 护盾数值编辑器列表总行数 = 参数行（空类型为提示占位行）+ 穿盾行（列表末行） */
    private int shieldValuesTotalRows() {
        List<ShieldValueDefs.ParamDef> defs = ShieldValueDefs.getParams(shieldValuesType);
        return defs.size() + (defs.isEmpty() ? 1 : 0) + 1;
    }

    /**
     * 参数显示默认值：物品定义（item_definitions 数据包 shieldValues）优先，
     * 其次护盾类型定义（shield_types 同步 registry），最后回退 ParamDef 硬编码。
     * 仅忽略 UI 覆写，用于"未覆盖"行的实际生效数值展示。
     */
    private double shieldValueDefaultValue(ShieldValueDefs.ParamDef def) {
        return DefsManager.clientShieldValueDefault(getClientRegistryAccess(), shieldValuesItemId,
                shieldValuesType, def.key(), def.defaultValue());
    }

    /** 护盾类型数值编辑器 overlay：护盾类型 tab 切换 + 参数行点击编辑 + 重置/保存（布局与机制数值编辑器一致） */
    private String stackableLabel(String key) {
        boolean stackable = mechanicValuesStackable.getOrDefault(key, Boolean.TRUE);
        return Component.translatable(stackable ? "screen.gytrinket.mechanic_value_stackable"
                : "screen.gytrinket.mechanic_value_non_stackable").getString();
    }

    private void drawParameterText(GuiGraphics graphics, String name, String value, int x, int y,
                                   int width, int valueColor, boolean hovered, boolean editing) {
        String shownValue = editing ? font.plainSubstrByWidth(value, Math.max(0, width / 2), true)
                : truncateToWidth(value, width / 2);
        String shownName = truncateToWidth(name + "=", width - 2 - font.width(shownValue));
        drawText(graphics, shownName, x, y, renderer.getTextColor());
        drawText(graphics, shownValue, x + font.width(shownName) + 2, y, valueColor);
        if (hovered && !editing && (!shownName.equals(name + "=") || !shownValue.equals(value))) {
            hoveredText = name + "=" + value;
        }
    }

    private void renderShieldValuesOverlay(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        List<String> types = shieldValuesTabTypes();
        int overlayW = valueOverlayWidth(types, true);
        int overlayH = MECHANIC_VALUES_OVERLAY_H;
        int overlayX = panelX + panelWidth / 2 - overlayW / 2;
        int overlayY = panelY + panelHeight / 2 - overlayH / 2;

        renderer.drawOverlayBackground(guiGraphics, overlayX, overlayY, overlayW, overlayH);
        renderer.drawOverlayBorder(guiGraphics, overlayX, overlayY, overlayW, overlayH);

        drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.shield_values_title").getString(),
                overlayX + 5, overlayY + 5, overlayW - 10, renderer.getAccentColor());

        // 护盾类型 tab 行：物品声明的多个护盾类型，点击切换编辑目标（各类型的数值互相独立）
        renderValueTabs(guiGraphics, valueTabs(types, true, overlayX, overlayW),
                shieldValuesType, overlayY + MECHANIC_VALUES_TAB_Y, mouseX, mouseY);

        // 参数行：覆盖值高亮；未覆盖显示物品定义默认值（带"默认"标记）；行数过多时滚动显示，底部为保存/提示预留区
        List<ShieldValueDefs.ParamDef> defs = ShieldValueDefs.getParams(shieldValuesType);
        int listTop = overlayY + MECHANIC_VALUES_PARAMS_TOP;
        int listBottom = overlayY + overlayH - MECHANIC_VALUES_LIST_BOTTOM_MARGIN;
        int visibleRows = Math.max(1, (listBottom - listTop) / MECHANIC_VALUES_ROW_H);
        int totalRows = shieldValuesTotalRows();
        int maxScrollRow = Math.max(0, totalRows - visibleRows);
        if (shieldValuesScrollRow > maxScrollRow) {
            shieldValuesScrollRow = maxScrollRow;
        }
        int listHeight = listBottom - listTop;
        int totalPx = totalRows * MECHANIC_VALUES_ROW_H;
        int visiblePx = visibleRows * MECHANIC_VALUES_ROW_H;
        shieldValuesScrollBar.setScrollOffset(shieldValuesScrollRow * MECHANIC_VALUES_ROW_H);
        shieldValuesScrollBar.updateMaxScroll(totalPx, visiblePx);
        // 滑块占位宽度（显示滑块时行文本/悬停区右侧让位）
        int scrollReserve = shieldValuesScrollBar.needsScrollbar() ? 10 : 0;

        int rowY = listTop;
        if (defs.isEmpty()) {
            // 该类型未注册数值参数：明确提示，避免误以为点击无效（占一行，让穿盾行落到下一行，不与提示叠字）
            if (shieldValuesScrollRow == 0) {
                drawFittedText(guiGraphics, Component.translatable("screen.gytrinket.shield_values_no_params").getString(),
                        overlayX + 8, rowY + 4, overlayW - 16, renderer.getHintColor());
            }
            rowY += MECHANIC_VALUES_ROW_H;
        }
        for (int idx = shieldValuesScrollRow; idx < defs.size(); idx++) {
            if (rowY + MECHANIC_VALUES_ROW_H > listBottom) break;
            ShieldValueDefs.ParamDef def = defs.get(idx);
            String name = shieldValueDisplayName(def);
            String valueText;
            int valueColor;
            if (idx == shieldValueEditIndex) {
                valueText = shieldValueEditBuffer + "_";
                valueColor = renderer.getAccentColor();
            } else if (shieldValuesOverridden.contains(def.key())) {
                valueText = shieldValuesDraft.getOrDefault(def.key(), "");
                valueColor = renderer.getValueColor();
            } else {
                valueText = formatValue(shieldValueDefaultValue(def))
                        + Component.translatable("screen.gytrinket.shield_value_default_tag").getString();
                valueColor = renderer.getHintColor();
            }

            // 行尾按钮让位宽度（覆盖行才有 [重置]）
            int buttonZone = shieldValuesOverridden.contains(def.key())
                    ? font.width(Component.translatable("screen.gytrinket.shield_value_reset_btn").getString()) : 0;

            boolean rowHovered = mouseX >= overlayX + 5 && mouseX < overlayX + overlayW - 5 - scrollReserve
                    && mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H;
            if (rowHovered) {
                hoveredShieldValueRow = idx;
                guiGraphics.fill(overlayX + 4, rowY - 1, overlayX + overlayW - 4 - scrollReserve,
                        rowY + MECHANIC_VALUES_ROW_H - 1, 0xFF2A4A8A);
            }
            drawParameterText(guiGraphics, name, valueText, overlayX + 8, rowY + 2,
                    overlayW - 22 - scrollReserve - buttonZone, valueColor, rowHovered, idx == shieldValueEditIndex);

            // 行尾 [重置]：仅已覆盖参数显示
            if (shieldValuesOverridden.contains(def.key())) {
                String resetText = Component.translatable("screen.gytrinket.shield_value_reset_btn").getString();
                int resetW = font.width(resetText);
                int resetX = overlayX + overlayW - 8 - resetW;
                boolean resetHovered = mouseX >= resetX - 1 && mouseX < resetX + resetW + 1
                        && mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H;
                guiGraphics.drawString(font, resetText, resetX, rowY + 2,
                        resetHovered ? renderer.getDeleteColor() : renderer.getHintColor());
            }
            rowY += MECHANIC_VALUES_ROW_H;
        }

        // 穿盾开关行：护盾耗尽时溢出伤害是否作用于玩家（多类型实际生效时任一不穿盾则全部不穿盾）；列表末行，滚动到底可见
        if (rowY + MECHANIC_VALUES_ROW_H <= listBottom) {
            String pierceLabel = Component.translatable("screen.gytrinket.shield_pierce_toggle").getString()
                    + "=" + Component.translatable(shieldValuesPierce
                            ? "screen.gytrinket.shield_pierce_on" : "screen.gytrinket.shield_pierce_off").getString();
            boolean pierceHovered = mouseX >= overlayX + 5 && mouseX < overlayX + overlayW - 5 - scrollReserve
                    && mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H;
            if (pierceHovered) {
                guiGraphics.fill(overlayX + 4, rowY - 1, overlayX + overlayW - 4 - scrollReserve,
                        rowY + MECHANIC_VALUES_ROW_H - 1, 0xFF2A4A8A);
            }
            drawFittedText(guiGraphics, pierceLabel, overlayX + 8, rowY + 2, overlayW - 16 - scrollReserve,
                    shieldValuesPierce ? renderer.getValueColor() : renderer.getHintColor());
        }

        // 右侧滑块（列表超出可视区时显示，支持拖动与滚轮）
        if (shieldValuesScrollBar.needsScrollbar()) {
            shieldValuesScrollBar.render(guiGraphics, renderer,
                    overlayX + overlayW - 6, listTop, listHeight, visiblePx, totalPx);
        }

        // 底部保存按钮 + 提示
        String saveText = Component.translatable("screen.gytrinket.shield_values_save").getString();
        int saveX = overlayX + 8;
        int saveY = overlayY + overlayH - MECHANIC_VALUES_SAVE_FROM_BOTTOM;
        boolean saveHovered = mouseX >= saveX - 2 && mouseX < saveX + font.width(saveText) + 2
                && mouseY >= saveY - 2 && mouseY < saveY + 11;
        guiGraphics.drawString(font, saveText, saveX, saveY,
                saveHovered ? renderer.getAccentColor() : renderer.getValueColor());

        guiGraphics.drawString(font, truncateToWidth(
                Component.translatable("screen.gytrinket.shield_values_hint").getString(), overlayW - 16),
                overlayX + 8, overlayY + overlayH - 12, renderer.getHintColor());
    }

    private String getShieldTypeDisplayName(String typeName) {
        String key = "tooltip.gytrinket.shield_type." + typeName;
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? typeName : translated;
    }

    /** 切换护盾类型选择（护盾全部按实例生效，无独占/兼容语义） */
    private void toggleShieldType(String typeName) {
        if (shieldTypeSelection.contains(typeName)) {
            shieldTypeSelection.remove(typeName);
            return;
        }
        shieldTypeSelection.add(typeName);
    }

    /** 特殊机制选择器 overlay：单击选择即发送（添加/移除指定机制），支持鼠标滚轮 */
    private void renderMechanicOverlay(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int overlayX = panelX + panelWidth / 2 - MECHANIC_OVERLAY_W / 2;
        int overlayY = panelY + panelHeight / 2 - MECHANIC_OVERLAY_H / 2;

        renderer.drawOverlayBackground(guiGraphics, overlayX, overlayY, MECHANIC_OVERLAY_W, MECHANIC_OVERLAY_H);
        renderer.drawOverlayBorder(guiGraphics, overlayX, overlayY, MECHANIC_OVERLAY_W, MECHANIC_OVERLAY_H);

        String titleKey = selectingMechanicAdd
                ? "screen.gytrinket.select_mechanic_add" : "screen.gytrinket.select_mechanic_remove";
        drawFittedText(guiGraphics, Component.translatable(titleKey).getString(),
                overlayX + 5, overlayY + 5, MECHANIC_OVERLAY_W - 10, renderer.getAccentColor());

        int listY = overlayY + MECHANIC_LIST_TOP;
        int listBottom = overlayY + MECHANIC_OVERLAY_H - MECHANIC_LIST_BOTTOM_MARGIN;

        // 右侧滑块（像素单位，与 mechanicScrollOffset 同步；可拖动滚动列表）
        int visibleRows = mechanicVisibleRows();
        int listHeight = listBottom - listY;
        int totalPx = mechanicPickNames.size() * MECHANIC_ROW_HEIGHT;
        int visiblePx = visibleRows * MECHANIC_ROW_HEIGHT;
        mechanicScrollBar.setScrollOffset(mechanicScrollOffset * MECHANIC_ROW_HEIGHT);
        mechanicScrollBar.updateMaxScroll(totalPx, visiblePx);
        mechanicScrollBar.render(guiGraphics, renderer,
                overlayX + MECHANIC_OVERLAY_W - 6, listY, listHeight, visiblePx, totalPx);

        for (int i = mechanicScrollOffset; i < mechanicPickNames.size(); i++) {
            if (listY + MECHANIC_ROW_HEIGHT > listBottom) break;
            boolean hovered = mouseX >= overlayX + 5 && mouseX < overlayX + MECHANIC_OVERLAY_W - 8
                    && mouseY >= listY && mouseY < listY + 10;
            String name = mechanicPickNames.get(i);
            String shown = truncateToWidth(name, MECHANIC_OVERLAY_W - 18);
            drawText(guiGraphics, shown, overlayX + 8, listY, hovered ? renderer.getValueColor() : renderer.getTextColor());
            if (hovered && !shown.equals(name)) hoveredText = name;
            listY += MECHANIC_ROW_HEIGHT;
        }

        if (mechanicPickNames.isEmpty()) {
            String emptyKey = selectingMechanicAdd
                    ? "screen.gytrinket.no_mechanic_to_add" : "screen.gytrinket.no_mechanic_to_remove";
            drawFittedText(guiGraphics, Component.translatable(emptyKey).getString(),
                    overlayX + 8, overlayY + MECHANIC_LIST_TOP, MECHANIC_OVERLAY_W - 16, renderer.getHintColor());
        }

        guiGraphics.drawString(font, truncateToWidth(
                Component.translatable("screen.gytrinket.mechanic_pick_hint").getString(), MECHANIC_OVERLAY_W - 16),
                overlayX + 8, overlayY + MECHANIC_OVERLAY_H - 12, renderer.getHintColor());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        if (!isEditingMechanicValues && scrollBar.needsScrollbar()) {
            int contentY = panelY + 20;
            int contentBottom = panelY + panelHeight - 6;
            int scrollBarX = panelX + panelWidth - 6;
            int scrollBarHeight = contentBottom - contentY;
            int totalHeight = calcTotalHeight();
            int visibleHeight = contentBottom - contentY;
            if (scrollBar.mouseClicked(mouseX, mouseY, scrollBarX, contentY, scrollBarHeight, visibleHeight, totalHeight)) {
                return true;
            }
        }

        if (isAddingItem) {
            int overlayW = 240;
            int overlayH = 150;
            int overlayX = panelX + panelWidth / 2 - overlayW / 2;
            int overlayY = panelY + panelHeight / 2 - overlayH / 2;
            // 点击建议项：填入该物品注册名
            int listX = overlayX + 8;
            int listY = overlayY + 44;
            for (int i = 0; i < addingSuggestions.size(); i++) {
                if (mouseX >= listX - 2 && mouseX < listX + overlayW - 16
                        && mouseY >= listY + i * 9 - 1 && mouseY < listY + i * 9 + 8) {
                    addingItemId = addingSuggestions.get(i);
                    if (addingItemEditBox != null) {
                        addingItemEditBox.setValue(addingItemId);
                    }
                    updateAddingSuggestions();
                    return true;
                }
            }
            // 仅点击输入框本身时才转发给 EditBox（光标定位）；
            // 框外点击不转发，避免原版 EditBox 检测到「点击不在自身范围」而静默失焦，
            // 导致后续键盘输入（含 Ctrl+V 粘贴）全部失效
            if (addingItemEditBox != null) {
                boolean inBox = mouseX >= addingItemEditBox.getX()
                        && mouseX < addingItemEditBox.getX() + addingItemEditBox.getWidth()
                        && mouseY >= addingItemEditBox.getY()
                        && mouseY < addingItemEditBox.getY() + addingItemEditBox.getHeight();
                if (inBox) {
                    addingItemEditBox.setFocused(true);
                    addingItemEditBox.mouseClicked(mouseX, mouseY, button);
                }
            }
            // 点击 overlay 外部：取消
            if (mouseX < overlayX || mouseX >= overlayX + overlayW || mouseY < overlayY || mouseY >= overlayY + overlayH) {
                closeAddItemInput();
            }
            return true;
        }

        if (isSelectingAttr) {
            int overlayW = ATTR_PICKER_W;
            int overlayH = ATTR_PICKER_H;
            int overlayX = panelX + panelWidth / 2 - overlayW / 2;
            int overlayY = panelY + panelHeight / 2 - overlayH / 2;
            Category tab = attributeTabAt(attributeTabs, overlayX + 5, overlayY + 17, overlayW - 10, mouseX, mouseY);
            if (tab != null) {
                scrollAttributesTo(firstAttribute.get(tab));
                return true;
            }
            int listY = overlayY + ATTR_PICKER_TOP;
            int listBottom = overlayY + overlayH - 10;

            if (mouseX >= overlayX + 5 && mouseX < overlayX + overlayW - 5
                    && mouseY >= listY && mouseY < listBottom) {
                int idx = selectAttrScrollOffset;
                int y = listY;
                while (y + 10 <= listBottom && idx < allAttributeNames.size()) {
                    if (mouseY >= y && mouseY < y + 10) {
                        String attrName = allAttributeNames.get(idx);
                        if (!existingAttrs.contains(attrName)) {
                            isSelectingAttr = false;
                            if (isEfficiencyEditor()) {
                                selectEfficiencyAttribute(attrName);
                                return true;
                            }
                            addAttributeLocally(attrName, 0);
                            editingAttrName = attrName;
                            editingValue = "0";
                            isEditing = true;
                            isNewAttribute = true;
                            return true;
                        }
                        break;
                    }
                    y += 10;
                    idx++;
                }
            }
            isSelectingAttr = false;
            return true;
        }

        if (isEditing) {
            finishEditing();
            return true;
        }

        if (isDeletingAttr) {
            if (hoveredAttrIndex >= 0 && hoveredItemIndex >= 0 && hoveredItemIndex == selectedItemIndex) {
                CompoundTag itemTag = itemConfigData.getCompound(selectedItemIndex);
                String itemId = itemTag.getString("itemId");
                ListTag attrs = itemTag.getList("attributes", 10);
                if (hoveredAttrIndex < attrs.size()) {
                    String attrName = attrs.getCompound(hoveredAttrIndex).getString("name");
                    attrs.remove(hoveredAttrIndex);
                    itemTag.put("attributes", attrs);
                    PacketDistributor.sendToServer(
                        new ConfigRemoveAttrPayload(itemId, attrName));
                }
                isDeletingAttr = false;
                return true;
            }
            isDeletingAttr = false;
            return true;
        }

        if (isSelectingShieldTypes) {
            int overlayW = 250;
            int overlayH = 160;
            int overlayX = panelX + panelWidth / 2 - overlayW / 2;
            int overlayY = panelY + panelHeight / 2 - overlayH / 2;
            int listY = overlayY + 18;
            int listBottom = overlayY + overlayH - 26;
            Map<String, Boolean> allTypes = DefsManager.clientShieldTypes(getClientRegistryAccess());
            for (Map.Entry<String, Boolean> e : allTypes.entrySet()) {
                if (listY + 10 > listBottom) break;
                if (mouseX >= overlayX + 5 && mouseX < overlayX + overlayW - 5
                        && mouseY >= listY && mouseY < listY + 10) {
                    toggleShieldType(e.getKey());
                    return true;
                }
                listY += 11;
            }
            // 底部"保存"按钮：应用类型/兼容选择（与数值编辑器的保存操作统一）
            if (hoveredShieldTypeSaveBtn) {
                applyShieldTypeSelection();
                return true;
            }
            // 底部"编辑数值"按钮：先自动保存当前类型/兼容选择（含未按过保存的修改），
            // 再进入所选护盾类型的物品级数值编辑器（tab 用本地选择，避免等待服务端同步）
            if (hoveredShieldValuesBtn && selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()) {
                String itemId = itemConfigData.getCompound(selectedItemIndex).getString("itemId");
                List<String> chosen = new ArrayList<>(shieldTypeSelection);
                applyShieldTypeSelection();
                openShieldValuesEditor(itemId, chosen);
                return true;
            }
            // 点击 overlay 外部：取消
            if (mouseX < overlayX || mouseX >= overlayX + overlayW || mouseY < overlayY || mouseY >= overlayY + overlayH) {
                isSelectingShieldTypes = false;
                shieldTypeSelection.clear();
            }
            return true;
        }

        if (isSelectingMechanic) {
            int overlayX = panelX + panelWidth / 2 - MECHANIC_OVERLAY_W / 2;
            int overlayY = panelY + panelHeight / 2 - MECHANIC_OVERLAY_H / 2;
            int listY = overlayY + MECHANIC_LIST_TOP;
            int listBottom = overlayY + MECHANIC_OVERLAY_H - MECHANIC_LIST_BOTTOM_MARGIN;
            int visibleRows = mechanicVisibleRows();
            int listHeight = listBottom - listY;
            int totalPx = mechanicPickList.size() * MECHANIC_ROW_HEIGHT;
            int visiblePx = visibleRows * MECHANIC_ROW_HEIGHT;
            // 点击滑块：开始拖动
            mechanicScrollBar.setScrollOffset(mechanicScrollOffset * MECHANIC_ROW_HEIGHT);
            mechanicScrollBar.updateMaxScroll(totalPx, visiblePx);
            if (mechanicScrollBar.mouseClicked(mouseX, mouseY,
                    overlayX + MECHANIC_OVERLAY_W - 6, listY, listHeight, visiblePx, totalPx)) {
                return true;
            }
            for (int i = mechanicScrollOffset; i < mechanicPickList.size(); i++) {
                if (listY + MECHANIC_ROW_HEIGHT > listBottom) break;
                if (mouseX >= overlayX + 5 && mouseX < overlayX + MECHANIC_OVERLAY_W - 5
                        && mouseY >= listY && mouseY < listY + 10) {
                    // 单击选择：发送添加/移除该机制
                    if (selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()) {
                        String itemId = itemConfigData.getCompound(selectedItemIndex).getString("itemId");
                        PacketDistributor.sendToServer(new ConfigSpecialMechanicPayload(
                                itemId, mechanicPickList.get(i), !selectingMechanicAdd));
                    }
                    isSelectingMechanic = false;
                    return true;
                }
                listY += MECHANIC_ROW_HEIGHT;
            }
            // 点击 overlay 外部：取消
            if (mouseX < overlayX || mouseX >= overlayX + MECHANIC_OVERLAY_W || mouseY < overlayY || mouseY >= overlayY + MECHANIC_OVERLAY_H) {
                isSelectingMechanic = false;
            }
            return true;
        }

        if (isEditingMechanicValues) {
            int overlayW = mechanicValuesOverlayWidth();
            int overlayH = MECHANIC_VALUES_OVERLAY_H;
            int overlayX = panelX + panelWidth / 2 - overlayW / 2;
            int overlayY = panelY + panelHeight / 2 - overlayH / 2;

            // 点击 overlay 外部：关闭（不保存）
            if (mouseX < overlayX || mouseX >= overlayX + overlayW || mouseY < overlayY || mouseY >= overlayY + overlayH) {
                closeMechanicValuesEditor();
                return true;
            }

            if (mechanicAliasBox.isMouseOver(mouseX, mouseY)) {
                confirmMechanicValueEdit();
                if (!mechanicAliasBox.isFocused()) aliasBeforeFocus = mechanicAliasBox.getValue();
                mechanicAliasBox.setFocused(true);
                mechanicAliasBox.mouseClicked(mouseX, mouseY, button);
                return true;
            }
            mechanicAliasBox.setFocused(false);

            // 右侧滑块：点击开始拖动（行数超出可视区时）
            int listTop = overlayY + MECHANIC_PARAM_LIST_TOP;
            int listBottom = listTop + MECHANIC_PARAM_HEIGHT;
            int listHeight = listBottom - listTop;
            int totalPx = mechanicParams.size() * MECHANIC_VALUES_ROW_H;
            int visibleRows = MECHANIC_PARAM_ROWS;
            int visiblePx = visibleRows * MECHANIC_VALUES_ROW_H;
            mechanicValuesScrollBar.setScrollOffset(mechanicValuesScrollRow * MECHANIC_VALUES_ROW_H);
            mechanicValuesScrollBar.updateMaxScroll(totalPx, visiblePx);
            if (mechanicValuesScrollBar.mouseClicked(mouseX, mouseY,
                    overlayX + overlayW - 6, listTop, listHeight, visiblePx, totalPx)) {
                return true;
            }

            // 机制集合 tab 切换
            List<String> sets = DefsManager.clientSpecialMechanicSets(getClientRegistryAccess(), mechanicValuesItemId);
            for (ValueTab tab : valueTabs(sets, false, overlayX, overlayW)) {
                if (tab.contains(overlayY + MECHANIC_VALUES_TAB_Y, mouseX, mouseY)) {
                    if (!tab.key().equals(mechanicValuesSet)) {
                        rebuildMechanicValuesDraft(tab.key());
                    }
                    return true;
                }
            }

            // 保存按钮
            String saveText = Component.translatable("screen.gytrinket.mechanic_values_save").getString();
            int saveX = overlayX + 8;
            int saveY = overlayY + overlayH - MECHANIC_VALUES_SAVE_FROM_BOTTOM;
            if (mouseX >= saveX - 2 && mouseX < saveX + font.width(saveText) + 2
                    && mouseY >= saveY - 2 && mouseY < saveY + 11) {
                saveMechanicValues();
                return true;
            }

            if (isEfficiencyEditor() && mouseY >= saveY - 2 && mouseY < saveY + 11) {
                int right = overlayX + overlayW - 8;
                if (mouseX >= right - font.width(efficiencyAddLabel(overlayW, saveText)) - 2 && mouseX < right + 2) {
                    confirmMechanicValueEdit();
                    openAttributePicker();
                    return true;
                }
            }

            // 参数行：先判行尾 [叠/单]，再判 [重置]，最后判行（进入编辑）；仅可视区内的行可点击
            List<ParamDef> defs = mechanicParams;
            int rowY = listTop;
            for (int idx = mechanicValuesScrollRow; idx < defs.size(); idx++) {
                ParamDef def = defs.get(idx);
                if (rowY + MECHANIC_VALUES_ROW_H > listBottom) break;
                if (mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H) {
                    if (mechanicValuesOverridden.contains(def.key())) {
                        String resetText = Component.translatable("screen.gytrinket.mechanic_value_reset_btn").getString();
                        int resetX = overlayX + overlayW - 8 - font.width(resetText);
                        if (canStackMechanicValue(def.key())) {
                            String stackText = stackableLabel(def.key());
                            int stackX = resetX - font.width(stackText) - 6;
                            if (mouseX >= stackX - 1 && mouseX < stackX + font.width(stackText) + 1) {
                                toggleMechanicValueStackable(def.key());
                                return true;
                            }
                        }
                        if (mouseX >= resetX - 1) {
                            resetMechanicValue(def.key());
                            return true;
                        }
                    }
                    if (isEfficiencyTrigger(def.key())) {
                        confirmMechanicValueEdit();
                        setDraftParam(def.key(), new ParamValue(efficiencyAttacking() ? 0 : 1, false));
                        mechanicValuesOverridden.add(def.key());
                        return true;
                    }
                    if (mechanicValueEditIndex != idx) {
                        confirmMechanicValueEdit();
                        mechanicValueEditIndex = idx;
                        mechanicValueEditBuffer = mechanicValuesDraft.getOrDefault(def.key(), "");
                    }
                    return true;
                }
                rowY += MECHANIC_VALUES_ROW_H;
            }
            return true;
        }

        if (isEditingShieldValues) {
            List<String> types = shieldValuesTabTypes();
            int overlayW = valueOverlayWidth(types, true);
            int overlayH = MECHANIC_VALUES_OVERLAY_H;
            int overlayX = panelX + panelWidth / 2 - overlayW / 2;
            int overlayY = panelY + panelHeight / 2 - overlayH / 2;

            // 点击 overlay 外部：关闭（不保存）
            if (mouseX < overlayX || mouseX >= overlayX + overlayW || mouseY < overlayY || mouseY >= overlayY + overlayH) {
                closeShieldValuesEditor();
                return true;
            }

            // 右侧滑块：点击开始拖动（行数超出可视区时）
            int listTop = overlayY + MECHANIC_VALUES_PARAMS_TOP;
            int listBottom = overlayY + overlayH - MECHANIC_VALUES_LIST_BOTTOM_MARGIN;
            int listHeight = listBottom - listTop;
            int totalPx = shieldValuesTotalRows() * MECHANIC_VALUES_ROW_H;
            int visibleRows = Math.max(1, listHeight / MECHANIC_VALUES_ROW_H);
            int visiblePx = visibleRows * MECHANIC_VALUES_ROW_H;
            shieldValuesScrollBar.setScrollOffset(shieldValuesScrollRow * MECHANIC_VALUES_ROW_H);
            shieldValuesScrollBar.updateMaxScroll(totalPx, visiblePx);
            if (shieldValuesScrollBar.mouseClicked(mouseX, mouseY,
                    overlayX + overlayW - 6, listTop, listHeight, visiblePx, totalPx)) {
                return true;
            }

            // 护盾类型 tab 切换
            for (ValueTab tab : valueTabs(types, true, overlayX, overlayW)) {
                if (tab.contains(overlayY + MECHANIC_VALUES_TAB_Y, mouseX, mouseY)) {
                    if (!tab.key().equals(shieldValuesType)) {
                        rebuildShieldValuesDraft(tab.key());
                    }
                    return true;
                }
            }

            // 保存按钮
            String saveText = Component.translatable("screen.gytrinket.shield_values_save").getString();
            int saveX = overlayX + 8;
            int saveY = overlayY + overlayH - MECHANIC_VALUES_SAVE_FROM_BOTTOM;
            if (mouseX >= saveX - 2 && mouseX < saveX + font.width(saveText) + 2
                    && mouseY >= saveY - 2 && mouseY < saveY + 11) {
                saveShieldValues();
                return true;
            }

            // 参数行：先判行尾 [重置]，再判行（进入编辑）；仅可视区内的行可点击（与渲染滚动一致）
            List<ShieldValueDefs.ParamDef> defs = ShieldValueDefs.getParams(shieldValuesType);
            int rowY = listTop;
            if (defs.isEmpty()) {
                // 与渲染一致：无参数类型提示占一行，穿盾行落到下一行
                rowY += MECHANIC_VALUES_ROW_H;
            }
            for (int idx = shieldValuesScrollRow; idx < defs.size(); idx++) {
                ShieldValueDefs.ParamDef def = defs.get(idx);
                if (rowY + MECHANIC_VALUES_ROW_H > listBottom) break;
                if (mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H) {
                    if (shieldValuesOverridden.contains(def.key())) {
                        String resetText = Component.translatable("screen.gytrinket.shield_value_reset_btn").getString();
                        int resetX = overlayX + overlayW - 8 - font.width(resetText);
                        if (mouseX >= resetX - 1) {
                            resetShieldValue(def.key());
                            return true;
                        }
                    }
                    if (shieldValueEditIndex != idx) {
                        confirmShieldValueEdit();
                        shieldValueEditIndex = idx;
                        shieldValueEditBuffer = shieldValuesDraft.getOrDefault(def.key(), "");
                    }
                    return true;
                }
                rowY += MECHANIC_VALUES_ROW_H;
            }

            // 穿盾开关行：列表末行，滚出可视区不可点击
            if (rowY + MECHANIC_VALUES_ROW_H <= listBottom
                    && mouseY >= rowY && mouseY < rowY + MECHANIC_VALUES_ROW_H) {
                shieldValuesPierce = !shieldValuesPierce;
            }
            return true;
        }

        // 状态行机制文本（点击打开该物品的特殊机制数值编辑器）
        if (hoveredMechanicValuesBtn && selectedItemIndex >= 0) {
            String itemId = itemConfigData.getCompound(selectedItemIndex).getString("itemId");
            openMechanicValuesEditor(itemId);
            return true;
        }

        // 状态行右侧护盾类型按钮（在列表内点击，不会脱离选中）
        if (hoveredShieldTypeBtn && selectedItemIndex >= 0) {
            openShieldTypeSelector();
            return true;
        }

        if (hoveredDelete && hoveredItemIndex >= 0) {
            CompoundTag itemTag = itemConfigData.getCompound(hoveredItemIndex);
            String itemId = itemTag.getString("itemId");
            PacketDistributor.sendToServer(new ConfigDeleteItemPayload(itemId));
            itemConfigData.remove(hoveredItemIndex);
            if (selectedItemIndex == hoveredItemIndex) selectedItemIndex = -1;
            else if (selectedItemIndex > hoveredItemIndex) selectedItemIndex--;
            return true;
        }

        // Shift+[+]：打开特殊机制添加选择器
        if (hoveredAddBtn && hoveredItemIndex >= 0 && hasShiftDown()) {
            selectedItemIndex = hoveredItemIndex;
            openMechanicSelector(true);
            return true;
        }

        if (hoveredAddBtn && hoveredItemIndex >= 0) {
            selectedItemIndex = hoveredItemIndex;
            openAttributePicker();
            return true;
        }

        // Shift+[-]：打开特殊机制移除选择器
        if (hoveredRemoveBtn && hoveredItemIndex >= 0 && hasShiftDown()) {
            selectedItemIndex = hoveredItemIndex;
            openMechanicSelector(false);
            return true;
        }

        if (hoveredRemoveBtn && hoveredItemIndex >= 0) {
            selectedItemIndex = hoveredItemIndex;
            isDeletingAttr = true;
            return true;
        }

        if (hoveredItemIndex >= 0) {
            if (hasShiftDown()) {
                isDraggingItem = true;
                dragFromIndex = hoveredItemIndex;
                return true;
            }
            if (hoveredAttrIndex >= 0) {
                selectedItemIndex = hoveredItemIndex;
                CompoundTag itemTag = itemConfigData.getCompound(hoveredItemIndex);
                ListTag attrs = itemTag.getList("attributes", 10);
                if (hoveredAttrIndex < attrs.size()) {
                    CompoundTag attr = attrs.getCompound(hoveredAttrIndex);
                    editingAttrName = attr.getString("name");
                    editingValue = formatValue(attr.getDouble("value"));
                    isEditing = true;
                    isNewAttribute = false;
                }
            } else {
                selectedItemIndex = (selectedItemIndex == hoveredItemIndex) ? -1 : hoveredItemIndex;
            }
            return true;
        }

        // 仅在点击面板内部空白处时清除选中（点击面板外/底部按钮不清除，避免按钮回调时已无选中）
        if (mouseX >= panelX && mouseX < panelX + panelWidth
                && mouseY >= panelY && mouseY < panelY + panelHeight) {
            selectedItemIndex = -1;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (isDraggingItem) {
            if (dragTargetIndex >= 0 && dragTargetIndex < itemConfigData.size() && dragTargetIndex != dragFromIndex) {
                CompoundTag fromTag = (CompoundTag) itemConfigData.get(dragFromIndex);
                itemConfigData.remove(dragFromIndex);
                int insertIdx = dragTargetIndex;
                if (dragFromIndex < dragTargetIndex) insertIdx--;
                itemConfigData.add(insertIdx, fromTag);

                if (selectedItemIndex == dragFromIndex) selectedItemIndex = insertIdx;
                else if (selectedItemIndex > dragFromIndex && selectedItemIndex <= insertIdx) selectedItemIndex--;
                else if (selectedItemIndex < dragFromIndex && selectedItemIndex >= insertIdx) selectedItemIndex++;

                // 拖拽排序仅作用于本地会话显示（覆写层无顺序语义，服务端广播时恢复权威顺序）
            }
            isDraggingItem = false;
            dragFromIndex = -1;
            dragTargetIndex = -1;
            return true;
        }
        mechanicScrollBar.mouseReleased();
        mechanicValuesScrollBar.mouseReleased();
        shieldValuesScrollBar.mouseReleased();
        scrollBar.mouseReleased();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (mechanicValuesScrollBar.isDraggingScrollbar() && isEditingMechanicValues) {
            int overlayY = panelY + panelHeight / 2 - MECHANIC_VALUES_OVERLAY_H / 2;
            int listY = overlayY + MECHANIC_PARAM_LIST_TOP;
            int listHeight = MECHANIC_PARAM_HEIGHT;
            int visibleRows = MECHANIC_PARAM_ROWS;
            int totalPx = mechanicParams.size() * MECHANIC_VALUES_ROW_H;
            mechanicValuesScrollBar.mouseDragged(mouseY, listY, listHeight, visibleRows * MECHANIC_VALUES_ROW_H, totalPx);
            mechanicValuesScrollRow = mechanicValuesScrollBar.getScrollOffset() / MECHANIC_VALUES_ROW_H;
            return true;
        }
        if (shieldValuesScrollBar.isDraggingScrollbar() && isEditingShieldValues) {
            int overlayY = panelY + panelHeight / 2 - MECHANIC_VALUES_OVERLAY_H / 2;
            int listY = overlayY + MECHANIC_VALUES_PARAMS_TOP;
            int listHeight = MECHANIC_VALUES_OVERLAY_H - MECHANIC_VALUES_PARAMS_TOP - MECHANIC_VALUES_LIST_BOTTOM_MARGIN;
            int visibleRows = Math.max(1, listHeight / MECHANIC_VALUES_ROW_H);
            int totalPx = shieldValuesTotalRows() * MECHANIC_VALUES_ROW_H;
            shieldValuesScrollBar.mouseDragged(mouseY, listY, listHeight, visibleRows * MECHANIC_VALUES_ROW_H, totalPx);
            shieldValuesScrollRow = shieldValuesScrollBar.getScrollOffset() / MECHANIC_VALUES_ROW_H;
            return true;
        }
        if (mechanicScrollBar.isDraggingScrollbar() && isSelectingMechanic) {
            int overlayY = panelY + panelHeight / 2 - MECHANIC_OVERLAY_H / 2;
            int listY = overlayY + MECHANIC_LIST_TOP;
            int listBottom = overlayY + MECHANIC_OVERLAY_H - MECHANIC_LIST_BOTTOM_MARGIN;
            int visibleRows = mechanicVisibleRows();
            int listHeight = listBottom - listY;
            mechanicScrollBar.mouseDragged(mouseY, listY, listHeight,
                    visibleRows * MECHANIC_ROW_HEIGHT, mechanicPickList.size() * MECHANIC_ROW_HEIGHT);
            mechanicScrollOffset = mechanicScrollBar.getScrollOffset() / MECHANIC_ROW_HEIGHT;
            return true;
        }
        if (scrollBar.isDraggingScrollbar()) {
            int contentY = panelY + 20;
            int contentBottom = panelY + panelHeight - 6;
            int scrollBarHeight = contentBottom - contentY;
            int totalHeight = calcTotalHeight();
            int visibleHeight = contentBottom - contentY;
            scrollBar.mouseDragged(mouseY, contentY, scrollBarHeight, visibleHeight, totalHeight);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    private void addAttributeLocally(String attrName, double value) {
        if (selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()) {
            CompoundTag itemTag = itemConfigData.getCompound(selectedItemIndex);
            ListTag attrs = itemTag.getList("attributes", 10);
            CompoundTag newAttr = new CompoundTag();
            newAttr.putString("name", attrName);
            newAttr.putDouble("value", value);
            attrs.add(newAttr);
            sortAttributes(attrs);
            itemTag.put("attributes", attrs);

            String itemId = itemTag.getString("itemId");
            PacketDistributor.sendToServer(
                new ConfigUpdatePayload(itemId, attrName, value));
        }
    }

    private String formatValue(double value) {
        // 物品级机制/护盾数值允许输入最多 3 位小数：显示时保留 3 位并去掉末尾多余的 0，整数不带小数点
        if (value == (long) value) return String.valueOf((long) value);
        java.math.BigDecimal bd = java.math.BigDecimal.valueOf(value)
                .setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.toPlainString();
    }

    private int findAttrIndex(ListTag attrs, String attrName) {
        for (int i = 0; i < attrs.size(); i++) {
            if (attrs.getCompound(i).getString("name").equals(attrName)) {
                return i;
            }
        }
        return -1;
    }

    private static void sortAttributes(ListTag attributes) {
        if (attributes.size() > 1) {
            attributes.sort(Comparator.comparing(tag -> ((CompoundTag) tag).getString("name"), DisplayOrder.ATTRIBUTES));
        }
    }

    public void updateData(ListTag newItemConfigData, List<String> newAllAttributeNames) {
        // 数据同步可能新增、删除或重排物品，始终用物品 ID 恢复编辑目标。
        String selectedId = selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()
                ? itemConfigData.getCompound(selectedItemIndex).getString("itemId") : null;
        selectedItemIndex = hoveredItemIndex = hoveredAttrIndex = -1;
        isDraggingItem = false;
        itemConfigData.clear();
        if (newItemConfigData != null) itemConfigData.addAll(newItemConfigData);
        itemConfigData.sort(Comparator.comparing(tag -> ((CompoundTag) tag).getString("itemId"), DisplayOrder.ITEMS));
        for (int i = 0; i < itemConfigData.size(); i++) {
            CompoundTag item = itemConfigData.getCompound(i);
            sortAttributes(item.getList("attributes", 10));
            if (item.getString("itemId").equals(selectedId)) selectedItemIndex = i;
        }
        registeredAttributes.clear();
        if (newAllAttributeNames != null) registeredAttributes.addAll(newAllAttributeNames);
        registeredAttributes.sort(DisplayOrder.ATTRIBUTES);
        if (isSelectingAttr) refreshAttributePicker();
        if (selectedItemIndex < 0 || selectedItemIndex >= itemConfigData.size()) {
            selectedItemIndex = -1;
            isEditing = false;
            isNewAttribute = false;
            editingAttrName = null;
            editingValue = "";
            isSelectingAttr = false;
            isDeletingAttr = false;
            isSelectingShieldTypes = false;
            shieldTypeSelection.clear();
            closeShieldValuesEditor();
            closeMechanicValuesEditor();
            isSelectingMechanic = false;
        }
        if (isEditing && editingAttrName != null && selectedItemIndex >= 0 && selectedItemIndex < itemConfigData.size()) {
            CompoundTag itemTag = itemConfigData.getCompound(selectedItemIndex);
            ListTag attrs = itemTag.getList("attributes", 10);
            if (findAttrIndex(attrs, editingAttrName) < 0) {
                isEditing = false;
                isNewAttribute = false;
                editingAttrName = null;
                editingValue = "";
            }
        }
    }
}
