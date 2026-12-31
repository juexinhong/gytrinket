package com.gytrinket.gytrinket.client.shield.type;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.util.Mth;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;

import java.util.Comparator;
import java.util.List;

/**
 * Complete AAA Ground-Level Sunken Magic Whirlpool (NOT a tornado!) for the Siphon shield:
 * 1. Liquid-arcane floor refraction disc (bends underlying Minecraft blocks in a swirling vortex lens)
 * 2. Flush ground whirlpool portal disc rendered with 7-slice interior parallax raymarching DOWNWARD
 *    into a virtual 3D swirling emerald funnel & dark abyssal drain beneath the player's feet!
 * 3. Subtle low surface silk-foam crest sweeps skimming strictly on the whirlpool surface (y = 0.03..0.07)
 * 4. Short (< 0.45 turn) sleek enemy siphon fluid streams descending from chest spark & merging flush into the whirlpool
 * 5. Velocity-stretched ground-skimming suction droplets/motes spiraling inward into the drain + crisp chest sparks
 * 6. Strictly driven by monotonically integrated field.phase() for zero-jump scaling & stacking
 */
final class SiphonRibbonMesh {
    private static final int DISC_SECTORS = 72;
    private static final float[] COS = new float[DISC_SECTORS + 1];
    private static final float[] SIN = new float[DISC_SECTORS + 1];

    private static final float[] CROSS_SECTION = {-1.0f, -0.58f, -0.18f, 0.18f, 0.58f, 1.0f};
    private static final int GLOW_SECTORS = 64;
    private static final int SUCTION_MOTES = 34;
    static final float MAX_MESH_LIFT = 1.65f;
    static final float MAX_MESH_DROP = 2.60f;

    static {
        for (int i = 0; i <= DISC_SECTORS; i++) {
            float a = i * Mth.TWO_PI / DISC_SECTORS;
            COS[i] = Mth.cos(a);
            SIN[i] = Mth.sin(a);
        }
    }

    record Ribbon(ShieldGroundRenderer.Field field, float angle, float outer, float inner, float sweep,
                  float width, float opacity, float seed, float head, float sourceLift, boolean isInfall) {}

    private record Point(float x, float y, float z) {}
    private record Section(Point center, float nx, float nz, float width, float alpha, float t, float bank) {}

    private SiphonRibbonMesh() {}

    static float coreInnerRatio(ShieldGroundRenderer.Field field) {
        return Mth.clamp(0.24f / Math.max(0.85f, field.radius()), 0.04f, 0.14f);
    }

    /** 2 subtle, strictly ground-hugging surface foam/silk crest sweeps riding ON TOP of the sunken whirlpool. */
    static void addSurfaceCrests(List<Ribbon> ribbons, ShieldGroundRenderer.Field field) {
        float phase = hashPhase(field.seed()) * Mth.TWO_PI - field.phase();
        float opacity = field.opacity();
        float innerRatio = coreInnerRatio(field);
        for (int i = 0; i < 2; i++) {
            float angle = phase + i * Mth.PI;
            float outer = 0.93f + 0.025f * (i == 0 ? 1.0f : -1.0f);
            float sweep = 5.45f + 0.35f * (i == 0 ? 1.0f : -1.0f);
            ribbons.add(new Ribbon(field, angle, outer, innerRatio * 1.15f, sweep,
                    0.125f, opacity * 0.78f, 0.17f + i * 0.43f, 1.0f, 0.0f, false));
        }
    }

