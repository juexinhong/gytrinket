package com.gytrinket.gytrinket.core.entity.construct;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.Map;

import static net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
import static net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE;

/** 只读取无条件的构造体词条。原版生物 AI 各自维护攻击间隔，不读取 ATTACK_SPEED。 */
record OwnedMobAttributes(double healthBase, double healthMultiplier, double damageBase,
                          double damageMultiplier, double speedMultiplier, double sizeMultiplier) {
    static final OwnedMobAttributes NONE = from(Map.of());
    private static final ResourceLocation ADD = ResourceLocation.fromNamespaceAndPath("gytrinket", "owned_construct_add");
    private static final ResourceLocation MULTIPLY = ResourceLocation.fromNamespaceAndPath("gytrinket", "owned_construct_multiply");

    static OwnedMobAttributes from(Map<String, Double> values) {
        return new OwnedMobAttributes(
                values.getOrDefault("construct_health_base", 0.0), multiplier(values, "construct_health"),
                values.getOrDefault("construct_damage_base", 0.0), multiplier(values, "construct_damage"),
                Math.max(0.0, values.getOrDefault("construct_move_speed_percent", 1.0)),
                multiplier(values, "construct_size"));
    }

    private static double multiplier(Map<String, Double> values, String group) {
        return Math.max(0.0, values.getOrDefault(group + "_percent", 1.0))
                * values.getOrDefault(group + "_independent", 1.0);
    }

    void apply(LivingEntity mob) {
        float oldMax = mob.getMaxHealth();
        float health = mob.getHealth();
        update(mob, Attributes.MAX_HEALTH, healthBase, healthMultiplier);
        float newMax = mob.getMaxHealth();
        if (newMax != oldMax && oldMax > 0.0F) {
            mob.setHealth(health / oldMax * newMax);
        }
        update(mob, Attributes.ATTACK_DAMAGE, damageBase, damageMultiplier);
        update(mob, Attributes.MOVEMENT_SPEED, 0.0, speedMultiplier);
        update(mob, Attributes.FLYING_SPEED, 0.0, speedMultiplier);
        update(mob, Attributes.SCALE, 0.0, sizeMultiplier);
    }

    private static void update(LivingEntity mob, Holder<Attribute> key, double addition, double multiplier) {
        if (addition == 0.0 && multiplier == 1.0 && !mob.getAttributes().hasModifier(key, ADD)
                && !mob.getAttributes().hasModifier(key, MULTIPLY)) return;
        AttributeInstance attr = mob.getAttribute(key);
        if (attr == null) return;
        // 读档时原版先按上限裁剪 Health，故生命上限修饰器需要随存档恢复。首刻再与当前主人校准。
        boolean persist = key == Attributes.MAX_HEALTH;
        updateModifier(attr, ADD, addition, ADD_VALUE, persist);
        updateModifier(attr, MULTIPLY, multiplier - 1.0, ADD_MULTIPLIED_TOTAL, persist);
    }

    private static void updateModifier(AttributeInstance attr, ResourceLocation id, double amount,
                                       AttributeModifier.Operation operation, boolean persist) {
        AttributeModifier current = attr.getModifier(id);
        if (current != null) {
            if (current.amount() == amount && current.operation() == operation) return;
            attr.removeModifier(id);
        }
        if (amount == 0.0) return;
        AttributeModifier modifier = new AttributeModifier(id, amount, operation);
        if (persist) attr.addPermanentModifier(modifier);
        else attr.addTransientModifier(modifier);
    }
}
