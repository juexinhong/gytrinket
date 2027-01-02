package com.gy_mod.gy_trinket.network.packet;

import com.gy_mod.gy_trinket.core.attribute.AttributeManager;
import com.gy_mod.gy_trinket.core.defs.DefsManager;
import com.gy_mod.gy_trinket.core.defs.MechanicNames;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.*;
import java.util.function.Supplier;

/**
 * S->C 完整定义同步：护盾类型、特殊机制物品、物品->生效机制集合、提示规则、运行时覆盖层、护盾类型参数默认值、物品属性。
 * 客户端据此替代数据包读取（专用服务器下客户端无服务端数据包）。
 */
public class ConfigDefsSyncMessage {
    private final Map<String, Boolean> shieldTypes;
    private final List<String> specialMechanicItems;
    private final Map<String, List<String>> itemToSets;
    private final List<DefsManager.TooltipRuleDef> tooltipRules;
    private final Map<String, DefsManager.SpecialMechanicOverride> specialMechanicOverrides;
    private final Map<String, DefsManager.ShieldTypeOverride> shieldTypeOverrides;
    private final Map<String, Map<String, Double>> shieldTypeParamDefaults;
    private final Map<String, Map<String, Double>> attributes;
    /** 物品机制数值生效快照：itemId -> 机制集合 -> 参数 -> 值（含 stackable），供专用服客户端 tooltip/模拟使用 */
    private final Map<String, Map<String, Map<String, DefsManager.ParamValue>>> itemMechanicValues;

    private final List<String> dataPackSets;
    private final MechanicNames names;

    public ConfigDefsSyncMessage(Map<String, Boolean> shieldTypes,
                                 List<String> specialMechanicItems,
                                 Map<String, List<String>> itemToSets,
                                 List<DefsManager.TooltipRuleDef> tooltipRules,
                                 Map<String, DefsManager.SpecialMechanicOverride> specialMechanicOverrides,
                                 Map<String, DefsManager.ShieldTypeOverride> shieldTypeOverrides,
                                 Map<String, Map<String, Double>> shieldTypeParamDefaults,
                                 Map<String, Map<String, Double>> attributes,
                                 Map<String, Map<String, Map<String, DefsManager.ParamValue>>> itemMechanicValues) {
        this.shieldTypes = shieldTypes;
        this.specialMechanicItems = specialMechanicItems;
        this.itemToSets = itemToSets;
        this.tooltipRules = tooltipRules;
        this.specialMechanicOverrides = specialMechanicOverrides;
        this.shieldTypeOverrides = shieldTypeOverrides;
        this.shieldTypeParamDefaults = shieldTypeParamDefaults;
        this.attributes = attributes;
        this.itemMechanicValues = itemMechanicValues;
        this.dataPackSets = DefsManager.getServerDataPackMechanicSets();
        this.names = DefsManager.getServerMechanicNames();
    }

    public void applyDefinitions() {
        DefsManager.applyClientSync(shieldTypes, specialMechanicItems, itemToSets, tooltipRules,
                specialMechanicOverrides, shieldTypeOverrides, shieldTypeParamDefaults,
                itemMechanicValues, dataPackSets, names);
    }

