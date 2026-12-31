package com.gytrinket.gytrinket.client.shield.type;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.util.Mth;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;

/**
 * Living solar-ember crown geometry for the Aura shield:
 * - Seamless polar heat shimmer curtain (shield_heat.fsh)
 * - Wide breathable Screen-blend ground thermal glow
 * - Screen-blend expanding inner thermal waves (Mode 2)
 * - Organic undulating molten-ember perimeter bed (Mode 0)
 * - Triple-layered volumetric rising & flared flame curtains readable from every angle (Mode 1)
 * - Screen-blend sparkling drifting embers (Mode 2)
 */
final class ShieldFieldMesh {
    enum Pass { HEAT, GLOW, WAVES, SURFACE, CURTAINS, EMBERS }

    private static final int SECTORS = 96;
    private static final float[] COS = new float[SECTORS + 1];
    private static final float[] SIN = new float[SECTORS + 1];

    static {
        for (int i = 0; i <= SECTORS; i++) {
            float angle = i * Mth.TWO_PI / SECTORS;
            COS[i] = Mth.cos(angle);
            SIN[i] = Mth.sin(angle);
        }
    }

    private final BufferBuilder buffer;
    private final Matrix4f pose;
    private final float x, y, z, radius, opacity, time;
    private final int seed, step;
    private final Vector3f camRight, camUp;

    private ShieldFieldMesh(BufferBuilder buffer, Matrix4f pose, float x, float y, float z, float radius,
                            float opacity, float time, int seed, boolean distant,
                            Vector3f camRight, Vector3f camUp) {
        this.buffer = buffer;
        this.pose = pose;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.opacity = opacity;
        this.time = time;
        this.seed = seed;
        this.step = distant ? 2 : 1;
        this.camRight = camRight;
        this.camUp = camUp;
    }

    static void draw(BufferBuilder buffer, Matrix4f pose, Pass pass, float x, float y, float z,
                     float radius, float opacity, float time, int seed, boolean distant,
                     Vector3f camRight, Vector3f camUp) {
        var mesh = new ShieldFieldMesh(buffer, pose, x, y, z, radius, opacity, time, seed, distant, camRight, camUp);
        switch (pass) {
            case HEAT -> mesh.heat();
            case GLOW -> mesh.groundGlow();
            case WAVES -> mesh.innerThermalWaves();
            case SURFACE -> mesh.emberBase();
            case CURTAINS -> mesh.flameCurtains();
            case EMBERS -> mesh.driftingEmbers();
        }
    }

    /**
     * Multi-layer rising thermal heat-haze distortion volume around Aura's flames:
     * - Layer 1 (g = 0.00): Tall buoyant heat-shimmer curtain rising well ABOVE the flame tips
     *   so terrain, walls, and entities seen through/above the fire visibly waver in hot air.
     * - Layer 2 (g = 0.25): Gently sloped overhead heat shimmer band over the burning ring
     *   so steep 3rd-person views also see heat distortion over ground & nearby mobs.
     */
    private void heat() {
        float seedNorm = (seed & 255) / 255.0f;
        float baseR = radius * 0.968f;
        float top = Mth.clamp(radius * 0.54f, 1.45f, 2.25f);
        float tSlow = time * 0.085f;
        int hStep = Math.max(step, 2);

        // Layer 1: Tall buoyant rising convection plume (g = 0.0)
        int plumeInk = pack(seedNorm, 0.0f, 0.0f, opacity);
        int rows = 4;
        for (int row = 0; row < rows; row++) {
            float v0 = row / (float) rows;
            float v1 = (row + 1f) / rows;
            float y0 = 0.03f + v0 * top;
            float y1 = 0.03f + v1 * top;
            float flare0 = 0.20f * v0 * v0;
            float flare1 = 0.20f * v1 * v1;
            for (int i = 0; i < SECTORS; i += hStep) {
                int j = Math.min(SECTORS, i + hStep);
                float u0 = i / (float) SECTORS;
                float u1 = j / (float) SECTORS;
                float swayI0 = 0.04f * v0 * Mth.sin(u0 * Mth.TWO_PI * 5.0f - tSlow);
                float swayJ0 = 0.04f * v0 * Mth.sin(u1 * Mth.TWO_PI * 5.0f - tSlow);
                float swayI1 = 0.04f * v1 * Mth.sin(u0 * Mth.TWO_PI * 5.0f - tSlow);
                float swayJ1 = 0.04f * v1 * Mth.sin(u1 * Mth.TWO_PI * 5.0f - tSlow);

                float rI0 = baseR + flare0 + swayI0;
                float rJ0 = baseR + flare0 + swayJ0;
                float rI1 = baseR + flare1 + swayI1;
                float rJ1 = baseR + flare1 + swayJ1;

                texVertex(x + COS[i] * rI0, y + y0, z + SIN[i] * rI0, u0, v0, plumeInk);
                texVertex(x + COS[j] * rJ0, y + y0, z + SIN[j] * rJ0, u1, v0, plumeInk);
                texVertex(x + COS[j] * rJ1, y + y1, z + SIN[j] * rJ1, u1, v1, plumeInk);
                texVertex(x + COS[i] * rI1, y + y1, z + SIN[i] * rI1, u0, v1, plumeInk);
            }
        }

        // Layer 2: Flared thermal canopy over the flame bed for overhead / 3rd-person visibility (g = 0.25)
        float flareOut = Mth.clamp(radius * 0.14f, 0.34f, 0.68f);
        float rInner = Math.max(0.25f, baseR - 0.28f);
        float rOuter = baseR + flareOut + 0.24f;
        int canopyInk = pack(seedNorm, 0.25f, 0.0f, opacity * 0.94f);
        for (int i = 0; i < SECTORS; i += hStep) {
            int j = Math.min(SECTORS, i + hStep);
            float u0 = i / (float) SECTORS;
            float u1 = j / (float) SECTORS;
            texVertex(x + COS[i] * rInner, y + 0.08f, z + SIN[i] * rInner, u0, 0f, canopyInk);
            texVertex(x + COS[j] * rInner, y + 0.08f, z + SIN[j] * rInner, u1, 0f, canopyInk);
            texVertex(x + COS[j] * rOuter, y + 0.44f, z + SIN[j] * rOuter, u1, 1f, canopyInk);
            texVertex(x + COS[i] * rOuter, y + 0.44f, z + SIN[i] * rOuter, u0, 1f, canopyInk);
        }
    }

