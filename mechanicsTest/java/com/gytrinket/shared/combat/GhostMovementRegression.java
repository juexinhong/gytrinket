package com.gytrinket.shared.combat;

public final class GhostMovementRegression {
    private static final double LIMIT = 0.275;

    public static void run() {
        GhostMovement state = new GhostMovement();
        sample(state, 0.216, false);
        sample(state, 100, false);
        sample(state, 0.216, false);
        for (int i = 0; i < 20; i++) sample(state, i % 2 == 0 ? 0.276 : 0.274, false);
        sample(state, LIMIT, false);
        sample(state, 0.281, true);
        for (int i = 0; i < 20; i++) sample(state, i % 2 == 0 ? 0.276 : 0.274, true);
        sample(state, 0.20, true);
        sample(state, 0.28, true);
        sample(state, 0.216, true);
        sample(state, 0.216, false);
        sample(state, 0.29, false);
        sample(state, 0.29, true);
        sample(state, 0.004, false);
        sample(state, 0.30, false);
        state.reset();
        sample(state, 0.30, false);
        sample(state, Double.NaN, false);
        if (state.update(0.01, 0.09) || !state.update(0.01, 0.09)
                || !state.update(0.01, 0.2) || state.update(0.01, 0.2)) {
            throw new AssertionError("Ghost speed override was ignored");
        }
    }

    private static void sample(GhostMovement state, double speed, boolean expected) {
        if (state.update(speed * speed, LIMIT) != expected) {
            throw new AssertionError("Unexpected ghost state at " + speed);
        }
    }
}
