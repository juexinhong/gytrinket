package com.gytrinket.shared.network;

/** Pure validation rules shared by config sync and observer request packets. */
public final class MessageValidation {
    public static final int PLAY_MODE_MIN = 1;
    public static final int PLAY_MODE_MAX = 4;
    public static final int DAMAGE_CHAIN_MIN = 1;
    public static final int DAMAGE_CHAIN_MAX = 20;

    private MessageValidation() {}

    /**
     * Validate and clamp an incoming config value. Non-finite values (NaN/Infinity) are rejected
     * instead of being rounded into an out-of-range integer or stored verbatim.
     *
     * @return the accepted value, or null when the packet value must be ignored
     */
    public static Double normalizeConfigValue(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return null;
        }
        return Math.max(min, Math.min(max, value));
    }

    public static boolean validPlayMode(int mode) {
        return mode >= PLAY_MODE_MIN && mode <= PLAY_MODE_MAX;
    }

    public static int damageChainCount(int requested) {
        return Math.max(DAMAGE_CHAIN_MIN, Math.min(DAMAGE_CHAIN_MAX, requested));
    }
}