    /** Wide, warm, breathable Screen-blend ground thermal illumination. */
    private void groundGlow() {
        float center = radius * 0.965f;
        float innerReach = Mth.clamp(radius * 0.28f, 0.58f, 1.38f);
        float outerReach = Mth.clamp(radius * 0.18f, 0.38f, 0.90f);
        float breathe = 0.88f + 0.12f * Mth.sin(time * 0.08f + (seed & 31));
        int peak = emission(0xff4a0e, 0.38f * breathe);
        int warm = emission(0xb82404, 0.16f * breathe);
        int clear = 0xff000000;

        band(Math.max(0.15f, center - innerReach), 0.008f, clear,
                Math.max(0.20f, center - innerReach * 0.38f), 0.012f, warm);
        band(Math.max(0.20f, center - innerReach * 0.38f), 0.012f, warm,
                center, 0.016f, peak);
        band(center, 0.016f, peak,
                center + outerReach * 0.44f, 0.012f, warm);
        band(center + outerReach * 0.44f, 0.012f, warm,
                center + outerReach, 0.008f, clear);
    }

    /** Mode 2 (Screen Blend, g = 1.0): Subtle expanding inner thermal waves across aura interior. */
    private void innerThermalWaves() {
        float seedNorm = (seed & 255) / 255.0f;
        int waveInk = pack(seedNorm, 1.0f, 0.0f, opacity);
        float rInner = Math.max(0.24f, radius * 0.15f);
        float rOuter = radius * 0.985f;
        int wStep = Math.max(step, 2);
        for (int i = 0; i < SECTORS; i += wStep) {
            int j = Math.min(SECTORS, i + wStep);
            float u0 = i / (float) SECTORS;
            float u1 = j / (float) SECTORS;
            texVertex(x + COS[i] * rInner, y + 0.012f, z + SIN[i] * rInner, u0, 0.15f, waveInk);
            texVertex(x + COS[j] * rInner, y + 0.012f, z + SIN[j] * rInner, u1, 0.15f, waveInk);
            texVertex(x + COS[j] * rOuter, y + 0.012f, z + SIN[j] * rOuter, u1, 1.0f, waveInk);
            texVertex(x + COS[i] * rOuter, y + 0.012f, z + SIN[i] * rOuter, u0, 1.0f, waveInk);
        }
    }