    /**
     * 目标入涡雾气特效（取消旧拖拽细线与胸口火花）：
     * 在目标位置生成固定短距离（~1.9 格）、由粗到细（不聚拢为一点）、沿涡流旋向向玩家脚底方向缓慢收敛并融入涡流的双层立体雾带。
     */
    static void addTargetWake(List<Ribbon> ribbons, ShieldGroundRenderer.Field field,
                              float angle, float worldDist, float baseLift, float targetWidth, float targetHeight,
                              float opacity, float seed) {
        float fieldR = Math.max(0.8f, field.radius());
        float rOuter = Mth.clamp(worldDist / fieldR, 0.12f, 1.06f);
        float innerCore = coreInnerRatio(field) * 1.15f;

        // 固定短距离弧长（约 2.15 格；若目标紧贴玩家则按比例缩短，绝不穿过玩家脚底）
        float fixedLen = Math.min(2.20f, Math.max(0.75f, worldDist * 0.74f));
        // 既有向玩家脚底方向的径向收敛，又顺着涡流逆时针螺旋切向汇入水涡流线
        float inwardWorld = fixedLen * 0.72f;
        float rInner = Math.max(innerCore, rOuter - inwardWorld / fieldR);
        float midRWorld = Math.max(0.85f, 0.5f * (rOuter + rInner) * fieldR);
        float tangWorld = fixedLen * 0.66f;
        float sweep = Mth.clamp(tangWorld / midRWorld, 0.36f, 1.30f);

        // 起始半宽略大于目标体型（饱满粗雾），向涡流方向平滑变细（保留 0.38x 雾尾，不聚拢为一点）
        float mistBaseWorld = Mth.clamp(targetWidth * 0.92f, 0.56f, 0.88f);
        float widthRatio = mistBaseWorld / fieldR;
        float alpha = opacity * (0.96f + 0.04f * field.opacity());
        // 支持目标位于玩家/涡流下方（负高度差）：当玩家在目标上方时，主/副雾层整体过渡到涡流下方并向上收敛至涡流底面
        float belowFactor = smooth((-baseLift - 0.12f) / 0.38f);
        float targetMid = baseLift + Math.min(0.36f, targetHeight * 0.20f);
        float mainLift = Mth.clamp(
                Mth.lerp(belowFactor, targetMid, Math.min(targetMid, -0.08f)),
                -MAX_MESH_DROP, MAX_MESH_LIFT);
        float veilOffset = Mth.lerp(belowFactor, Math.min(0.42f, targetHeight * 0.22f), -Math.min(0.30f, targetHeight * 0.16f));
        float veilLift = Mth.clamp(mainLift + veilOffset, -MAX_MESH_DROP, MAX_MESH_LIFT);

        // 主层：宽幅入涡主雾带（head = 1.0f 表示主层）
        ribbons.add(new Ribbon(field, angle, rOuter, rInner, sweep,
                widthRatio, alpha, seed, 1.0f, mainLift, true));
        // 副层：立体包裹雾气薄纱（head = 0.68f 区分副层），在涡流上方/下方均镜像包裹，平视/仰视/俯视皆自然立体
        ribbons.add(new Ribbon(field, angle, rOuter, rInner, sweep * 0.94f,
                widthRatio * 0.78f, alpha * 0.76f, (seed + 0.37f) % 1.0f, 0.68f, veilLift, true));
    }

    /** Pass 0 (shield_heat.fsh, g=1.0): Swirling liquid-arcane refraction lens over the floor. */
    static void drawRefractionDisc(BufferBuilder buffer, Matrix4f pose, List<ShieldGroundRenderer.Field> fields) {
        for (var field : fields) {
            drawFlatPolarDisc(buffer, pose, field, 0.012f, 1.0f, field.opacity() * 0.85f);
        }
    }

    /** Pass 1 (Screen blend): Subtle deep ocean-teal ground glow anchoring the whirlpool without washing out darks. */
    static void drawGlow(BufferBuilder buffer, Matrix4f pose, List<ShieldGroundRenderer.Field> fields, boolean textured) {
        for (var field : fields) {
            float r = field.radius();
            float rCore = Mth.clamp(r * 0.30f, 0.62f, 1.50f);
            float e = field.opacity() * (0.09f + 0.06f * field.intensity());
            int innerCol = emission(0x087082, e);
            int midCol   = emission(0x04344c, e * 0.48f);
            int clear    = 0xff000000;
            glowBand(buffer, pose, field, rCore * 0.25f, 0.008f, clear, rCore, 0.014f, innerCol, textured);
            glowBand(buffer, pose, field, rCore, 0.014f, innerCol, rCore * 2.25f, 0.011f, midCol, textured);
            glowBand(buffer, pose, field, rCore * 2.25f, 0.011f, midCol, r * 0.98f, 0.006f, clear, textured);
        }
    }

