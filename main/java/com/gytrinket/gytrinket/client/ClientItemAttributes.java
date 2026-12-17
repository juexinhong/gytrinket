package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.core.attribute.ItemAttributeConfig;
import com.gytrinket.gytrinket.core.defs.DefsClientView;

import java.util.HashMap;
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

    /** null until this connection has received a complete snapshot. */
    private static volatile Map<String, ItemAttributeConfig> snapshot;

    private ClientItemAttributes() {}

    public static void replace(Map<String, Map<String, Double>> definitions) {
        Map<String, ItemAttributeConfig> next = new HashMap<>();
        definitions.forEach((id, attrs) -> {
            var config = new ItemAttributeConfig(id);
            attrs.forEach(config::addAttribute);
            next.put(id, config);
        });
        snapshot = next;
    }

    public static void disconnect() {
        snapshot = null;
        DefsClientView.clearClientSync();
    }

    public static ItemAttributeConfig getItemAttributes(String itemId) {
        var current = snapshot;
        if (current != null) return current.get(itemId);
        Map<String, Double> attrs = DefsClientView.clientEffectiveItemAttributes(itemId);
        if (attrs.isEmpty()) {
            return null;
        }
        ItemAttributeConfig config = new ItemAttributeConfig(itemId);
        attrs.forEach(config::addAttribute);
        return config;
    }

}
