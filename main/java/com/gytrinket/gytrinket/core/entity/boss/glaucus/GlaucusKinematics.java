package com.gytrinket.gytrinket.core.entity.boss.glaucus;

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

    /** 整体世界缩放：在 1.38x 基础上再放大 20%（1.656x），全长约 25.9 格、前鳍翼展约 17.0 格 */
    public static final float WORLD_SCALE = 1.656F;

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

    /**
     * 头部三维历史轨迹环形缓冲：
     * 按精确累计弧长重采样 28 节体节位置，避免大角度紧致盘旋时纯距离拖链向圆心塌缩，
     * 彻底杜绝中段“断点体节大幅度旋转、尾部体节基本不动”的问题。
     */
    public static final class TrailHistory {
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
            if (this.count == 0) {
                pushPoint(headX, headY, headZ);
                return;
            }
            double dx = headX - this.xs[this.headIdx];
            double dy = headY - this.ys[this.headIdx];
            double dz = headZ - this.zs[this.headIdx];
            if (dx * dx + dy * dy + dz * dz < 1.0E-6D) {
                return;
            }
            pushPoint(headX, headY, headZ);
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

    /**
     * 沿头部真实历史轨迹推进 28 节体链：
     * 无论盘旋半径多小、转角多大，每一节（含后半段与尾尖）均严格沿头部飞过的三维轨迹均匀滑行，
     * 叠加柔和的侧向蛇形摆动与平滑滚转倾斜，避免拖链塌缩到圆心产生断点甩尾。
     */
    public static void stepChainAlongTrail(TrailHistory trail,
                                           NodePose[] segments,
                                           double headX, double headY, double headZ,
                                           float headYawDeg, float headPitchDeg, float headRollDeg,
                                           float ageTicks, float waveAmplitude) {
        trail.recordHead(headX, headY, headZ);

        int n = segments.length;
        double[] arcLengths = new double[n];
        double total = headToFirstSegmentBlocks();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                total += segmentStepBlocks(i);
            }
            arcLengths[i] = total;
        }
        double[] sampleX = new double[n];
        double[] sampleY = new double[n];
        double[] sampleZ = new double[n];
        trail.sampleSegments(arcLengths, sampleX, sampleY, sampleZ, headYawDeg);

        double parentX = headX;
        double parentY = headY;
        double parentZ = headZ;
        float parentYaw = headYawDeg;
        float parentRoll = Mth.clamp(headRollDeg, -MAX_ROLL_DEG, MAX_ROLL_DEG);

        for (int i = 0; i < n; i++) {
            NodePose seg = segments[i];
            seg.recordPrev();

            double baseX = sampleX[i];
            double baseY = sampleY[i];
            double baseZ = sampleZ[i];

            // 沿轨迹切线（指向前一节轨迹点）叠加柔和侧向蛇形波
            double prevBaseX = (i == 0) ? headX : sampleX[i - 1];
            double prevBaseY = (i == 0) ? headY : sampleY[i - 1];
            double prevBaseZ = (i == 0) ? headZ : sampleZ[i - 1];
            double tx = prevBaseX - baseX;
            double ty = prevBaseY - baseY;
            double tz = prevBaseZ - baseZ;
            double tLen = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tLen < 1.0E-5D) {
                double rad = parentYaw * Mth.DEG_TO_RAD;
                tx = -Math.sin(rad);
                ty = 0.0D;
                tz = Math.cos(rad);
                tLen = 1.0D;
            }
            double fwdX = tx / tLen;
            double fwdY = ty / tLen;
            double fwdZ = tz / tLen;

            double posX = baseX;
            double posY = baseY;
            double posZ = baseZ;
            if (waveAmplitude > 0.001F) {
                float phase = ageTicks * 0.20F - i * 0.34F;
                float weight = (0.20F + 0.80F * (i / (float) SEGMENT_COUNT)) * waveAmplitude;
                double lateral = Math.sin(phase) * 0.14D * WORLD_SCALE * weight;
                double vertical = Math.cos(phase * 0.7F) * 0.045D * WORLD_SCALE * weight;
                double hLen = Math.max(1.0E-4D, Math.sqrt(fwdX * fwdX + fwdZ * fwdZ));
                double rightX = fwdZ / hLen;
                double rightZ = -fwdX / hLen;
                posX += rightX * lateral;
                posY += vertical;
                posZ += rightZ * lateral;
            }

            seg.x = posX;
            seg.y = posY;
            seg.z = posZ;

            // 体节朝向指向前一节（含轻微波荡后的平滑切线方向）
            double lookX = parentX - posX;
            double lookY = parentY - posY;
            double lookZ = parentZ - posZ;
            double lookHoriz = Math.sqrt(lookX * lookX + lookZ * lookZ);
            float yaw;
            float pitch;
            if (lookX * lookX + lookY * lookY + lookZ * lookZ > 1.0E-6D) {
                yaw = (float) (Mth.atan2(-lookX, lookZ) * Mth.RAD_TO_DEG);
                pitch = (float) (-Mth.atan2(lookY, lookHoriz) * Mth.RAD_TO_DEG);
                pitch = Mth.clamp(pitch, -MAX_PITCH_DEG, MAX_PITCH_DEG);
            } else {
                yaw = parentYaw;
                pitch = Mth.clamp(headPitchDeg, -MAX_PITCH_DEG, MAX_PITCH_DEG);
            }

            float deltaYaw = Mth.wrapDegrees(parentYaw - yaw);
            float targetRoll = Mth.clamp(parentRoll * 0.72F + deltaYaw * 1.35F, -MAX_ROLL_DEG, MAX_ROLL_DEG);
            float roll = Mth.lerp(0.32F, seg.roll, targetRoll);

            seg.yaw = yaw;
            seg.pitch = pitch;
            seg.roll = roll;

            parentX = posX;
            parentY = posY;
            parentZ = posZ;
            parentYaw = yaw;
            parentRoll = roll;
        }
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
                double lateral = Math.sin(phase) * 0.065D * weight;
                double vertical = Math.cos(phase * 0.7F) * 0.022D * weight;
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
    public static final double MAELSTROM_HOMING_SPEED = 0.21D;
    public static final double MAELSTROM_MAX_LAUNCH_SPEED = 0.42D;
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
        return new double[]{s, r, totalTurn};
    }

    // 3. 蛇形火焰弹正弦摆动与 Rodrigues 旋转（oGlaucusSpit）
    /** 按原版蛇形正弦方程推进 1 MC tick（3 帧），返回 {@code [nextPhase, deltaAngleDegThisTick]} */
    public static double[] stepSpitSerpentineOneTick(double phase, double frequencyPerFrame, double amplitudeDegPerFrame) {
        double p = phase;
        double deltaDeg = 0.0D;
        for (int f = 0; f < ND_FRAMES_PER_TICK; f++) {
            deltaDeg += Math.sin(p * Math.PI) * amplitudeDegPerFrame;
            p += frequencyPerFrame;
        }
        return new double[]{p, deltaDeg};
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
    public static final int VENOM_FIRE_SUB_START = 22;
    public static final int VENOM_FIRE_SUB_END = 24;
    public static final int VENOM_MAX_VOLLEYS = 4;
    public static final double VENOM_CRUISE_SPEED = 0.50D * 1.30D;
    public static final double VENOM_FIRE_SLOW_SPEED = 0.10D * 0.65D * 1.30D;
    public static final double VENOM_STANDOFF_DISTANCE = 11.0D;
    public static final double VENOM_FIRE_MAX_YAW_TURN_DEG = 3.6D;
    public static final double VENOM_FIRE_MAX_PITCH_TURN_DEG = 2.4D;
    public static final double VENOM_FIRE_MAX_TOTAL_YAW_DEG = 24.0D;
    public static final double VENOM_FIRE_MAX_TOTAL_PITCH_DEG = 16.0D;

    /**
     * 计算 Venom 阶段兼顾身后体节与静止目标的平滑转向方向：
     * 当目标过近或位于头部后方时，不再原地 180° 折返撞向自身身体，而是顺着远离身后体节的一侧拉出大弧线再回转对准。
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

        if (horizDist >= VENOM_STANDOFF_DISTANCE && forwardDot >= 0.15D) {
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
        Vec3 desiredHoriz;
        if (horizDist < VENOM_STANDOFF_DISTANCE) {
            // 距离过近：顺着侧翼弧线拉出安全射距，避免在静止目标正上方原地折返抽搐
            double pushWeight = Mth.clamp((VENOM_STANDOFF_DISTANCE - horizDist) / VENOM_STANDOFF_DISTANCE, 0.0D, 1.0D);
            Vec3 awayHoriz = toTargetHoriz.scale(-1.0D);
            desiredHoriz = fwdHoriz.scale(0.65D)
                    .add(sideVec.scale(0.75D))
                    .add(awayHoriz.scale(0.55D * pushWeight))
                    .normalize();
        } else {
            // 距离足够但目标在身后：沿侧向大弧线回转，避免急折进身后体节
            desiredHoriz = fwdHoriz.scale(0.45D).add(sideVec.scale(0.89D)).normalize();
        }
        double vertComp = Mth.clamp(toTarget.y / Math.max(6.0D, horizDist), -0.35D, 0.35D);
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
    public static final double CONGLOBULATE_SPEED_MIN = 0.60D;
    public static final double CONGLOBULATE_SPEED_MAX = 1.24D;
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
        float fadeInStart = 10.0F;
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

    public static final float BODY_COLLISION_DAMAGE = 3.0F;
    public static final float FIN_COLLISION_DAMAGE = 4.0F;
    /** 碰撞伤害检测范围缩放（相对模型受击箱缩小 20%） */
    public static final double CONTACT_HITBOX_SCALE = 0.80D;
    public static final int COLLISION_COOLDOWN_NORMAL_TICKS = 10;
    public static final int COLLISION_COOLDOWN_FAST_TICKS = 8;

    public static AABB scaleAabbAroundCenter(AABB box, double scale) {
        double factor = (scale - 1.0D) * 0.5D;
        return box.inflate(box.getXsize() * factor, box.getYsize() * factor, box.getZsize() * factor);
    }

    public static int computeCollisionCooldownTicks(double speed) {
        return speed > 0.85D ? COLLISION_COOLDOWN_FAST_TICKS : COLLISION_COOLDOWN_NORMAL_TICKS;
    }

    // ===== 蓝龙逐节碎裂死亡动画（从头部开始，每隔 0.3 秒向尾部依次碎裂） =====

    /** 死亡碎裂节点总数：1 个头部（索引 0） + 28 节身体（索引 1..28） */
    public static final int DEATH_NODE_COUNT = 1 + SEGMENT_COUNT;

    /** 相邻两节之间开始碎裂的时间间隔（0.3 秒 = 6 tick） */
    public static final int DEATH_NODE_INTERVAL_TICKS = 6;

    /** 单节从裂开、碎块飞散到完全消散的动画时长（0.9 秒 = 18 tick） */
    public static final int DEATH_NODE_SHATTER_TICKS = 18;

    /** 蓝龙死亡动画总时长（最后一节开始碎裂时刻 + 单节消散时长 = 186 tick = 9.3 秒） */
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