    private static void glowBand(BufferBuilder buffer, Matrix4f pose, ShieldGroundRenderer.Field field,
                                 float r0, float h0, int c0, float r1, float h1, int c1, boolean textured) {
        int step = field.distant() ? 2 : 1;
        for (int i = 0; i < GLOW_SECTORS; i += step) {
            int j = Math.min(GLOW_SECTORS, i + step);
            float a0 = i * Mth.TWO_PI / GLOW_SECTORS;
            float a1 = j * Mth.TWO_PI / GLOW_SECTORS;
            float cos0 = Mth.cos(a0), sin0 = Mth.sin(a0);
            float cos1 = Mth.cos(a1), sin1 = Mth.sin(a1);
            if (textured) {
                buffer.vertex(pose, field.x() + cos0 * r0, field.y() + h0, field.z() + sin0 * r0).uv(0f, 0f).color(c0).endVertex();
                buffer.vertex(pose, field.x() + cos1 * r0, field.y() + h0, field.z() + sin1 * r0).uv(0f, 0f).color(c0).endVertex();
                buffer.vertex(pose, field.x() + cos1 * r1, field.y() + h1, field.z() + sin1 * r1).uv(0f, 0f).color(c1).endVertex();
                buffer.vertex(pose, field.x() + cos0 * r1, field.y() + h1, field.z() + sin0 * r1).uv(0f, 0f).color(c1).endVertex();
            } else {
                buffer.vertex(pose, field.x() + cos0 * r0, field.y() + h0, field.z() + sin0 * r0).color(c0).endVertex();
                buffer.vertex(pose, field.x() + cos1 * r0, field.y() + h0, field.z() + sin1 * r0).color(c0).endVertex();
                buffer.vertex(pose, field.x() + cos1 * r1, field.y() + h1, field.z() + sin1 * r1).color(c1).endVertex();
                buffer.vertex(pose, field.x() + cos0 * r1, field.y() + h1, field.z() + sin0 * r1).color(c1).endVertex();
            }
        }
    }

    /**
     * Pass 2 (Mode 3, g = 0.10): Flush ground portal disc for 7-slice interior-raymarched 3D sunken whirlpool!
     * Strictly flat at y = +0.024 so dFdx/dFdy yields an EXACT tangent-space view ray into the sunken 3D funnel!
     */
    static void drawWhirlpoolDisc(BufferBuilder buffer, Matrix4f pose, List<ShieldGroundRenderer.Field> fields,
                                  boolean textured) {
        for (var field : fields) {
            if (textured) {
                drawFlatPolarDisc(buffer, pose, field, 0.024f, 0.10f, field.opacity());
            } else {
                float r = field.radius();
                int c0 = (Math.round(140 * field.opacity()) << 24) | 0x0b6e56;
                int c1 = 0x000b6e56;
                for (int i = 0; i < DISC_SECTORS; i += 2) {
                    int j = Math.min(DISC_SECTORS, i + 2);
                    buffer.vertex(pose, field.x(), field.y() + 0.024f, field.z()).color(c0).endVertex();
                    buffer.vertex(pose, field.x() + COS[i] * r, field.y() + 0.024f, field.z() + SIN[i] * r).color(c1).endVertex();
                    buffer.vertex(pose, field.x() + COS[j] * r, field.y() + 0.024f, field.z() + SIN[j] * r).color(c1).endVertex();
                    buffer.vertex(pose, field.x(), field.y() + 0.024f, field.z()).color(c0).endVertex();
                }
            }
        }
    }

