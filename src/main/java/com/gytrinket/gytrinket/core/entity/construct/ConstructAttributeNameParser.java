package com.gytrinket.gytrinket.core.entity.construct;

import com.gytrinket.gytrinket.core.attribute.AttributeType;
import com.gytrinket.shared.construct.ConstructAttributeTokens;
import com.gytrinket.shared.construct.ConstructAttributeTokens.Effect;
import com.gytrinket.shared.construct.ConstructAttributeTokens.ValueType;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;

/**
 * 构造体属性名解析器
 * <p>
 * 解析以 {@code construct_} 为前缀的属性名，提取匹配信息。
 * <p>
 * 属性名格式：{@code construct_{tokens...}_{effect}_{valueType}}
 * <p>
 * 解析规则（乱序，按 token 分类）：
 * <ul>
 *   <li>构造体类型：wingman, drone, swarm, turret（无则匹配所有类型）</li>
 *   <li>效果：health, damage, attack_speed, count, build_speed</li>
 *   <li>值类型：base, percent, independent</li>
 *   <li>类别：basic, standard, advanced, weapon, shield, other</li>
 *   <li>类别排除：non_weapon, non_shield, non_other</li>
 *   <li>标签：assault, defense, commander 等其他 token（来源标识不参与匹配）</li>
 * </ul>
 * <p>
 * 示例：
 * <ul>
 *   <li>{@code construct_health_base} → 所有构造体，生命，BASE</li>
 *   <li>{@code construct_wingman_health_percent} → 僚机，生命，PERCENT</li>
 *   <li>{@code construct_drone_assault_attack_speed_percent} → 无人机+突击标签，攻速，PERCENT</li>
 *   <li>{@code construct_basic_non_weapon_count_percent} → 基础+非武器，数量，PERCENT</li>
 * </ul>
 */
public class ConstructAttributeNameParser {

    private ConstructAttributeNameParser() {}

    /**
     * 判断属性名是否为构造体属性
     */
    public static boolean isConstructAttribute(String attributeName) {
        return ConstructAttributeTokens.isConstructAttribute(attributeName);
    }

    /**
     * 解析构造体属性名
     *
     * @param attributeName 属性名（必须以 construct_ 开头）
     * @return 解析结果，如果不是构造体属性返回 null
     */
    @Nullable
    public static ParsedAttribute parse(String attributeName) {
        if (!isConstructAttribute(attributeName)) return null;

        ParsedAttribute result = new ParsedAttribute();
        result.attributeName = attributeName;
        ConstructAttributeTokens.forEach(attributeName, (kind, token) -> {
            switch (kind) {
                case TYPE -> result.constructTypes.add(token);
                case CATEGORY -> result.categories.add(ConstructCategory.fromId(token));
                case EXCLUSION -> result.excludedCategories.add(ConstructCategory.fromId(token));
                case SOURCE -> result.source = token;
                case EFFECT -> result.effectType = ConstructAttributeTokens.effectFromToken(token);
                case VALUE -> result.valueType = ConstructAttributeTokens.valueTypeFromToken(token);
                case TAG -> result.tags.add(token);
            }
        });
        return result;
    }

    /**
     * 解析后的构造体属性
     */
    public static class ParsedAttribute {
        private String attributeName;
        private final Set<String> constructTypes = new HashSet<>();
        private final Set<ConstructCategory> categories = new HashSet<>();
        private final Set<ConstructCategory> excludedCategories = new HashSet<>();
        private final Set<String> tags = new HashSet<>();
        private String source; // 来源标识（evolution, mothership 等），不参与匹配
        private Effect effectType;
        private ValueType valueType;

        public String getAttributeName() { return attributeName; }
        public Set<String> getConstructTypes() { return constructTypes; }
        public Set<ConstructCategory> getCategories() { return categories; }
        public Set<ConstructCategory> getExcludedCategories() { return excludedCategories; }
        public Set<String> getTags() { return tags; }
        public String getSource() { return source; }
        // Preserve the descriptors used by add-ons compiled against the original parser.
        public EffectType getEffectType() { return effectType == null ? null : EffectType.valueOf(effectType.name()); }
        public AttributeType getValueType() { return valueType == null ? null : AttributeType.valueOf(valueType.name()); }

        Effect effect() { return effectType; }
        ValueType valueType() { return valueType; }

        /**
         * 判断此属性是否匹配给定的构造体
         *
         * @param typeId       构造体类型 ID
         * @param type         构造体类型（用于类别匹配）
         * @param instanceTags 实例标签
         * @return 是否匹配
         */
        public boolean matches(String typeId, ConstructType type, Set<String> instanceTags) {
            // 类型匹配：无类型限制则匹配所有，否则需包含
            if (!constructTypes.isEmpty() && !constructTypes.contains(typeId)) {
                return false;
            }

            // 类别匹配
            if (!categories.isEmpty() && !type.matchesCategories(categories)) {
                return false;
            }

            // 类别排除
            if (!excludedCategories.isEmpty() && type.matchesCategories(excludedCategories)) {
                return false;
            }

            // 标签匹配：属性要求的标签必须在构造体的标签集合中
            if (!tags.isEmpty()) {
                Set<String> typeTags = type.getTags();
                for (String tag : tags) {
                    if (!typeTags.contains(tag) && (instanceTags == null || !instanceTags.contains(tag))) return false;
                }
            }

            return true;
        }
    }

    public enum EffectType {
        HEALTH,
        DAMAGE,
        ATTACK_SPEED,
        WEAPON_ATTACK_SPEED,
        BUILD_SPEED,
        MAX_COUNT,
        EXPLOSIVE_COUNT,
        MOVE_SPEED,
        ORBIT_SPEED,
        ROTATION_SPEED,
        SIZE
    }
}
