package com.gytrinket.gytrinket.client.shield.type;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import com.mojang.math.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Precision holographic circuit geometry for the Amplifier shield:
 * - Symmetrical 8-sector chamfered tactical perimeter with double rails & corner brackets
 * - Player center core socket + subtle upward holo collar
 * - Target-anchored rotating lock-on brackets + sleek 45-degree chamfered PCB traces
 */
final class AmplifierCircuitMesh {
    private static final double TURN = Math.PI * 2.0;

    private enum Kind { SUB, RIM, SIGNAL }

    private record Trace(Vec3[] points, Vec3[] joins, double[] distances, Kind kind, float phase, float halfWidth, float opacityScale) {
        static Trace create(Vec3[] points, Kind kind, float phase, float halfWidth) {
            return create(points, kind, phase, halfWidth, 1.0f);
        }

        static Trace create(Vec3[] points, Kind kind, float phase, float halfWidth, float opacityScale) {
            Vec3[] normals = new Vec3[points.length - 1];
            Vec3[] joins = new Vec3[points.length];
            double[] distances = new double[points.length];
            for (int i = 0; i + 1 < points.length; i++) {
                Vec3 seg = points[i + 1].subtract(points[i]);
                double horiz = Math.hypot(seg.x, seg.z);
                double len = seg.length();
                if (horiz < 1.0e-6) {
                    normals[i] = i > 0 ? normals[i - 1] : new Vec3(1, 0, 0);
                } else {
                    normals[i] = new Vec3(-seg.z / horiz, 0, seg.x / horiz);
                }
                distances[i + 1] = distances[i] + len;
            }
            joins[0] = normals[0];
            joins[points.length - 1] = normals[normals.length - 1];
            for (int i = 1; i < points.length - 1; i++) {
                Vec3 sum = normals[i - 1].add(normals[i]);
                double sumLen = sum.length();
                if (sumLen < 1.0e-5) {
                    joins[i] = normals[i];
                } else {
                    Vec3 bevel = sum.scale(1.0 / sumLen);
                    double miter = 1.0 / Math.max(0.58, bevel.dot(normals[i]));
                    joins[i] = bevel.scale(Math.min(1.75, miter));
                }
            }
            return new Trace(points, joins, distances, kind, phase, halfWidth, opacityScale);
        }
    }

    private record Pad(Vec3 center, float half, float phase, float opacityScale) {
        Pad(Vec3 center, float half, float phase) { this(center, half, phase, 1.0f); }
    }
    private record LockRing(Vec3 center, float radius, float seed, float opacityScale) {}
    private record Target(Vec3 pos, double angle, double dist, float lockRadius, int lines, int id, float alpha) {}

    private final Vec3 center;
    private final List<Trace> traces = new ArrayList<>();
    private final List<Pad> pads = new ArrayList<>();
    private final List<LockRing> lockRings = new ArrayList<>();
    private final List<Target> targets = new ArrayList<>();
    private final float radius, opacity, charge, time;
    private final float socketRadius;
    private final float gaugeRadius;
    private final int seed;
    private boolean routed;

    AmplifierCircuitMesh(Vec3 center, float radius, float opacity, float charge, float time, int seed) {
        this.center = center;
        this.radius = radius;
        this.opacity = opacity;
        this.charge = charge;
        this.time = time;
        this.seed = seed;
        this.socketRadius = Mth.clamp(radius * 0.175f, 0.52f, 0.78f);
        // 玩家脚旁的动态敌对增幅百分比进度环（位于增幅外环内部，紧凑且带足够环厚）
        this.gaugeRadius = Math.min(radius * 0.72f, Mth.clamp(socketRadius * 1.56f, 0.92f, 1.24f));
        buildPerimeter();
    }

