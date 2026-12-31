package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 蓝龙（Glaucus）纯数学三维运动学、体节缩放与立体转向辅助类。
 * <p>
 * 完整还原《新星漂移》（Nova Drift）的 28 节体节缩放曲线、节段嵌套步距、前后两对悬浮鳍与
 * 鳍刺分布参数，并将平面蛇形追击/盘绕/冲锋扩展为带俯仰限幅、过弯滚转倾斜（banking）和
 * 离地高度自适应的三维空间飞行运动学。
 */
public final class GlaucusKinematics {

    /** 《新星漂移》原版体节数量（seg_0 .. seg_27） */
    public static final int SEGMENT_COUNT = 28;

    /** 整体世界缩放：在 1.656x 基础上再放大 50%（2.484x），全长约 38.9 格、前鳍翼展约 25.5 格 */
    public static final float WORLD_SCALE = 2.484F;

    /** 1:1 模型基准嵌套步距（13.5 模型单位 = 13.5/16 格，对应原版 sGlaucusSegment 0.588 嵌套比） */
    public static final float BASE_STEP_MODEL_UNITS = 13.5F;

    /** 头部相对峰值体节（seg_7）的缩放比例 */
    public static final float HEAD_SCALE = 0.78F;

    /** 模型头部的前缘朝 -Z，Y 向下。 */
    public static Vec3 mouthPosition(Vec3 head, float yaw, float pitch, float roll, float headScale) {
        double unit = headScale / 16.0D;
        Vec3 offset = new Vec3(0.0D, -2.0D * unit, -14.0D * unit)
                .zRot(-roll * Mth.DEG_TO_RAD)
                .xRot(pitch * Mth.DEG_TO_RAD)
                .yRot((180.0F - yaw) * Mth.DEG_TO_RAD);
        return head.add(offset);
    }

    /** 头部中心位于 seg_0 前方的模型单位偏移 */
    public static final float HEAD_FORWARD_OFFSET_UNITS = 10.5F;

    /** 前鳍附着体节（round(28 * 0.06) = 2） */
    public static final int FORE_FIN_SEGMENT = 2;
    /** 后鳍附着体节（round(28 * 0.27) = 8） */
    public static final int HIND_FIN_SEGMENT = 8;

    /** 鳍圆盘外甲半径（模型单位）与鳍刺悬浮安装半径（保留清晰磁悬浮空隙） */
    public static final float FIN_DISC_OUTER_RADIUS_UNITS = 10.0F;
    public static final float FIN_FINGER_MOUNT_RADIUS_UNITS = 13.4F;

    public static final float FORE_FIN_SCALE = 1.16F;
    public static final float HIND_FIN_SCALE = 0.76F;

    public static final float[] FORE_FINGER_SCALES = {
            0.68F, 0.94F, 1.14F, 1.26F, 1.28F, 1.20F, 1.04F, 0.86F, 0.66F
    };
    public static final float[] HIND_FINGER_SCALES = {
            0.54F, 0.74F, 0.86F, 0.84F, 0.70F, 0.52F
    };

    /** 最大三维俯仰角（度），防止在立体空间急升/急降时体节出现垂直折断或翻转 */
    public static final float MAX_PITCH_DEG = 56.0F;
    /** 转向滚转倾斜上限（度），增强空中游弋的立体生物质感 */
    public static final float MAX_ROLL_DEG = 42.0F;
    /** 悬浮鳍上下摆动（继承滚转倾角与动作微拱变化）缩放倍率（较基准弱化 30%） */
    public static final float FIN_VERTICAL_SWING_SCALE = 0.70F;

    /** 预计算的 28 节相对缩放（seg_7 归一化为 1.000） */
    private static final float[] REL_SCALES = new float[SEGMENT_COUNT];
    /** 预计算的 28 节段间步距（世界方块单位） */
    private static final float[] STEP_BLOCKS = new float[SEGMENT_COUNT];

    static {
        double n = SEGMENT_COUNT;
        double peak = n * 0.25D;       // 7.0
        double denom = 4.0D * peak;    // 28.0
        double slope = 0.00275D * n;   // 0.077
        double exp = 1.175D;

        double[] raw = new double[SEGMENT_COUNT];
        for (int i = 0; i < SEGMENT_COUNT; i++) {
            double s = 1.0D + slope * (0.5D * n - Math.abs(peak - i));
            if (i > peak) {
                s = s - (0.5D * s * Math.pow(i - peak, exp)) / denom;
            }
            raw[i] = s;
        }
        double peakVal = raw[(int) Math.round(peak)];
        for (int i = 0; i < SEGMENT_COUNT; i++) {
            float rel = (float) (raw[i] / peakVal);
            REL_SCALES[i] = rel;
            STEP_BLOCKS[i] = (BASE_STEP_MODEL_UNITS / 16.0F) * WORLD_SCALE * rel;
        }
    }

    private GlaucusKinematics() {
    }

    /** 返回第 i 节（0..27）相对峰值体节 seg_7 的缩放比例（0.7406 -> 1.0000 -> 0.1027） */
    public static float segmentRelScale(int index) {
        return REL_SCALES[Mth.clamp(index, 0, SEGMENT_COUNT - 1)];
    }

    /** 返回第 i 节与前一节之间的精确世界间距（方块） */
    public static float segmentStepBlocks(int index) {
        return STEP_BLOCKS[Mth.clamp(index, 0, SEGMENT_COUNT - 1)];
    }

    /** 返回头部中心到 seg_0 的精确世界间距（方块） */
    public static float headToFirstSegmentBlocks() {
        return (HEAD_FORWARD_OFFSET_UNITS / 16.0F) * WORLD_SCALE;
    }

    /** 返回整条 28 节体链（头部至尾尖）的总弧长（方块） */
    public static double totalChainLengthBlocks() {
        double total = headToFirstSegmentBlocks();
        for (int i = 1; i < SEGMENT_COUNT; i++) {
            total += segmentStepBlocks(i);
        }
        return total;
    }

    /** 蓝龙受击部位类别（对齐《新星漂移》oGlaucus / oGlaucusSegment / oEnemySegmentFin / oEnemySegmentFinger） */
    public enum PartKind {
        HEAD,
        SEGMENT,
        FIN_PALM,
        FIN_FINGER
    }

    /** 《新星漂移》体节单体受击倍率衰减基数（oGlaucus_Other_10：seg_0 = 0.88，每向尾一节乘以 0.88） */
    public static final double SEGMENT_SINGLE_DAMAGE_DECAY = 0.88D;
    /** 《新星漂移》体节范围受击相对单体受击的倍率（oGlaucus_Other_10：enemyAreaDamageTaken = enemySingleDamageTaken * 0.3） */
    public static final double SEGMENT_AREA_DAMAGE_RATIO = 0.30D;

    /**
     * 蓝龙各部位受击倍率：
     * <ul>
     *   <li>头部（{@code oGlaucus}）：单体 1.00，范围 1.00（仅头部受范围伤害全额）；</li>
     *   <li>28 节体节（{@code oGlaucusSegment}, 0..27）：单体 {@code 0.88^(i+1)}，范围 {@code 0.30 * 0.88^(i+1)}；</li>
     *   <li>悬浮鳍盘（{@code oEnemySegmentFin}）：单体 1.00，范围 {@code 0.30}；</li>
     *   <li>悬浮鳍刺（{@code oEnemySegmentFinger}）：生成时继承所附着体节（前鳍 seg_2 / 后鳍 seg_8），
     *       前鳍刺单体 {@code 0.88^3 ≈ 0.6815} / 范围 {@code 0.2044}，后鳍刺单体 {@code 0.88^9 ≈ 0.3165} / 范围 {@code 0.0949}。</li>
     * </ul>
     */
    public static float damageMultiplierForPart(PartKind kind, int segmentIndex, boolean areaDamage) {
        return switch (kind) {
            case HEAD -> 1.0F;
            case FIN_PALM -> (float) (areaDamage ? SEGMENT_AREA_DAMAGE_RATIO : 1.0D);
            case SEGMENT, FIN_FINGER -> {
                int idx = Mth.clamp(segmentIndex, 0, SEGMENT_COUNT - 1);
                double single = Math.pow(SEGMENT_SINGLE_DAMAGE_DECAY, idx + 1);
                yield (float) (areaDamage ? single * SEGMENT_AREA_DAMAGE_RATIO : single);
            }
        };
    }

    /**
     * 蓝龙同刻范围伤害保护状态机（仅在本刻生效，跨刻自动重置）：
     * <ul>
     *   <li>静态范围伤害（含所有爆炸伤害）首次命中即按范围倍率结算，并在本刻拦截同一伤害源对其他部件的重复命中；</li>
     *   <li>非静态范围伤害在同刻命中第 2 个不同部件时，该伤害源<b>仅在本刻</b>视为范围伤害并触发同刻范围保护；</li>
     *   <li>同一伤害源同刻命中同一部件不会误判为范围伤害；下一刻所有动态标记清空。</li>
     * </ul>
     */
    public static final class AreaDamageGuard {
        public record Decision(boolean blocked, boolean areaDamage) {
        }

        private static final class SourceState {
            final Set<Integer> seenPartIds = new HashSet<>(4);
            boolean areaDamage;
            boolean hurtApplied;
        }

        private int currentTick = Integer.MIN_VALUE;
        private final Map<Object, SourceState> records = new HashMap<>();

        public Decision evaluateHit(int tick, Object sourceKey, int partId, boolean staticallyAreaDamage) {
            if (tick != this.currentTick) {
                this.records.clear();
                this.currentTick = tick;
            }
            SourceState state = this.records.computeIfAbsent(sourceKey, ignored -> new SourceState());
            state.seenPartIds.add(partId);
            if (staticallyAreaDamage || state.seenPartIds.size() > 1) {
                state.areaDamage = true;
            }
            if (state.areaDamage && state.hurtApplied) {
                return new Decision(true, true);
            }
            return new Decision(false, state.areaDamage);
        }

        public void recordHurtApplied(int tick, Object sourceKey, boolean applied) {
            if (!applied || tick != this.currentTick) {
                return;
            }
            SourceState state = this.records.get(sourceKey);
            if (state != null) {
                state.hurtApplied = true;
            }
        }
    }

    /** 兼容旧签名的单体受击倍率查询（segmentIndex &lt; 0 视为头部） */
    public static float damageMultiplierForPart(int segmentIndex) {
        return damageMultiplierForPart(segmentIndex < 0 ? PartKind.HEAD : PartKind.SEGMENT, segmentIndex, false);
    }

    /** 单个节点的三维位置与欧拉姿态（含上一刻快照供 partialTick 插值） */
    public static final class NodePose {
        public double x, y, z;
        public double prevX, prevY, prevZ;
        public float yaw, pitch, roll;
        public float prevYaw, prevPitch, prevRoll;

        public void snapTo(double x, double y, double z, float yaw, float pitch, float roll) {
            this.x = this.prevX = x;
            this.y = this.prevY = y;
            this.z = this.prevZ = z;
            this.yaw = this.prevYaw = yaw;
            this.pitch = this.prevPitch = pitch;
            this.roll = this.prevRoll = roll;
        }

        public void recordPrev() {
            this.prevX = this.x;
            this.prevY = this.y;
            this.prevZ = this.z;
            this.prevYaw = this.yaw;
            this.prevPitch = this.pitch;
            this.prevRoll = this.roll;
        }

        public Vec3 pos() {
            return new Vec3(x, y, z);
        }

        public Vec3 velocity() {
            return new Vec3(x - prevX, y - prevY, z - prevZ);
        }

        public Vec3 lerpPos(float partialTick) {
            return new Vec3(
                    Mth.lerp(partialTick, prevX, x),
                    Mth.lerp(partialTick, prevY, y),
                    Mth.lerp(partialTick, prevZ, z)
            );
        }

        public float lerpYaw(float partialTick) {
            return Mth.rotLerp(partialTick, prevYaw, yaw);
        }

        public float lerpPitch(float partialTick) {
            return Mth.lerp(partialTick, prevPitch, pitch);
        }

        public float lerpRoll(float partialTick) {
            return Mth.lerp(partialTick, prevRoll, roll);
        }
    }

