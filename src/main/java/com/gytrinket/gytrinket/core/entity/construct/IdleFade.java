package com.gytrinket.gytrinket.core.entity.construct;

/** 只在过渡开始时同步结束时刻。正数淡出，负数淡入，零为初始可见。 */
public final class IdleFade {
    private static final int DELAY = 100;
    private static final int DURATION = 20;
    private int idleTicks;
    private long transition;

    public long tick(boolean idle, long gameTime) {
        if (idle) {
            if (idleTicks < DELAY && ++idleTicks == DELAY) {
                transition = gameTime + DURATION;
            }
        } else {
            idleTicks = 0;
            if (transition > 0) {
                // 淡出中途获得目标时，只需走回已经淡出的那段。
                long elapsed = Math.max(0L, Math.min(DURATION, gameTime - transition + DURATION));
                transition = elapsed == 0 ? 0 : -(gameTime + elapsed);
            }
        }
        return transition;
    }

    public static float opacity(long transition, long gameTime, float partialTick) {
        if (transition == 0) return 1.0F;
        float remaining = Math.max(0.0F, Math.min(1.0F, (Math.abs(transition) - gameTime - partialTick) / DURATION));
        return transition > 0 ? remaining : 1.0F - remaining;
    }
}
