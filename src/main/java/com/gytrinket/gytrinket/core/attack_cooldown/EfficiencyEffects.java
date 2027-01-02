package com.gytrinket.gytrinket.core.attack_cooldown;

import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.DefsManager.ParamValue;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 效率的物品级配置。界面和服务端共用同一套时机、别名与缺省值规则。 */
public final class EfficiencyEffects {
    public static final String SET = "attack_cooldown_efficiency_items";
    public static final String TRIGGER = "trigger";
    public static final String VULNERABILITY = "vulnerability";
    public static final String ATTRIBUTE_PREFIX = "attribute.";
    private static final String RECOVERY = "recovery_efficiency";
    private static final String SHIELD = "shield_cooldown_reduction";

    private EfficiencyEffects() {}

    public static boolean legacy(Map<String, ParamValue> params) {
        return legacyKeys(params.keySet());
    }

    public static boolean legacyKeys(Set<String> keys) {
        return !keys.contains(TRIGGER) && !keys.contains(VULNERABILITY)
                && keys.stream().noneMatch(k -> k.startsWith(ATTRIBUTE_PREFIX));
    }

    public static boolean attacking(Map<String, ParamValue> params) {
        ParamValue trigger = params.get(TRIGGER);
        return trigger != null && trigger.value() == 1;
    }

    public static boolean validTrigger(double trigger) {
        return trigger == 0 || trigger == 1;
    }

    /** 无效时机不生效。长键优先于旧短键，显式的零值可关闭效果。 */
    public static Map<String, ParamValue> effects(Map<String, ParamValue> params) {
        ParamValue trigger = params.get(TRIGGER);
        if (trigger != null && !validTrigger(trigger.value())) return Map.of();
        var result = new LinkedHashMap<String, ParamValue>();
        boolean legacy = legacy(params);
        addIndependent(result, params, RECOVERY, legacy);
        addIndependent(result, params, SHIELD, legacy);
        ParamValue vulnerability = params.get(VULNERABILITY);
        if (vulnerability != null && vulnerability.value() > 0 && vulnerability.value() <= Float.MAX_VALUE) {
            result.put(VULNERABILITY, vulnerability);
        }
        params.forEach((key, param) -> {
            if (!key.startsWith(ATTRIBUTE_PREFIX)) return;
            String name = key.substring(ATTRIBUTE_PREFIX.length());
            if (name.isBlank() || name.equals(VULNERABILITY)) return;
            if (Double.isFinite(param.value()) && param.value() != 0) result.put(name, param);
        });
        return Collections.unmodifiableMap(result);
    }

    private static void addIndependent(Map<String, ParamValue> result, Map<String, ParamValue> params,
                                       String key, boolean legacy) {
        String name = key + "_independent";
        if (params.containsKey(ATTRIBUTE_PREFIX + name)) return;
        ParamValue entry = params.get(key);
        if (entry == null && legacy) {
            entry = new ParamValue(MechanicValueDefs.defaultValueOf(SET, key, 0.2), false);
        }
        if (entry != null && entry.value() != 0 && Double.isFinite(entry.value())) result.put(name, entry);
    }

    public record Phases(Map<String, Double> idle, Map<String, Double> attacking) {
        public Map<String, Double> forState(boolean inAttack) {
            return inAttack ? attacking : idle;
        }
    }

    /** 在换装时完成按物品的分组，切换攻击状态不必重扫背包。 */
    public static Phases resolve(DefsManager.MechanicValues sources) {
        Map<String, Contributions> idle = new LinkedHashMap<>(), attack = new LinkedHashMap<>();
        sources.forEachProvider(params -> {
            var phase = attacking(params) ? attack : idle;
            effects(params).forEach((key, value) ->
                    phase.computeIfAbsent(key, ignored -> new Contributions()).add(value));
        });
        return new Phases(merged(idle), merged(attack));
    }

    private static Map<String, Double> merged(Map<String, Contributions> attributes) {
        var result = new LinkedHashMap<String, Double>();
        attributes.forEach((key, contributions) -> {
            double amount = contributions.total();
            if (amount != 0 && Double.isFinite(amount)) result.put(key, amount);
        });
        return Collections.unmodifiableMap(result);
    }

    // 沿用同一属性“可叠加求和与不可叠加取强者”的规则。负值按同样规则处理，
    // 不能被空集合的零吞掉，也不能让微小的正值直接抹去整条惩罚。
    private static final class Contributions {
        private double positiveSum, negativeSum, strongestPositive, strongestNegative;

        void add(ParamValue entry) {
            double value = entry.value();
            if (entry.stackable()) {
                if (value > 0) positiveSum += value;
                else negativeSum += value;
            } else {
                strongestPositive = Math.max(strongestPositive, value);
                strongestNegative = Math.min(strongestNegative, value);
            }
        }

        double total() {
            return Math.max(positiveSum, strongestPositive) + Math.min(negativeSum, strongestNegative);
        }
    }
}