    private void buildPerimeter() {
        int sectors = 8;
        double baseRot = Math.PI / 8.0 + (seed & 7) * 0.03;
        float widthScale = Mth.clamp(radius / 3.2f, 0.78f, 1.25f);
        float rimHalf = 0.112f * widthScale;
        float subHalf = 0.064f * widthScale;

        double sectorStep = TURN / sectors;
        double gapAngle = Math.min(0.048, 0.14 / Math.max(1.5, radius));
        double chamferAngle = sectorStep * 0.15;

        for (int s = 0; s < sectors; s++) {
            double a0 = baseRot + s * sectorStep + gapAngle * 0.5;
            double a4 = baseRot + (s + 1) * sectorStep - gapAngle * 0.5;
            double a1 = a0 + chamferAngle;
            double a2 = (a0 + a4) * 0.5;
            double a3 = a4 - chamferAngle;

            // 外主轨精准贴合圆柱检测半径（1.00 * radius），并增加扇区弧中点避免弦向内凹陷
            double rMain = radius * 1.004;
            double rChamfer = radius * 0.986;
            double stepOffset = (s % 2 == 0) ? 0.0 : -radius * 0.008;

            Vec3 p0 = polar(a0, rChamfer + stepOffset, 0.004);
            Vec3 p1 = polar(a1, rMain + stepOffset, 0.004);
            Vec3 p2 = polar(a2, rMain + stepOffset, 0.004);
            Vec3 p3 = polar(a3, rMain + stepOffset, 0.004);
            Vec3 p4 = polar(a4, rChamfer + stepOffset, 0.004);

            traces.add(Trace.create(new Vec3[]{p0, p1, p2, p3, p4}, Kind.RIM, s / (float) sectors, rimHalf));
            pads.add(new Pad(p0, 0.082f * widthScale, s * 0.125f));
            pads.add(new Pad(p4, 0.082f * widthScale, s * 0.125f + 0.06f));

            // Clean inner secondary rail echoing each perimeter sector
            double rInner = rMain + stepOffset - Math.min(0.28, radius * 0.056);
            Vec3 q0 = polar(a1 + 0.03, rInner, 0.002);
            Vec3 q1 = polar(a2, rInner + 0.012, 0.002);
            Vec3 q2 = polar(a3 - 0.03, rInner, 0.002);
            traces.add(Trace.create(new Vec3[]{q0, q1, q2}, Kind.SUB, (s + 0.5f) / sectors, subHalf));

            // Precision inward corner bracket tab on alternating sectors
            if (s % 2 == 0) {
                Vec3 tOuter = polar(a2, rInner, 0.002);
                Vec3 tInner = polar(a2, rInner - Math.min(0.28, radius * 0.065), 0.002);
                traces.add(Trace.create(new Vec3[]{tOuter, tInner}, Kind.SUB, s * 0.25f, subHalf * 0.92f));
                pads.add(new Pad(tInner, 0.064f * widthScale, s * 0.25f));
            }
        }
    }

    void addTarget(Vec3 targetPos, float bbWidth, int lines, int id, float signalAlpha) {
        Vec3 delta = targetPos.subtract(center);
        double dist = Math.hypot(delta.x, delta.z);
        double angle = dist < 0.05 ? (id & 31) * TURN / 32.0 : Math.atan2(delta.z, delta.x);
        double clampedDist = Math.min(dist, radius * 0.94);
        Vec3 clampedPos = new Vec3(center.x + Math.cos(angle) * clampedDist, center.y + 0.006, center.z + Math.sin(angle) * clampedDist);
        float lockRadius = Mth.clamp(bbWidth * 0.92f, 0.54f, 1.08f);
        targets.add(new Target(clampedPos, angle, clampedDist, lockRadius, lines, id, Mth.clamp(signalAlpha, 0.0f, 1.0f)));
    }

