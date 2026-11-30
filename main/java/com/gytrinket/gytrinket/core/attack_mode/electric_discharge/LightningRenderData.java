package com.gytrinket.gytrinket.core.attack_mode.electric_discharge;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LightningRenderData {
    /** 延申阶段占整个生命周期的比例：在 0.25 基础上将延申速度减慢 30%（0.25 / 0.70 ≈ 0.357） */
    public static final float EXTEND_FRACTION = 0.25f / 0.70f;
    /** 分支相对父通道在分叉节点处的初始宽度衰减系数（突出主放电通道的主导感） */
    private static final float BRANCH_WIDTH_RATIO = 0.50f;

    private final List<ElectricDischargeManager.LightningSegment> segments;
    public record Stroke(Vec3 start, Vec3 end, float startFraction, float endFraction,
                         float startWidthFactor, float endWidthFactor, int branchDepth) {}

    private final List<Stroke> strokes;
    private final long startTime;
    private final int duration;
    private final double totalLength;
    /** 主干（含最大触及距离）尺度，用于尺度不变的半径与泛光计算 */
    private final double mainReach;
    /** 本条闪电的确定性随机种子（用于微闪烁与电弧纹理区分） */
    private final float boltSeed;
    /** 自定义最大宽度，若 > 0 则覆盖自动计算。 */
    private final float maxWidthOverride;
    /** 延申阶段精确持续时间（tick，浮点保留亚刻精度） */
    private final float extendDuration;
    /** 填满后消退精确持续时间（tick） */
    private final float fadeDuration;
    /** 延申阶段持续时间（整数 tick，兼容既有接口） */
    private final int extendTicks;
    /** 填满后消退持续时间（整数 tick，兼容既有接口） */
    private final int fadeTicks;

    public LightningRenderData(List<ElectricDischargeManager.LightningSegment> segments, long startTime, int duration, double totalLength) {
        this(segments, startTime, duration, totalLength, -1.0f);
    }

    public LightningRenderData(List<ElectricDischargeManager.LightningSegment> segments, long startTime, int duration, double totalLength, float maxWidthOverride) {
        this.segments = List.copyOf(segments);
        Prepared prepared = prepare(this.segments);
        this.strokes = prepared.strokes;
        this.mainReach = prepared.reach;
        this.startTime = startTime;
        this.duration = Math.max(2, duration);
        this.totalLength = totalLength;
        this.maxWidthOverride = maxWidthOverride;
        this.boltSeed = computeBoltSeed(this.segments, startTime);
        this.extendDuration = Math.max(0.5f, Math.min(this.duration - 0.5f, this.duration * EXTEND_FRACTION));
        this.fadeDuration = Math.max(0.5f, this.duration - this.extendDuration);
        this.extendTicks = Math.max(1, Math.min(this.duration - 1, Math.round(this.extendDuration)));
        this.fadeTicks = Math.max(1, this.duration - this.extendTicks);
    }

    private record Prepared(List<Stroke> strokes, double reach) {}

    private static float computeBoltSeed(List<ElectricDischargeManager.LightningSegment> segments, long startTime) {
        long hash = startTime * 0x9E3779B97F4A7C15L;
        if (!segments.isEmpty()) {
            Vec3 p = segments.get(0).end();
            hash ^= Double.doubleToLongBits(p.x) * 31L
                    ^ Double.doubleToLongBits(p.y) * 131L
                    ^ Double.doubleToLongBits(p.z) * 521L;
        }
        hash ^= (hash >>> 33);
        hash *= 0xff51afd7ed558ccdL;
        hash ^= (hash >>> 33);
        return (Math.abs(hash % 10000L)) / 10000.0f;
    }

    // Branches start when the pulse reaches their attachment point on the parent path.
    // All path lengths, branch depths, and taper factors are camera-independent.
    private static Prepared prepare(List<ElectricDischargeManager.LightningSegment> segments) {
        if (segments.isEmpty()) return new Prepared(List.of(), 0.0);
        var origin = segments.get(0).start();
        int count = segments.size();
        double[] starts = new double[count], lengths = new double[count];
        Map<Vec3, Double> distanceAtNode = new HashMap<>();
        double reach = 0.0;
        for (int i = 0; i < count; i++) {
            var segment = segments.get(i);
            lengths[i] = segment.start().distanceTo(segment.end());
            Double known = distanceAtNode.get(segment.start());
            starts[i] = known != null ? known : origin.distanceTo(segment.start());
            double end = starts[i] + lengths[i];
            distanceAtNode.putIfAbsent(segment.start(), starts[i]);
            distanceAtNode.putIfAbsent(segment.end(), end);
            reach = Math.max(reach, end);
        }
        if (!(reach > 0)) return new Prepared(List.of(), 0.0);

        Map<Vec3, Integer> depthAtNode = new HashMap<>();
        Map<Vec3, Float> widthAtNode = new HashMap<>();

        List<Stroke> result = new ArrayList<>(count);
        for (int first = 0; first < count; ) {
            int limit = first + 1;
            double chainLength = lengths[first];
            while (limit < count && segments.get(limit).start().distanceToSqr(segments.get(limit - 1).end()) <= 1e-12) {
                chainLength += lengths[limit++];
            }

            Vec3 chainStart = segments.get(first).start();
            int branchDepth;
            float rootWidth;
            if (first == 0) {
                branchDepth = 0;
                rootWidth = 1.0f;
            } else {
                Integer parentDepth = depthAtNode.get(chainStart);
                branchDepth = parentDepth != null ? parentDepth + 1 : 1;
                Float parentWidth = widthAtNode.get(chainStart);
                float fallbackWidth = taperMain(starts[first] / reach);
                rootWidth = (parentWidth != null ? parentWidth : fallbackWidth) * BRANCH_WIDTH_RATIO;
            }

            double position = 0;
            for (int i = first; i < limit; i++) {
                if (lengths[i] <= 1e-4) continue;
                var segment = segments.get(i);
                double f0 = chainLength > 1e-6 ? position / chainLength : 0.0;
                position += lengths[i];
                double f1 = chainLength > 1e-6 ? position / chainLength : 1.0;

                float startWidth = branchDepth == 0
                        ? rootWidth * taperMain(f0)
                        : rootWidth * taperBranch(f0);
                float endWidth = branchDepth == 0
                        ? rootWidth * taperMain(f1)
                        : rootWidth * taperBranch(f1);

                depthAtNode.putIfAbsent(segment.start(), branchDepth);
                depthAtNode.putIfAbsent(segment.end(), branchDepth);
                widthAtNode.putIfAbsent(segment.start(), startWidth);
                widthAtNode.putIfAbsent(segment.end(), endWidth);

                result.add(new Stroke(segment.start(), segment.end(),
                        (float) (starts[i] / reach),
                        (float) ((starts[i] + lengths[i]) / reach),
                        startWidth, endWidth, branchDepth));
            }
            first = limit;
        }
        return new Prepared(List.copyOf(result), reach);
    }

    /** 主干宽度衰减：上中段饱满有力，向末端收束为锐利电针 */
    private static float taperMain(double fraction) {
        double f = Mth.clamp(fraction, 0.0, 1.0);
        return (float) (1.0 - 0.92 * Math.pow(f, 0.78));
    }

    /** 分支宽度衰减：从分叉根部利落收细到尖端电丝 */
    private static float taperBranch(double fraction) {
        double f = Mth.clamp(fraction, 0.0, 1.0);
        return (float) (0.06 + 0.94 * Math.pow(1.0 - f, 0.78));
    }

    public List<Stroke> getStrokes() {
        return strokes;
    }

    public List<ElectricDischargeManager.LightningSegment> getSegments() {
        return segments;
    }

    public long getStartTime() {
        return startTime;
    }

    public int getDuration() {
        return duration;
    }

    public double getTotalLength() {
        return totalLength;
    }

    public double getMainReach() {
        return mainReach > 0 ? mainReach : totalLength;
    }

    public float getBoltSeed() {
        return boltSeed;
    }

    public float getMaxWidthOverride() {
        return maxWidthOverride;
    }

    public float getExtendDuration() {
        return extendDuration;
    }

    public float getFadeDuration() {
        return fadeDuration;
    }

    public int getExtendTicks() {
        return extendTicks;
    }

    public int getFadeTicks() {
        return fadeTicks;
    }

    public boolean isExpired(long currentTime) {
        return currentTime - startTime >= duration;
    }

    public float getProgress(long currentTime) {
        return Math.min((float) (currentTime - startTime) / duration, 1.0f);
    }
}