    public void toBytes(FriendlyByteBuf buf) {
        // shieldTypes
        buf.writeVarInt(shieldTypes.size());
        for (var e : shieldTypes.entrySet()) {
            buf.writeUtf(e.getKey());
            buf.writeBoolean(e.getValue());
        }
        // specialMechanicItems
        buf.writeVarInt(specialMechanicItems.size());
        for (String id : specialMechanicItems) {
            buf.writeUtf(id);
        }
        // itemToSets
        buf.writeVarInt(itemToSets.size());
        for (var e : itemToSets.entrySet()) {
            buf.writeUtf(e.getKey());
            buf.writeVarInt(e.getValue().size());
            for (String s : e.getValue()) {
                buf.writeUtf(s);
            }
        }
        // tooltipRules
        buf.writeVarInt(tooltipRules.size());
        for (DefsManager.TooltipRuleDef rule : tooltipRules) {
            buf.writeUtf(rule.itemSet());
            buf.writeUtf(rule.titleKey());
            buf.writeUtf(rule.descriptionKey());
            buf.writeUtf(rule.color());
            buf.writeVarInt(rule.params().size());
            for (DefsManager.TooltipParam p : rule.params()) {
                buf.writeUtf(p.type());
                buf.writeUtf(p.source());
                buf.writeUtf(p.text());
                buf.writeBoolean(p.literal() != null);
                buf.writeDouble(p.literal() == null ? 0.0 : p.literal());
            }
            buf.writeVarInt(rule.branches().size());
            for (DefsManager.TooltipBranch b : rule.branches()) {
                buf.writeUtf(b.paramName());
                buf.writeDouble(b.value());
                buf.writeUtf(b.descriptionKey());
            }
        }
        // specialMechanicOverrides
        buf.writeVarInt(specialMechanicOverrides.size());
        for (var e : specialMechanicOverrides.entrySet()) {
            buf.writeUtf(e.getKey());
            buf.writeBoolean(e.getValue().removed());
            buf.writeVarInt(e.getValue().sets().size());
            for (String s : e.getValue().sets()) {
                buf.writeUtf(s);
            }
            // values 段：set 名 -> (paramKey -> 覆盖值 + 是否可叠加)
            Map<String, Map<String, DefsManager.ParamValue>> values = e.getValue().values();
            int vn = values == null ? 0 : values.size();
            buf.writeVarInt(vn);
            if (values != null) {
                for (var ve : values.entrySet()) {
                    buf.writeUtf(ve.getKey());
                    Map<String, DefsManager.ParamValue> params = ve.getValue();
                    int pn = params == null ? 0 : params.size();
                    buf.writeVarInt(pn);
                    if (params != null) {
                        for (var pe : params.entrySet()) {
                            buf.writeUtf(pe.getKey());
                            buf.writeDouble(pe.getValue().value());
                            buf.writeBoolean(pe.getValue().stackable());
                        }
                    }
                }
            }
        }
        // shieldTypeOverrides
        buf.writeVarInt(shieldTypeOverrides.size());
        for (var e : shieldTypeOverrides.entrySet()) {
            buf.writeUtf(e.getKey());
            List<String> types = e.getValue().types();
            buf.writeVarInt(types.size());
            for (String s : types) {
                buf.writeUtf(s);
            }
            // values 段：护盾类型 -> (paramKey -> 覆盖值)；护盾类型数值为"每物品实例独立"，无叠/单语义
            Map<String, Map<String, Double>> values = e.getValue().values();
            int svn = values == null ? 0 : values.size();
            buf.writeVarInt(svn);
            if (values != null) {
                for (var ve : values.entrySet()) {
                    buf.writeUtf(ve.getKey());
                    Map<String, Double> params = ve.getValue();
                    int pn = params == null ? 0 : params.size();
                    buf.writeVarInt(pn);
                    if (params != null) {
                        for (var pe : params.entrySet()) {
                            buf.writeUtf(pe.getKey());
                            buf.writeDouble(pe.getValue());
                        }
                    }
                }
            }
        }
        // shieldTypeParamDefaults：护盾类型 -> (paramKey -> 默认值)（shield_types/*.json 的 shieldValues 段）
        buf.writeVarInt(shieldTypeParamDefaults.size());
        for (var e : shieldTypeParamDefaults.entrySet()) {
            buf.writeUtf(e.getKey());
            Map<String, Double> defaults = e.getValue();
            int dn = defaults == null ? 0 : defaults.size();
            buf.writeVarInt(dn);
            if (defaults != null) {
                for (var de : defaults.entrySet()) {
                    buf.writeUtf(de.getKey());
                    buf.writeDouble(de.getValue());
                }
            }
        }
        // attributes：物品 id -> (属性名 -> 数值)（覆写层/权威 item_definitions 生效属性）
        buf.writeVarInt(attributes.size());
        for (var e : attributes.entrySet()) {
            buf.writeUtf(e.getKey());
            Map<String, Double> attrs = e.getValue();
            int an = attrs == null ? 0 : attrs.size();
            buf.writeVarInt(an);
            if (attrs != null) {
                for (var ae : attrs.entrySet()) {
                    buf.writeUtf(ae.getKey());
                    buf.writeDouble(ae.getValue());
                }
            }
        }
        // itemMechanicValues：物品 id -> 机制集合 -> (参数键 -> 值 + 是否可叠加)
        writeItemMechanicValues(buf, itemMechanicValues);
        buf.writeNbt(names.toTag());
        buf.writeCollection(dataPackSets, FriendlyByteBuf::writeUtf);
    }

