package com.gytrinket.shared.construct;

/**
 * 单个翼位的传递令牌。配置延时为 1..60 刻，每刻最多传来一次，故一个 long 足以记录所有在途令牌。
 * 低位表示已到达。目标尚未进入射程时保留一次机会，避免重返射程时补射堆积的攻击。
 */
public final class FormationRelay {
    private long pending;
    private long lastTick;

    public void send(long tick, int delay) {
        advance(tick);
        pending |= 1L << delay;
    }

    public boolean ready(long tick) {
        advance(tick);
        return (pending & 1L) != 0;
    }

    private void advance(long tick) {
        if (tick == lastTick) return;
        if (pending != 0) {
            if (tick != lastTick + 1) clear();
            else pending = (pending >>> 1) | (pending & 1L);
        }
        lastTick = tick;
    }

    public void consume() {
        pending &= ~1L;
    }

    public void clear() {
        pending = 0;
    }
}