    private static void drawFlatPolarDisc(BufferBuilder buffer, Matrix4f pose, ShieldGroundRenderer.Field field,
                                          float yOff, float kindG, float alpha) {
        float r = field.radius();
        float seedNorm = hashPhase(field.seed());
        // Positive phase in UV rotation => counter-clockwise world spin matching enemy tendrils!
        float rotPhase = seedNorm * Mth.TWO_PI + field.phase();
        float cosP = Mth.cos(rotPhase);
        float sinP = Mth.sin(rotPhase);
        int ink = pack(seedNorm, kindG, field.intensity(), alpha);
        int step = field.distant() ? 2 : 1;
        float y = field.y() + yOff;

        // Single clean horizontal disc (quads from center out to perimeter — 100% planar for exact parallax!)
        for (int i = 0; i < DISC_SECTORS; i += step) {
            int j = Math.min(DISC_SECTORS, i + step);
            float c0 = COS[i], s0 = SIN[i];
            float c1 = COS[j], s1 = SIN[j];
            float u0 = c0 * cosP - s0 * sinP, v0 = c0 * sinP + s0 * cosP;
            float u1 = c1 * cosP - s1 * sinP, v1 = c1 * sinP + s1 * cosP;

            // Degenerate-free inner ring at 0.001 so center UV interpolation is spotless
            float rIn = 0.002f * r;
            buffer.vertex(pose, field.x() + c0 * rIn, y, field.z() + s0 * rIn).uv(u0 * 0.002f, v0 * 0.002f).color(ink).endVertex();
            buffer.vertex(pose, field.x() + c1 * rIn, y, field.z() + s1 * rIn).uv(u1 * 0.002f, v1 * 0.002f).color(ink).endVertex();
            buffer.vertex(pose, field.x() + c1 * r, y, field.z() + s1 * r).uv(u1, v1).color(ink).endVertex();
            buffer.vertex(pose, field.x() + c0 * r, y, field.z() + s0 * r).uv(u0, v0).color(ink).endVertex();
        }
    }

    /** Pass 3 (Mode 3, g = 0.55 surface crests / g = 0.95 target mist wakes). */
    static void drawStreams(BufferBuilder buffer, Matrix4f pose, List<Ribbon> ribbons, boolean textured) {
        drawStreams(buffer, pose, ribbons, textured, false, true);
    }

    /** 按涡流上下分层绘制雾带，保证下方目标的雾先于涡流盘绘制（俯视时真实位于水涡下方）。 */
    static void drawStreams(BufferBuilder buffer, Matrix4f pose, List<Ribbon> ribbons, boolean textured,
                            boolean includeBelow, boolean includeAbove) {
        List<Ribbon> sorted = ribbons.stream()
                .filter(r -> {
                    boolean below = r.isInfall() && r.sourceLift() < 0.0f;
                    return below ? includeBelow : includeAbove;
                })
                .sorted(Comparator.comparingDouble(SiphonRibbonMesh::cameraDistance).reversed())
                .toList();
        for (Ribbon ribbon : sorted) {
            int count = ribbon.field().distant() ? 24 : (ribbon.isInfall() ? 36 : 64);
            Section[] sections = new Section[count + 1];
            for (int i = 0; i <= count; i++) {
                sections[i] = section(ribbon, i / (float) count);
            }
            for (int i = 1; i < sections.length; i++) {
                Section last = sections[i - 1];
                Section next = sections[i];
                for (int j = 1; j < CROSS_SECTION.length; j++) {
                    float from = CROSS_SECTION[j - 1];
                    float to = CROSS_SECTION[j];
                    streamVertex(buffer, pose, ribbon, last, from, textured);
                    streamVertex(buffer, pose, ribbon, last, to, textured);
                    streamVertex(buffer, pose, ribbon, next, to, textured);
                    streamVertex(buffer, pose, ribbon, next, from, textured);
                }
            }
        }
    }

    private static void streamVertex(BufferBuilder buffer, Matrix4f pose, Ribbon ribbon, Section section,
                                     float cross, boolean textured) {
        Point p = offset(ribbon, section, cross);
        if (textured) {
            float kind = ribbon.isInfall() ? 0.95f : 0.55f;
            int ink = pack(ribbon.seed(), kind, ribbon.field().intensity(), section.alpha());
            buffer.vertex(pose, p.x(), p.y(), p.z()).uv(section.t(), cross).color(ink).endVertex();
        } else {
            float fade = 1.0f - Math.abs(cross);
            int rgb = ShieldFieldMesh.mix(0x0b5244, 0x9cfce6, fade);
            int col = (Mth.clamp(Math.round(255 * section.alpha() * fade * 0.60f), 0, 255) << 24) | rgb;
            buffer.vertex(pose, p.x(), p.y(), p.z()).color(col).endVertex();
        }
    }