    /** 初始化整条 28 节体链（沿初始朝向向后自然伸展） */
    public static void initChain(NodePose[] segments, double headX, double headY, double headZ, float headYawDeg) {
        double rad = headYawDeg * Mth.DEG_TO_RAD;
        // Minecraft yaw=0 朝向 +Z，因此向后（尾部方向）为 (+sin(yaw), 0, -cos(yaw))
        double backX = Math.sin(rad);
        double backZ = -Math.cos(rad);
        double dist = headToFirstSegmentBlocks();
        for (int i = 0; i < segments.length; i++) {
            if (segments[i] == null) {
                segments[i] = new NodePose();
            }
            if (i > 0) {
                dist += segmentStepBlocks(i);
            }
            segments[i].snapTo(headX + backX * dist, headY, headZ + backZ * dist, headYawDeg, 0.0F, 0.0F);
        }
    }

    // 每条轨迹独占暂存区。采样、切线和曲率每步都会完整写入，重置轨迹时无需清零。
    private static final class ChainScratch {
        final double[] arcLengths, sampleX, sampleY, sampleZ, trailBackX, trailBackY, trailBackZ;
        final double[] rawCurv, cumSignedYaw, curvStress;
        final double[] tmpDir = new double[3];

        ChainScratch(int n) {
            arcLengths = new double[n];
            double total = headToFirstSegmentBlocks();
            for (int i = 0; i < n; i++) {
                if (i > 0) total += segmentStepBlocks(i);
                arcLengths[i] = total;
            }
            sampleX = new double[n];
            sampleY = new double[n];
            sampleZ = new double[n];
            trailBackX = new double[n];
            trailBackY = new double[n];
            trailBackZ = new double[n];
            rawCurv = new double[n];
            cumSignedYaw = new double[n];
            curvStress = new double[n];
        }
    }

    /**
     * 头部三维历史轨迹环形缓冲：
     * 按精确累计弧长重采样 28 节体节位置，避免大角度紧致盘旋时纯距离拖链向圆心塌缩，
     * 彻底杜绝中段“断点体节大幅度旋转、尾部体节基本不动”的问题。
     */
    public static final class TrailHistory {
        private ChainScratch scratch;

        private ChainScratch scratch(int n) {
            if (scratch == null || scratch.arcLengths.length != n) scratch = new ChainScratch(n);
            return scratch;
        }

        private static final int CAPACITY = 256;
        private final double[] xs = new double[CAPACITY];
        private final double[] ys = new double[CAPACITY];
        private final double[] zs = new double[CAPACITY];
        private int headIdx = -1;
        private int count = 0;

        public void resetLinear(double headX, double headY, double headZ, float headYawDeg) {
            this.headIdx = -1;
            this.count = 0;
            double rad = headYawDeg * Mth.DEG_TO_RAD;
            double backX = Math.sin(rad);
            double backZ = -Math.cos(rad);
            double tailLen = totalChainLengthBlocks() + 8.0D;
            pushPoint(headX + backX * tailLen, headY, headZ + backZ * tailLen);
            pushPoint(headX, headY, headZ);
        }

        public void recordHead(double headX, double headY, double headZ) {
            recordHeadAndStep(headX, headY, headZ);
        }

        /** 记录头部新位置并返回本刻三维位移步长（未移动或极小抖动时返回 0） */
        public double recordHeadAndStep(double headX, double headY, double headZ) {
            if (this.count == 0) {
                pushPoint(headX, headY, headZ);
                return 0.0D;
            }
            double dx = headX - this.xs[this.headIdx];
            double dy = headY - this.ys[this.headIdx];
            double dz = headZ - this.zs[this.headIdx];
            double distSqr = dx * dx + dy * dy + dz * dz;
            if (distSqr < 1.0E-6D) {
                return 0.0D;
            }
            pushPoint(headX, headY, headZ);
            return Math.sqrt(distSqr);
        }

        private void pushPoint(double x, double y, double z) {
            this.headIdx = (this.headIdx + 1) % CAPACITY;
            this.xs[this.headIdx] = x;
            this.ys[this.headIdx] = y;
            this.zs[this.headIdx] = z;
            if (this.count < CAPACITY) {
                this.count++;
            }
        }

        /** 按单调递增的累计弧长数组一次性采样整条体链的三维轨迹位置 */
        void sampleSegments(double[] arcLengths, double[] outX, double[] outY, double[] outZ, float fallbackYawDeg) {
            if (this.count == 0) {
                return;
            }
            double rad = fallbackYawDeg * Mth.DEG_TO_RAD;
            double fallbackBackX = Math.sin(rad);
            double fallbackBackZ = -Math.cos(rad);

            int segPtr = 0;
            double accum = 0.0D;
            int currIdx = this.headIdx;
            double lastDirX = fallbackBackX;
            double lastDirY = 0.0D;
            double lastDirZ = fallbackBackZ;

            for (int step = 1; step < this.count && segPtr < arcLengths.length; step++) {
                int prevIdx = (currIdx - 1 + CAPACITY) % CAPACITY;
                double dx = this.xs[prevIdx] - this.xs[currIdx];
                double dy = this.ys[prevIdx] - this.ys[currIdx];
                double dz = this.zs[prevIdx] - this.zs[currIdx];
                double segLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (segLen > 1.0E-6D) {
                    lastDirX = dx / segLen;
                    lastDirY = dy / segLen;
                    lastDirZ = dz / segLen;
                    while (segPtr < arcLengths.length && accum + segLen >= arcLengths[segPtr]) {
                        double t = (arcLengths[segPtr] - accum) / segLen;
                        outX[segPtr] = this.xs[currIdx] + dx * t;
                        outY[segPtr] = this.ys[currIdx] + dy * t;
                        outZ[segPtr] = this.zs[currIdx] + dz * t;
                        segPtr++;
                    }
                    accum += segLen;
                }
                currIdx = prevIdx;
            }

            // 轨迹不足总身长时沿末段切线平滑外推
            while (segPtr < arcLengths.length) {
                double extra = Math.max(0.0D, arcLengths[segPtr] - accum);
                outX[segPtr] = this.xs[currIdx] + lastDirX * extra;
                outY[segPtr] = this.ys[currIdx] + lastDirY * extra;
                outZ[segPtr] = this.zs[currIdx] + lastDirZ * extra;
                segPtr++;
            }
        }
    }

    // 弹性曲率自适应拉绳体链参数（兼顾传统拉绳的切弯甩尾灵动感与大角度紧致盘旋防塌缩）
    private static final double CHAIN_CURV_LOW_DEG_PER_BLOCK = 4.5D;
    private static final double CHAIN_CURV_HIGH_DEG_PER_BLOCK = 15.0D;
    private static final double CHAIN_BASE_GUIDE_WEIGHT = 0.015D;
    private static final double CHAIN_MAX_CURV_GUIDE_WEIGHT = 0.42D;
    private static final double CHAIN_MAX_TOTAL_GUIDE_WEIGHT = 0.58D;
    private static final double CHAIN_WHIP_INERTIA = 0.14D;
    private static final double CHAIN_MAX_BEND_DEG = 36.0D;
    private static final double CHAIN_MAX_BEND_COS = Math.cos(Math.toRadians(CHAIN_MAX_BEND_DEG));
    private static final double BEND_ASSIST_START_COS = Math.cos(Math.toRadians(26.0D));
    private static final double BEND_ASSIST_END_COS = Math.cos(Math.toRadians(58.0D));
    /** 移动时体链非谐波游弋摆动（侧向/垂向微抖）基础幅度（较原 0.065 / 0.022 弱化 30%） */
    public static final double CHAIN_WAVE_LATERAL_AMPLITUDE = 0.065D * 0.70D;
    public static final double CHAIN_WAVE_VERTICAL_AMPLITUDE = 0.022D * 0.70D;

    /**
     * 弹性曲率自适应逐节拉绳推进 28 节体链：
     * <ul>
     *   <li>直飞、宽半径绕飞与 S 形折返时以逐节拉绳 + 轻度甩尾惯性为主导，完整保留自然切弯、
     *       耦合行波摆动与严格节距锁定带来的灵动生物质感；</li>
     *   <li>进入大角度紧致盘旋（如 Conglobulate 初期）或急弯折返时，根据头部轨迹自身的局部三维曲率与
     *       持续同向累积转角平滑介入轨迹切线引导（无阈值回弹抖动），并配合相邻节最大折角限幅，
     *       彻底杜绝纯拉绳向圆心塌缩导致的中后段折断、断点剧烈旋转与尾部停滞。</li>
     * </ul>
     */
    public static void stepChainAlongTrail(TrailHistory trail,
                                           NodePose[] segments,
                                           double headX, double headY, double headZ,
                                           float headYawDeg, float headPitchDeg, float headRollDeg,
                                           float ageTicks, float waveAmplitude) {
        double headStep = trail.recordHeadAndStep(headX, headY, headZ);

        int n = segments.length;
        ChainScratch work = trail.scratch(n);
        double[] arcLengths = work.arcLengths;
        double[] sampleX = work.sampleX;
        double[] sampleY = work.sampleY;
        double[] sampleZ = work.sampleZ;
        trail.sampleSegments(arcLengths, sampleX, sampleY, sampleZ, headYawDeg);

        // 头部三维向后基准单位向量（由前指向后，与体链伸展方向一致）
        double hYawRad = headYawDeg * Mth.DEG_TO_RAD;
        double hPitchRad = Mth.clamp(headPitchDeg, -MAX_PITCH_DEG, MAX_PITCH_DEG) * Mth.DEG_TO_RAD;
        double cosHP = Math.cos(hPitchRad);
        double headBackX = Math.sin(hYawRad) * cosHP;
        double headBackY = Math.sin(hPitchRad);
        double headBackZ = -Math.cos(hYawRad) * cosHP;

        // 1. 预计算沿头部历史轨迹的逐节单位向后切线（与节距尺度无关，尾尖短节亦稳定无翻转）
        double[] trailBackX = work.trailBackX;
        double[] trailBackY = work.trailBackY;
        double[] trailBackZ = work.trailBackZ;
        for (int i = 0; i < n; i++) {
            double p0x = (i == 0) ? headX : sampleX[i - 1];
            double p0y = (i == 0) ? headY : sampleY[i - 1];
            double p0z = (i == 0) ? headZ : sampleZ[i - 1];
            double dx = sampleX[i] - p0x;
            double dy = sampleY[i] - p0y;
            double dz = sampleZ[i] - p0z;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len > 1.0E-6D) {
                double inv = 1.0D / len;
                trailBackX[i] = dx * inv;
                trailBackY[i] = dy * inv;
                trailBackZ[i] = dz * inv;
            } else if (i == 0) {
                trailBackX[i] = headBackX;
                trailBackY[i] = headBackY;
                trailBackZ[i] = headBackZ;
            } else {
                trailBackX[i] = trailBackX[i - 1];
                trailBackY[i] = trailBackY[i - 1];
                trailBackZ[i] = trailBackZ[i - 1];
            }
        }

        // 2. 计算与体节长度无关的局部三维曲率（度/格）与持续同向累积偏航角
        //    S 弯中左右转向相互抵消，体链保持极高拉绳自由度；持续紧致同向盘旋时累积转角平滑升高，防止尾链塌缩
        double[] rawCurv = work.rawCurv;
        double[] cumSignedYaw = work.cumSignedYaw;
        double accSignedYaw = 0.0D;
        double prevTrailYaw = Math.toDegrees(Mth.atan2(headBackX, -headBackZ));
        for (int i = 0; i < n; i++) {
            double pbx = (i == 0) ? headBackX : trailBackX[i - 1];
            double pby = (i == 0) ? headBackY : trailBackY[i - 1];
            double pbz = (i == 0) ? headBackZ : trailBackZ[i - 1];
            double dot = Mth.clamp(pbx * trailBackX[i] + pby * trailBackY[i] + pbz * trailBackZ[i], -1.0D, 1.0D);
            double angDeg = Math.toDegrees(Math.acos(dot));
            double prevStep = (i == 0) ? headToFirstSegmentBlocks() : segmentStepBlocks(i - 1);
            double currStep = (i == 0) ? headToFirstSegmentBlocks() : segmentStepBlocks(i);
            double span = Math.max(0.25D, 0.5D * (prevStep + currStep));
            rawCurv[i] = angDeg / span;

            double trailYaw = Math.toDegrees(Mth.atan2(trailBackX[i], -trailBackZ[i]));
            accSignedYaw += Mth.wrapDegrees(trailYaw - prevTrailYaw);
            cumSignedYaw[i] = Math.abs(accSignedYaw);
            prevTrailYaw = trailYaw;
        }

