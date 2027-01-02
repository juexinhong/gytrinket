package com.gytrinket.gytrinket.core.entity.construct.swarm;

import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidCalculator;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** 绕飞轨道与同队蜂群之间的近距离避让。 */
public final class SwarmFlight {
    private static final int ORBIT_PERIOD_TICKS = 200;
    private static final double FULL_TURN = 2.0D * Math.PI;
    private static final double ORBIT_STEP = FULL_TURN / ORBIT_PERIOD_TICKS;
    private static final double SEPARATION_RANGE = 0.95D;

    // 槽位只与数量有关。覆盖配置允许的 1~100，只缓存不可变的几何数据。
    private static final ConcurrentHashMap<Integer, Layout> LAYOUTS = new ConcurrentHashMap<>();
    private record Layout(Member[] resting, Vec3[] offsets) {}

    private SwarmFlight() {}

    /**
     * 待机时沿同步速度连续飞行。与蓝龙的速度引导类似，但蜂群正常每 3 刻才收到一次位置，
     * 因此用同一批次的速度外推目标点，并把纠偏分摊到后续各刻，避免每次收包突然转头。
     */
    public static final class ClientMotion {
        // 允许漏掉一轮同步，超过两轮再收敛。
        private static final int MAX_PREDICTION = 6;
        static final double SNAP_DISTANCE_SQR = 12.0D * 12.0D;
        private Vec3 anchor;
        private Vec3 velocity = Vec3.ZERO;
        private Vec3 step = Vec3.ZERO;
        private Vec3 direction = Vec3.ZERO;
        private int age;

        public void accept(Vec3 position, Vec3 motion) {
            if (anchor == null) {
                step = motion;
                direction = motion;
            }
            anchor = position;
            velocity = motion;
            age = 0;
        }

        public Vec3 advance(Vec3 current) {
            if (anchor == null) return current;
            if (current.distanceToSqr(anchor) > SNAP_DISTANCE_SQR) {
                step = velocity;
                direction = velocity;
                age = 1;
                return anchor;
            }
            if (age > MAX_PREDICTION) {
                // 长时间丢包时停止预测，回收位置误差，保持最后的朝向。
                step = Vec3.ZERO;
                direction = Vec3.ZERO;
                return current.lerp(anchor, 0.25D);
            }
            Vec3 target = anchor.add(velocity.scale(age++));
            Vec3 error = target.subtract(current.add(velocity));
            step = step.lerp(velocity.add(error.scale(0.16D)), 0.40D);
            direction = direction.lerp(step, 0.35D);
            return current.add(step);
        }

        public Vec3 direction() {
            return direction;
        }

        public void reset() {
            anchor = null;
            direction = Vec3.ZERO;
        }
    }

    public record Slot(double angle, double heightBand) {
        public Vec3 offset(long tick, double radius, double heightSpacing) {
            double phase = angle + Math.floorMod(tick, ORBIT_PERIOD_TICKS) * ORBIT_STEP;
            double sin = Math.sin(phase);
            double cos = Math.cos(phase);
            double height = (heightBand + 0.32D * sin * cos) * heightSpacing;
            return new Vec3(radius * cos, height, radius * sin);
        }
    }

    public record Member(Slot slot, Vec3 separation) {}

    /**
     * 同一高度平分角度，相邻高度错开半个间隔。
     * 调用方以稳定的实体顺序传入位置，避让向每一对蜂群施加大小相同、方向相反的作用。
     */
    public static Member[] plan(List<Vec3> positions) {
        return new Formation(positions.size()).update(positions);
    }

    /** 随当前玩家的有序成员快照复用。超大编队的轨道表不进入静态缓存。 */
    public static final class Formation {
        private final Layout layout;

        public Formation(int count) {
            layout = count <= 100 ? LAYOUTS.computeIfAbsent(count, SwarmFlight::layout) : layout(count);
        }

        public Member[] update(List<Vec3> positions) {
            int count = positions.size();
            if (count != layout.resting.length) throw new IllegalArgumentException("Formation size changed");
            Vec3[] separation = BoidCalculator.groupSeparation(positions, layout.offsets, SEPARATION_RANGE);
            Member[] members = new Member[count];
            for (int i = 0; i < count; i++) {
                Member resting = layout.resting[i];
                members[i] = separation[i] == Vec3.ZERO ? resting : new Member(resting.slot, separation[i]);
            }
            return members;
        }
    }

