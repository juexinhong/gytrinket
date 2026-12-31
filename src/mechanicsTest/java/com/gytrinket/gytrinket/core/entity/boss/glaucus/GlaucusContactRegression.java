package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusKinematics.*;

/** 从移动包、跨刻位置和部位姿态一直验证到减伤前伤害和击退。 */
public final class GlaucusContactRegression {
    public static void run() {
        playerFlight();
        bodyAndTail();
        finMotion();
        finBroadPhase();
        reusedChain();
    }

    private static void finBroadPhase() {
        // 对照未粗筛的逐刺 clip，覆盖鳍刺两端、平行掠过和几乎贴边。
        Vec3 base = new Vec3(12, 60, -3);
        for (Vec3 axis : List.of(new Vec3(-4, 0, 0), new Vec3(0, 2, -3), new Vec3(4, -1, 3))) {
            var finger = new GlaucusFinLayout.FingerContact(base, base.add(axis), 0.5F);
            var fin = new GlaucusFinLayout.FinContact(Vec3.ZERO, box(Vec3.ZERO), List.of(finger));
            for (double scale : new double[]{FIN_CONTACT_RANGE_SCALE, 1, 1.25}) {
                Vec3 tip = base.lerp(finger.tip(), scale);
                for (int j = -2; j <= 12; j++) {
                    for (double dy : new double[]{-2, -0.425, -0.42499999, 0, 0.425, 0.42500001, 2}) {
                        AABB target = box(base.lerp(tip, j / 10.0).add(0, dy, 0));
                        AABB padded = target.inflate(finger.radius() * scale);
                        boolean expected = padded.contains(base) || padded.clip(base, tip).isPresent();
                        if ((fin.hit(target, scale, null, Vec3.ZERO) != null) != expected) {
                            throw new AssertionError("Fin contact changed at " + target);
                        }
                    }
                }
            }
        }
    }

    private static void reusedChain() {
        TrailHistory reused = new TrailHistory();
        for (int count : new int[]{SEGMENT_COUNT, SEGMENT_COUNT, 5, SEGMENT_COUNT}) {
            TrailHistory fresh = new TrailHistory();
            NodePose[] a = new NodePose[count], b = new NodePose[count];
            fresh.resetLinear(2, 60, 0, 30);
            reused.resetLinear(2, 60, 0, 30);
            initChain(a, 2, 60, 0, 30);
            initChain(b, 2, 60, 0, 30);
            for (int j = 0; j < 300; j++) {
                double x = 2 + 7 * Math.sin(j * 0.1), z = 7 * Math.cos(j * 0.1);
                stepChainAlongTrail(reused, a, x, 60, z, j * 5, 0, 6, j, 0.65F);
                stepChainAlongTrail(fresh, b, x, 60, z, j * 5, 0, 6, j, 0.65F);
                for (int n = 0; n < count; n++) {
                    near(0, a[n].pos().distanceTo(b[n].pos()));
                    near(a[n].yaw, b[n].yaw);
                }
            }
        }
    }