        // 3. 沿脊柱平滑曲率包络（纯轨迹前馈，不与体节当前位置形成闭环，彻底避免阈值回弹抖动）
        double[] curvStress = work.curvStress;
        double runningEnv = 0.0D;
        for (int i = 0; i < n; i++) {
            double acc = 0.0D;
            double wSum = 0.0D;
            int kStart = Math.max(0, i - 2);
            int kEnd = Math.min(n - 1, i + 2);
            for (int k = kStart; k <= kEnd; k++) {
                double w = 1.0D - 0.25D * Math.abs(k - i);
                acc += rawCurv[k] * w;
                wSum += w;
            }
            double localCurv = acc / wSum;
            runningEnv = Math.max(localCurv, runningEnv * 0.94D);
            double cStress = smoothstep01(CHAIN_CURV_LOW_DEG_PER_BLOCK, CHAIN_CURV_HIGH_DEG_PER_BLOCK, runningEnv);
            double coilStress = smoothstep01(130.0D, 270.0D, cumSignedYaw[i])
                    * smoothstep01(3.8D, 8.8D, runningEnv);
            curvStress[i] = Math.max(cStress, coilStress * 0.85D);
        }

        // 头部减速或悬停（如 Venom 蓄力喷吐）时减弱轨迹拉回，让身体在空中自然柔和摆动而不僵硬锁轨
        double moveScale = Mth.clamp(headStep / 0.42D, 0.12D, 1.0D);
        double inertiaMoveScale = Mth.clamp(headStep / 0.35D, 0.0D, 1.0D);

        double parentX = headX;
        double parentY = headY;
        double parentZ = headZ;
        float parentYaw = headYawDeg;
        float parentRoll = Mth.clamp(headRollDeg, -MAX_ROLL_DEG, MAX_ROLL_DEG);
        double parentBackX = headBackX;
        double parentBackY = headBackY;
        double parentBackZ = headBackZ;
        double[] tmpDir = work.tmpDir;

        for (int i = 0; i < n; i++) {
            NodePose seg = segments[i];
            // 在 recordPrev 之前读取上一刻位移，用于轻量阻尼甩尾惯性
            double vx = seg.x - seg.prevX;
            double vy = seg.y - seg.prevY;
            double vz = seg.z - seg.prevZ;
            seg.recordPrev();

            double targetDist = (i == 0) ? headToFirstSegmentBlocks() : segmentStepBlocks(i);
            double stress = curvStress[i];

            // 4. 逐节拉绳预测位置：正常游弋叠加轻度尾部惯性，紧致盘旋或静止时自动衰减归零
            double predX = seg.x;
            double predY = seg.y;
            double predZ = seg.z;
            if (inertiaMoveScale > 0.01D) {
                double vLen = Math.sqrt(vx * vx + vy * vy + vz * vz);
                double maxV = Math.min(0.55D, headStep * 1.15D);
                if (vLen > maxV && vLen > 1.0E-6D) {
                    double scale = maxV / vLen;
                    vx *= scale;
                    vy *= scale;
                    vz *= scale;
                }
                double inertiaWeight = CHAIN_WHIP_INERTIA * inertiaMoveScale
                        * (0.25D + 0.75D * (i / (double) SEGMENT_COUNT))
                        * (1.0D - 0.85D * stress);
                predX += vx * inertiaWeight;
                predY += vy * inertiaWeight;
                predZ += vz * inertiaWeight;
            }

            double rdx = predX - parentX;
            double rdy = predY - parentY;
            double rdz = predZ - parentZ;
            double rLen = Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz);
            double ropeDirX, ropeDirY, ropeDirZ;
            if (rLen > 1.0E-5D) {
                double inv = 1.0D / rLen;
                ropeDirX = rdx * inv;
                ropeDirY = rdy * inv;
                ropeDirZ = rdz * inv;
            } else {
                ropeDirX = parentBackX;
                ropeDirY = parentBackY;
                ropeDirZ = parentBackZ;
            }

            // 5. 曲率自适应球面插值：宽弯几乎纯拉绳，紧致盘旋平滑融入轨迹切线防塌缩，大折角时额外助推防折断
            double bendDot = Mth.clamp(parentBackX * ropeDirX + parentBackY * ropeDirY + parentBackZ * ropeDirZ, -1.0D, 1.0D);
            // 平缓转弯时辅助权重恒为零，只有过渡带需要求反余弦。
            double bendAssist = bendDot >= BEND_ASSIST_START_COS ? 0.0D
                    : bendDot <= BEND_ASSIST_END_COS ? 0.36D
                    : smoothstep01(26.0D, 58.0D, Math.toDegrees(Math.acos(bendDot))) * 0.36D;

            double guideW = (CHAIN_BASE_GUIDE_WEIGHT + (CHAIN_MAX_CURV_GUIDE_WEIGHT - CHAIN_BASE_GUIDE_WEIGHT) * stress)
                    * moveScale;
            guideW = Mth.clamp(Math.max(guideW, bendAssist), 0.0D, CHAIN_MAX_TOTAL_GUIDE_WEIGHT);

            slerpUnit(ropeDirX, ropeDirY, ropeDirZ,
                    trailBackX[i], trailBackY[i], trailBackZ[i],
                    guideW, tmpDir);

            // 6. 相邻节最大折角柔性限幅（保证即使瞬间大转弯也不出现折断）
            clampAngleToRef(tmpDir[0], tmpDir[1], tmpDir[2],
                    parentBackX, parentBackY, parentBackZ,
                    tmpDir);

            // 7. 垂直俯仰角限幅
            clampPitchDirection(tmpDir[0], tmpDir[1], tmpDir[2], parentYaw, tmpDir);
            double dirX = tmpDir[0];
            double dirY = tmpDir[1];
            double dirZ = tmpDir[2];

            // 8. 耦合行波蛇形摆动（作用于方向再锁距，波沿体链自然传递且不破坏节距；紧致盘旋时柔和收敛）
            if (waveAmplitude > 0.001F) {
                float phase = ageTicks * 0.20F - i * 0.34F;
                double weight = (0.25D + 0.75D * (i / (double) SEGMENT_COUNT)) * waveAmplitude * (1.0D - 0.45D * stress);
                double lateral = Math.sin(phase) * CHAIN_WAVE_LATERAL_AMPLITUDE * weight;
                double vertical = Math.cos(phase * 0.7F) * CHAIN_WAVE_VERTICAL_AMPLITUDE * weight;
                double hLen = Math.max(1.0E-4D, Math.sqrt(dirX * dirX + dirZ * dirZ));
                double rightX = -dirZ / hLen;
                double rightZ = dirX / hLen;
                dirX += rightX * lateral;
                dirY += vertical;
                dirZ += rightZ * lateral;
                double reLen = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
                if (reLen > 1.0E-6D) {
                    dirX /= reLen;
                    dirY /= reLen;
                    dirZ /= reLen;
                }
            }

            // 9. 严格锁定体节间距，保证晶甲鳞节始终紧密咬合
            seg.x = parentX + dirX * targetDist;
            seg.y = parentY + dirY * targetDist;
            seg.z = parentZ + dirZ * targetDist;

            // 体节朝向指向前一节（forward = -dir）
            double fwdX = -dirX;
            double fwdY = -dirY;
            double fwdZ = -dirZ;
            double fwdHoriz = Math.sqrt(fwdX * fwdX + fwdZ * fwdZ);
            float yaw = (float) (Mth.atan2(-fwdX, fwdZ) * Mth.RAD_TO_DEG);
            float pitch = (float) (-Mth.atan2(fwdY, fwdHoriz) * Mth.RAD_TO_DEG);
            pitch = Mth.clamp(pitch, -MAX_PITCH_DEG, MAX_PITCH_DEG);

            float deltaYaw = Mth.wrapDegrees(parentYaw - yaw);
            float targetRoll = Mth.clamp(parentRoll * 0.72F + deltaYaw * 1.45F, -MAX_ROLL_DEG, MAX_ROLL_DEG);
            float roll = Mth.lerp(0.32F, seg.roll, targetRoll);

            seg.yaw = yaw;
            seg.pitch = pitch;
            seg.roll = roll;

