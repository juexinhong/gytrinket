package com.gytrinket.shared.combat;

/** 每个服务器每刻采样一次。成本仅含活动时间，不把空闲、暂停或客户端帧率算作负荷。 */
public final class ConstructTickWindow {
    private static final long TICK = 50_000_000L;
    private static final int WINDOW = 12;
    private static final int WARMUP = 20;
    private final long[] costs = new long[WINDOW];
    private int cursor;
    private int samples;
    private long total;
    private double multiplier = 1;
    // 最近 128 刻已发放补偿的有符号前缀和。每服一份，查询任意齐射周期均为 O(1)。
    private final long[] grants = new long[129];
    private int grantIndex;
    private int grantCount;
    private long previousStart;
    private long compensated;
    private long recovered;
    private long granted;
    private long surplus;
    private int shortRun;
    private int normalRun;

    public void reset() {
        cursor = samples = grantIndex = grantCount = 0;
        grants[0] = 0;
        total = previousStart = compensated = recovered = granted = surplus = 0;
        shortRun = normalRun = 0;
        multiplier = 1;
    }

    /**
     * 只用相邻开始时间确认服务器真的在追赶。正常的刻间等待不会触发抵扣。
     * 记账单位是全服的补偿纳秒，不随弹数或玩家数放大。
     */
    public void begin(long start) {
        long interval = start - previousStart;
        previousStart = start;
        // 上刻实际给出的时间减去已经过去的时间。保留负数，避免慢刻造成的缺口
        // 被随后几个短刻抹掉，再次扣掉 12 刻均值已经抵消的部分。
        if (granted != 0 && interval > 0) {
            long net = surplus + granted - interval;
            surplus = Math.max(-40 * TICK, Math.min(40 * TICK, net));
        }
        boolean fast = interval > 0 && interval < TICK - 1_000_000L;
        if (fast || multiplier > 1 || interval > TICK + 1_000_000L) {
            normalRun = 0;
        } else if (++normalRun >= WINDOW) {
            compensated = surplus = 0;
            normalRun = 0;
        }
        if (compensated > 0) {
            if (fast) {
                recovered += TICK - interval;
                // 净多给时间已经扣掉慢刻缺口。确认追赶后停止沿用滞后的正倍率，
                // 否则瞬间卸载时仍会边追赶边增伤。
                if (++shortRun >= 4 && surplus > 0) {
                    // 1~2 ms 的连续追赶刻会在几十毫秒内跑完半秒以上的游戏进度。
                    // 普通追赶每刻至多抵半刻，极快追赶按实测间隔抵扣，至少保留 5%。
                    long limit = Math.max(TICK / 2, TICK - Math.max(interval, TICK / 20));
                    long debit = Math.min(Math.min(compensated, surplus), Math.min(recovered, limit));
                    compensated -= debit;
                    recovered -= debit;
                    multiplier = 1 - debit / (double) TICK;
                }
            } else {
                shortRun = 0;
                recovered = 0;
            }
        }
        if (multiplier > 1) {
            compensated = Math.min(40 * TICK, compensated + Math.round((multiplier - 1) * TICK));
        } else if (compensated == 0) {
            recovered = 0;
            shortRun = 0;
        }
        granted = samples < WARMUP ? 0 : Math.round(multiplier * TICK);
        if (granted != 0) {
            long sum = grants[grantIndex] + granted - TICK;
            if (++grantIndex == grants.length) grantIndex = 0;
            grants[grantIndex] = sum;
            if (grantCount < grants.length - 1) grantCount++;
        }
    }

    public void sample(long nanos) {
        if (nanos < 0) {
            reset();
            return;
        }
        long cost = Math.min(nanos, 4 * TICK);
        if (samples >= WINDOW) total -= costs[cursor];
        costs[cursor] = cost;
        total += cost;
        if (++cursor == WINDOW) cursor = 0;
        if (samples < WARMUP) samples++;
        if (samples < WARMUP || total <= WINDOW * TICK) {
            multiplier = 1;
            return;
        }

        // 一次明显变速且新刻速已经连续两刻相近，直接采用新速度。
        // 反复快慢交替时必须统计完整窗口，让追赶刻抵消相应的超时。
        int changes = 0;
        long peak = 0, second = 0;
        long previous = costs[cursor];
        for (int i = cursor, n = 0; n < WINDOW; n++) {
            long t = costs[i];
            if (Math.abs(t - previous) > TICK / 4) changes++;
            previous = t;
            if (t >= peak) {
                second = peak;
                peak = t;
            } else if (t > second) {
                second = t;
            }
            if (++i == WINDOW) i = 0;
        }

        long prior = costs[(cursor + WINDOW - 2) % WINDOW];
        if (changes == 1 && Math.abs(cost - prior) <= TICK / 8) {
            multiplier = Math.max(1, (cost + prior) / (2.0 * TICK));
        } else {
            // 用次高耗时限制孤立的尖峰，不改变重复慢刻在总耗时中的占比。
            multiplier = Math.max(1, (total - peak + second) / (WINDOW * (double) TICK));
        }
    }

    /** 一轮齐射只领取这段时间内的平均净补偿。追赶刻可以低于 1，不能逐刻截断负数。 */
    public double burstMultiplier(int period) {
        int count = Math.min(period, grantCount);
        if (count <= 0) return multiplier;
        int start = grantIndex - count;
        if (start < 0) start += grants.length;
        return 1 + (grants[grantIndex] - grants[start]) / (count * (double) TICK);
    }

    public double multiplier() {
        return multiplier;
    }
}
