package com.gytrinket.shared.network;

/** Fixed message samples for config sync, play-mode selection and observer damage-chain requests. */
public final class MessageValidationRegression {
    private MessageValidationRegression() {}

    public static void run() {
        // Config value samples: finite values clamp into range; malformed doubles are rejected.
        check(MessageValidation.normalizeConfigValue(0.25, 0.0, 1.0) == 0.25, "in-range config value");
        check(MessageValidation.normalizeConfigValue(1.5, 0.0, 1.0) == 1.0, "upper clamp");
        check(MessageValidation.normalizeConfigValue(-0.5, 0.0, 1.0) == 0.0, "lower clamp");
        check(MessageValidation.normalizeConfigValue(0.4, 1.0, 100.0) == 1.0, "integer option lower clamp");
        check(MessageValidation.normalizeConfigValue(100.6, 1.0, 100.0) == 100.0, "integer option upper clamp");
        check(MessageValidation.normalizeConfigValue(Double.NaN, 0.0, 10.0) == null, "NaN is rejected");
        check(MessageValidation.normalizeConfigValue(Double.POSITIVE_INFINITY, 0.0, 10.0) == null,
                "positive infinity is rejected");
        check(MessageValidation.normalizeConfigValue(Double.NEGATIVE_INFINITY, -10.0, 0.0) == null,
                "negative infinity is rejected");

        // Play-mode samples: only the four defined IDs are accepted.
        for (int mode : new int[]{-1, 0, 5, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            check(!MessageValidation.validPlayMode(mode), "invalid play mode rejected: " + mode);
        }
        for (int mode : new int[]{1, 2, 3, 4}) {
            check(MessageValidation.validPlayMode(mode), "valid play mode accepted: " + mode);
        }

        // Observer request samples: count always ends up in 1..20, without changing valid values.
        check(MessageValidation.damageChainCount(Integer.MIN_VALUE) == 1, "negative count clamps to one");
        check(MessageValidation.damageChainCount(0) == 1, "zero count clamps to one");
        check(MessageValidation.damageChainCount(1) == 1, "one count is kept");
        check(MessageValidation.damageChainCount(7) == 7, "in-range count is kept");
        check(MessageValidation.damageChainCount(20) == 20, "twenty count is kept");
        check(MessageValidation.damageChainCount(21) == 20, "count above twenty clamps");
        check(MessageValidation.damageChainCount(Integer.MAX_VALUE) == 20, "huge count clamps to twenty");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
