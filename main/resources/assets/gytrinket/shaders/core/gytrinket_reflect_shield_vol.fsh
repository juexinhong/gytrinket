#version 150

in vec2 texCoord;
in vec3 viewPos;

uniform mat4 InvModelViewMat;
uniform mat4 InvProjMat;
uniform sampler2D SceneDepth;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;
uniform vec2 DepthScale;

uniform vec3 CamRight;
uniform vec3 CamUp;
uniform vec3 Forward;
uniform vec3 WaveCenter;

uniform float MaxSpan;
uniform float MaxBack;
uniform float MaxForward;

uniform float OuterHW;
uniform float OuterLen;
uniform float DiffHW;
uniform float DiffLen;
uniform float DiffAlpha;
uniform float BurstRadius;
uniform float BurstAlpha;
uniform float Progress;
uniform float FadeAlpha;
uniform float Seed;
uniform float DetailScale;

out vec4 fragColor;

// Local space: WaveCenter = impact origin (z=0), CamRight = +X, CamUp = +Y, Forward = +Z
// SDF convention: positive = inside, negative = outside

vec3 toLocal(vec3 worldPos) {
    vec3 offset = worldPos - WaveCenter;
    return vec3(dot(offset, CamRight), dot(offset, CamUp), dot(offset, Forward));
}

// Exact Nova Drift sRetaliationLanceShield 3D solid of revolution:
// Compact beveled rear wedge (z < 0) + ultra-sleek piercing needle lance (z >= 0)
float lanceSDF(vec3 p, float hw, float len, float rearLen) {
    if (hw <= 0.0005 || len <= 0.0005) return -100.0;
    float r = length(p.xy);
    float z = p.z;
    if (z >= 0.0) {
        if (z >= len) {
            return -length(vec2(r, z - len));
        }
        float u = z / max(len, 0.001);
        float rBound = hw * (1.0 - 0.42 * u - 0.58 * pow(u, 3.0));
        float drdz = (-0.42 - 1.74 * u * u) * hw / max(len, 0.001);
        return (rBound - r) / sqrt(1.0 + drdz * drdz);
    } else {
        float bz = -z;
        if (bz >= rearLen) {
            return -length(vec2(r, bz - rearLen));
        }
        float u = bz / max(rearLen, 0.001);
        float rBound = hw * sqrt(max(1.0 - pow(u, 1.85), 0.0));
        if (r <= rBound) {
            return min(rBound - r, rearLen - bz);
        }
        return -(r - rBound);
    }
}

float boxFade(vec3 p) {
    float cr = length(p.xy);
    float fadeR  = smoothstep(MaxSpan, MaxSpan * 0.80, cr);
    float fadeZf = smoothstep(MaxForward, MaxForward * 0.84, p.z);
    float fadeZb = smoothstep(-MaxBack, -MaxBack * 0.80, p.z);
    return fadeR * fadeZf * fadeZb;
}