    /** Mode 0: Generous organic molten-ember perimeter bed feeding the rising flames. */
    private void emberBase() {
        float seedNorm = (seed & 255) / 255.0f;
        float center = radius * 0.968f;
        float halfW = Mth.clamp(radius * 0.078f, 0.16f, 0.34f);
        int ringInk = pack(seedNorm, 0.0f, 0.0f, opacity);
        for (int i = 0; i < SECTORS; i += step) {
            int j = Math.min(SECTORS, i + step);
            float u0 = i / (float) SECTORS;
            float u1 = j / (float) SECTORS;
            texVertex(x + COS[i] * (center - halfW), y + 0.014f, z + SIN[i] * (center - halfW), u0, -1f, ringInk);
            texVertex(x + COS[j] * (center - halfW), y + 0.014f, z + SIN[j] * (center - halfW), u1, -1f, ringInk);
            texVertex(x + COS[j] * center, y + 0.026f, z + SIN[j] * center, u1, 0f, ringInk);
            texVertex(x + COS[i] * center, y + 0.026f, z + SIN[i] * center, u0, 0f, ringInk);

            texVertex(x + COS[i] * center, y + 0.026f, z + SIN[i] * center, u0, 0f, ringInk);
            texVertex(x + COS[j] * center, y + 0.026f, z + SIN[j] * center, u1, 0f, ringInk);
            texVertex(x + COS[j] * (center + halfW), y + 0.014f, z + SIN[j] * (center + halfW), u1, 1f, ringInk);
            texVertex(x + COS[i] * (center + halfW), y + 0.014f, z + SIN[i] * (center + halfW), u0, 1f, ringInk);
        }
    }

    /**
     * Mode 1: Triple-layered volumetric rising & flared flame curtains.
     * - Layer 0 (g=0.0): Inner warm flame veil curling softly inward
     * - Layer 1 (g=0.5): Radially flared flame tongues (gives lush organic fire profile even from steep top-down!)
     * - Layer 2 (g=1.0): Tall dancing flame crown rising dynamically around the ring
     */
    private void flameCurtains() {
        float seedNorm = (seed & 255) / 255.0f;
        float baseR = radius * 0.968f;
        float height = Mth.clamp(radius * 0.23f, 0.56f, 1.05f);

        // Layer 0: Inner warm flame veil
        drawCurtainLayer(baseR - 0.05f, height * 0.78f, -0.12f, 0.04f,
                pack(seedNorm, 0.0f, 0.0f, opacity), 4);

        // Layer 1: Flared outward flame tongues (clearly visible from steep overhead & 3rd-person!)
        float flareOut = Mth.clamp(radius * 0.11f, 0.28f, 0.56f);
        drawCurtainLayer(baseR - 0.02f, height * 0.44f, flareOut * 0.55f, flareOut,
                pack(seedNorm, 0.5f, 0.3f, opacity), 4);

        // Layer 2: Tall dancing flame crown
        if (step == 1) {
            drawCurtainLayer(baseR + 0.03f, height, 0.10f, -0.09f,
                    pack(seedNorm, 1.0f, 0.6f, opacity), 5);
        }
    }

    private void drawCurtainLayer(float baseR, float maxH, float midBend, float tipBend, int ink, int rows) {
        float tSlow = time * 0.085f;
        for (int row = 0; row < rows; row++) {
            float v0 = row / (float) rows;
            float v1 = (row + 1f) / rows;
            float y0 = 0.016f + v0 * maxH;
            float y1 = 0.016f + v1 * maxH;
            float bend0 = Mth.sin(v0 * Mth.PI) * midBend + v0 * v0 * tipBend;
            float bend1 = Mth.sin(v1 * Mth.PI) * midBend + v1 * v1 * tipBend;
            for (int i = 0; i < SECTORS; i += step) {
                int j = Math.min(SECTORS, i + step);
                float u0 = i / (float) SECTORS;
                float u1 = j / (float) SECTORS;
                float swayI0 = 0.035f * v0 * Mth.sin(u0 * Mth.TWO_PI * 6.0f - tSlow);
                float swayJ0 = 0.035f * v0 * Mth.sin(u1 * Mth.TWO_PI * 6.0f - tSlow);
                float swayI1 = 0.035f * v1 * Mth.sin(u0 * Mth.TWO_PI * 6.0f - tSlow);
                float swayJ1 = 0.035f * v1 * Mth.sin(u1 * Mth.TWO_PI * 6.0f - tSlow);

                float rI0 = baseR + bend0 + swayI0;
                float rJ0 = baseR + bend0 + swayJ0;
                float rI1 = baseR + bend1 + swayI1;
                float rJ1 = baseR + bend1 + swayJ1;

                texVertex(x + COS[i] * rI0, y + y0, z + SIN[i] * rI0, u0, v0, ink);
                texVertex(x + COS[j] * rJ0, y + y0, z + SIN[j] * rJ0, u1, v0, ink);
                texVertex(x + COS[j] * rJ1, y + y1, z + SIN[j] * rJ1, u1, v1, ink);
                texVertex(x + COS[i] * rI1, y + y1, z + SIN[i] * rI1, u0, v1, ink);
            }
        }
    }