            parentX = seg.x;
            parentY = seg.y;
            parentZ = seg.z;
            parentYaw = yaw;
            parentRoll = roll;
            parentBackX = dirX;
            parentBackY = dirY;
            parentBackZ = dirZ;
        }
    }

    /** 两个单位向量之间的精确球面线性插值（含同向与反向退化保护） */
    private static void slerpUnit(double ax, double ay, double az,
                                  double bx, double by, double bz,
                                  double t, double[] out) {
        if (t <= 1.0E-6D) {
            out[0] = ax;
            out[1] = ay;
            out[2] = az;
            return;
        }
        if (t >= 1.0D - 1.0E-6D) {
            out[0] = bx;
            out[1] = by;
            out[2] = bz;
            return;
        }
        double dot = Mth.clamp(ax * bx + ay * by + az * bz, -1.0D, 1.0D);
        if (dot > 0.9995D) {
            double rx = ax + (bx - ax) * t;
            double ry = ay + (by - ay) * t;
            double rz = az + (bz - az) * t;
            double len = Math.sqrt(rx * rx + ry * ry + rz * rz);
            if (len > 1.0E-6D) {
                out[0] = rx / len;
                out[1] = ry / len;
                out[2] = rz / len;
            } else {
                out[0] = bx;
                out[1] = by;
                out[2] = bz;
            }
            return;
        }
        if (dot < -0.9995D) {
            // 180° 反向时选取水平正交轴平滑转过，避免零向量奇异
            double px = Math.abs(ay) < 0.9D ? 0.0D : 1.0D;
            double py = Math.abs(ay) < 0.9D ? 1.0D : 0.0D;
            double pz = 0.0D;
            double cx = ay * pz - az * py;
            double cy = az * px - ax * pz;
            double cz = ax * py - ay * px;
            double cLen = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (cLen > 1.0E-6D) {
                cx /= cLen;
                cy /= cLen;
                cz /= cLen;
            }
            double ang = Math.PI * t;
            double cosA = Math.cos(ang);
            double sinA = Math.sin(ang);
            out[0] = ax * cosA + cx * sinA;
            out[1] = ay * cosA + cy * sinA;
            out[2] = az * cosA + cz * sinA;
            return;
        }
        double theta = Math.acos(dot);
        double invSin = 1.0D / Math.sin(theta);
        double w0 = Math.sin((1.0D - t) * theta) * invSin;
        double w1 = Math.sin(t * theta) * invSin;
        double rx = ax * w0 + bx * w1;
        double ry = ay * w0 + by * w1;
        double rz = az * w0 + bz * w1;
        double len = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (len > 1.0E-6D) {
            out[0] = rx / len;
            out[1] = ry / len;
            out[2] = rz / len;
        } else {
            out[0] = bx;
            out[1] = by;
            out[2] = bz;
        }
    }

    /** 限制相邻体节折角，未超限时直接保留原向量。 */
    private static void clampAngleToRef(double dx, double dy, double dz,
                                        double rx, double ry, double rz,
                                        double[] out) {
        double dot = Mth.clamp(rx * dx + ry * dy + rz * dz, -1.0D, 1.0D);
        if (dot >= CHAIN_MAX_BEND_COS) {
            out[0] = dx;
            out[1] = dy;
            out[2] = dz;
            return;
        }
        double angDeg = Math.toDegrees(Math.acos(dot));
        slerpUnit(rx, ry, rz, dx, dy, dz, CHAIN_MAX_BEND_DEG / angDeg, out);
    }

    /** 将单位方向向量的垂直分量限制在 MAX_PITCH_DEG 范围内 */
    private static void clampPitchDirection(double dirX, double dirY, double dirZ,
                                            float fallbackYawDeg, double[] out) {
        double maxSinPitch = Math.sin(MAX_PITCH_DEG * Mth.DEG_TO_RAD);
        if (Math.abs(dirY) > maxSinPitch) {
            double clampedY = Math.signum(dirY) * maxSinPitch;
            double targetHoriz = Math.sqrt(Math.max(1.0E-6D, 1.0D - clampedY * clampedY));
            double horiz = Math.sqrt(dirX * dirX + dirZ * dirZ);
            if (horiz > 1.0E-5D) {
                dirX = (dirX / horiz) * targetHoriz;
                dirZ = (dirZ / horiz) * targetHoriz;
            } else {
                double rad = fallbackYawDeg * Mth.DEG_TO_RAD;
                dirX = Math.sin(rad) * targetHoriz;
                dirZ = -Math.cos(rad) * targetHoriz;
            }
            dirY = clampedY;
        }
        out[0] = dirX;
        out[1] = dirY;
        out[2] = dirZ;
    }

    /**
     * 每 tick 推进一次三维跟随链解算：
     * <ul>
     *   <li>每节严格保持到前一节的三维精确间距 {@link #segmentStepBlocks(int)}；</li>
     *   <li>叠加沿身体向尾传播的柔和蛇形摆动（仅作用于偏移与姿态，不破坏链长）；</li>
     *   <li>根据相邻节偏航差自动计算立体过弯滚转角（banking roll），让空中盘旋与俯冲极其自然。</li>
     * </ul>
     */
    public static void stepChain(NodePose[] segments,
                                 double headX, double headY, double headZ,
                                 float headYawDeg, float headPitchDeg, float headRollDeg,
                                 float ageTicks, float waveAmplitude) {
        double parentX = headX;
        double parentY = headY;
        double parentZ = headZ;
        float parentYaw = headYawDeg;
        float parentPitch = Mth.clamp(headPitchDeg, -MAX_PITCH_DEG, MAX_PITCH_DEG);
        float parentRoll = Mth.clamp(headRollDeg, -MAX_ROLL_DEG, MAX_ROLL_DEG);

        for (int i = 0; i < segments.length; i++) {
            NodePose seg = segments[i];
            seg.recordPrev();

            double targetDist = (i == 0) ? headToFirstSegmentBlocks() : segmentStepBlocks(i);
            double dx = seg.x - parentX;
            double dy = seg.y - parentY;
            double dz = seg.z - parentZ;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);

            if (len < 1.0E-5D) {
                double rad = parentYaw * Mth.DEG_TO_RAD;
                dx = Math.sin(rad);
                dy = 0.0D;
                dz = -Math.cos(rad);
                len = 1.0D;
            }

            // 沿体节传播的轻微蛇形游弋侧向波（2D 平面波升维到 3D 侧向与微弱上下呼吸）
            double invLen = 1.0D / len;
            double dirX = dx * invLen;
            double dirY = dy * invLen;
            double dirZ = dz * invLen;

            // 垂直俯仰柔和收敛，防止尾链在急升急降后出现畸形折角
            double horiz = Math.sqrt(dirX * dirX + dirZ * dirZ);
            double maxSinPitch = Math.sin(MAX_PITCH_DEG * Mth.DEG_TO_RAD);
            if (Math.abs(dirY) > maxSinPitch) {
                double clampedY = Math.signum(dirY) * maxSinPitch;
                double targetHoriz = Math.sqrt(Math.max(1.0E-6D, 1.0D - clampedY * clampedY));
                if (horiz > 1.0E-5D) {
                    dirX = (dirX / horiz) * targetHoriz;
                    dirZ = (dirZ / horiz) * targetHoriz;
                } else {
                    double rad = parentYaw * Mth.DEG_TO_RAD;
                    dirX = Math.sin(rad) * targetHoriz;
                    dirZ = -Math.cos(rad) * targetHoriz;
                }
                dirY = clampedY;
            }

            // 轻微侧向蛇行驱动（尾部幅度稍大，头部稳健）
            if (waveAmplitude > 0.001F) {
                float phase = ageTicks * 0.20F - i * 0.34F;
                float weight = (0.25F + 0.75F * (i / (float) SEGMENT_COUNT)) * waveAmplitude;
                double lateral = Math.sin(phase) * CHAIN_WAVE_LATERAL_AMPLITUDE * weight;
                double vertical = Math.cos(phase * 0.7F) * CHAIN_WAVE_VERTICAL_AMPLITUDE * weight;
                // 水平右向量 = (-dirZ, 0, dirX)
                double hLen = Math.max(1.0E-4D, Math.sqrt(dirX * dirX + dirZ * dirZ));
                double rightX = -dirZ / hLen;
                double rightZ = dirX / hLen;
                dirX += rightX * lateral;
                dirY += vertical;
                dirZ += rightZ * lateral;
                double reLen = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
                dirX /= reLen;
                dirY /= reLen;
                dirZ /= reLen;
            }

            seg.x = parentX + dirX * targetDist;
            seg.y = parentY + dirY * targetDist;
            seg.z = parentZ + dirZ * targetDist;

            // 体节朝向指向前一节（forward = parent - seg = -dir）
            double fwdX = -dirX;
            double fwdY = -dirY;
            double fwdZ = -dirZ;
            double fwdHoriz = Math.sqrt(fwdX * fwdX + fwdZ * fwdZ);
            float yaw = (float) (Mth.atan2(-fwdX, fwdZ) * Mth.RAD_TO_DEG);
            float pitch = (float) (-Mth.atan2(fwdY, fwdHoriz) * Mth.RAD_TO_DEG);
            pitch = Mth.clamp(pitch, -MAX_PITCH_DEG, MAX_PITCH_DEG);

            float deltaYaw = Mth.wrapDegrees(parentYaw - yaw);
            float targetRoll = Mth.clamp(parentRoll * 0.72F + deltaYaw * 1.45F, -MAX_ROLL_DEG, MAX_ROLL_DEG);
            float roll = Mth.lerp(0.32F, seg.roll, targetRoll);

            seg.yaw = yaw;
            seg.pitch = pitch;
            seg.roll = roll;

            parentX = seg.x;
            parentY = seg.y;
            parentZ = seg.z;
            parentYaw = yaw;
            parentPitch = pitch;
            parentRoll = roll;
        }
    }

    /**
     * 三维有限转弯率惯性转向：模拟《新星漂移》的推进器惯性蛇形轨迹，
     * 避免实体在三维空间瞬间 180° 折返导致体节叠成一团。
     */
    public static Vec3 steerVelocity3D(Vec3 currentVelocity,
                                       Vec3 desiredDirection,
                                       double targetSpeed,
                                       double maxYawTurnDeg,
                                       double maxPitchTurnDeg,
                                       double accelLerp) {
        Vec3 desiredDir = desiredDirection.lengthSqr() > 1.0E-8D
                ? desiredDirection.normalize()
                : new Vec3(0.0D, 0.0D, 1.0D);

        double curSpeed = currentVelocity.length();
        Vec3 curDir = curSpeed > 1.0E-5D ? currentVelocity.scale(1.0D / curSpeed) : desiredDir;

        double curYaw = Math.toDegrees(Math.atan2(-curDir.x, curDir.z));
        double curHoriz = Math.sqrt(curDir.x * curDir.x + curDir.z * curDir.z);
        double curPitch = Math.toDegrees(-Math.atan2(curDir.y, curHoriz));

        double dstYaw = Math.toDegrees(Math.atan2(-desiredDir.x, desiredDir.z));
        double dstHoriz = Math.sqrt(desiredDir.x * desiredDir.x + desiredDir.z * desiredDir.z);
        double dstPitch = Mth.clamp(Math.toDegrees(-Math.atan2(desiredDir.y, dstHoriz)), -MAX_PITCH_DEG, MAX_PITCH_DEG);

        double yawDelta = Mth.wrapDegrees(dstYaw - curYaw);
        double nextYaw = curYaw + Mth.clamp(yawDelta, -maxYawTurnDeg, maxYawTurnDeg);

        double pitchDelta = dstPitch - curPitch;
        double nextPitch = Mth.clamp(curPitch + Mth.clamp(pitchDelta, -maxPitchTurnDeg, maxPitchTurnDeg),
                -MAX_PITCH_DEG, MAX_PITCH_DEG);

        double yawRad = Math.toRadians(nextYaw);
        double pitchRad = Math.toRadians(nextPitch);
        double cosP = Math.cos(pitchRad);
        Vec3 nextDir = new Vec3(-Math.sin(yawRad) * cosP, -Math.sin(pitchRad), Math.cos(yawRad) * cosP);

        double nextSpeed = Mth.lerp(accelLerp, curSpeed, targetSpeed);
        return nextDir.scale(nextSpeed);
    }

    /** 作战时允许高于地面的最大巡航净空，防止面对飞行目标时互相叠高螺旋升天 */
    public static final double MAX_COMBAT_HEIGHT_ABOVE_GROUND = 26.0D;
    /** 蓄力涡流或盘旋期间尝试返回地面时的目标离地高度 */
    public static final double GROUND_RETURN_HOVER_HEIGHT = 5.5D;

    /**
     * 计算三维空间安全作战高度：
     * 既跟随玩家垂直高度变化（含山谷/浮岛/鞘翅飞行），又强制维持离地间隙；
     * 当目标已处于空中时自动衰减上方偏置并限制最大相对地面高度，避免与飞行目标互相抬升螺旋飞天。
     */
    public static double desiredCombatAltitude(double targetY,
                                               double groundYAtBoss,
                                               double groundYAtTarget,
                                               double hoverAboveTarget,
                                               double minClearanceAboveGround) {
        double groundRef = Math.max(groundYAtBoss, groundYAtTarget);
        double safeFloor = groundRef + minClearanceAboveGround;
        double targetAboveGround = targetY - groundYAtTarget;
        double effectiveHover = hoverAboveTarget;
        if (targetAboveGround > 8.0D) {
            double airFactor = Mth.clamp((targetAboveGround - 8.0D) / 10.0D, 0.0D, 1.0D);
            effectiveHover = Mth.lerp(airFactor, hoverAboveTarget, -1.5D);
        }
        double preferred = targetY + effectiveHover;
        double maxCeiling = groundRef + MAX_COMBAT_HEIGHT_ABOVE_GROUND;
        return Mth.clamp(Math.max(safeFloor, preferred), safeFloor, Math.max(safeFloor, maxCeiling));
    }

    /** 计算蓝龙主动返回地面（蓄力涡流 / 盘旋降落）时的安全目标高度 */
    public static double desiredGroundReturnAltitude(double groundYAtBoss,
                                                     double groundYAtTarget,
                                                     double minClearanceAboveGround) {
        double groundRef = Math.max(groundYAtBoss, groundYAtTarget);
        return groundRef + Math.max(minClearanceAboveGround, GROUND_RETURN_HOVER_HEIGHT);
    }

    /** 计算由三维速度向量导出的实体偏航角（度，Minecraft 约定） */
    public static float yawFromVector(Vec3 vec) {
        return (float) (Mth.atan2(-vec.x, vec.z) * Mth.RAD_TO_DEG);
    }

    /** 计算由三维速度向量导出的实体俯仰角（度，Minecraft 约定：负为抬头，正为低头） */
    public static float pitchFromVector(Vec3 vec) {
        double horiz = Math.sqrt(vec.x * vec.x + vec.z * vec.z);
        return Mth.clamp((float) (-Mth.atan2(vec.y, horiz) * Mth.RAD_TO_DEG), -MAX_PITCH_DEG, MAX_PITCH_DEG);
    }

    // ===== 《新星漂移》蓝龙纯数学行为曲线（零 Entity/Registry 依赖，供运行时与 mechanicsRegression 共用） =====

    public static final int ND_FRAMES_PER_TICK = 3;

    // 1. 涡流递增衰减曲线、发射初速与牵引计算（oGlaucusMaelstrom）
    public static final float MAELSTROM_MIN_SCALE_THRESHOLD = 0.011F;
    public static final double MAELSTROM_INITIAL_DECAY_RATE = 0.99995D;
    public static final double MAELSTROM_INITIAL_DECAY_AMOUNT = 1.2E-7D;
    public static final double MAELSTROM_DECAY_AMOUNT_GROWTH = 1.0015D;
    /** 涡流飞行速度（较原基准减慢 20%） */
    public static final double MAELSTROM_HOMING_SPEED = 0.21D * 0.80D;
    public static final double MAELSTROM_MAX_LAUNCH_SPEED = 0.42D * 0.80D;
    public static final double MAELSTROM_PULL_RANGE_MULTIPLIER = 1.00D;
    public static final double MAELSTROM_EDGE_PULL_FACTOR = 0.35D;
    public static final double MAELSTROM_BASE_PULL_STRENGTH = 0.036D;
    public static final double MAELSTROM_FLYING_PLAYER_PULL_MULT = 0.72D;

    /** 按蓝龙当前朝向严格计算涡流释放初速度（对齐原版 direction = shooter.direction） */
    public static Vec3 computeMaelstromLaunchVelocity(Vec3 headForward, double inheritedSpeed) {
        Vec3 dir = headForward.lengthSqr() >= 1.0E-6D ? headForward.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        double speed = Mth.clamp(inheritedSpeed, MAELSTROM_HOMING_SPEED, MAELSTROM_MAX_LAUNCH_SPEED);
        return dir.scale(speed);
    }

    /**
     * 计算涡流对单个实体的每 tick 增量牵引力（服务端对非玩家生物、客户端对本地玩家共用）。
     * 对落地实体屏蔽正向抬升分量，避免把地面生物拉离地面导致空中加速度骤降（0.10 -> 0.02）而无法走脱。
     */
    public static Vec3 computeMaelstromPullImpulse(Vec3 vortexPos, Vec3 entityCenter,
                                                   float radius, float scale,
                                                   boolean grounded, boolean flyingPlayer) {
        if (radius < 0.2F) {
            return Vec3.ZERO;
        }
        double clampedScale = Math.max(0.25D, scale);
        double pullRadius = radius + 3.0D * Math.max(0.35D, scale);
        Vec3 toCenter = vortexPos.subtract(entityCenter);
        double distSqr = toCenter.lengthSqr();
        if (distSqr >= pullRadius * pullRadius || distSqr <= 0.30D * 0.30D) {
            return Vec3.ZERO;
        }
        double dist = Math.sqrt(distSqr);
        double forceFactor = Mth.lerp(dist / pullRadius, 1.0D, MAELSTROM_EDGE_PULL_FACTOR);
        double strength = MAELSTROM_BASE_PULL_STRENGTH * clampedScale
                * (flyingPlayer ? MAELSTROM_FLYING_PLAYER_PULL_MULT : 1.0D);
        double pull = strength * forceFactor / dist;
        double dy = toCenter.y * pull * 0.55D;
        if (grounded && dy > 0.0D) {
            dy = 0.0D;
        }
        return new Vec3(toCenter.x * pull, dy, toCenter.z * pull);
    }

    /** 判断单个受击箱（单体或体节）是否处于涡流伤害球范围内。 */
    public static boolean isMaelstromHitboxInRange(Vec3 center, float radius, AABB hitbox) {
        double damageRadius = radius + 0.35D;
        double damageRadiusSqr = damageRadius * damageRadius;
        return hitbox.getCenter().distanceToSqr(center) <= damageRadiusSqr
                || MultipartHitScan.intersectsSphere(center, radius, hitbox);
    }

    /** 按原版 60fps 递增衰减方程推进 1 MC tick（3 帧），返回 {@code [scale, decayRate, decayAmount]} */
    public static double[] stepMaelstromDecayOneTick(double scale, double decayRate, double decayAmount) {
        return stepMaelstromDecay(scale, decayRate, decayAmount, 1);
    }

    static double[] stepMaelstromDecay(double scale, double decayRate, double decayAmount, int elapsedTicks) {
        double s = scale;
        double r = decayRate;
        double a = decayAmount;
        for (int i = 0; i < elapsedTicks * ND_FRAMES_PER_TICK; i++) {
            s *= r;
            r -= a;
            a *= MAELSTROM_DECAY_AMOUNT_GROWTH;
            if (r < 0.85D) {
                r = 0.85D;
            }
        }
        return new double[]{s, r, a};
    }

    // 2. 半追踪飞镖三段式速度与转向曲线（对齐《新星漂移》oGlaucusProjectile_Step_0）
    public static final int BARRAGE_GAIN_ROT_FRAME = 45;     // 0.75s = 15 ticks (alarm[3]=45)
    public static final int BARRAGE_DECAY_ROT_FRAME = 90;    // 1.50s = 30 ticks (alarm[0]=90)
    public static final double BARRAGE_INITIAL_SPEED = 0.30D;
    public static final double BARRAGE_MIN_SPEED = 0.22D;
    public static final double BARRAGE_MAX_SPEED = 1.55D;
    private static final double BARRAGE_STAGE1_DECEL = 0.0020D;
    /** 原版 Step_0：trueSpeed += trueSpeed * 0.00875（每帧持续加速基数） */
    private static final double BARRAGE_BASE_SPEED_MULT = 1.00875D;
    private static final double BARRAGE_ROT_GAIN_PER_FRAME = 0.0625D;
    private static final double BARRAGE_ROT_MAX_PER_FRAME = 3.25D;
    private static final double BARRAGE_ROT_DECAY_MULT = 0.965D;
    private static final double BARRAGE_ROT_DECAY_SUB = 0.008D;
    /** 原版 Step_0：decayRot 阶段叠加 trueSpeed *= 1.01（与 1.00875 合成 1.0188375/帧） */
    private static final double BARRAGE_SPEED_EXP_MULT = 1.01D;

    /** 按原版三段式方程推进 1 MC tick（3 帧），返回 {@code [nextSpeed, nextRotDegPerFrame, totalTurnDegThisTick]} */
    public static double[] stepBarrageDynamicsOneTick(int ageTicks, double speed, double rotDegPerFrame) {
        double[] result = new double[3];
        stepBarrageDynamicsOneTick(ageTicks, speed, rotDegPerFrame, result);
        return result;
    }

    static void stepBarrageDynamicsOneTick(int ageTicks, double speed, double rotDegPerFrame, double[] result) {
        double s = speed;
        double r = rotDegPerFrame;
        double totalTurn = 0.0D;
        for (int f = 0; f < ND_FRAMES_PER_TICK; f++) {
            int ndFrame = ageTicks * ND_FRAMES_PER_TICK + f;
            if (ndFrame < BARRAGE_GAIN_ROT_FRAME) {
                r = 0.0D;
                s = Math.max(BARRAGE_MIN_SPEED, s - BARRAGE_STAGE1_DECEL);
            } else if (ndFrame < BARRAGE_DECAY_ROT_FRAME) {
                r = Math.min(BARRAGE_ROT_MAX_PER_FRAME, r + BARRAGE_ROT_GAIN_PER_FRAME);
                s = Math.min(BARRAGE_MAX_SPEED, s * BARRAGE_BASE_SPEED_MULT);
            } else {
                r = Math.max(0.0D, r * BARRAGE_ROT_DECAY_MULT - BARRAGE_ROT_DECAY_SUB);
                s = Math.min(BARRAGE_MAX_SPEED, s * BARRAGE_BASE_SPEED_MULT * BARRAGE_SPEED_EXP_MULT);
            }
            totalTurn += r;
        }
        result[0] = s;
        result[1] = r;
        result[2] = totalTurn;
    }

    // 3. 蛇形火焰弹正弦摆动与 Rodrigues 旋转（oGlaucusSpit）
    /** 按原版蛇形正弦方程推进 1 MC tick（3 帧），返回 {@code [nextPhase, deltaAngleDegThisTick]} */
    public static double[] stepSpitSerpentineOneTick(double phase, double frequencyPerFrame, double amplitudeDegPerFrame) {
        double[] result = new double[2];
        stepSpitSerpentineOneTick(phase, frequencyPerFrame, amplitudeDegPerFrame, result);
        return result;
    }

    static void stepSpitSerpentineOneTick(double phase, double frequencyPerFrame, double amplitudeDegPerFrame, double[] result) {
        double p = phase;
        double deltaDeg = 0.0D;
        for (int f = 0; f < ND_FRAMES_PER_TICK; f++) {
            deltaDeg += Math.sin(p * Math.PI) * amplitudeDegPerFrame;
            p += frequencyPerFrame;
        }
        result[0] = p;
        result[1] = deltaDeg;
    }

    /** Rodrigues 旋转公式：将向量 {@code v} 绕单位轴 {@code axis} 旋转 {@code angleRad} 弧度 */
    public static Vec3 rotateAroundAxis(Vec3 v, Vec3 axis, double angleRad) {
        double cos = Math.cos(angleRad);
        double sin = Math.sin(angleRad);
        Vec3 k = axis.normalize();
        double dot = k.dot(v);
        Vec3 cross = k.cross(v);
        return new Vec3(
                v.x * cos + cross.x * sin + k.x * dot * (1.0D - cos),
                v.y * cos + cross.y * sin + k.y * dot * (1.0D - cos),
                v.z * cos + cross.z * sin + k.z * dot * (1.0D - cos)
        );
    }

    // 4. 蓝龙四阶段循环、28 节 Barrage 时序、Venom 减速发射恢复与 Conglobulate 中心螺旋参数
    public static final int PHASE_ENTRANCE = -2;
    public static final int PHASE_IDLE = -1;
    public static final int PHASE_MAELSTROM = 0;
    public static final int PHASE_BARRAGE = 1;
    public static final int PHASE_VENOM = 2;
    public static final int PHASE_CONGLOBULATE = 3;
    public static final int COMBAT_PHASE_COUNT = 4;

    public static final int MAELSTROM_DURATION_TICKS = 175;
    public static final int BARRAGE_DURATION_TICKS = 175;
    public static final int VENOM_DURATION_TICKS = 175;
    public static final int CONGLOBULATE_DURATION_TICKS = 250;

    public static final int BARRAGE_SEG_CHARGE_TICKS = 50;
    public static final int VENOM_INITIAL_APPROACH_TICKS = 18;
    public static final int VENOM_CYCLE_TICKS = 38;
    private static final int VENOM_CHARGE_SUB_START = 10;
    public static final int VENOM_FIRE_SUB_START = 22;
    public static final int VENOM_FIRE_SUB_END = 24;
    public static final int VENOM_MAX_VOLLEYS = 4;
    /** 蓝龙全阶段飞行速度统一增益倍率（+30%） */
    public static final double GLOBAL_SPEED_MULTIPLIER = 1.30D;
    public static final double ENTRANCE_MIN_SPEED = 0.52D * GLOBAL_SPEED_MULTIPLIER;
    public static final double ENTRANCE_MAX_SPEED = 1.05D * GLOBAL_SPEED_MULTIPLIER;
    public static final double MAELSTROM_ORBIT_SPEED = 0.30D * GLOBAL_SPEED_MULTIPLIER;
    public static final double BARRAGE_ORBIT_SPEED = 0.56D * GLOBAL_SPEED_MULTIPLIER;
    /** Venom 阶段巡航速度提升 30%，减速蓄力/喷吐速度保持不变 */
    public static final double VENOM_CRUISE_SPEED = 0.50D * 1.30D * GLOBAL_SPEED_MULTIPLIER * 1.30D;
    public static final double VENOM_FIRE_SLOW_SPEED = 0.10D * 0.65D * 1.30D * GLOBAL_SPEED_MULTIPLIER;
    public static final double VENOM_STANDOFF_DISTANCE = 11.0D;
    /** Venom 阶段转向限制相对原基准放宽 30% */
    public static final double VENOM_TURN_LIMIT_RELAXATION = 1.30D;
    public static final double VENOM_FIRE_MAX_YAW_TURN_DEG = 3.6D * VENOM_TURN_LIMIT_RELAXATION;
    public static final double VENOM_FIRE_MAX_PITCH_TURN_DEG = 2.4D * VENOM_TURN_LIMIT_RELAXATION;
    public static final double VENOM_FIRE_MAX_TOTAL_YAW_DEG = 24.0D * VENOM_TURN_LIMIT_RELAXATION;
    public static final double VENOM_FIRE_MAX_TOTAL_PITCH_DEG = 16.0D * VENOM_TURN_LIMIT_RELAXATION;
    /** Venom 阶段最大空间曲率（度/格），保证低速瞄准与巡航转向均有平滑最小转弯半径，防止体节折角过大 */
    public static final double VENOM_MAX_YAW_DEG_PER_BLOCK = 6.2D * VENOM_TURN_LIMIT_RELAXATION;
    public static final double VENOM_MAX_PITCH_DEG_PER_BLOCK = 4.5D * VENOM_TURN_LIMIT_RELAXATION;
    /** Venom 阶段转向比例增益与角速度惯性插值，使转向弧度缓入缓出（回旋线过渡），避免急弯直连直线 */
    public static final double VENOM_TURN_PROPORTIONAL_GAIN = 0.12D;
    public static final double VENOM_TURN_RATE_LERP = 0.24D;

    public record VenomSteerResult(Vec3 velocity, double yawRateDeg, double pitchRateDeg) {}

    private static double smoothstep01(double edge0, double edge1, double x) {
        double t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0D, 1.0D);
        return t * t * (3.0D - 2.0D * t);
    }

    /**
     * Venom 阶段曲率受限的平滑三维转向（回旋线缓入缓出）：
     * 1. 按当前步长限制每 tick 最大偏航/俯仰角（度/格），避免低速瞄准或喷射时在轨迹中折出急角；
     * 2. 使用比例目标角速度 + 角速度惯性插值，保留完整转向角度的同时让弯道与直道之间过渡均匀自然。
     */
    public static VenomSteerResult steerVenomVelocity3D(Vec3 currentVelocity,
                                                        Vec3 desiredDirection,
                                                        double targetSpeed,
                                                        double maxYawTurnDeg,
                                                        double maxPitchTurnDeg,
                                                        double accelLerp,
                                                        double prevYawRateDeg,
                                                        double prevPitchRateDeg) {
        Vec3 desiredDir = desiredDirection.lengthSqr() > 1.0E-8D
                ? desiredDirection.normalize()
                : new Vec3(0.0D, 0.0D, 1.0D);

        double curSpeed = currentVelocity.length();
        Vec3 curDir = curSpeed > 1.0E-5D ? currentVelocity.scale(1.0D / curSpeed) : desiredDir;

        double curYaw = Math.toDegrees(Math.atan2(-curDir.x, curDir.z));
        double curHoriz = Math.sqrt(curDir.x * curDir.x + curDir.z * curDir.z);
        double curPitch = Math.toDegrees(-Math.atan2(curDir.y, curHoriz));

        double dstYaw = Math.toDegrees(Math.atan2(-desiredDir.x, desiredDir.z));
        double dstHoriz = Math.sqrt(desiredDir.x * desiredDir.x + desiredDir.z * desiredDir.z);
        double dstPitch = Mth.clamp(Math.toDegrees(-Math.atan2(desiredDir.y, dstHoriz)), -MAX_PITCH_DEG, MAX_PITCH_DEG);

        double nextSpeed = Mth.lerp(accelLerp, curSpeed, targetSpeed);
        double curvatureSpeed = Math.max(0.01D, nextSpeed);
        double effectiveMaxYaw = Math.min(maxYawTurnDeg, curvatureSpeed * VENOM_MAX_YAW_DEG_PER_BLOCK);
        double effectiveMaxPitch = Math.min(maxPitchTurnDeg, curvatureSpeed * VENOM_MAX_PITCH_DEG_PER_BLOCK);

        double yawDelta = Mth.wrapDegrees(dstYaw - curYaw);
        double desiredYawRate = Mth.clamp(yawDelta * VENOM_TURN_PROPORTIONAL_GAIN, -effectiveMaxYaw, effectiveMaxYaw);
        double nextYawRate = Mth.clamp(
                Mth.lerp(VENOM_TURN_RATE_LERP, prevYawRateDeg, desiredYawRate),
                -effectiveMaxYaw, effectiveMaxYaw);

        double pitchDelta = dstPitch - curPitch;
        double desiredPitchRate = Mth.clamp(pitchDelta * VENOM_TURN_PROPORTIONAL_GAIN, -effectiveMaxPitch, effectiveMaxPitch);
        double nextPitchRate = Mth.clamp(
                Mth.lerp(VENOM_TURN_RATE_LERP, prevPitchRateDeg, desiredPitchRate),
                -effectiveMaxPitch, effectiveMaxPitch);

        double nextYaw = curYaw + nextYawRate;
        double nextPitch = Mth.clamp(curPitch + nextPitchRate, -MAX_PITCH_DEG, MAX_PITCH_DEG);

        double yawRad = Math.toRadians(nextYaw);
        double pitchRad = Math.toRadians(nextPitch);
        double cosP = Math.cos(pitchRad);
        Vec3 nextDir = new Vec3(-Math.sin(yawRad) * cosP, -Math.sin(pitchRad), Math.cos(yawRad) * cosP);

        return new VenomSteerResult(nextDir.scale(nextSpeed), nextYawRate, nextPitchRate);
    }

    /**
     * 计算 Venom 阶段兼顾身后体节与静止目标的平滑转向方向：
     * 当目标过近或位于头部后方时，不再原地 180° 折返撞向自身身体，而是顺着远离身后体节的一侧拉出大弧线再回转对准，
     * 并与直指目标方向做连续平滑混合，消除越过距离/夹角阈值时的转向跳变。
     */
    public static Vec3 computeVenomSteerDirection(Vec3 bossPos,
                                                  Vec3 headForward,
                                                  Vec3 firstSegmentPos,
                                                  Vec3 targetGoal,
                                                  int orbitDirection) {
        Vec3 fwdHoriz = new Vec3(headForward.x, 0.0D, headForward.z);
        if (fwdHoriz.lengthSqr() < 1.0E-5D) {
            fwdHoriz = new Vec3(0.0D, 0.0D, 1.0D);
        } else {
            fwdHoriz = fwdHoriz.normalize();
        }
        Vec3 toTarget = targetGoal.subtract(bossPos);
        double horizDist = Math.hypot(toTarget.x, toTarget.z);
        if (horizDist < 0.25D) {
            double vert = Mth.clamp(toTarget.y * 0.10D, -0.25D, 0.25D);
            return new Vec3(fwdHoriz.x, vert, fwdHoriz.z).normalize();
        }
        Vec3 toTargetHoriz = new Vec3(toTarget.x / horizDist, 0.0D, toTarget.z / horizDist);
        double forwardDot = fwdHoriz.dot(toTargetHoriz);
        double targetCrossY = fwdHoriz.x * toTargetHoriz.z - fwdHoriz.z * toTargetHoriz.x;

        double distBlend = smoothstep01(VENOM_STANDOFF_DISTANCE * 0.75D, VENOM_STANDOFF_DISTANCE * 1.45D, horizDist);
        double alignBlend = smoothstep01(-0.05D, 0.45D, forwardDot);
        double directBlend = distBlend * alignBlend;
        if (directBlend >= 0.999D) {
            return toTarget.normalize();
        }

        // 根据身后体节相对当前朝向的偏侧，选择远离身体内侧的方向划出平滑弧线
        Vec3 bodyBack = firstSegmentPos.subtract(bossPos);
        Vec3 bodyBackHoriz = new Vec3(bodyBack.x, 0.0D, bodyBack.z);
        double turnSign = orbitDirection >= 0 ? 1.0D : -1.0D;
        if (bodyBackHoriz.lengthSqr() > 1.0E-4D) {
            bodyBackHoriz = bodyBackHoriz.normalize();
            double bodyCrossY = fwdHoriz.x * bodyBackHoriz.z - fwdHoriz.z * bodyBackHoriz.x;
            if (Math.abs(bodyCrossY) > 0.15D) {
                turnSign = -Math.signum(bodyCrossY);
            } else if (Math.abs(targetCrossY) > 0.15D) {
                turnSign = Math.signum(targetCrossY);
            }
        } else if (Math.abs(targetCrossY) > 0.15D) {
            turnSign = Math.signum(targetCrossY);
        }

        Vec3 sideVec = new Vec3(-fwdHoriz.z * turnSign, 0.0D, fwdHoriz.x * turnSign);
        double pushWeight = smoothstep01(VENOM_STANDOFF_DISTANCE * 1.25D, 0.0D, horizDist);
        Vec3 awayHoriz = toTargetHoriz.scale(-1.0D);
        Vec3 arcHoriz = fwdHoriz.scale(Mth.lerp(pushWeight, 0.55D, 0.65D))
                .add(sideVec.scale(Mth.lerp(pushWeight, 0.83D, 0.75D)))
                .add(awayHoriz.scale(0.55D * pushWeight))
                .normalize();

        Vec3 blendedHoriz = arcHoriz.scale(1.0D - directBlend).add(toTargetHoriz.scale(directBlend));
        Vec3 desiredHoriz = blendedHoriz.lengthSqr() > 1.0E-5D ? blendedHoriz.normalize() : arcHoriz;
        double arcVert = Mth.clamp(toTarget.y / Math.max(6.0D, horizDist), -0.35D, 0.35D);
        double directVert = toTarget.y / Math.max(1.0E-4D, toTarget.length());
        double vertComp = Mth.lerp(directBlend, arcVert, directVert);
        return new Vec3(desiredHoriz.x, vertComp, desiredHoriz.z).normalize();
    }

    /** 喷射蛇形火焰弹期间限制转向角度范围（相对本轮开火时的基准偏航/俯仰角） */
    public static Vec3 clampVenomFiringDirection(Vec3 desiredDir, float anchorYawDeg, float anchorPitchDeg) {
        Vec3 dir = desiredDir.lengthSqr() > 1.0E-8D ? desiredDir.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        double desiredYaw = yawFromVector(dir);
        double desiredPitch = pitchFromVector(dir);
        double clampedYaw = anchorYawDeg + Mth.clamp(Mth.wrapDegrees(desiredYaw - anchorYawDeg),
                -VENOM_FIRE_MAX_TOTAL_YAW_DEG, VENOM_FIRE_MAX_TOTAL_YAW_DEG);
        double clampedPitch = Mth.clamp(
                anchorPitchDeg + Mth.clamp(desiredPitch - anchorPitchDeg,
                        -VENOM_FIRE_MAX_TOTAL_PITCH_DEG, VENOM_FIRE_MAX_TOTAL_PITCH_DEG),
                -MAX_PITCH_DEG, MAX_PITCH_DEG);
        double yawRad = Math.toRadians(clampedYaw);
        double pitchRad = Math.toRadians(clampedPitch);
        double cosP = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cosP, -Math.sin(pitchRad), Math.cos(yawRad) * cosP);
    }

    public static final int MAELSTROM_CHARGE_TICKS = 120;

    public static final int CONGLOBULATE_SPEED_RAMP_TICKS = 130;
    public static final int CONGLOBULATE_ROT_RAMP_TICKS = 180;
    public static final double CONGLOBULATE_SPEED_MIN = 0.60D * GLOBAL_SPEED_MULTIPLIER;
    public static final double CONGLOBULATE_SPEED_MAX = 1.24D * GLOBAL_SPEED_MULTIPLIER;
    public static final double CONGLOBULATE_ROT_MAX_DEG = 10.8D;
    public static final double CONGLOBULATE_ROT_MIN_DEG = 2.25D;
    public static final double CONGLOBULATE_FALLBACK_OFFSET_BLOCKS = 5.0D;

    /** 校验盘旋锚点是否非空且所有坐标分量均为有限数值。 */
    public static boolean isValidAnchor(Vec3 anchor) {
        return anchor != null
                && Double.isFinite(anchor.x)
                && Double.isFinite(anchor.y)
                && Double.isFinite(anchor.z);
    }

    /**
     * 盘旋位置缺失、损坏或无目标时的兜底坐标：以蓝龙当前位置沿水平朝向延伸 5 格处作为盘旋中心。
     */
    public static Vec3 computeConglobulateFallbackAnchor(Vec3 currentPos, Vec3 headForward, float fallbackYawDeg) {
        double hx = 0.0D;
        double hz = 0.0D;
        if (headForward != null && Double.isFinite(headForward.x) && Double.isFinite(headForward.z)) {
            double hLen = Math.hypot(headForward.x, headForward.z);
            if (hLen > 1.0E-4D) {
                hx = headForward.x / hLen;
                hz = headForward.z / hLen;
            }
        }
        if (hx == 0.0D && hz == 0.0D) {
            double yawRad = Math.toRadians(Double.isFinite(fallbackYawDeg) ? fallbackYawDeg : 0.0D);
            hx = -Math.sin(yawRad);
            hz = Math.cos(yawRad);
        }
        return new Vec3(
                currentPos.x + hx * CONGLOBULATE_FALLBACK_OFFSET_BLOCKS,
                currentPos.y,
                currentPos.z + hz * CONGLOBULATE_FALLBACK_OFFSET_BLOCKS);
    }

    /**
     * 蓝龙悬浮鳍的动作驱动姿态：
     * <ul>
     *   <li>{@code sweepDeltaDeg}：相对静息角的后掠/前张偏转（正值向后收缩拢紧，负值向前轻微舒张）；</li>
     *   <li>{@code fingerSpread}：鳍刺扇面舒张倍率（1.0 为自然静息态，&lt; 1.0 收缩，&gt; 1.0 舒张）。</li>
     * </ul>
     * 仅响应蓝龙的实际战斗动作（蓄力、释放、减速喷吐、高速盘旋），不做无意义的周期性乱摆。
     */
    public record FinPosture(float sweepDeltaDeg, float fingerSpread) {
        public static final FinPosture NEUTRAL = new FinPosture(0.0F, 1.0F);
    }

    public static FinPosture computeTargetFinPosture(int phase, float phaseTicks, boolean hindFin) {
        float scale = hindFin ? 0.84F : 1.0F;
        float t = Math.max(0.0F, phaseTicks - (hindFin ? 4.0F : 0.0F));
        float sweepDelta = 0.0F;
        float spreadDelta = 0.0F;

        switch (phase) {
            case PHASE_MAELSTROM -> {
                if (t <= MAELSTROM_CHARGE_TICKS) {
                    float u = smoothStep(t / (float) MAELSTROM_CHARGE_TICKS);
                    // 蓄力凝聚漩涡时轻微后收蓄势
                    sweepDelta = 9.0F * u;
                    spreadDelta = -0.13F * u;
                } else {
                    float after = t - MAELSTROM_CHARGE_TICKS;
                    if (after < 16.0F) {
                        // 释放漩涡瞬间顺势小幅舒张
                        float u = smoothStep(after / 16.0F);
                        sweepDelta = Mth.lerp(u, 9.0F, -8.0F);
                        spreadDelta = Mth.lerp(u, -0.13F, 0.13F);
                    } else {
                        // 随后平滑回落到静息舒展态
                        float u = smoothStep((after - 16.0F) / 30.0F);
                        sweepDelta = Mth.lerp(u, -8.0F, 0.0F);
                        spreadDelta = Mth.lerp(u, 0.13F, 0.0F);
                    }
                }
            }
            case PHASE_BARRAGE -> {
                // 随体节蓄能波实际扫过前鳍（seg_2）/ 后鳍（seg_8）时轻微舒张，随后平滑复原
                int hostSeg = hindFin ? HIND_FIN_SEGMENT : FORE_FIN_SEGMENT;
                float start = barrageChargeStartTick(hostSeg);
                float fire = barrageFireTick(hostSeg);
                if (phaseTicks >= start && phaseTicks <= fire) {
                    float u = smoothStep((phaseTicks - start) / (float) BARRAGE_SEG_CHARGE_TICKS);
                    sweepDelta = -7.5F * u;
                    spreadDelta = 0.11F * u;
                } else if (phaseTicks > fire && phaseTicks < fire + 24.0F) {
                    float u = smoothStep((phaseTicks - fire) / 24.0F);
                    sweepDelta = Mth.lerp(u, -7.5F, 0.0F);
                    spreadDelta = Mth.lerp(u, 0.11F, 0.0F);
                }
            }
            case PHASE_VENOM -> {
                if (t < VENOM_INITIAL_APPROACH_TICKS) {
                    float u = smoothStep(t / (float) VENOM_INITIAL_APPROACH_TICKS);
                    sweepDelta = 5.5F * u;
                    spreadDelta = -0.08F * u;
                } else {
                    float elapsed = t - VENOM_INITIAL_APPROACH_TICKS;
                    int volley = (int) (elapsed / VENOM_CYCLE_TICKS);
                    if (volley < VENOM_MAX_VOLLEYS) {
                        float sub = elapsed - volley * VENOM_CYCLE_TICKS;
                        if (sub < VENOM_FIRE_SUB_START) {
                            // 减速对准蓄力时鳍面微张辅助制动
                            float u = smoothStep(sub / (float) VENOM_FIRE_SUB_START);
                            sweepDelta = Mth.lerp(u, 5.5F, -9.5F);
                            spreadDelta = Mth.lerp(u, -0.08F, 0.13F);
                        } else if (sub <= VENOM_FIRE_SUB_END + 1.5F) {
                            sweepDelta = -10.0F;
                            spreadDelta = 0.14F;
                        } else {
                            // 喷吐后重新加速追击时顺势后收
                            float u = smoothStep((sub - (VENOM_FIRE_SUB_END + 1.5F))
                                    / (VENOM_CYCLE_TICKS - (VENOM_FIRE_SUB_END + 1.5F)));
                            sweepDelta = Mth.lerp(u, -10.0F, 6.5F);
                            spreadDelta = Mth.lerp(u, 0.14F, -0.10F);
                        }
                    } else {
                        sweepDelta = 4.0F;
                        spreadDelta = -0.06F;
                    }
                }
            }
            case PHASE_ENTRANCE -> {
                // 从视野外高速俯冲入场时双鳍流线后掠
                sweepDelta = 14.0F;
                spreadDelta = -0.16F;
            }
            case PHASE_CONGLOBULATE -> {
                // 高速中心螺旋盘旋随速度攀升渐进后掠收缩，呈流线冲刺姿态
                float u = smoothStep(t / (float) CONGLOBULATE_SPEED_RAMP_TICKS);
                sweepDelta = Mth.lerp(u, 4.0F, 16.0F);
                spreadDelta = Mth.lerp(u, -0.05F, -0.20F);
            }
            default -> {
                return FinPosture.NEUTRAL;
            }
        }
        return new FinPosture(sweepDelta * scale, 1.0F + spreadDelta * scale);
    }

    private static float smoothStep(float value) {
        float x = Mth.clamp(value, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    public static int nextCombatPhase(int currentPhase) {
        if (currentPhase < 0 || currentPhase >= COMBAT_PHASE_COUNT) {
            return PHASE_MAELSTROM;
        }
        return (currentPhase + 1) % COMBAT_PHASE_COUNT;
    }

    public static int phaseDurationTicks(int phase) {
        return switch (phase) {
            case PHASE_MAELSTROM -> MAELSTROM_DURATION_TICKS;
            case PHASE_BARRAGE -> BARRAGE_DURATION_TICKS;
            case PHASE_VENOM -> VENOM_DURATION_TICKS;
            case PHASE_CONGLOBULATE -> CONGLOBULATE_DURATION_TICKS;
            default -> MAELSTROM_DURATION_TICKS;
        };
    }

    public static int barrageChargeStartTick(int segIndex) {
        int clamped = Mth.clamp(segIndex, 0, SEGMENT_COUNT - 1);
        return 10 + Math.round(clamped * 10.0F / 3.0F);
    }

    public static int barrageFireTick(int segIndex) {
        return barrageChargeStartTick(segIndex) + BARRAGE_SEG_CHARGE_TICKS;
    }

    public static double computeVenomTargetSpeed(int phaseTicks) {
        if (phaseTicks < VENOM_INITIAL_APPROACH_TICKS) {
            return VENOM_CRUISE_SPEED;
        }
        int elapsed = phaseTicks - VENOM_INITIAL_APPROACH_TICKS;
        int volleyIndex = elapsed / VENOM_CYCLE_TICKS;
        if (volleyIndex >= VENOM_MAX_VOLLEYS) {
            return VENOM_CRUISE_SPEED;
        }
        int sub = elapsed % VENOM_CYCLE_TICKS;
        if (sub < 18) {
            double t = sub / 17.0D;
            double ease = 0.5D - 0.5D * Math.cos(t * Math.PI);
            return Mth.lerp(ease, VENOM_CRUISE_SPEED, VENOM_FIRE_SLOW_SPEED);
        }
        if (sub <= 26) {
            return VENOM_FIRE_SLOW_SPEED;
        }
        double t = (sub - 26) / (double) (VENOM_CYCLE_TICKS - 26);
        double ease = 0.5D - 0.5D * Math.cos(t * Math.PI);
        return Mth.lerp(ease, VENOM_FIRE_SLOW_SPEED, VENOM_CRUISE_SPEED);
    }

    public static boolean isVenomFiringAt(int phaseTicks) {
        int elapsed = phaseTicks - VENOM_INITIAL_APPROACH_TICKS;
        int inVolley = elapsed % VENOM_CYCLE_TICKS;
        return elapsed >= 0 && elapsed / VENOM_CYCLE_TICKS < VENOM_MAX_VOLLEYS
                && inVolley >= VENOM_FIRE_SUB_START && inVolley <= VENOM_FIRE_SUB_END;
    }

    /** 口前能量球开始渐显的相对刻（每轮仅一段）。 */
    public static boolean startsVenomChargeAt(int phaseTicks) {
        int elapsed = phaseTicks - VENOM_INITIAL_APPROACH_TICKS;
        return elapsed >= 0 && elapsed / VENOM_CYCLE_TICKS < VENOM_MAX_VOLLEYS
                && elapsed % VENOM_CYCLE_TICKS == VENOM_CHARGE_SUB_START;
    }

    /**
     * Venom 阶段头部口前能量球的平滑强度包络（0..1）：
     * 减速蓄力末段（sub 10..22）余弦渐显 -> 喷吐窗口（22..24.5）保持高亮 -> 喷吐后（24.5..34.5）余弦渐隐，
     * 避免原硬开关 {@link #isVenomFiringAt(int)} 造成的突兀出现与消失。
     */
    public static float computeVenomMouthOrbIntensity(float phaseTicks) {
        if (phaseTicks < VENOM_INITIAL_APPROACH_TICKS) {
            return 0.0F;
        }
        float elapsed = phaseTicks - VENOM_INITIAL_APPROACH_TICKS;
        int volley = (int) (elapsed / VENOM_CYCLE_TICKS);
        if (volley < 0 || volley >= VENOM_MAX_VOLLEYS) {
            return 0.0F;
        }
        float sub = elapsed - volley * VENOM_CYCLE_TICKS;
        float fadeInStart = VENOM_CHARGE_SUB_START;
        float fireStart = VENOM_FIRE_SUB_START;
        float holdEnd = VENOM_FIRE_SUB_END + 0.5F;
        float fadeOutEnd = holdEnd + 10.0F;
        if (sub <= fadeInStart || sub >= fadeOutEnd) {
            return 0.0F;
        }
        if (sub < fireStart) {
            float t = (sub - fadeInStart) / (fireStart - fadeInStart);
            return 0.5F - 0.5F * Mth.cos(t * Mth.PI);
        }
        if (sub <= holdEnd) {
            return 1.0F;
        }
        float t = (sub - holdEnd) / (fadeOutEnd - holdEnd);
        return 0.5F + 0.5F * Mth.cos(t * Mth.PI);
    }

    public static boolean isVenomPreparingAt(int phaseTicks) {
        int elapsed = phaseTicks - VENOM_INITIAL_APPROACH_TICKS;
        return elapsed < 0 || (elapsed / VENOM_CYCLE_TICKS < VENOM_MAX_VOLLEYS
                && elapsed % VENOM_CYCLE_TICKS < VENOM_FIRE_SUB_START);
    }

    public static double[] computeConglobulateKinematics(int phaseTicks) {
        double speedT = Mth.clamp(phaseTicks / (double) CONGLOBULATE_SPEED_RAMP_TICKS, 0.0D, 1.0D);
        double rotT = Mth.clamp(phaseTicks / (double) CONGLOBULATE_ROT_RAMP_TICKS, 0.0D, 1.0D);
        double speed = Mth.lerp(speedT, CONGLOBULATE_SPEED_MIN, CONGLOBULATE_SPEED_MAX);
        double rotDeg = Mth.lerp(rotT, CONGLOBULATE_ROT_MAX_DEG, CONGLOBULATE_ROT_MIN_DEG);
        return new double[]{speed, rotDeg};
    }

    public static final float BODY_COLLISION_DAMAGE = 2.0F;
    public static final float FIN_COLLISION_DAMAGE = 3.0F;
    /** 蓝龙基础近战伤害，同时作为全部伤害的水平缩放基准 */
    public static final double BASE_ATTACK_DAMAGE = 30.0D;

    /**
     * 全部伤害水平随当前近战伤害相对基础值 30 线性缩放：
     * 基础值 30 → ×1；60 → ×2；0 及以下 → ×0（无法造成伤害）。
     */
    public static float computeDamageOutputMultiplier(double attackDamage) {
        if (!Double.isFinite(attackDamage) || attackDamage <= 0.0D) {
            return 0.0F;
        }
        return (float) (attackDamage / BASE_ATTACK_DAMAGE);
    }
    /** 蓝龙受击碰撞箱相对基础模型尺寸的放大倍率（+13%） */
    public static final float HITBOX_SCALE = 1.13F;
    /** 鳍部几何撞击与外扩边距的原始缩放倍率（保持与原碰撞伤害范围一致） */
    public static final double FIN_CONTACT_RANGE_SCALE = 0.80D;
    /** 体节碰撞伤害检测范围相对放大后碰撞箱的换算倍率（0.80 / 1.13 ≈ 0.70796，使实际撞击伤害范围保持不变） */
    public static final double CONTACT_HITBOX_SCALE = FIN_CONTACT_RANGE_SCALE / HITBOX_SCALE;
    /** 相对速度击退标准参考速度（格/刻） */
    public static final double RELATIVE_IMPACT_REF_SPEED = 0.50D;
    /** 相对速度撞击增伤基准步长（每 0.1 格/刻） */
    public static final double RELATIVE_IMPACT_DAMAGE_SPEED_STEP = 0.10D;
    /** 相对速度撞击增伤中蓝龙自身速度仅按 25% 记录（目标速度全额计入） */
    public static final double RELATIVE_IMPACT_GLAUCUS_SPEED_WEIGHT = 0.25D;
    /** 每 0.1 格/刻相对速度的基础撞击伤害增幅（+50%，从 0 速度起按 ^0.9 亚线性增长） */
    public static final double RELATIVE_IMPACT_DAMAGE_BONUS_PER_STEP = 0.50D;
    /** 相对速度撞击亚线性增长指数（^0.9） */
    public static final double RELATIVE_IMPACT_SUBLINEAR_EXP = 0.90D;
    public static final int COLLISION_COOLDOWN_NORMAL_TICKS = 10;
    public static final int COLLISION_COOLDOWN_FAST_TICKS = 8;

    public static AABB scaleAabbAroundCenter(AABB box, double scale) {
        double factor = (scale - 1.0D) * 0.5D;
        return box.inflate(box.getXsize() * factor, box.getYsize() * factor, box.getZsize() * factor);
    }

    public static int computeCollisionCooldownTicks(double speed) {
        return speed > 0.85D ? COLLISION_COOLDOWN_FAST_TICKS : COLLISION_COOLDOWN_NORMAL_TICKS;
    }

    /** 玩家移动包会重置 xo/yo/zo。独立采样附近玩家，即使撞击仍在冷却中也要更新。 */
    static final class PlayerMotion {
        // 单人游戏渲染线程卡顿时，集成服务端仍会推进。滑翔时最多沿用 200 ms（20 TPS）的有效包。
        private static final int GLIDE_GRACE_TICKS = 4;
        private Vec3 lastPosition;
        private Vec3 lastMovement;
        private int lastTick;
        private Vec3 velocity = Vec3.ZERO;
        private int missingTicks;

        void sample(int tick, Vec3 position, Vec3 knownMovement, boolean gliding) {
            Vec3 step = lastPosition != null && tick == lastTick + 1 ? position.subtract(lastPosition) : null;
            // 1.21.1 每次接受移动包都会新建 Vec3。没有新包时，getKnownMovement 会保留旧对象。
            boolean fresh = knownMovement != lastMovement;
            lastPosition = position;
            lastMovement = knownMovement;
            lastTick = tick;
            boolean still = step != null && step.lengthSqr() < 1.0E-10D;
            if (gliding && !fresh && still) {
                if (++missingTicks > GLIDE_GRACE_TICKS) {
                    velocity = Vec3.ZERO;
                }
                return;
            }
            missingTicks = 0;
            // 玩家未发移动包却被服务端移位（包括短距离传送），不能把位置差当飞行速度。
            if (!fresh || still || (step != null && !validStep(step))) {
                velocity = Vec3.ZERO;
            } else if (validStep(knownMovement) && knownMovement.lengthSqr() > 1.0E-10D) {
                // 同刻可能收到多个移动包，不能把它们累加成单刻速度。
                velocity = knownMovement;
            } else {
                velocity = step == null ? Vec3.ZERO : step;
            }
        }

        /** 1.20.1/1.19.2 无 ServerPlayer#getKnownMovement，基于相邻刻位置步长与滑翔宽限期采样。 */
        void sample(int tick, Vec3 position, boolean gliding) {
            Vec3 step = lastPosition != null && tick == lastTick + 1 ? position.subtract(lastPosition) : null;
            lastPosition = position;
            lastTick = tick;
            boolean still = step == null || step.lengthSqr() < 1.0E-10D;
            if (gliding && still) {
                if (++missingTicks > GLIDE_GRACE_TICKS) {
                    velocity = Vec3.ZERO;
                }
                return;
            }
            missingTicks = 0;
            if (still || !validStep(step)) {
                velocity = Vec3.ZERO;
            } else {
                velocity = step;
            }
        }

        boolean sampledAt(int tick) {
            return lastTick == tick;
        }

        int missingTicks() {
            return missingTicks;
        }

        Vec3 velocity() {
            return velocity;
        }
    }

    // 过滤瞬移、位置校正及非有限坐标，不将跳变计入撞击伤害。
    static boolean validStep(Vec3 step) {
        return step.lengthSqr() <= 8.0D * 8.0D;
    }

    record ContactImpact(Vec3 relativeVelocity, float damage, double knockback) {}

    static ContactImpact contactImpact(Vec3 partVelocity, Vec3 targetVelocity, float baseDamage) {
        Vec3 relative = partVelocity.scale(RELATIVE_IMPACT_GLAUCUS_SPEED_WEIGHT).subtract(targetVelocity);
        double speed = relative.length();
        return new ContactImpact(relative, computeRelativeImpactDamage(baseDamage, speed),
                computeRelativeImpactKnockback(speed));
    }

    /**
     * 计算相对速度撞击的伤害倍率：
     * 从 0 速度开始，每 0.1 格/刻提升 50%，按亚线性（^0.9）曲线平滑增长。
     */
    public static double computeRelativeImpactDamageMultiplier(double relativeSpeed) {
        if (!Double.isFinite(relativeSpeed) || relativeSpeed <= 0.0D) {
            return 1.0D;
        }
        double bonus = RELATIVE_IMPACT_DAMAGE_BONUS_PER_STEP
                * Math.pow(relativeSpeed / RELATIVE_IMPACT_DAMAGE_SPEED_STEP, RELATIVE_IMPACT_SUBLINEAR_EXP);
        return 1.0D + bonus;
    }

    public static float computeRelativeImpactDamage(float baseDamage, double relativeSpeed) {
        return (float) (baseDamage * computeRelativeImpactDamageMultiplier(relativeSpeed));
    }

    /** 根据蓝龙与目标之间的相对速度计算撞击击退强度（亚线性随相对速度递增） */
    public static double computeRelativeImpactKnockback(double relativeSpeed) {
        double speed = Double.isFinite(relativeSpeed) ? Math.max(0.0D, relativeSpeed) : 0.0D;
        double scaled = Math.pow(speed / RELATIVE_IMPACT_REF_SPEED, RELATIVE_IMPACT_SUBLINEAR_EXP);
        return Mth.clamp(0.55D + 0.60D * scaled, 0.55D, 3.20D);
    }

    /** 客户端速度引导平滑步进参数：沿航向极柔和纠偏以吸收 0/1/2 包抖动，横向较快贴合转弯弧线。 */
    public static final double CLIENT_FLIGHT_ALONG_CORRECTION = 0.14D;
    public static final double CLIENT_FLIGHT_LATERAL_CORRECTION = 0.34D;
    public static final double CLIENT_FLIGHT_TELEPORT_DIST_SQR = 12.0D * 12.0D;
    public static final int CLIENT_FLIGHT_MAX_EXTRAP_TICKS = 3;

    /**
     * 客户端单刻平滑位移解算（替代 {@code LivingEntity} 固定 {@code lerpSteps=3} 步进）：
     * <ul>
     *   <li>正常航行以服务端同步速度匀速推进，消除 0/1/2 包抖动造成的「时快时慢」；</li>
     *   <li>仅在收到新位置包时对误差做「沿航向低增益 + 横向贴弯」分量纠偏，避免空包刻被陈旧目标往回拉；</li>
     *   <li>连续超过 {@link #CLIENT_FLIGHT_MAX_EXTRAP_TICKS} 刻无包（实体停稳/服务端暂停）时平滑收敛到最新网络位置。</li>
     * </ul>
     */
    public static Vec3 stepClientFlightPosition(Vec3 currentPos, Vec3 velocity, Vec3 networkPos,
                                                boolean packetReceived, int ticksWithoutPacket) {
        double distToNetSqr = networkPos.distanceToSqr(currentPos);
        if (distToNetSqr > CLIENT_FLIGHT_TELEPORT_DIST_SQR) {
            return networkPos;
        }
        if (!packetReceived && ticksWithoutPacket > CLIENT_FLIGHT_MAX_EXTRAP_TICKS) {
            return currentPos.lerp(networkPos, 0.25D);
        }
        Vec3 predicted = currentPos.add(velocity);
        if (!packetReceived) {
            return predicted;
        }
        Vec3 error = networkPos.subtract(predicted);
        double speedSqr = velocity.lengthSqr();
        if (speedSqr < 1.0E-6D) {
            return predicted.add(error.scale(CLIENT_FLIGHT_LATERAL_CORRECTION));
        }
        double invSpeed = 1.0D / Math.sqrt(speedSqr);
        Vec3 dir = velocity.scale(invSpeed);
        double along = error.dot(dir);
        Vec3 alongVec = dir.scale(along);
        Vec3 lateralVec = error.subtract(alongVec);
        return predicted
                .add(alongVec.scale(CLIENT_FLIGHT_ALONG_CORRECTION))
                .add(lateralVec.scale(CLIENT_FLIGHT_LATERAL_CORRECTION));
    }

    // ===== 蓝龙逐节碎裂死亡动画（从头部开始，每隔 0.1 秒 / 2 tick 向尾部依次碎裂） =====

    /** 死亡碎裂节点总数：1 个头部（索引 0） + 28 节身体（索引 1..28） */
    public static final int DEATH_NODE_COUNT = 1 + SEGMENT_COUNT;

    /** 相邻两节之间开始碎裂的时间间隔（0.1 秒 = 2 tick） */
    public static final int DEATH_NODE_INTERVAL_TICKS = 2;

    /** 单节从裂开、碎块飞散到完全消散的动画时长（0.9 秒 = 18 tick） */
    public static final int DEATH_NODE_SHATTER_TICKS = 18;

    /** 蓝龙死亡动画总时长（最后一节开始碎裂时刻 + 单节消散时长 = 74 tick = 3.7 秒） */
    public static final int DEATH_TOTAL_TICKS =
            (DEATH_NODE_COUNT - 1) * DEATH_NODE_INTERVAL_TICKS + DEATH_NODE_SHATTER_TICKS;

    /** 返回第 nodeIndex 个节点（0=头部，1..28=体节 0..27）开始碎裂的死亡刻数 */
    public static int deathNodeStartTick(int nodeIndex) {
        int clamped = Mth.clamp(nodeIndex, 0, DEATH_NODE_COUNT - 1);
        return clamped * DEATH_NODE_INTERVAL_TICKS;
    }

    /**
     * 计算第 {@code nodeIndex} 个节点在 {@code deathAgeTicks} 时的碎裂进度：
     * <ul>
     *   <li>{@code <= 0.0F}：尚未轮到该节碎裂（保持完整）；</li>
     *   <li>{@code (0.0F, 1.0F)}：正在碎裂为多块并翻滚淡出；</li>
     *   <li>{@code >= 1.0F}：已彻底碎裂消失。</li>
     * </ul>
     */
    public static float computeDeathNodeProgress(float deathAgeTicks, int nodeIndex) {
        int startTick = deathNodeStartTick(nodeIndex);
        return (deathAgeTicks - startTick) / (float) DEATH_NODE_SHATTER_TICKS;
    }

    /**
     * 计算即将轮到碎裂的节点在前 0.3 秒（6 tick）内的预裂充能亮光强度 {@code [0, 1]}。
     */
    public static float computeDeathNodePreCrackGlow(float deathAgeTicks, int nodeIndex) {
        int startTick = deathNodeStartTick(nodeIndex);
        float ticksUntil = startTick - deathAgeTicks;
        if (ticksUntil <= 0.0F || ticksUntil >= DEATH_NODE_INTERVAL_TICKS) {
            return 0.0F;
        }
        float u = 1.0F - (ticksUntil / (float) DEATH_NODE_INTERVAL_TICKS);
        return u * u;
    }
}