    /**
     * Pass 4 (Mode 4, Screen Blend):
     * - Velocity-stretched suction droplets/foam streaks skimming low along the whirlpool surface
     *   and spiraling inward into the drain (g = 0.65) — sells physical whirlpool suction!
     *   (Old chest contact spark removed along with the tether drag effect.)
     */
    static void drawAccents(BufferBuilder buffer, Matrix4f pose, List<ShieldGroundRenderer.Field> fields,
                            List<Ribbon> ribbons, Vector3f camRight, Vector3f camUp, float time) {
        // Ground-skimming velocity-stretched suction droplets accelerating down into the whirlpool drain!
        float t = time * 0.05f;
        for (var field : fields) {
            int count = field.distant() ? 14 : SUCTION_MOTES;
            float radius = field.radius();
            float basePhase = hashPhase(field.seed()) * Mth.TWO_PI - field.phase();
            for (int i = 0; i < count; i++) {
                float h0 = hashPhase(field.seed() * 37 + i * 211 + 19);
                float h1 = hashPhase(field.seed() * 61 + i * 337 + 53);
                float h2 = hashPhase(field.seed() * 83 + i * 479 + 97);

                // Strictly constant suction speed -> ZERO jump on stack/radius change!
                float speed = 0.24f + 0.16f * h1;
                float u = (t * speed + h0) % 1.0f;
                if (u < 0.0f) u += 1.0f;

                float startR = 0.72f + 0.26f * h2;
                float endR = Mth.clamp(0.24f / Math.max(0.85f, radius), 0.05f, 0.14f);
                // Accelerates as it approaches the whirlpool drain!
                float rNorm = Mth.lerp(u * (0.48f + 0.52f * u), startR, endR);
                float angle = basePhase + h2 * Mth.TWO_PI + 3.20f * (float) Math.log(Math.max(rNorm, 0.05f));

                float rWorld = rNorm * radius;
                float px = field.x() + Mth.cos(angle) * rWorld;
                float pz = field.z() + Mth.sin(angle) * rWorld;
                // Strictly low ground-skimming height (NOT rising like a tornado!) — gently dips toward the drain
                float py = field.y() + 0.032f + (0.045f + 0.065f * h1) * (1.0f - u * 0.65f);

                // Velocity-stretched streak aligned tangentially along the inward spiral motion!
                float tangX = Mth.sin(angle) * 0.95f - Mth.cos(angle) * 0.31f;
                float tangZ = -Mth.cos(angle) * 0.95f - Mth.sin(angle) * 0.31f;
                float projR = tangX * camRight.x() + tangZ * camRight.z();
                float projU = tangX * camUp.x() + tangZ * camUp.z();
                float projLen = Mth.sqrt(projR * projR + projU * projU);
                float cr = projLen > 1.0e-4f ? projR / projLen : 1.0f;
                float sr = projLen > 1.0e-4f ? projU / projLen : 0.0f;

                // Stretches longer & sleeker as speed increases near the eye, shrinks as it drops down the drain
                float sizeScale = (0.85f + 0.45f * u) * (1.0f - 0.55f * smooth((u - 0.72f) / 0.28f));
                float lenHalf = (0.14f + 0.14f * h1) * sizeScale;
                float widHalf = (0.026f + 0.016f * h2) * sizeScale;

                float life = smooth(u / 0.16f) * (1.0f - smooth((u - 0.78f) / 0.22f));
                float alpha = field.opacity() * life * (0.48f + 0.34f * field.intensity());
                if (alpha <= 0.005f) continue;

                float rx = (camRight.x() * cr + camUp.x() * sr) * lenHalf;
                float ry = (camRight.y() * cr + camUp.y() * sr) * lenHalf;
                float rz = (camRight.z() * cr + camUp.z() * sr) * lenHalf;
                float ux = (-camRight.x() * sr + camUp.x() * cr) * widHalf;
                float uy = (-camRight.y() * sr + camUp.y() * cr) * widHalf;
                float uz = (-camRight.z() * sr + camUp.z() * cr) * widHalf;

                int ink = pack(h0, 0.65f, u, alpha);
                buffer.vertex(pose, px - rx - ux, py - ry - uy, pz - rz - uz).uv(-1f, -1f).color(ink).endVertex();
                buffer.vertex(pose, px + rx - ux, py + ry - uy, pz + rz - uz).uv(1f, -1f).color(ink).endVertex();
                buffer.vertex(pose, px + rx + ux, py + ry + uy, pz + rz + uz).uv(1f, 1f).color(ink).endVertex();
                buffer.vertex(pose, px - rx + ux, py - ry + uy, pz - rz + uz).uv(-1f, 1f).color(ink).endVertex();
            }
        }
    }

