package com.gytrinket.shared.construct;

import java.util.ArrayList;
import java.util.List;

/** Pure regression cases for construct attribute vocabulary lookup and stacking math. */
public final class ConstructAttributesRegression {
    private ConstructAttributesRegression() {}

    public static void run() {
        vocabulary();
        emptyAccumulatorRestoresBase();
        stackingOrderAndClamping();
        unsupportedValueTypesAreIgnored();
        countBuildAndExplosiveMath();
    }

    private static void vocabulary() {
        check(ConstructAttributeTokens.Effect.WEAPON_ATTACK_SPEED
                == ConstructAttributeTokens.effectFromToken("weapon_attack_speed"), "known effect token");
        check(ConstructAttributeTokens.effectFromToken("not_an_effect") == null, "unknown effect token");
        check(ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY
                == ConstructAttributeTokens.valueTypeFromToken("independent"), "known value token");
        check(ConstructAttributeTokens.valueTypeFromToken("stack") == null, "unknown value token");

        List<String> tokens = new ArrayList<>();
        ConstructAttributeTokens.forEach("construct_bogus_health_percent", (kind, value) -> tokens.add(kind + "/" + value));
        check(tokens.equals(List.of("TAG/bogus", "EFFECT/health", "VALUE/percent")),
                "unknown word stays a tag instead of breaking known tokens");
    }

    private static void emptyAccumulatorRestoresBase() {
        ConstructAttributeAccumulator accumulator = new ConstructAttributeAccumulator();
        var stats = accumulator.stats(30.0, 0.35);
        check(stats.finalMaxHealth() == 30.0 && stats.finalAttackDamage() == 0.35, "base stats without contributions");
        check(stats.attackSpeedMultiplier() == 1.0 && stats.weaponAttackSpeedMultiplier() == 1.0
                && stats.moveSpeedMultiplier() == 1.0 && stats.orbitSpeedMultiplier() == 1.0
                && stats.rotationSpeedMultiplier() == 1.0 && stats.sizeMultiplier() == 1.0,
                "all multipliers default to one");
        check(accumulator.maxCount(4) == 4.0 && accumulator.buildSpeed() == 1.0
                && accumulator.explosiveCount(2) == 2, "unequipped construct returns its base limits");
    }

    private static void stackingOrderAndClamping() {
        ConstructAttributeAccumulator forward = new ConstructAttributeAccumulator();
        add(forward, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.BASE, 10.0);
        add(forward, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.PERCENT, 1.25);
        add(forward, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.PERCENT, 1.10);
        add(forward, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY, 1.20);
        add(forward, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY, 1.50);
        add(forward, ConstructAttributeTokens.Effect.DAMAGE, ConstructAttributeTokens.ValueType.PERCENT, 1.20);
        add(forward, ConstructAttributeTokens.Effect.DAMAGE, ConstructAttributeTokens.ValueType.PERCENT, 1.30);

        ConstructAttributeAccumulator reverse = new ConstructAttributeAccumulator();
        add(reverse, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY, 1.50);
        add(reverse, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.PERCENT, 1.10);
        add(reverse, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY, 1.20);
        add(reverse, ConstructAttributeTokens.Effect.DAMAGE, ConstructAttributeTokens.ValueType.PERCENT, 1.30);
        add(reverse, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.PERCENT, 1.25);
        add(reverse, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.BASE, 10.0);
        add(reverse, ConstructAttributeTokens.Effect.DAMAGE, ConstructAttributeTokens.ValueType.PERCENT, 1.20);

        var stats = forward.stats(60.0, 0.35);
        var reversed = reverse.stats(60.0, 0.35);
        near(170.1, stats.finalMaxHealth(), "health stacking: (60+10)*(1+0.25+0.10)*(1.2*1.5)");
        near(0.525, stats.finalAttackDamage(), "damage percent is pooled additively");
        near(reversed.finalMaxHealth(), stats.finalMaxHealth(), "stacking health does not depend on order");
        near(reversed.finalAttackDamage(), stats.finalAttackDamage(), "stacking damage does not depend on order");

        ConstructAttributeAccumulator debuffed = new ConstructAttributeAccumulator();
        add(debuffed, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.PERCENT, 1.25);
        add(debuffed, ConstructAttributeTokens.Effect.HEALTH, ConstructAttributeTokens.ValueType.PERCENT, -0.50);
        check(debuffed.stats(60.0, 0.35).finalMaxHealth() == 0.0, "negative percent clamps to zero");
    }