    private static Layout layout(int count) {
        Member[] resting = new Member[count];
        Vec3[] slotPositions = new Vec3[count];
        int bands = count <= 9 ? 1 : count <= 21 ? 2 : 3;
        for (int i = 0; i < count; i++) {
            int band = i % bands;
            int bandSize = (count + bands - 1 - band) / bands;
            double angle = FULL_TURN * (i / bands + 0.5D * band) / bandSize;
            double heightBand = band - (bands - 1) * 0.5D;
            resting[i] = new Member(new Slot(angle, heightBand), Vec3.ZERO);
            slotPositions[i] = new Vec3(Math.cos(angle), heightBand * 0.45D, Math.sin(angle));
        }

        return new Layout(resting, slotPositions);
    }

    /**
     * 径向速度负责接近和保持半径，切向速度沿轨道补位，避免直接穿过中心去追对面的槽位。
     */
    public static Vec3 steer(Vec3 position, Vec3 velocity, Vec3 center, Vec3 centerVelocity,
                             Vec3 offset, Vec3 separation, double speed) {
        double dx = position.x - center.x;
        double dz = position.z - center.z;
        double distance = Math.sqrt(dx * dx + dz * dz);
        double radius = Math.sqrt(offset.x * offset.x + offset.z * offset.z);
        double slotX = offset.x / radius;
        double slotZ = offset.z / radius;
        double outwardX = distance > 1.0E-4D ? dx / distance : slotX;
        double outwardZ = distance > 1.0E-4D ? dz / distance : slotZ;

        double radialError = radius - distance;
        double far = Math.max(0.0D, distance - radius - 2.0D);
        double cruiseSpeed = speed * (1.0D + Math.min(far, 20.0D) * 0.15D);
        double radialSpeed = Mth.clamp(radialError * 0.24D, -cruiseSpeed, cruiseSpeed);
        double angleError = Mth.atan2(outwardX * slotZ - outwardZ * slotX, outwardX * slotX + outwardZ * slotZ);
        double tangentSpeed = Mth.clamp(radius * (ORBIT_STEP + angleError * 0.18D), -speed * 0.9D, speed * 0.9D)
                / (1.0D + far * 0.25D);
        double verticalSpeed = Mth.clamp((center.y + offset.y - position.y) * 0.28D, -cruiseSpeed, cruiseSpeed);

        Vec3 desired = new Vec3(outwardX * radialSpeed - outwardZ * tangentSpeed,
                verticalSpeed, outwardZ * radialSpeed + outwardX * tangentSpeed);
        double avoidanceSpeed = Math.min(0.65D, speed * 1.45D);
        desired = desired.add(limitSpeed(centerVelocity, speed).scale(0.7D)).add(separation.scale(avoidanceSpeed));
        return limitSpeed(velocity.lerp(desired, 0.4D), speed * 5.0D);
    }

    /**
     * 仅修正会越过电弧射程的下一步速度，保留沿轨道的运动。
     * 若目标已经拉开距离，按巡航速度逐步回收，不直接把蜂群拉到射程边缘。
     */
    static Vec3 limitAttackOrbit(Vec3 position, Vec3 velocity, Vec3 target, double targetHeight,
                                 double range, double speed) {
        double dx = position.x - target.x;
        double dy = position.y - (target.y + targetHeight * 0.7D);
        double dz = position.z - target.z;
        double x = dx + velocity.x, y = dy + velocity.y, z = dz + velocity.z;
        double nextSquared = x * x + y * y + z * z;
        double safe = range - Math.min(0.08D, range * 0.05D);
        if (nextSquared <= safe * safe || speed <= 0.0D) return velocity;

        double currentSquared = dx * dx + dy * dy + dz * dz;
        if (currentSquared > safe * safe) {
            safe = Math.max(safe, Math.sqrt(currentSquared) - speed * 0.5D);
            if (nextSquared <= safe * safe) return velocity;
        }
        double scale = safe / Math.sqrt(nextSquared);
        return limitSpeed(new Vec3(x * scale - dx, y * scale - dy, z * scale - dz), speed * 5.0D);
    }

    private static Vec3 limitSpeed(Vec3 velocity, double limit) {
        double speedSquared = velocity.lengthSqr();
        return speedSquared > limit * limit ? velocity.scale(limit / Math.sqrt(speedSquared)) : velocity;
    }
}