    /** 编码 itemId -> 机制集合 -> 参数 -> ParamValue 的三层映射 */
    private static void writeItemMechanicValues(FriendlyByteBuf buf,
                                                Map<String, Map<String, Map<String, DefsManager.ParamValue>>> valuesByItem) {
        int items = valuesByItem == null ? 0 : valuesByItem.size();
        buf.writeVarInt(items);
        if (valuesByItem == null) {
            return;
        }
        for (var itemEntry : valuesByItem.entrySet()) {
            buf.writeUtf(itemEntry.getKey());
            Map<String, Map<String, DefsManager.ParamValue>> sets = itemEntry.getValue();
            int setCount = sets == null ? 0 : sets.size();
            buf.writeVarInt(setCount);
            if (sets == null) {
                continue;
            }
            for (var setEntry : sets.entrySet()) {
                buf.writeUtf(setEntry.getKey());
                Map<String, DefsManager.ParamValue> params = setEntry.getValue();
                int paramCount = params == null ? 0 : params.size();
                buf.writeVarInt(paramCount);
                if (params == null) {
                    continue;
                }
                for (var paramEntry : params.entrySet()) {
                    buf.writeUtf(paramEntry.getKey());
                    buf.writeDouble(paramEntry.getValue().value());
                    buf.writeBoolean(paramEntry.getValue().stackable());
                }
            }
        }
    }

    /** 解码 itemId -> 机制集合 -> 参数 -> ParamValue 的三层映射 */
    private static Map<String, Map<String, Map<String, DefsManager.ParamValue>>> readItemMechanicValues(FriendlyByteBuf buf) {
        int items = buf.readVarInt();
        Map<String, Map<String, Map<String, DefsManager.ParamValue>>> result = new HashMap<>();
        for (int i = 0; i < items; i++) {
            String itemId = buf.readUtf();
            int setCount = buf.readVarInt();
            Map<String, Map<String, DefsManager.ParamValue>> sets = new HashMap<>();
            for (int j = 0; j < setCount; j++) {
                String setName = buf.readUtf();
                int paramCount = buf.readVarInt();
                Map<String, DefsManager.ParamValue> params = new HashMap<>();
                for (int k = 0; k < paramCount; k++) {
                    String paramKey = buf.readUtf();
                    params.put(paramKey, new DefsManager.ParamValue(buf.readDouble(), buf.readBoolean()));
                }
                sets.put(setName, params);
            }
            result.put(itemId, sets);
        }
        return result;
    }

