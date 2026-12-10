package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** 追击无人机的跟随位置与接敌位置。 */
public final class PursuitFlight {
    private static final int FOLLOW_COLUMNS = 5;
    private static final int ATTACK_COLUMNS = 9;

    private PursuitFlight() {}

    public record Slot(int index, int count) {
        public Vec3 followOffset(Vec3 forward) {
            int row = index / FOLLOW_COLUMNS;
            double side = columnOffset(FOLLOW_COLUMNS) * 1.45D;
            double back = 2.7D + row * 1.35D;
            return new Vec3(-forward.x * back - forward.z * side, 2.8D + (row % 3) * 0.4D,
                    -forward.z * back + forward.x * side);
        }

        public Vec3 attackOffset(Vec3 towardOwner, double targetHeight, double attackRange) {
            int row = index / ATTACK_COLUMNS;
            int columns = Math.min(ATTACK_COLUMNS, count - row * ATTACK_COLUMNS);
            double spread = Math.min(0.37D, 2.25D / Math.max(1, columns - 1));
            double angle = columnOffset(ATTACK_COLUMNS) * spread;
            double radius = Math.min(4.0D + row * 1.1D, attackRange * 0.76D);
            double height = Math.min(targetHeight * 0.6D + row * 0.6D, attackRange * 0.55D);
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            return new Vec3((towardOwner.x * cos - towardOwner.z * sin) * radius, height,
                    (towardOwner.z * cos + towardOwner.x * sin) * radius);
        }

        private double columnOffset(int columnsPerRow) {
            int row = index / columnsPerRow;
            int columns = Math.min(columnsPerRow, count - row * columnsPerRow);
            return index % columnsPerRow - (columns - 1) * 0.5D;
        }
    }

    public record Member(Slot slot, Vec3 separation, Vec3 heading, Vec3 ownerMotion) {}

    public static Vec3 followHeading(Vec3 heading, Vec3 playerMotion) {
        if (playerMotion.horizontalDistanceSqr() < 0.0025D) {
            return heading;
        }
        double current = Math.atan2(heading.z, heading.x);
        double target = Math.atan2(playerMotion.z, playerMotion.x);
        double turn = Math.IEEEremainder(target - current, 2.0D * Math.PI);
        double angle = current + Mth.clamp(turn, -0.22D, 0.22D);
        return new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
    }

    public static Vec3 steer(Vec3 current, Vec3 position, Vec3 destination, Vec3 anchorMotion,
                             Vec3 separation, double speed) {
        double cap = 2.0D * speed;
        Vec3 correction = limit(destination.subtract(position).multiply(0.24D, 0.20D, 0.24D), cap);
        Vec3 motion = limit(anchorMotion.multiply(0.82D, 0.55D, 0.82D), speed);
        Vec3 desired = correction.add(motion).add(separation.scale(Math.min(0.32D, speed)));
        return limit(current.lerp(desired, 0.4D), cap);
    }

    private static Vec3 limit(Vec3 motion, double cap) {
        double squared = motion.lengthSqr();
        return squared > cap * cap ? motion.scale(cap / Math.sqrt(squared)) : motion;
    }
}
