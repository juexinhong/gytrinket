package com.gytrinket.gytrinket.client;

import com.gytrinket.shared.display.DisplayOrder;
import com.gytrinket.gytrinket.core.attribute.ItemAttributeConfig;
import com.gytrinket.gytrinket.core.defs.DefsClientView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端物品属性查询（带回退链）。
 * <p>
 * 取值优先级：
 * <ol>
 *   <li>当前连接的物品属性快照（服务端经 ConfigDefsSyncMessage 下发，权威：含运行时覆盖层）；</li>
 *   <li>本地 item_definitions 的 attributes 段，用于收到服务端快照前的回退。</li>
 * </ol>
 * 仅客户端调用（tooltip、弹射物渲染缩放等），专用服务器不加载本类。
 */
public final class ClientItemAttributes {

    private record ItemView(ItemAttributeConfig config, List<Map.Entry<String, Double>> tooltip) {}

    /** null until this connection has received a complete snapshot. */
    private static volatile Map<String, ItemView> snapshot;

    private ClientItemAttributes() {}

    public static void replace(Map<String, Map<String, Double>> definitions) {
        Map<String, ItemView> next = new HashMap<>();
        definitions.forEach((id, attrs) -> {
            var config = new ItemAttributeConfig(id);
            attrs.forEach(config::addAttribute);
            next.put(id, new ItemView(config, sortedEntries(attrs)));
        });
        snapshot = next;
    }

    public static void disconnect() {
        snapshot = null;
        DefsClientView.clearClientSync();
    }

    /** 同步时生成只读提示列表。悬停时复用，避免逐帧复制属性表并排序。 */
    public static List<Map.Entry<String, Double>> tooltipAttributes(String itemId) {
        var current = snapshot;
        if (current == null) return sortedEntries(defaultAttributes(itemId));
        ItemView view = current.get(itemId);
        return view == null ? List.of() : view.tooltip();
    }

    private static List<Map.Entry<String, Double>> sortedEntries(Map<String, Double> attrs) {
        if (attrs.isEmpty()) return List.of();
        return attrs.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(DisplayOrder.ATTRIBUTES))
                .map(Map.Entry::copyOf)
                .toList();
    }

    private static Map<String, Double> defaultAttributes(String itemId) {
        return DefsClientView.clientEffectiveItemAttributes(itemId);
    }

    public static ItemAttributeConfig getItemAttributes(String itemId) {
        var current = snapshot;
        if (current != null) {
            ItemView view = current.get(itemId);
            return view == null ? null : view.config();
        }
        Map<String, Double> attrs = defaultAttributes(itemId);
        if (attrs.isEmpty()) {
            return null;
        }
        ItemAttributeConfig config = new ItemAttributeConfig(itemId);
        attrs.forEach(config::addAttribute);
        return config;
    }

}