    private static void unsupportedValueTypesAreIgnored() {
        ConstructAttributeAccumulator accumulator = new ConstructAttributeAccumulator();
        add(accumulator, ConstructAttributeTokens.Effect.ATTACK_SPEED, ConstructAttributeTokens.ValueType.BASE, 5.0);
        add(accumulator, ConstructAttributeTokens.Effect.MOVE_SPEED, ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY, 2.0);
        add(accumulator, ConstructAttributeTokens.Effect.SIZE, ConstructAttributeTokens.ValueType.BASE, 3.0);
        add(accumulator, ConstructAttributeTokens.Effect.BUILD_SPEED, ConstructAttributeTokens.ValueType.BASE, 4.0);
        add(accumulator, ConstructAttributeTokens.Effect.EXPLOSIVE_COUNT, ConstructAttributeTokens.ValueType.PERCENT, 1.5);
        add(accumulator, null, null, 99.0);
        var stats = accumulator.stats(20.0, 1.0);
        check(stats.attackSpeedMultiplier() == 1.0 && stats.moveSpeedMultiplier() == 1.0
                && stats.sizeMultiplier() == 1.0, "unsupported value types do not change stats");
        check(accumulator.buildSpeed() == 1.0 && accumulator.explosiveCount(2) == 2,
                "unsupported value types do not change limits");
    }

    private static void countBuildAndExplosiveMath() {
        ConstructAttributeAccumulator accumulator = new ConstructAttributeAccumulator();
        add(accumulator, ConstructAttributeTokens.Effect.MAX_COUNT, ConstructAttributeTokens.ValueType.BASE, 1.0);
        add(accumulator, ConstructAttributeTokens.Effect.MAX_COUNT, ConstructAttributeTokens.ValueType.PERCENT, 1.50);
        add(accumulator, ConstructAttributeTokens.Effect.MAX_COUNT, ConstructAttributeTokens.ValueType.PERCENT, 1.50);
        add(accumulator, ConstructAttributeTokens.Effect.MAX_COUNT, ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY, 0.75);
        check(accumulator.maxCount(4) == 7.0, "count pools percent additively then floors: floor((4+1)*2*0.75)");

        add(accumulator, ConstructAttributeTokens.Effect.BUILD_SPEED, ConstructAttributeTokens.ValueType.PERCENT, 1.25);
        add(accumulator, ConstructAttributeTokens.Effect.BUILD_SPEED, ConstructAttributeTokens.ValueType.PERCENT, 1.05);
        add(accumulator, ConstructAttributeTokens.Effect.BUILD_SPEED, ConstructAttributeTokens.ValueType.INDEPENDENT_MULTIPLY, 2.0);
        near(2.6, accumulator.buildSpeed(), "build speed pools percent and multiplies independent");

        add(accumulator, ConstructAttributeTokens.Effect.EXPLOSIVE_COUNT, ConstructAttributeTokens.ValueType.BASE, 2.0);
        add(accumulator, ConstructAttributeTokens.Effect.EXPLOSIVE_COUNT, ConstructAttributeTokens.ValueType.BASE, -5.0);
        check(accumulator.explosiveCount(2) == 1, "explosive count keeps at least one projectile");
    }

    private static void add(ConstructAttributeAccumulator accumulator, ConstructAttributeTokens.Effect effect,
                            ConstructAttributeTokens.ValueType type, double value) {
        accumulator.add(effect, type, value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void near(double expected, double actual, String message) {
        if (!(Math.abs(expected - actual) < 1e-9)) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }
}
