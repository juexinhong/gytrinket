package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Shared attachment geometry for the rendered fins and their contact damage. */
record GlaucusFinLayout(int segment, float attachX, float attachY, float attachZ,
                        float scale, float sweep, float arch,
                        float firstFingerAngle, float lastFingerAngle, float[] fingerScales) {
    static final float UNIT = GlaucusKinematics.WORLD_SCALE / 16.0F;
    static final float DISC_OFFSET = 18.0F;
    private static final float FINGER_LENGTH = 32.0F;

    static final GlaucusFinLayout FORE = new GlaucusFinLayout(GlaucusKinematics.FORE_FIN_SEGMENT,
            7.5F, -2.2F, 1.0F, GlaucusKinematics.FORE_FIN_SCALE, 16.0F, 6.0F,
            -64.0F, 56.0F, GlaucusKinematics.FORE_FINGER_SCALES);
    static final GlaucusFinLayout HIND = new GlaucusFinLayout(GlaucusKinematics.HIND_FIN_SEGMENT,
            7.0F, -1.8F, 1.0F, GlaucusKinematics.HIND_FIN_SCALE, 22.0F, 5.0F,
            -34.0F, 62.0F, GlaucusKinematics.HIND_FINGER_SCALES);

    float attachXBlocks() {
        return attachX * GlaucusKinematics.segmentRelScale(segment) * UNIT;
    }

    float attachZBlocks() {
        return attachZ * GlaucusKinematics.segmentRelScale(segment) * UNIT;
    }

    /** 鳍盘绕附着点的后掠/前张偏转角（仅随蓝龙动作姿态平滑变化，无周期性乱摆） */
    float sweepAt(GlaucusKinematics.FinPosture posture) {
        return sweep + posture.sweepDeltaDeg();
    }

    /** 鳍盘静态微拱角（随舒张/收缩叠加克制微调，动态上下摆幅按 FIN_VERTICAL_SWING_SCALE 弱化 30%） */
    float archAt(GlaucusKinematics.FinPosture posture) {
        return arch + (posture.fingerSpread() - 1.0F) * (4.0F * GlaucusKinematics.FIN_VERTICAL_SWING_SCALE);
    }

    /** 悬浮鳍继承宿主节滚转角（上下摆幅弱化 30%，保证渲染与鳍部碰撞箱完全同步） */
    float hostRollAt(float hostRollDeg) {
        return hostRollDeg * GlaucusKinematics.FIN_VERTICAL_SWING_SCALE;
    }

    float fingerAngle(int index) {
        return Mth.lerp(index / (float) (fingerScales.length - 1), firstFingerAngle, lastFingerAngle);
    }

    /** 第 index 根鳍刺在当前动作姿态下的扇面展开角（围绕鳍扇中轴做舒张/收缩） */
    float fingerAngleAt(GlaucusKinematics.FinPosture posture, int index) {
        float center = 0.5F * (firstFingerAngle + lastFingerAngle);
        float baseOffset = fingerAngle(index) - center;
        return center + baseOffset * posture.fingerSpread();
    }

    float fingerCamber(int index) {
        float alongFin = index / (float) (fingerScales.length - 1);
        return (0.4F - alongFin) * 5.0F + ((index & 1) == 0 ? 2.0F : -2.0F);
    }

    float fingerMountRadius() {
        return GlaucusKinematics.FIN_FINGER_MOUNT_RADIUS_UNITS * scale * UNIT;
    }

    double reach() {
        // Conservative reach of the palm and longest extended finger, in any orientation.
        float longestFinger = 0.0F;
        for (float fingerScale : fingerScales) {
            longestFinger = Math.max(longestFinger, fingerScale);
        }
        return Math.abs(attachXBlocks()) + Math.abs(attachY * UNIT) + Math.abs(attachZBlocks())
                + DISC_OFFSET * scale * UNIT + fingerMountRadius()
                + (FINGER_LENGTH + 5.0F) * longestFinger * UNIT;
    }

    AABB contactBounds(GlaucusKinematics.NodePose host) {
        double reach = reach();
        return new AABB(host.x - reach, host.y - reach, host.z - reach,
                host.x + reach, host.y + reach, host.z + reach);
    }

    List<FinContact> contactsAt(GlaucusKinematics.NodePose host, GlaucusKinematics.FinPosture posture) {
        Quaternion hostRotation = Vector3f.YP.rotationDegrees(180.0F - host.yaw);
        hostRotation.mul(Vector3f.XP.rotationDegrees(-host.pitch));
        hostRotation.mul(Vector3f.ZP.rotationDegrees(hostRollAt(host.roll)));
        Vector3f offset = new Vector3f();
        List<FinContact> contacts = new ArrayList<>(2);
        float sweepDeg = sweepAt(posture);
        float archDeg = archAt(posture);
        float mountRadius = fingerMountRadius();
        for (int side = 1; side >= -1; side -= 2) {
            offset.set(side * attachXBlocks(), attachY * UNIT, attachZBlocks());
            offset.transform(hostRotation);
            Vec3 root = new Vec3(host.x + offset.x(), host.y + offset.y(), host.z + offset.z());
            Quaternion rotation = hostRotation.copy();
            rotation.mul(Vector3f.YP.rotationDegrees(-side * sweepDeg));
            rotation.mul(Vector3f.ZP.rotationDegrees(-side * archDeg));
            float discX = side * DISC_OFFSET * scale * UNIT;
            offset.set(discX, 0.0F, 0.0F);
            offset.transform(rotation);
            Vec3 center = root.add(offset.x(), offset.y(), offset.z());
            // The spinning disc has a circular footprint around its local Y axis.
            offset.set(0.0F, 1.0F, 0.0F);
            offset.transform(rotation);
            float radius = (GlaucusKinematics.FIN_DISC_OUTER_RADIUS_UNITS + 1.0F) * scale * UNIT;
            float halfThickness = 5.0F * scale * UNIT;
            double halfX = discExtent(offset.x(), radius, halfThickness);
            double halfY = discExtent(offset.y(), radius, halfThickness);
            double halfZ = discExtent(offset.z(), radius, halfThickness);
            AABB palm = AABB.ofSize(center, halfX * 2.0D, halfY * 2.0D, halfZ * 2.0D);

            List<FingerContact> fingers = new ArrayList<>(fingerScales.length);
            for (int i = 0; i < fingerScales.length; i++) {
                float angle = fingerAngleAt(posture, i);
                float rad = angle * Mth.DEG_TO_RAD;
                offset.set(discX + side * Mth.cos(rad) * mountRadius,
                        ((i & 1) == 0 ? 0.7F : -0.7F) * UNIT, Mth.sin(rad) * mountRadius);
            offset.transform(rotation);
                Vec3 base = root.add(offset.x(), offset.y(), offset.z());
                float fingerUnit = fingerScales[i] * UNIT;
                Quaternion fingerRotation = rotation.copy();
                fingerRotation.mul(Vector3f.YP.rotationDegrees(side > 0 ? -angle : 180.0F + angle));
                fingerRotation.mul(Vector3f.ZP.rotationDegrees(-fingerCamber(i)));
                offset.set(FINGER_LENGTH * fingerUnit, 0.0F, 0.0F);
            offset.transform(fingerRotation);
                fingers.add(new FingerContact(base, base.add(offset.x(), offset.y(), offset.z()), 3.5F * fingerUnit));
            }
            contacts.add(new FinContact(center, palm, fingers));
        }
        return contacts;
    }

    private static double discExtent(float axisComponent, float radius, float halfThickness) {
        return radius * Math.sqrt(Math.max(0.0F, 1.0F - axisComponent * axisComponent))
                + halfThickness * Math.abs(axisComponent);
    }

    record FinHit(Vec3 center, Vec3 velocity) {}

    /** 保留相邻两刻的同侧鳍盘和鳍刺，复用受击箱已有的几何计算。 */
    static final class FinMotion {
        private List<FinContact> previous = List.of();
        private List<FinContact> current = List.of();

        void update(List<FinContact> contacts) {
            previous = current;
            current = contacts;
        }

        void reset() {
            previous = current = List.of();
        }

        @Nullable
        FinHit findHit(AABB victim, double rangeScale, Vec3 initialVelocity) {
            for (int side = 0; side < current.size(); side++) {
                FinContact old = previous.isEmpty() ? null : previous.get(side);
                FinHit hit = current.get(side).hit(victim, rangeScale, old, initialVelocity);
                if (hit != null) {
                    return hit;
                }
            }
            return null;
        }
    }

    record FinContact(Vec3 center, AABB palm, List<FingerContact> fingers) {
        @Nullable
        FinHit hit(AABB victim, double rangeScale, @Nullable FinContact old, Vec3 initialVelocity) {
            AABB scaledPalm = rangeScale == 1.0D ? palm : GlaucusKinematics.scaleAabbAroundCenter(palm, rangeScale);
            if (scaledPalm.intersects(victim)) {
                return new FinHit(center, old == null ? initialVelocity : center.subtract(old.center));
            }
            for (int i = 0; i < fingers.size(); i++) {
                FingerContact finger = fingers.get(i);
                double pad = finger.radius * rangeScale;
                // 先用整根鳍刺的包围范围排除远处目标。临界处保留原版 clip 的浮点余量。
                if (rangeScale <= 1.0D && !finger.mayReach(victim, pad + 1.0E-7D)) continue;
                Vec3 scaledTip = rangeScale == 1.0D ? finger.tip : finger.base.lerp(finger.tip, rangeScale);
                AABB padded = victim.inflate(pad);
                if (padded.contains(finger.base) || padded.clip(finger.base, scaledTip).isPresent()) {
                    if (old == null) {
                        return new FinHit(center, initialVelocity);
                    }
                    // 取离目标中心最近的鳍刺点，在前一刻用相同位置比例，避免把目标自身移动重复算入。
                    Vec3 axis = finger.tip.subtract(finger.base);
                    double t = Mth.clamp(victim.getCenter().subtract(finger.base).dot(axis)
                            / Math.max(1.0E-10D, axis.lengthSqr()), 0.0D, rangeScale);
                    FingerContact prev = old.fingers.get(i);
                    Vec3 motion = finger.base.lerp(finger.tip, t).subtract(prev.base.lerp(prev.tip, t));
                    return new FinHit(center, motion);
                }
            }
            return null;
        }
    }

    float palmHitboxWidth() {
        return Math.max(1.2F, (GlaucusKinematics.FIN_DISC_OUTER_RADIUS_UNITS + 1.0F) * 2.0F * scale * UNIT);
    }

    float palmHitboxHeight() {
        return Math.max(0.75F, 11.0F * scale * UNIT);
    }

    /** 计算插值后的左右悬浮鳍体积光锚点（位于鳍盘与晶刺扇面中部，供蓝龙体积光渲染使用）。 */
    Vec3[] lerpedFinGlowCenters(GlaucusKinematics.NodePose host, float partialTick, GlaucusKinematics.FinPosture posture) {
        Vec3 pos = host.lerpPos(partialTick);
        Quaternion hostRotation = Vector3f.YP.rotationDegrees(180.0F - host.lerpYaw(partialTick));
        hostRotation.mul(Vector3f.XP.rotationDegrees(-host.lerpPitch(partialTick)));
        hostRotation.mul(Vector3f.ZP.rotationDegrees(hostRollAt(host.lerpRoll(partialTick))));
        Vector3f offset = new Vector3f();
        float sweepDeg = sweepAt(posture);
        float archDeg = archAt(posture);
        // 锚定在晶刺扇面中外段，使单段胶囊体从躯干平滑覆盖整片鳍盘与全部悬浮晶刺
        float wingSpanX = (DISC_OFFSET + GlaucusKinematics.FIN_FINGER_MOUNT_RADIUS_UNITS + FINGER_LENGTH * 0.62F) * scale * UNIT;
        Vec3[] out = new Vec3[2];
        int idx = 0;
        for (int side = 1; side >= -1; side -= 2) {
            offset.set(side * attachXBlocks(), attachY * UNIT, attachZBlocks());
            offset.transform(hostRotation);
            Vec3 root = pos.add(offset.x(), offset.y(), offset.z());
            Quaternion rotation = hostRotation.copy();
            rotation.mul(Vector3f.YP.rotationDegrees(-side * sweepDeg));
            rotation.mul(Vector3f.ZP.rotationDegrees(-side * archDeg));
            offset.set(side * wingSpanX, 0.0F, 0.0F);
            offset.transform(rotation);
            out[idx++] = root.add(offset.x(), offset.y(), offset.z());
        }
        return out;
    }

    record FingerContact(Vec3 base, Vec3 tip, float radius) {
        boolean mayReach(AABB victim, double pad) {
            return Math.min(base.x, tip.x) <= victim.maxX + pad && Math.max(base.x, tip.x) >= victim.minX - pad
                    && Math.min(base.y, tip.y) <= victim.maxY + pad && Math.max(base.y, tip.y) >= victim.minY - pad
                    && Math.min(base.z, tip.z) <= victim.maxZ + pad && Math.max(base.z, tip.z) >= victim.minZ - pad;
        }
    }
}