    private static void playerFlight() {
        PlayerMotion track = new PlayerMotion();
        Vec3 dragon = new Vec3(0.8, 0, 0);
        Vec3 flight = new Vec3(-1.6, 0, 0);
        Vec3 pos = new Vec3(100, 80, 100);
        track.sample(1, pos, Vec3.ZERO, false);
        ContactImpact stationary = contactImpact(dragon, track.velocity(), BODY_COLLISION_DAMAGE);
        near(3.866066, stationary.damage());
        // 一刻收到两包，实际飞行速度仍是 1.6。
        pos = pos.add(flight).add(flight);
        track.sample(2, pos, flight, true);
        ContactImpact headOn = contactImpact(dragon, track.velocity(), BODY_COLLISION_DAMAGE);
        near(1.8, headOn.relativeVelocity().x);
        near(15.481718, headOn.damage());
        near(23.222578, contactImpact(dragon, track.velocity(), FIN_COLLISION_DAMAGE).damage());
        if (headOn.knockback() <= stationary.knockback()) {
            throw new AssertionError("Head-on impact must increase knockback");
        }
        // 集成服务端连续推进两刻、客户端没来得及发新包时也要计入迎面飞行速度。
        track.sample(3, pos, flight, true);
        near(-1.6, track.velocity().x);
        track.sample(4, pos, flight, true);
        near(headOn.damage(), contactImpact(dragon, track.velocity(), BODY_COLLISION_DAMAGE).damage());
        near(2, track.missingTicks());
        // 同刻最后的转向包覆盖移动包，回退到实际位移。
        pos = pos.add(0, -1.6, 0);
        track.sample(5, pos, new Vec3(0, 0, 0), true);
        near(-1.6, track.velocity().y);
        near(Math.hypot(0.2, 1.6), contactImpact(dragon, track.velocity(), BODY_COLLISION_DAMAGE).relativeVelocity().length());
        pos = pos.add(dragon);
        track.sample(6, pos, dragon, true);
        near(7.015753, contactImpact(dragon, track.velocity(), BODY_COLLISION_DAMAGE).damage());
        track.sample(7, pos, dragon, false);
        near(0, track.velocity().length());
        track.sample(8, pos.add(0, 0, 4), dragon, false);
        near(0, track.velocity().length());
        pos = pos.add(100, 0, 0);
        track.sample(9, pos, flight, true);
        near(0, track.velocity().length());
        track.sample(10, pos.add(flight), new Vec3(-1.6, 0, 0), true);
        near(-1.6, track.velocity().x);
        pos = pos.add(flight).add(flight);
        track.sample(11, pos, flight, true);
        for (int tick = 12; tick <= 15; tick++) {
            track.sample(tick, pos, flight, true);
            near(-1.6, track.velocity().x);
        }
        track.sample(16, pos, flight, true);
        near(0, track.velocity().length());
        track.sample(17, pos.add(flight), new Vec3(-1.6, 0, 0), true);
        near(0, track.missingTicks());
        near(-1.6, track.velocity().x);
        track.sample(18, pos.add(flight), new Vec3(0, 0, 0), true);
        near(0, track.velocity().length());
        track.sample(20, Vec3.ZERO, Vec3.ZERO, false);
        near(0, track.velocity().length());
    }

    private static void bodyAndTail() {
        NodePose tail = new NodePose();
        tail.snapTo(100, 80, 0, 0, 0, 0);
        near(0, tail.velocity().length());
        tail.z += 1.2;
        Vec3 target = new Vec3(0, 0, -0.4);
        near(0.7, contactImpact(tail.velocity(), target, BODY_COLLISION_DAMAGE).relativeVelocity().z);
        tail.recordPrev();
        tail.z -= 0.4;
        near(4.687875, contactImpact(tail.velocity(), target, BODY_COLLISION_DAMAGE).damage());
    }

    private static void finMotion() {
        for (GlaucusFinLayout layout : List.of(GlaucusFinLayout.FORE, GlaucusFinLayout.HIND)) {
            NodePose host = new NodePose();
            host.snapTo(40, 60, 80, 0, 0, 0);
            GlaucusFinLayout.FinMotion motion = new GlaucusFinLayout.FinMotion();
            var before = layout.contactsAt(host, new FinPosture(0, 1));
            motion.update(before);
            host.yaw += 6;
            var after = layout.contactsAt(host, new FinPosture(2, 0.95F));
            motion.update(after);
            for (int side = 0; side < 2; side++) {
                Vec3 center = after.get(side).center();
                var palm = motion.findHit(box(center), FIN_CONTACT_RANGE_SCALE, Vec3.ZERO);
                near(0, palm.velocity().distanceTo(center.subtract(before.get(side).center())));
                var finger = after.get(side).fingers().getFirst();
                var prev = before.get(side).fingers().getFirst();
                Vec3 point = finger.base().lerp(finger.tip(), 0.75);
                var blade = motion.findHit(box(point), FIN_CONTACT_RANGE_SCALE, Vec3.ZERO);
                near(0, blade.velocity().distanceTo(point.subtract(prev.base().lerp(prev.tip(), 0.75))));
            }
            motion.reset();
            motion.update(after);
            near(0, motion.findHit(box(after.getFirst().center()), FIN_CONTACT_RANGE_SCALE, Vec3.ZERO).velocity().length());
        }
    }

    private static AABB box(Vec3 point) {
        return AABB.ofSize(point, 0.05, 0.05, 0.05);
    }

    private static void near(double expected, double actual) {
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 1.0E-5) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