    private static void billboard(BufferBuilder buffer, Matrix4f pose, float cx, float cy, float cz,
                                  Vector3f right, Vector3f up, float halfX, float halfY, int ink) {
        float rx = right.x() * halfX, ry = right.y() * halfX, rz = right.z() * halfX;
        float ux = up.x() * halfY, uy = up.y() * halfY, uz = up.z() * halfY;
        buffer.vertex(pose, cx - rx - ux, cy - ry - uy, cz - rz - uz).uv(-1f, -1f).color(ink).endVertex();
        buffer.vertex(pose, cx + rx - ux, cy + ry - uy, cz + rz - uz).uv(1f, -1f).color(ink).endVertex();
        buffer.vertex(pose, cx + rx + ux, cy + ry + uy, cz + rz + uz).uv(1f, 1f).color(ink).endVertex();
        buffer.vertex(pose, cx - rx + ux, cy - ry + uy, cz - rz + uz).uv(-1f, 1f).color(ink).endVertex();
    }

    private static Section section(Ribbon ribbon, float t) {
        Point c = point(ribbon, t);
        Point a = point(ribbon, Math.min(1.0f, t + 0.018f));
        Point b = point(ribbon, Math.max(0.0f, t - 0.018f));
        float dx = a.x() - b.x();
        float dz = a.z() - b.z();
        float len = Mth.sqrt(dx * dx + dz * dz);
        float inv = len > 1.0e-6f ? 1.0f / len : 0.0f;

        float rNorm = Mth.sqrt(c.x() * c.x() + c.z() * c.z());
        float width;
        if (ribbon.isInfall()) {
            // 目标处最宽（粗）-> 向玩家脚底/涡流方向平滑变细（保留 0.38x 雾尾宽度，不聚拢为一个尖点）
            float taper = Mth.lerp(smooth(t), 1.00f, 0.38f);
            float bloom = 0.92f + 0.10f * smooth(t / 0.14f);
            width = ribbon.width() * taper * bloom;
        } else {
            float bell = Mth.sin(Mth.PI * Mth.clamp(t, 0.0f, 1.0f));
            width = ribbon.width() * (0.12f + (float) Math.pow(Math.max(0.0f, bell), 0.70f));
            width = Math.min(width, Math.max(0.022f, rNorm * 0.45f));
        }

        // 入涡雾效的首尾软化交由着色器统一精确控制，避免顶点与片元重复相乘导致过淡
        float startFade = ribbon.isInfall() ? 1.0f : smooth(t / 0.16f);
        float endFade = ribbon.isInfall() ? 1.0f : (1.0f - smooth((t - 0.78f) / 0.22f));

        // 副层（head < 0.85）带柔和立体倾角，主层平顺贴入水涡表面
        boolean upperVeil = ribbon.isInfall() && ribbon.head() < 0.85f;
        float bank = ribbon.isInfall()
                ? (upperVeil ? (0.76f * (1.0f - 0.50f * t)) : (0.16f * (1.0f - smooth(t / 0.65f))))
                : 0.08f;
        return new Section(c, -dz * inv, dx * inv, width, ribbon.opacity() * startFade * endFade, t, bank);
    }