void main() {
    if (FadeAlpha <= 0.002 && DiffAlpha <= 0.002 && BurstAlpha <= 0.002) discard;

    vec3 worldPos = (InvModelViewMat * vec4(viewPos, 1.0)).xyz;
    vec3 camWorld = (InvModelViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;

    vec3 localOrigin = toLocal(worldPos);
    vec3 localCamPos = toLocal(camWorld);
    vec3 rd = normalize(localOrigin - localCamPos);

    // Exact ray-AABB intersection in local space (back-face culling guarantees 1 fragment per ray)
    vec3 boxMin = vec3(-MaxSpan, -MaxSpan, -MaxBack);
    vec3 boxMax = vec3( MaxSpan,  MaxSpan,  MaxForward);
    vec3 safeRd = vec3(
        abs(rd.x) < 1e-6 ? (rd.x < 0.0 ? -1e-6 : 1e-6) : rd.x,
        abs(rd.y) < 1e-6 ? (rd.y < 0.0 ? -1e-6 : 1e-6) : rd.y,
        abs(rd.z) < 1e-6 ? (rd.z < 0.0 ? -1e-6 : 1e-6) : rd.z
    );
    vec3 t0 = (boxMin - localCamPos) / safeRd;
    vec3 t1 = (boxMax - localCamPos) / safeRd;
    vec3 tMinV = min(t0, t1);
    vec3 tMaxV = max(t0, t1);
    float tNear = max(max(tMinV.x, tMinV.y), tMinV.z);
    float tFar  = min(min(tMaxV.x, tMaxV.y), tMaxV.z);

    float tStart = max(tNear, 0.0);
    if (tFar <= tStart) discard;

    // Exact pixel-level terrain/entity depth occlusion (works identically in Vanilla & Iris)
    if (UseSceneDepth > 0.5) {
        vec2 depthUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv * DepthScale).r;
        if (sceneZ < 0.99999) {
            vec4 clipP = vec4(depthUv * 2.0 - 1.0, sceneZ * 2.0 - 1.0, 1.0);
            vec4 viewP = InvProjMat * clipP;
            float tScene = length(viewP.xyz / max(abs(viewP.w), 1e-6));
            tFar = min(tFar, tScene);
            if (tFar <= tStart) discard;
        }
    }

    // Exact measured Nova Drift sRetaliationLanceShield color zones:
    vec3 colWhite  = vec3(1.00, 1.00, 1.00);
    vec3 colCyan   = vec3(0.02, 0.86, 1.00);
    vec3 colAzure  = vec3(0.00, 0.54, 1.00);
    vec3 colCobalt = vec3(0.21, 0.30, 1.00);
    vec3 colIndigo = vec3(0.26, 0.02, 0.80);
    vec3 colDiff   = vec3(0.06, 0.24, 0.96);

    float activeHW = max(max(OuterHW, DiffHW), 0.02);
    float rear4 = OuterHW * 0.44;
    float hw4 = OuterHW;          float len4 = OuterLen;
    float hw3 = OuterHW * 0.85;   float len3 = OuterLen * 0.62;   float rear3 = rear4 * 0.95;
    float hw2 = OuterHW * 0.69;   float len2 = OuterLen * 0.44;   float rear2 = rear4 * 0.90;
    float hw1 = OuterHW * 0.52;   float len1 = OuterLen * 0.33;   float rear1 = rear4 * 0.85;

    float rearDiff = DiffHW * 0.44;
    float cool = smoothstep(0.45, 1.0, Progress);

    // ===== 1) Analytical 3D Imploding Origin Burst Orb (exact Nova Drift oRetaliateBurst / sRetaliationBurstShield) =====
    vec3 orbRgb = vec3(0.0);
    float orbAlpha = 0.0;
    float tOrbCenter = -dot(localCamPos, rd);
    float tOrbNear = tOrbCenter;
    if (BurstAlpha > 0.005 && BurstRadius > 0.001) {
        float tClamped = clamp(tOrbCenter, tStart, tFar);
        vec3 closestP = localCamPos + rd * tClamped;
        float dCenter = length(closestP);
        float sphereOuter = BurstRadius * 1.48;
        if (dCenter < sphereOuter && tFar > max(tOrbCenter - BurstRadius * 0.85, 0.0)) {
            float rho = dCenter / BurstRadius;
            float halfChord = sqrt(max(BurstRadius * BurstRadius - dCenter * dCenter, 0.0));
            tOrbNear = tOrbCenter - halfChord;

            float coreSolid = smoothstep(0.75, 0.55, rho);
            float rimMask   = smoothstep(1.02, 0.92, rho);

            vec3 sphCol = mix(vec3(0.14, 0.62, 0.99), vec3(0.70, 0.90, 1.00), smoothstep(0.95, 0.68, rho));
            sphCol = mix(sphCol, colWhite, coreSolid);

            float shellAccent = smoothstep(0.68, 0.86, rho) * (1.0 - smoothstep(0.88, 1.01, rho));
            sphCol += vec3(0.16, 0.64, 1.00) * shellAccent * 0.25;

            float sAlpha = clamp(rimMask * 0.97 * BurstAlpha, 0.0, 1.0);
            float glowW = clamp(1.0 - max(rho - 0.92, 0.0) / 0.56, 0.0, 1.0);
            float halo = glowW * glowW * glowW * BurstAlpha;

            orbRgb = sphCol * (1.0 + 0.28 * coreSolid) * sAlpha + vec3(0.10, 0.56, 1.00) * halo * 0.34;
            orbAlpha = clamp(sAlpha + halo * 0.14, 0.0, 1.0);
        }
    }

    // ===== 2) Analytical 3D Razor-Sharp Needle Spikes (Zero Stepping, True 3D sRetaliationBurstShield) =====
    vec3 spikeRgb = vec3(0.0);
    float spikeAlpha = 0.0;
    float tSpikeHit = 1e9;
    if (BurstAlpha > 0.005 && BurstRadius > 0.001) {
        float baseAng = Seed * 6.28318;
        float dRoRd = dot(localCamPos, rd);
        float aa = max(BurstRadius * 0.016, 0.0025);
        for (int k = 0; k < 6; k++) {
            float fk = float(k);
            float a = baseAng + fk * 1.04719755;
            float isHero = (k == 0 || k == 3) ? 1.0 : 0.0;
            float elev = (k == 0) ? 0.34 : (k == 3 ? -0.34 : ((k % 2 == 0) ? 0.54 : -0.54));
            float ce = cos(elev);
            vec3 dir = normalize(vec3(cos(a) * ce, sin(a) * ce, sin(elev)));

            float s0 = BurstRadius * 0.78;
            float s1 = BurstRadius * (isHero > 0.5 ? 1.92 : 1.48);

            float b = dot(rd, dir);
            float dRoDir = dot(localCamPos, dir);
            float denom = max(1.0 - b * b, 1e-5);
            float s = clamp((dRoDir - b * dRoRd) / denom, s0, s1);
            float tRay = clamp(s * b - dRoRd, tStart, tFar);
            if (tRay <= tStart + 1e-5 || tRay >= tFar - 1e-5) continue;

            vec3 pRay = localCamPos + rd * tRay;
            vec3 pAxis = dir * s;
            float perp = length(pRay - pAxis);

            float tSp = clamp((s - s0) / max(s1 - s0, 0.001), 0.0, 1.0);
            float baseRad = BurstRadius * (isHero > 0.5 ? 0.056 : 0.042);
            float rad = baseRad * pow(max(1.0 - tSp, 0.0), 1.15);

            float mask = smoothstep(rad + aa, max(rad - aa, 0.0), perp);
            float rootFade = smoothstep(0.0, 0.14, tSp);
            float tipFade = smoothstep(1.0, 0.08, tSp);
            float cov = mask * rootFade * (0.45 + 0.55 * tipFade) * BurstAlpha;
            if (cov > 0.003) {
                float coreLine = smoothstep(rad * 0.58 + aa * 0.5, 0.0, perp);
                vec3 spCol = mix(vec3(0.08, 0.62, 1.00), vec3(0.90, 0.98, 1.00), clamp(coreLine * 0.82 + (1.0 - tSp) * 0.18, 0.0, 1.0));
                if (tRay < tSpikeHit) tSpikeHit = tRay;
                spikeRgb = max(spikeRgb, spCol * 1.18 * cov);
                spikeAlpha = max(spikeAlpha, cov);
            }
        }
    }

    // ===== 3) Volumetric 3D Raymarch through Main Slender Lance + Separate Diffuse Blue Sheath =====
    vec3 ro = localCamPos;
    float spanLen = tFar - tStart;
    float steps = mix(56.0, 96.0, DetailScale);
    float stepMultiplier = mix(1.6, 1.0, DetailScale);
    float baseStep = clamp(spanLen / steps, min(activeHW, 0.10) * 0.06, max(activeHW * 0.30, 0.04) * stepMultiplier);
    float minStep  = max(baseStep * 0.14, 0.0015);

    float path4 = 0.0, path3 = 0.0, path2 = 0.0, path1 = 0.0;
    float bestZ4 = 0.0, bestZ3 = 0.0, bestZ2 = 0.0, bestZ1 = 0.0;
    float tLanceHit = 1e9;
    bool enteredLance = false;
    float prevM4 = FadeAlpha > 0.002 ? lanceSDF(ro + rd * tStart, hw4, len4, rear4) : -100.0;
    if (prevM4 > 0.0) {
        tLanceHit = tStart;
        enteredLance = true;
    }

    // Separate Nova Drift sRetaliationDiffuseBlue sheath optical thickness (clean, sleek electric-blue/indigo aura)
    float diffPath = 0.0;
    float bestZDiff = 0.0;

    float t = tStart;
    int maxSteps = (FadeAlpha > 0.002 || DiffAlpha > 0.002) ? int(mix(72.0, 120.0, DetailScale)) : 0;
    for (int i = 0; i < maxSteps; i++) {
        if (t >= tFar) break;

        vec3 pCur = ro + rd * t;
        float s4 = FadeAlpha > 0.002 ? lanceSDF(pCur, hw4, len4, rear4) : -100.0;
        float sDiff = DiffAlpha > 0.002 ? lanceSDF(pCur, DiffHW, DiffLen, rearDiff) : -100.0;
        float nearest = max(s4, sDiff);

        float stepSz = nearest > -activeHW * 0.25
                ? clamp(baseStep * 0.50, minStep, max(activeHW * 0.12, 0.014) * stepMultiplier)
                : clamp(abs(nearest) * 0.68, minStep, baseStep * 1.9);
        float nextT = min(t + stepSz, tFar);
        float dt = nextT - t;
        if (dt <= 1e-5) break;

        vec3 p = ro + rd * (t + dt * 0.5);

        if (FadeAlpha > 0.002) {
            float m4 = lanceSDF(p, hw4, len4, rear4);
            if (m4 > 0.0) {
                if (!enteredLance) {
                    float frac = clamp(-prevM4 / max(m4 - prevM4, 1e-5), 0.0, 1.0);
                    tLanceHit = mix(t, t + dt * 0.5, frac);
                    enteredLance = true;
                }
                float zN = clamp(max(p.z, 0.0) / max(len4, 0.001), 0.0, 1.0);
                float edge4 = smoothstep(0.0, max(OuterHW * 0.08, 0.003), m4);
                path4 += edge4 * dt;
                bestZ4 = max(bestZ4, zN);

                float m3 = lanceSDF(p, hw3, len3, rear3);
                if (m3 > 0.0) {
                    float edge3 = smoothstep(0.0, max(OuterHW * 0.08, 0.003), m3);
                    path3 += edge3 * dt;
                    bestZ3 = max(bestZ3, clamp(max(p.z, 0.0) / max(len3, 0.001), 0.0, 1.0));

                    float m2 = lanceSDF(p, hw2, len2, rear2);
                    if (m2 > 0.0) {
                        float edge2 = smoothstep(0.0, max(OuterHW * 0.07, 0.003), m2);
                        path2 += edge2 * dt;
                        bestZ2 = max(bestZ2, clamp(max(p.z, 0.0) / max(len2, 0.001), 0.0, 1.0));

                        float m1 = lanceSDF(p, hw1, len1, rear1);
                        if (m1 > 0.0) {
                            float edge1 = smoothstep(0.0, max(OuterHW * 0.07, 0.003), m1);
                            path1 += edge1 * dt;
                            bestZ1 = max(bestZ1, clamp(max(p.z, 0.0) / max(len1, 0.001), 0.0, 1.0));
                        }
                    }
                }
            }
            prevM4 = m4;
        }

        if (DiffAlpha > 0.002) {
            float mD = lanceSDF(p, DiffHW, DiffLen, rearDiff);
            if (mD > 0.0) {
                float edgeD = smoothstep(0.0, max(DiffHW * 0.42, 0.01), mD);
                diffPath += edgeD * edgeD * dt * boxFade(p);
                bestZDiff = max(bestZDiff, clamp(max(p.z, 0.0) / max(DiffLen, 0.001), 0.0, 1.0));
            }
        }

        t = nextT;
    }

    // ===== 4) Crisp 4-Layer Nova Drift Needle Lance + Sleek Diffuse Blue Sheath =====
    vec3 lanceRgb = vec3(0.0);
    float lanceAlpha = 0.0;
    if (FadeAlpha > 0.002 && path4 > 0.0) {
        float normScale = max(OuterHW * 0.65, 0.012);
        float d4 = 1.0 - exp(-path4 / (normScale * 0.48));
        float d3 = 1.0 - exp(-path3 / (normScale * 0.38));
        float d2 = 1.0 - exp(-path2 / (normScale * 0.30));
        float d1 = 1.0 - exp(-path1 / (normScale * 0.24));

        vec3 c4 = mix(colIndigo, vec3(0.20, 0.01, 0.72), bestZ4 * 0.40);
        vec3 c3 = mix(colCobalt, colIndigo * 1.10, bestZ3 * 0.18 + cool * 0.14);
        vec3 c2 = mix(colAzure,  colCobalt, bestZ2 * 0.16 + cool * 0.12);
        float originFuse = smoothstep(0.45, 0.0, bestZ1) * (1.0 - cool * 0.35);
        vec3 c1 = mix(colCyan, vec3(0.80, 0.99, 1.00), originFuse * 0.72);

        vec3 lanceCol = c4;
        lanceCol = mix(lanceCol, c3, smoothstep(0.05, 0.36, d3));
        lanceCol = mix(lanceCol, c2, smoothstep(0.05, 0.36, d2));
        lanceCol = mix(lanceCol, c1, smoothstep(0.05, 0.34, d1));

        float energyBoost = 1.0 + 0.26 * d1 + 0.12 * d2;
        lanceAlpha = clamp(smoothstep(0.02, 0.42, d4) * 0.97 * FadeAlpha, 0.0, 0.98);
        lanceRgb = lanceCol * energyBoost * lanceAlpha;
    }

    // Diffuse blue sheath (sRetaliationDiffuseBlue): sleek soft deep electric blue/indigo glow hugging the lance
    vec3 diffRgb = vec3(0.0);
    float diffOutA = 0.0;
    if (DiffAlpha > 0.002 && diffPath > 0.0) {
        float dNorm = max(DiffHW * 0.85, 0.02);
        float dDens = 1.0 - exp(-diffPath / (dNorm * 0.85));
        vec3 dCol = mix(colDiff, vec3(0.24, 0.05, 0.86), smoothstep(0.0, 0.72, bestZDiff));
        diffOutA = clamp(dDens * 0.42 * DiffAlpha, 0.0, 0.45);
        diffRgb = dCol * (dDens * 0.62 * DiffAlpha);
    }

    // ===== 5) Continuous 3D Depth Composition: Imploding Burst Orb + 3D Spikes + Main Lance + Diffuse Sheath =====
    float depthSpan = max(OuterHW, 0.04);
    float orbFront = smoothstep(-depthSpan * 0.32, depthSpan * 0.24, tLanceHit - tOrbNear);

    vec3 orbOverLanceRgb = orbRgb + (1.0 - orbAlpha) * lanceRgb;
    float orbOverLanceA  = clamp(orbAlpha + (1.0 - orbAlpha) * lanceAlpha, 0.0, 1.0);

    vec3 lanceOverOrbRgb = lanceRgb + (1.0 - lanceAlpha * 0.82) * orbRgb;
    float lanceOverOrbA  = clamp(lanceAlpha + (1.0 - lanceAlpha) * orbAlpha, 0.0, 1.0);

    vec3 surfRgb = mix(lanceOverOrbRgb, orbOverLanceRgb, orbFront);
    float surfAlpha = mix(lanceOverOrbA, orbOverLanceA, orbFront);

    if (spikeAlpha > 0.002) {
        float spikeFront = smoothstep(-depthSpan * 0.25, depthSpan * 0.25, tLanceHit - tSpikeHit);
        vec3 spOverRgb = spikeRgb + (1.0 - spikeAlpha) * surfRgb;
        float spOverA  = clamp(spikeAlpha + (1.0 - spikeAlpha) * surfAlpha, 0.0, 1.0);
        vec3 spUnderRgb = surfRgb + (1.0 - surfAlpha) * spikeRgb;
        float spUnderA  = clamp(surfAlpha + (1.0 - surfAlpha) * spikeAlpha, 0.0, 1.0);
        surfRgb = mix(spUnderRgb, spOverRgb, spikeFront);
        surfAlpha = mix(spUnderA, spOverA, spikeFront);
    }

    // Layer sleek diffuse blue sheath behind the crisp main lance (zero edge blur!)
    vec3 finalRgb = surfRgb + (1.0 - surfAlpha * 0.72) * diffRgb;
    float finalAlpha = clamp(surfAlpha + (1.0 - surfAlpha) * diffOutA, 0.0, 1.0);

    if (finalAlpha <= 0.002 && dot(finalRgb, finalRgb) <= 0.0001) discard;
    fragColor = vec4(finalRgb, finalAlpha);
}
