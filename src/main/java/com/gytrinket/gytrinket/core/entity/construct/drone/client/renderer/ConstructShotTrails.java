package com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer;

import com.gytrinket.gytrinket.core.projectile.ConstructShot;
import com.gytrinket.gytrinket.network.packet.ConstructShotPayload;
import com.gytrinket.gytrinket.network.packet.ConstructShotPayload.Kind;
import com.gytrinket.gytrinket.network.packet.ConstructShotPayload.Update;
import com.mojang.blaze3d.vertex.BufferBuilder;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;

/** 匀速弹无需逐帧保存历史节点。直接求出头尾，和蜂群、导弹共用一批顶点。 */
public final class ConstructShotTrails {
    private static final float LENGTH_TICKS = (DroneBulletTrail.MAX_LENGTH - 1) * DroneBulletTrail.SPAWN_INTERVAL;
    // ID 表只用于收包。热循环顺序遍历，避免按稀疏散列表容量扫描和扩容后混合顺序变化。
    private final Int2ObjectOpenHashMap<Trail> byId = new Int2ObjectOpenHashMap<>();
    private final ArrayList<Trail> flying = new ArrayList<>();
    private long frame;
    private final ArrayList<Trail> visible = new ArrayList<>();
    private final SwarmWaveBatch explosions = new SwarmWaveBatch(1.2F);

    /** 同刻、相近的齐射共用一只保守扫掠盒。每个弹头仍沿自己的位置及速度前进。 */
    private static final class Flight {
        final Vec3 origin, motion, direction;
        final double speed;
        final long start;
        double minX, minY, minZ, maxX, maxY, maxZ;
        double minDx, minDy, minDz, maxDx, maxDy, maxDz;
        long boundsTick = Long.MIN_VALUE;
        AABB bounds;
        long preparedFrame = Long.MIN_VALUE;
        boolean visible;
        float age, lengthTicks;

        Flight(Update update, long now) {
            origin = update.position();
            motion = update.vector();
            speed = motion.length();
            direction = motion.scale(1.0 / speed);
            start = now;
            minX = maxX = origin.x;
            minY = maxY = origin.y;
            minZ = maxZ = origin.z;
            minDx = maxDx = motion.x;
            minDy = maxDy = motion.y;
            minDz = maxDz = motion.z;
        }

        boolean include(Update update, long now) {
            Vec3 p = update.position(), v = update.vector();
            if (start != now || motion.distanceToSqr(v) > 0.01 || origin.distanceToSqr(p) > 64.0) return false;
            minX = Math.min(minX, p.x);
            minY = Math.min(minY, p.y);
            minZ = Math.min(minZ, p.z);
            maxX = Math.max(maxX, p.x);
            maxY = Math.max(maxY, p.y);
            maxZ = Math.max(maxZ, p.z);
            minDx = Math.min(minDx, v.x);
            minDy = Math.min(minDy, v.y);
            minDz = Math.min(minDz, v.z);
            maxDx = Math.max(maxDx, v.x);
            maxDy = Math.max(maxDy, v.y);
            maxDz = Math.max(maxDz, v.z);
            bounds = null;
            return true;
        }

        boolean prepare(long frame, long now, float partial, Frustum frustum) {
            if (preparedFrame == frame) return visible;
            preparedFrame = frame;
            if (frustum != null && (bounds == null || boundsTick != now)) {
                boundsTick = now;
                // from、to 均非负。按速度分量符号选择扫掠两端，覆盖本刻任意插值的弹头和尾尖。
                double from = Math.max(0, Math.min(ConstructShot.LIFETIME, now - start) - LENGTH_TICKS);
                double to = Math.min(ConstructShot.LIFETIME, now - start + 1);
                bounds = new AABB(
                        minX + minDx * (minDx < 0 ? to : from) - 0.12,
                        minY + minDy * (minDy < 0 ? to : from) - 0.12,
                        minZ + minDz * (minDz < 0 ? to : from) - 0.12,
                        maxX + maxDx * (maxDx < 0 ? from : to) + 0.12,
                        maxY + maxDy * (maxDy < 0 ? from : to) + 0.12,
                        maxZ + maxDz * (maxDz < 0 ? from : to) + 0.12);
            }
            visible = frustum == null || frustum.isVisible(bounds);
            age = Math.min(ConstructShot.LIFETIME, Math.max(0, now - start + partial));
            lengthTicks = Math.min(LENGTH_TICKS, age);
            return visible;
        }
    }

    private static final class Trail {
        final int id;
        final Vec3 origin, motion, direction;
        final double speed;
        final Flight flight;
        final TrailType type;
        AABB impact;
        long stop;
        double x, y, z;
        float length, alpha, fade;

        Trail(Update update, Flight flight) {
            id = update.id();
            origin = update.position();
            this.flight = flight;
            motion = update.vector();
            if (motion.equals(flight.motion)) {
                speed = flight.speed;
                direction = flight.direction;
            } else {
                speed = motion.length();
                direction = motion.scale(1.0 / speed);
            }
            type = update.kind() == Kind.SHELL ? TrailType.EXPLOSIVE : TrailType.DRONE_BULLET;
            fade = update.kind() == Kind.CANNON ? 1 : 5.5F;
            stop = flight.start + ConstructShot.LIFETIME;
        }