    public ConfigDefsSyncMessage(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        this.shieldTypes = new HashMap<>();
        for (int i = 0; i < n; i++) {
            this.shieldTypes.put(buf.readUtf(), buf.readBoolean());
        }
        n = buf.readVarInt();
        this.specialMechanicItems = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            this.specialMechanicItems.add(buf.readUtf());
        }
        n = buf.readVarInt();
        this.itemToSets = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String k = buf.readUtf();
            int m = buf.readVarInt();
            List<String> v = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                v.add(buf.readUtf());
            }
            this.itemToSets.put(k, v);
        }
        n = buf.readVarInt();
        this.tooltipRules = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String itemSet = buf.readUtf();
            String titleKey = buf.readUtf();
            String descKey = buf.readUtf();
            String color = buf.readUtf();
            int m = buf.readVarInt();
            List<DefsManager.TooltipParam> params = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                String ptype = buf.readUtf();
                String psource = buf.readUtf();
                String ptext = buf.readUtf();
                Double pliteral = buf.readBoolean() ? buf.readDouble() : null;
                params.add(new DefsManager.TooltipParam(ptype, psource, ptext, pliteral));
            }
            int bn = buf.readVarInt();
            List<DefsManager.TooltipBranch> branches = new ArrayList<>();
            for (int j = 0; j < bn; j++) {
                String bparam = buf.readUtf();
                double bvalue = buf.readDouble();
                String bdesc = buf.readUtf();
                branches.add(new DefsManager.TooltipBranch(bparam, bvalue, bdesc));
            }
            this.tooltipRules.add(new DefsManager.TooltipRuleDef(itemSet, titleKey, descKey, color, params, branches));
        }
        n = buf.readVarInt();
        this.specialMechanicOverrides = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String k = buf.readUtf();
            boolean removed = buf.readBoolean();
            int m = buf.readVarInt();
            List<String> sets = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                sets.add(buf.readUtf());
            }
            // values 段：set 名 -> (paramKey -> 覆盖值 + 是否可叠加)
            Map<String, Map<String, DefsManager.ParamValue>> values = new HashMap<>();
            int vn = buf.readVarInt();
            for (int j = 0; j < vn; j++) {
                String setName = buf.readUtf();
                int pn = buf.readVarInt();
                Map<String, DefsManager.ParamValue> params = new HashMap<>();
                for (int x = 0; x < pn; x++) {
                    String paramKey = buf.readUtf();
                    params.put(paramKey, new DefsManager.ParamValue(buf.readDouble(), buf.readBoolean()));
                }
                values.put(setName, params);
            }
            this.specialMechanicOverrides.put(k, removed
                    ? DefsManager.SpecialMechanicOverride.removedState()
                    : DefsManager.SpecialMechanicOverride.declared(sets, values));
        }
        n = buf.readVarInt();
        this.shieldTypeOverrides = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String k = buf.readUtf();
            int m = buf.readVarInt();
            List<String> types = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                types.add(buf.readUtf());
            }
            // values 段：护盾类型 -> (paramKey -> 覆盖值)；护盾类型数值为"每物品实例独立"，无叠/单语义
            Map<String, Map<String, Double>> shieldValues = new HashMap<>();
            int svn = buf.readVarInt();
            for (int j = 0; j < svn; j++) {
                String typeName = buf.readUtf();
                int pn = buf.readVarInt();
                Map<String, Double> params = new HashMap<>();
                for (int y = 0; y < pn; y++) {
                    params.put(buf.readUtf(), buf.readDouble());
                }
                shieldValues.put(typeName, params);
            }
            this.shieldTypeOverrides.put(k, new DefsManager.ShieldTypeOverride(types, shieldValues));
        }
        n = buf.readVarInt();
        this.shieldTypeParamDefaults = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String typeName = buf.readUtf();
            int pn = buf.readVarInt();
            Map<String, Double> params = new HashMap<>();
            for (int y = 0; y < pn; y++) {
                params.put(buf.readUtf(), buf.readDouble());
            }
            this.shieldTypeParamDefaults.put(typeName, params);
        }
        n = buf.readVarInt();
        this.attributes = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String itemId = buf.readUtf();
            int an = buf.readVarInt();
            Map<String, Double> attrs = new HashMap<>();
            for (int y = 0; y < an; y++) {
                attrs.put(buf.readUtf(), buf.readDouble());
            }
            this.attributes.put(itemId, attrs);
        }
        this.itemMechanicValues = readItemMechanicValues(buf);
        this.names = MechanicNames.fromTag(buf.readNbt());
        this.dataPackSets = List.copyOf(buf.readList(FriendlyByteBuf::readUtf));
    }

    public void handle(Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        if (context.getSender() == null) {
            context.enqueueWork(() -> {
                applyDefinitions();
                com.gy_mod.gy_trinket.client.ClientItemAttributes.replace(attributes);
                com.gy_mod.gy_trinket.client.ClientRecipeDisplayHandler.refreshAll();
            });
        }
        context.setPacketHandled(true);
    }
}