    private void routeTargets() {
        if (routed) return;
        routed = true;
        if (targets.isEmpty()) return;

        targets.sort(Comparator.comparingDouble(Target::angle).thenComparingInt(Target::id));
        float widthScale = Mth.clamp(radius / 3.2f, 0.78f, 1.20f);
        float signalHalf = 0.078f * widthScale;
        float sensorHalf = 0.052f * widthScale;

        for (Target target : targets) {
            float targetAlpha = target.alpha();
            float targetSeed = ((target.id() * 2654435761L) & 255) / 255.0f;
            float lockScale = Math.min(1.0f, 0.78f + 0.07f * target.lines()) * targetAlpha;
            lockRings.add(new LockRing(target.pos(), target.lockRadius(), targetSeed, lockScale));

            double rTo = gaugeRadius * 0.94;
            double usableSpan = target.dist() - target.lockRadius() * 0.74 - rTo;
            if (usableSpan > 0.12) {
                routeTargetBundle(target, signalHalf, widthScale, (float) Mth.clamp((usableSpan - 0.12) / 0.35, 0.0, 1.0));
            }

            // Delicate outer sensor link tying lock-on ring cleanly to the perimeter (smooth alpha fade on radius change)
            double outerGap = radius * 0.935 - (target.dist() + target.lockRadius() * 0.78);
            if (outerGap > 0.15) {
                float gapFade = (float) Mth.clamp((outerGap - 0.15) / 0.45, 0.0, 1.0);
                double rStart = target.dist() + target.lockRadius() * 0.78;
                double rEnd = radius * 0.935;
                Vec3 a = polar(target.angle(), rStart, 0.004);
                Vec3 b = polar(target.angle(), rEnd, 0.004);
                traces.add(Trace.create(new Vec3[]{a, b}, Kind.SUB, targetSeed, sensorHalf * (0.5f + 0.5f * gapFade), targetAlpha * gapFade));
                if (gapFade > 0.25f) pads.add(new Pad(b, 0.066f * widthScale * gapFade, targetSeed, targetAlpha * gapFade));
            }
        }
    }

    private void routeTargetBundle(Target target, float signalHalf, float widthScale, float spanFade) {
        int lines = Math.min(3, Math.max(1, target.lines()));
        float targetAlpha = target.alpha();
        double angle = target.angle();
        double dirX = Math.cos(angle), dirZ = Math.sin(angle);
        double perpX = -dirZ, perpZ = dirX;

        double rFrom = target.dist() - target.lockRadius() * 0.74;
        double rTo = gaugeRadius * 0.94;
        double span = Math.max(0.25, rFrom - rTo);

        double laneGap = Math.min(0.11, 0.082 + 0.012 * widthScale);
        double jogSign = ((target.id() & 1) == 0 ? 1.0 : -1.0);
        // Sleek, proportional 45° offset (avoids sharp awkward zigzags)
        double jogMag = Math.min(0.24, span * 0.105) * jogSign;

        for (int lane = 0; lane < lines; lane++) {
            double laneIdx = lane - (lines - 1) * 0.5;
            double lateral = laneIdx * laneGap;
            double s0 = rFrom;
            double s1 = Mth.lerp(0.20, rFrom, rTo);
            double s2 = Mth.lerp(0.34, rFrom, rTo);
            double s3 = Mth.lerp(0.66, rFrom, rTo);
            double s4 = Mth.lerp(0.80, rFrom, rTo);
            double s5 = rTo;

            double latOuter = lateral * 0.85;
            double latJog = lateral + jogMag * (0.85 + 0.12 * Math.abs(laneIdx));
            double latInner = lateral * 0.72;

            Vec3[] pts = new Vec3[]{
                    basis(s0, latOuter, dirX, dirZ, perpX, perpZ, 0.008),
                    basis(s1, latOuter, dirX, dirZ, perpX, perpZ, 0.009),
                    basis(s2, latJog, dirX, dirZ, perpX, perpZ, 0.010),
                    basis(s3, latJog, dirX, dirZ, perpX, perpZ, 0.011),
                    basis(s4, latInner, dirX, dirZ, perpX, perpZ, 0.011),
                    basis(s5, latInner, dirX, dirZ, perpX, perpZ, 0.012)
            };
            float phase = ((target.id() & 15) / 16.0f) + lane * 0.19f;
            traces.add(Trace.create(pts, Kind.SIGNAL, phase, signalHalf, targetAlpha));
            pads.add(new Pad(pts[0], 0.068f * widthScale, phase, targetAlpha));
            pads.add(new Pad(pts[pts.length - 1], 0.072f * widthScale, phase + 0.3f, targetAlpha));

            // Add a whisper-thin secondary parallel guide rail on single-lane links (scales smoothly with span)
            float guideFade = (float) Mth.clamp((span - 0.75) / 0.45, 0.0, 1.0) * spanFade;
            if (lines == 1 && guideFade > 0.05f) {
                double guideSide = -jogSign * 0.095;
                Vec3[] gPts = new Vec3[]{
                        basis(Mth.lerp(0.18, rFrom, rTo), guideSide, dirX, dirZ, perpX, perpZ, 0.006),
                        basis(Mth.lerp(0.45, rFrom, rTo), guideSide, dirX, dirZ, perpX, perpZ, 0.006),
                        basis(Mth.lerp(0.76, rFrom, rTo), guideSide * 0.6, dirX, dirZ, perpX, perpZ, 0.006)
                };
                traces.add(Trace.create(gPts, Kind.SUB, phase + 0.5f, signalHalf * 0.52f * guideFade, targetAlpha * guideFade));
                pads.add(new Pad(gPts[0], 0.044f * widthScale * guideFade, phase + 0.4f, targetAlpha * guideFade));
                pads.add(new Pad(gPts[gPts.length - 1], 0.044f * widthScale * guideFade, phase + 0.7f, targetAlpha * guideFade));
            }
        }
    }