    private static Point point(Ribbon ribbon, float t) {
        if (ribbon.isInfall()) {
            // 固定短距离：由目标向玩家脚底方向平滑收敛，并沿涡流逆时针螺旋切向融入水涡流线
            float radialPull = t * (0.82f + 0.18f * t);
            float radius = Mth.lerp(radialPull, ribbon.outer(), ribbon.inner());
            float angle = ribbon.angle() - ribbon.sweep() * (t * (0.42f + 0.58f * t));
            // 目标在涡流上方时贴合至涡流上表面；目标在涡流下方时平滑收敛至涡流下表面（跨高度连续过渡，无跳变）
            boolean upperVeil = ribbon.head() < 0.85f;
            float aboveEnd = upperVeil ? 0.095f : 0.048f;
            float belowEnd = upperVeil ? -0.075f : -0.022f;
            float sideT = smooth((ribbon.sourceLift() + 0.16f) / 0.32f);
            float endLift = Mth.lerp(sideT, belowEnd, aboveEnd);
            float descent = 1.0f - smooth(t / 0.78f);
            float lift = endLift + (ribbon.sourceLift() - endLift) * descent;
            return new Point(Mth.cos(angle) * radius, lift, Mth.sin(angle) * radius);
        }

        // Flush water-surface spiral sweep (y = 0.036..0.062 — strictly flat whirlpool surface!)
        float radialDrop = (float) Math.pow(Mth.clamp(t, 0.0f, 1.0f), 1.80f);
        float radius = Mth.lerp(1.0f - radialDrop, ribbon.inner(), ribbon.outer());
        float angle = ribbon.angle() - ribbon.sweep() * (t * (0.86f + 0.14f * t));
        float lift = 0.036f + 0.022f * Mth.sin(Mth.PI * t);
        return new Point(Mth.cos(angle) * radius, lift, Mth.sin(angle) * radius);
    }

    private static Point offset(Ribbon ribbon, Section section, float cross) {
        var field = ribbon.field();
        float radius = field.radius();
        Point c = section.center();
        float maxWidthWorld = ribbon.isInfall() ? 0.96f : 0.56f;
        float maxRatioWidth = Math.min(section.width(), maxWidthWorld / Math.max(0.8f, radius));
        float side = maxRatioWidth * cross * Mth.cos(section.bank());
        float x = c.x() + section.nx() * side;
        float z = c.z() + section.nz() * side;
        float horizW = maxRatioWidth * radius;
        float lift = c.y() + horizW * cross * Mth.sin(section.bank()) * (ribbon.isInfall() ? 0.52f : 0.42f);
        float minLift = ribbon.isInfall() ? -MAX_MESH_DROP : 0.028f;
        return new Point(field.x() + x * radius,
                field.y() + Mth.clamp(lift, minLift, MAX_MESH_LIFT),
                field.z() + z * radius);
    }

    private static double cameraDistance(Ribbon ribbon) {
        Point p = point(ribbon, 0.50f);
        var field = ribbon.field();
        double x = field.x() + p.x() * field.radius();
        double y = field.y() + p.y();
        double z = field.z() + p.z() * field.radius();
        return x * x + y * y + z * z;
    }

    static float smooth(float f) {
        float t = Mth.clamp(f, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float hashPhase(int seed) {
        int x = seed * 0x7feb352d;
        x = (x ^ (x >>> 16)) * 0x846ca68b;
        return ((x ^ (x >>> 15)) >>> 8) * 0x1.0p-24f;
    }

    private static int emission(int rgb, float energy) {
        return 0xff000000 | ShieldFieldMesh.mix(0, rgb, Mth.clamp(energy, 0.0f, 1.0f));
    }

    private static int pack(float r, float g, float b, float a) {
        return (Mth.clamp(Math.round(a * 255f), 0, 255) << 24)
                | (Mth.clamp(Math.round(r * 255f), 0, 255) << 16)
                | (Mth.clamp(Math.round(g * 255f), 0, 255) << 8)
                | Mth.clamp(Math.round(b * 255f), 0, 255);
    }
}