    /** Mode 2 (Screen Blend, g = 0.0): Sparkling glowing embers rising in thermal updrafts. */
    private void driftingEmbers() {
        int count = step == 1 ? 44 : 18;
        float baseR = radius * 0.968f;
        float maxRise = Mth.clamp(radius * 0.36f, 0.85f, 1.55f);
        for (int i = 0; i < count; i++) {
            int key = seed * 1933 + i * 739;
            float period = 32.0f + random(key + 1) * 34.0f;
            float cycle = time / period + random(key + 2) * 5.0f;
            int birth = Mth.floor(cycle);
            float age = cycle - birth;
            int var = key + birth * 1151;

            float baseAngle = Mth.TWO_PI * (i + random(var + 3) * 0.88f) / count;
            float swirl = (random(var + 4) - 0.5f) * 0.28f * age + 0.055f * Mth.sin(age * 9.5f + random(var + 5) * 6.0f);
            float radialOff = (random(var + 6) - 0.5f) * 0.38f + 0.10f * Mth.sin(age * 5.0f + var);
            float r = baseR + radialOff;
            float ang = baseAngle + swirl;

            float px = x + Mth.cos(ang) * r;
            float py = y + 0.05f + maxRise * (0.42f * age + 0.58f * age * age) * (0.50f + 0.60f * random(var + 7));
            float pz = z + Mth.sin(ang) * r;

            float fade = smooth(age / 0.12f) * (1.0f - smooth((age - 0.52f) / 0.48f));
            float flicker = 0.72f + 0.28f * Mth.sin(time * 0.52f + i * 3.7f);
            float sizeW = (0.048f + 0.042f * random(var + 8)) * (1.0f - 0.35f * age);
            float sizeH = sizeW * 1.45f;
            float temp = 1.0f - age * 0.72f;
            int ink = pack(temp, 0.0f, 0.0f, opacity * fade * flicker * 0.96f);

            float rx = camRight.x() * sizeW, ry = camRight.y() * sizeW, rz = camRight.z() * sizeW;
            float ux = camUp.x() * sizeH, uy = camUp.y() * sizeH, uz = camUp.z() * sizeH;
            texVertex(px - rx - ux, py - ry - uy, pz - rz - uz, -1f, -1f, ink);
            texVertex(px + rx - ux, py + ry - uy, pz + rz - uz, 1f, -1f, ink);
            texVertex(px + rx + ux, py + ry + uy, pz + rz + uz, 1f, 1f, ink);
            texVertex(px - rx + ux, py - ry + uy, pz - rz + uz, -1f, 1f, ink);
        }
    }

    private void band(float r0, float h0, int c0, float r1, float h1, int c1) {
        for (int i = 0; i < SECTORS; i += step) {
            int j = Math.min(SECTORS, i + step);
            texVertex(x + COS[i] * r0, y + h0, z + SIN[i] * r0, 0f, 0f, c0);
            texVertex(x + COS[j] * r0, y + h0, z + SIN[j] * r0, 0f, 0f, c0);
            texVertex(x + COS[j] * r1, y + h1, z + SIN[j] * r1, 0f, 0f, c1);
            texVertex(x + COS[i] * r1, y + h1, z + SIN[i] * r1, 0f, 0f, c1);
        }
    }

    private void texVertex(float px, float py, float pz, float u, float v, int ink) {
        buffer.vertex(pose, px, py, pz).uv(u, v).color(ink).endVertex();
    }

    private void vertex(float px, float py, float pz, int ink) {
        buffer.vertex(pose, px, py, pz).color(ink).endVertex();
    }

    private int emission(int rgb, float energy) {
        return 0xff000000 | mix(0, rgb, Mth.clamp(opacity * energy, 0.0f, 1.0f));
    }

    private static int pack(float r, float g, float b, float a) {
        return (Mth.clamp(Math.round(a * 255f), 0, 255) << 24)
                | (Mth.clamp(Math.round(r * 255f), 0, 255) << 16)
                | (Mth.clamp(Math.round(g * 255f), 0, 255) << 8)
                | Mth.clamp(Math.round(b * 255f), 0, 255);
    }

    static int mix(int a, int b, float t) {
        return Math.round(Mth.lerp(t, a >> 16 & 255, b >> 16 & 255)) << 16
                | Math.round(Mth.lerp(t, a >> 8 & 255, b >> 8 & 255)) << 8
                | Math.round(Mth.lerp(t, a & 255, b & 255));
    }

    private static float smooth(float value) {
        float t = Mth.clamp(value, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float random(int key) {
        key ^= key >>> 16;
        key *= 0x7feb352d;
        key ^= key >>> 15;
        key *= 0x846ca68b;
        key ^= key >>> 16;
        return (key >>> 8) * 0x1.0p-24f;
    }
}