    private Vec3 basis(double radial, double lateral, double dx, double dz, double px, double pz, double lift) {
        return center.add(dx * radial + px * lateral, lift, dz * radial + pz * lateral);
    }

    private Vec3 polar(double angle, double dist, double lift) {
        return center.add(Math.cos(angle) * dist, lift, Math.sin(angle) * dist);
    }

    // ===================== Shader-backed Builders =====================

    /** Pass 1 (Mode 7 - Screen Glow): clean crimson ground light + subtle vertical holo collars. */
    static BufferBuilder buildScreenGlow(List<AmplifierCircuitMesh> boards, Matrix4f pose) {
        BufferBuilder buffer = ShieldGroundRenderer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (AmplifierCircuitMesh board : boards) {
            board.routeTargets();
            float seedNorm = (board.seed & 255) / 255.0f;

            // Perimeter ambient ground light (kind = 0.05)
            int rimLight = pack(board.charge, 0.05f, seedNorm, board.opacity);
            quadXZ(buffer, pose, board.center.add(0, -0.004, 0), board.radius * 1.05f, rimLight);

            // Player core & gauge ground light (kind = 0.25)
            int coreLight = pack(board.charge, 0.25f, seedNorm, board.opacity);
            quadXZ(buffer, pose, board.center.add(0, 0.002, 0), board.gaugeRadius * 1.15f, coreLight);

            // Subtle vertical holo collar rising off player core socket (kind = 0.70)
            int collarInk = pack(board.charge, 0.70f, seedNorm, board.opacity * 0.72f);
            verticalCollar(buffer, pose, board.center, board.socketRadius * 0.80f, 0.24f, 24, collarInk);

            // Enemy target ground light + subtle vertical lock-on holo collar
            for (LockRing ring : board.lockRings) {
                int tgtLight = pack(board.charge, 0.25f, ring.seed(), board.opacity * ring.opacityScale());
                quadXZ(buffer, pose, ring.center().add(0, -0.002, 0), ring.radius() * 1.18f, tgtLight);

                int tgtCollar = pack(board.charge, 0.70f, ring.seed(), board.opacity * ring.opacityScale() * 0.65f);
                verticalCollar(buffer, pose, ring.center(), ring.radius() * 0.76f, 0.26f, 18, tgtCollar);
            }
        }
        return buffer;
    }