        boolean prepare(long frame, long now, float partial, Frustum frustum, Vec3 camera) {
            if (impact == null) {
                if (!flight.prepare(frame, now, partial, frustum)) return false;
                x = origin.x + motion.x * flight.age;
                y = origin.y + motion.y * flight.age;
                z = origin.z + motion.z * flight.age;
                length = (float) (speed * flight.lengthTicks);
            } else if (frustum != null && !frustum.isVisible(impact)) {
                return false;
            }
            if (camera.distanceToSqr(x, y, z) > 96 * 96) return false;
            alpha = type.alphaMult * (1.0F - Math.max(0, now - stop + partial) / fade);
            return alpha > 0.004F;
        }

        void stopAt(Vec3 position, long now, float fadeScale) {
            x = position.x;
            y = position.y;
            z = position.z;
            stop = now;
            if (type == TrailType.EXPLOSIVE) fade = 5.5F * fadeScale;
            length = (float) Math.min(speed * LENGTH_TICKS, position.distanceTo(origin));
            Vec3 dir = direction;
            // 到达各自的真实命中点后，脱离齐射包围盒，尾迹不再跟随同组未命中的弹体。
            impact = new AABB(x, y, z, x - dir.x * length, y - dir.y * length, z - dir.z * length).inflate(0.12);
        }
    }

    public static void receive(ConstructShotPayload packet) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(packet.dimension())) return;
        long tick = level.getGameTime();
        for (var update : packet.updates()) DroneBulletTrailManager.shots.accept(update, tick);
    }

    void accept(Update update, long now) {
        if (update.kind() == Kind.END || update.kind() == Kind.WAVE) {
            Trail trail = byId.get(update.id());
            if (trail != null) {
                trail.stopAt(update.position(), now, explosions.fadeScale());
            }
            if (update.kind() == Kind.WAVE) explosions.addExplosion(update.position(), update.vector(), now);
        } else if (update.vector().lengthSqr() > 1.0E-9) {
            Trail previous = flying.isEmpty() ? null : flying.get(flying.size() - 1);
            Flight flight = previous != null && previous.flight.include(update, now)
                    ? previous.flight : new Flight(update, now);
            Trail trail = new Trail(update, flight);
            Trail replaced = byId.put(update.id(), trail);
            if (replaced != null) flying.remove(replaced);
            flying.add(trail);
        }
    }

    boolean prepare(long now, float partial, Frustum frustum, Vec3 camera) {
        explosions.prepare(now, partial, frustum);
        visible.clear();
        frame++;
        int kept = 0;
        int size = flying.size();
        for (int i = 0; i < size; i++) {
            Trail trail = flying.get(i);
            if (now < trail.flight.start || now - trail.stop + partial >= trail.fade) {
                byId.remove(trail.id);
                continue;
            }
            if (i != kept) flying.set(kept, trail);
            kept++;
            if (trail.prepare(frame, now, partial, frustum, camera)) visible.add(trail);
        }
        if (kept < size) flying.subList(kept, size).clear();
        return hasVisible();
    }

    boolean isEmpty() {
        return flying.isEmpty() && explosions.isEmpty();
    }

    boolean hasVisible() {
        return !visible.isEmpty() || explosions.hasVisible();
    }

    void clear() {
        byId.clear();
        flying.clear();
        visible.clear();
        explosions.clear();
    }

    void appendVertices(BufferBuilder buffer, Vec3 camera, Vec3 right, Vec3 up, DroneBulletTrail.MeshScratch work) {
        for (int i = 0; i < visible.size(); i++) {
            Trail trail = visible.get(i);
            TrailType type = trail.type;
            int color = FastColor.ARGB32.colorFromFloat(trail.alpha, type.r, type.g, type.b);
            float width = type.maxWidth * 1.7F;
            Vector3d head = work.points[0].set(trail.x - camera.x, trail.y - camera.y, trail.z - camera.z);
            Vector3d forward = work.tangent.set(trail.direction.x, trail.direction.y, trail.direction.z);
            Vector3d side = forward.cross(head, work.sides[0]);
            double sinSq = side.lengthSquared() / Math.max(1.0E-12, head.lengthSquared());
            if (sinSq > 1.0E-6 && trail.length > 1.0E-4F) {
                side.normalize();
                Vector3d tail = work.points[2].set(head).fma(-trail.length, forward);
                DroneBulletTrail.addStraightRibbon(buffer, work, head, tail, forward, side, width,
                        trail.length, color);
            }
            float flare = Math.max(1 - trail.length / (width * 1.2F), Mth.clamp(1 - (float) sinSq * 2, 0, 1));
            if (flare > 0.01F) {
                DroneBulletTrail.addHeadFlareQuad(buffer, head, right, up, width * 1.1F,
                        FastColor.ARGB32.colorFromFloat(trail.alpha * flare, type.r, type.g, type.b));
            }
        }
        explosions.appendVertices(buffer, camera, right, up, work);
    }
}