    /** Pass 2 (Mode 5 - AA Precision Circuits): perimeter rails, secondary rails, and target signal traces. */
    static BufferBuilder buildCircuits(List<AmplifierCircuitMesh> boards, Matrix4f pose) {
        BufferBuilder buffer = ShieldGroundRenderer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (AmplifierCircuitMesh board : boards) {
            board.routeTargets();
            for (Trace trace : board.traces) {
                float kindVal = switch (trace.kind()) {
                    case SUB -> 0.0f;
                    case RIM -> 0.5f;
                    case SIGNAL -> 1.0f;
                };
                float alphaScale = (trace.kind() == Kind.SUB ? 0.64f : 1.0f) * trace.opacityScale();
                if (alphaScale <= 0.003f) continue;
                int ink = pack(board.charge, kindVal, trace.phase() - Mth.floor(trace.phase()), board.opacity * alphaScale);
                float hw = trace.halfWidth();
                for (int i = 0; i + 1 < trace.points().length; i++) {
                    Vec3 p = trace.points()[i];
                    Vec3 q = trace.points()[i + 1];
                    Vec3 m = trace.joins()[i];
                    Vec3 n = trace.joins()[i + 1];
                    float d0 = (float) trace.distances()[i];
                    float d1 = (float) trace.distances()[i + 1];
                    texVertex(buffer, pose, p.add(m.scale(-hw)), d0, -1f, ink);
                    texVertex(buffer, pose, q.add(n.scale(-hw)), d1, -1f, ink);
                    texVertex(buffer, pose, q.add(n.scale(hw)), d1, 1f, ink);
                    texVertex(buffer, pose, p.add(m.scale(hw)), d0, 1f, ink);
                }
            }
        }
        return buffer;
    }

    /** Pass 3 (Mode 6 - Sockets, Lock-On Brackets & Terminal Pads). */
    static BufferBuilder buildNodes(List<AmplifierCircuitMesh> boards, Matrix4f pose) {
        BufferBuilder buffer = ShieldGroundRenderer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (AmplifierCircuitMesh board : boards) {
            board.routeTargets();
            int socketInk = pack(board.charge, 0.35f, (board.seed & 255) / 255.0f, board.opacity);
            quadXZ(buffer, pose, board.center.add(0, 0.008, 0), board.socketRadius, socketInk);

            // 玩家脚旁动态敌对增幅百分比进度环（kind = 0.92，按 board.charge 0%..100% 驱动周长 0%..100%）
            int gaugeInk = pack(board.charge, 0.92f, (board.seed & 255) / 255.0f, board.opacity);
            quadXZ(buffer, pose, board.center.add(0, 0.011, 0), board.gaugeRadius, gaugeInk);

            for (LockRing ring : board.lockRings) {
                int ringInk = pack(board.charge, 0.70f, ring.seed(), board.opacity * ring.opacityScale());
                quadXZ(buffer, pose, ring.center(), ring.radius(), ringInk);
            }

            for (Pad pad : board.pads) {
                float padAlpha = board.opacity * 0.92f * pad.opacityScale();
                if (padAlpha <= 0.003f) continue;
                int padInk = pack(board.charge, 0.0f, pad.phase() - Mth.floor(pad.phase()), padAlpha);
                quadXZ(buffer, pose, pad.center().add(0, 0.002, 0), pad.half(), padInk);
            }
        }
        return buffer;
    }

    /** Fallback non-shader path if core shader failed to load. */
    static BufferBuilder buildFallback(List<AmplifierCircuitMesh> boards, Matrix4f pose) {
        BufferBuilder buffer = ShieldGroundRenderer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (AmplifierCircuitMesh board : boards) {
            board.routeTargets();
            int rgb = ShieldFieldMesh.mix(0xc81628, 0xff5a4a, board.charge);
            for (Trace trace : board.traces) {
                float alpha = board.opacity * 0.80f * trace.opacityScale();
                if (alpha <= 0.004f) continue;
                int col = (Math.round(255 * alpha) << 24) | rgb;
                float hw = trace.halfWidth() * 0.25f;
                for (int i = 0; i + 1 < trace.points().length; i++) {
                    Vec3 p = trace.points()[i], q = trace.points()[i + 1];
                    Vec3 m = trace.joins()[i], n = trace.joins()[i + 1];
                    colorVertex(buffer, pose, p.add(m.scale(-hw)), col);
                    colorVertex(buffer, pose, q.add(n.scale(-hw)), col);
                    colorVertex(buffer, pose, q.add(n.scale(hw)), col);
                    colorVertex(buffer, pose, p.add(m.scale(hw)), col);
                }
            }
        }
        return buffer;
    }

    private static void verticalCollar(BufferBuilder buffer, Matrix4f pose, Vec3 c, float r, float height, int segs, int ink) {
        float y0 = (float) c.y + 0.01f;
        float y1 = y0 + height;
        float cx = (float) c.x, cz = (float) c.z;
        for (int i = 0; i < segs; i++) {
            float u0 = i / (float) segs;
            float u1 = (i + 1f) / segs;
            float a0 = u0 * Mth.TWO_PI;
            float a1 = u1 * Mth.TWO_PI;
            float cos0 = Mth.cos(a0), sin0 = Mth.sin(a0);
            float cos1 = Mth.cos(a1), sin1 = Mth.sin(a1);
            buffer.vertex(pose, cx + cos0 * r, y0, cz + sin0 * r).uv(u0, 0f).color(ink).endVertex();
            buffer.vertex(pose, cx + cos1 * r, y0, cz + sin1 * r).uv(u1, 0f).color(ink).endVertex();
            buffer.vertex(pose, cx + cos1 * (r * 0.96f), y1, cz + sin1 * (r * 0.96f)).uv(u1, 1f).color(ink).endVertex();
            buffer.vertex(pose, cx + cos0 * (r * 0.96f), y1, cz + sin0 * (r * 0.96f)).uv(u0, 1f).color(ink).endVertex();
        }
    }

    private static void quadXZ(BufferBuilder buffer, Matrix4f pose, Vec3 c, float half, int ink) {
        float y = (float) c.y;
        buffer.vertex(pose, (float) c.x - half, y, (float) c.z - half).uv(-1f, -1f).color(ink).endVertex();
        buffer.vertex(pose, (float) c.x + half, y, (float) c.z - half).uv(1f, -1f).color(ink).endVertex();
        buffer.vertex(pose, (float) c.x + half, y, (float) c.z + half).uv(1f, 1f).color(ink).endVertex();
        buffer.vertex(pose, (float) c.x - half, y, (float) c.z + half).uv(-1f, 1f).color(ink).endVertex();
    }

    private static void texVertex(BufferBuilder buffer, Matrix4f pose, Vec3 p, float u, float v, int ink) {
        buffer.vertex(pose, (float) p.x, (float) p.y, (float) p.z).uv(u, v).color(ink).endVertex();
    }

    private static void colorVertex(BufferBuilder buffer, Matrix4f pose, Vec3 p, int color) {
        buffer.vertex(pose, (float) p.x, (float) p.y, (float) p.z).color(color).endVertex();
    }

    private static int pack(float r, float g, float b, float a) {
        return (Mth.clamp(Math.round(a * 255f), 0, 255) << 24)
                | (Mth.clamp(Math.round(r * 255f), 0, 255) << 16)
                | (Mth.clamp(Math.round(g * 255f), 0, 255) << 8)
                | Mth.clamp(Math.round(b * 255f), 0, 255);
    }
}
