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
uniform float ColorHW;
uniform float ColorLen;
uniform float CenterHW;
uniform float CenterLen;

uniform vec4 CenterColor;
uniform vec4 ColorLayerColor;
uniform vec4 OuterLayerColor;
uniform vec4 BloomColor;

uniform float BloomMaxDist;
uniform float GlowStrength;

out vec4 fragColor;

// Local space: WaveCenter = root center (z=0), CamRight = +X, CamUp = +Y, Forward = +Z
// SDF convention: positive = inside, negative = outside

vec3 toLocal(vec3 worldPos) {
    vec3 offset = worldPos - WaveCenter;
    return vec3(dot(offset, CamRight), dot(offset, CamUp), dot(offset, Forward));
}

// Sleek aerodynamic 3D solar-flame lance SDF:
// Smooth rounded incandescent nose (z < 0) + crisp tapered spear body ending in a sharp flame tip (z >= 0)
float flameLanceSDF(vec3 p, float hw, float len) {
    if (hw <= 0.0005 || len <= 0.0005) return -100.0;
    float r = length(p.xy);
    float z = p.z;
    if (z >= 0.0) {
        if (z >= len) {
            return -length(vec2(r, z - len));
        }
        float u = z / max(len, 0.001);
        float rBound = hw * (1.0 - 0.38 * u - 0.62 * pow(u, 2.6));
        float drdz = (-0.38 - 1.612 * pow(max(u, 0.001), 1.6)) * hw / max(len, 0.001);
        return (rBound - r) / sqrt(1.0 + drdz * drdz);
    } else {
        float dist = length(vec2(r, z * 1.08));
        return hw - dist;
    }
}

// Exact smooth Euclidean distance outside the outer flame shell (for clean, artifact-free outer aura)
float flameOuterDist(vec3 p, float hw, float len) {
    float r = length(p.xy);
    float z = p.z;
    if (z >= len) return length(vec2(r, z - len));
    if (z < 0.0) return max(length(vec2(r, z * 1.08)) - hw, 0.0);
    float u = z / max(len, 0.001);
    float rBound = hw * max(1.0 - 0.38 * u - 0.62 * pow(u, 2.6), 0.0);
    return max(r - rBound, 0.0);
}

float boxFade(vec3 p) {
    float cr = length(p.xy);
    float fadeR  = smoothstep(MaxSpan, MaxSpan * 0.78, cr);
    float fadeZf = smoothstep(MaxForward, MaxForward * 0.82, p.z);
    float fadeZb = smoothstep(-MaxBack, -MaxBack * 0.78, p.z);
    return fadeR * fadeZf * fadeZb;
}

void main() {
    if (OuterLayerColor.a <= 0.002 && CenterColor.a <= 0.002) discard;

    vec3 worldPos = (InvModelViewMat * vec4(viewPos, 1.0)).xyz;
    vec3 camWorld = (InvModelViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;

    vec3 localOrigin = toLocal(worldPos);
    vec3 localCamPos = toLocal(camWorld);
    vec3 rd = normalize(localOrigin - localCamPos);

    // Exact ray-AABB intersection (back-face culling guarantees 1 raymarch per pixel)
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

    // Exact pixel-level terrain/entity depth occlusion (Vanilla & Iris)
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

    // 4 nested concentric solar-fire 3D plasma zones (true 3D volumetric depth + crisp anti-aliased silhouettes):
    // Zone 4 (Outer):  Rich molten crimson-orange tip
    // Zone 3 (Mid):    Vivid bright fiery tangerine-orange
    // Zone 2 (Inner):  Luminous golden amber
    // Zone 1 (Core):   Blazing solar white at root -> pure sunlight gold-yellow blade
    float hw4 = OuterHW;                        float len4 = OuterLen;
    float hw3 = mix(ColorHW, OuterHW, 0.50);    float len3 = mix(ColorLen, OuterLen, 0.52);
    float hw2 = ColorHW;                        float len2 = ColorLen;
    float hw1 = CenterHW;                       float len1 = CenterLen;

    vec3 ro = localCamPos;
    float spanLen  = tFar - tStart;
    float baseStep = clamp(spanLen / 96.0, min(OuterHW, 0.10) * 0.055, max(OuterHW * 0.28, 0.04));
    float minStep  = max(baseStep * 0.14, 0.0015);

    float path4 = 0.0, path3 = 0.0, path2 = 0.0, path1 = 0.0;
    float bestZ4 = 0.0, bestZ3 = 0.0, bestZ2 = 0.0, bestZ1 = 0.0;

    vec3 bloomRgb = vec3(0.0);
    float bloomAlpha = 0.0;

    float t = tStart;
    for (int i = 0; i < 120; i++) {
        if (t >= tFar) break;

        vec3 pCur = ro + rd * t;
        float s4 = flameLanceSDF(pCur, hw4, len4);

        float stepSz = s4 > -OuterHW * 0.28
                ? clamp(baseStep * 0.52, minStep, max(OuterHW * 0.12, 0.014))
                : clamp(abs(s4) * 0.68, minStep, baseStep * 1.9);
        float nextT = min(t + stepSz, tFar);
        float dt = nextT - t;
        if (dt <= 1e-5) break;

        vec3 p = ro + rd * (t + dt * 0.5);
        float m4 = flameLanceSDF(p, hw4, len4);

        if (m4 > 0.0) {
            float zN = clamp(max(p.z, 0.0) / max(len4, 0.001), 0.0, 1.0);
            // Tight edge feathering preserves razor-crisp outer silhouette while giving true 3D volume
            float edge4 = smoothstep(0.0, max(OuterHW * 0.07, 0.0025), m4);
            path4 += edge4 * dt;
            bestZ4 = max(bestZ4, zN);

            float m3 = flameLanceSDF(p, hw3, len3);
            if (m3 > 0.0) {
                float edge3 = smoothstep(0.0, max(OuterHW * 0.08, 0.0025), m3);
                path3 += edge3 * dt;
                bestZ3 = max(bestZ3, clamp(max(p.z, 0.0) / max(len3, 0.001), 0.0, 1.0));

                float m2 = flameLanceSDF(p, hw2, len2);
                if (m2 > 0.0) {
                    float edge2 = smoothstep(0.0, max(OuterHW * 0.08, 0.0025), m2);
                    path2 += edge2 * dt;
                    bestZ2 = max(bestZ2, clamp(max(p.z, 0.0) / max(len2, 0.001), 0.0, 1.0));

                    float m1 = flameLanceSDF(p, hw1, len1);
                    if (m1 > 0.0) {
                        float edge1 = smoothstep(0.0, max(OuterHW * 0.07, 0.0025), m1);
                        path1 += edge1 * dt;
                        bestZ1 = max(bestZ1, clamp(max(p.z, 0.0) / max(len1, 0.001), 0.0, 1.0));
                    }
                }
            }
        } else if (BloomMaxDist > 0.001 && BloomColor.a > 0.002) {
            float fadeBox = boxFade(p);
            if (fadeBox > 0.001) {
                float dOut = flameOuterDist(p, hw4, len4);
                float zRatio = clamp(max(p.z, 0.0) / max(len4, 0.001), 0.0, 1.0);
                float localMax = BloomMaxDist * mix(1.05, 0.36, zRatio);
                if (dOut < localMax) {
                    float w = 1.0 - dOut / localMax;
                    float dens = w * w * dt * 1.15 * BloomColor.a * fadeBox / max(localMax, 0.04);
                    // Clean warm golden-tangerine -> deep molten orange outer halo (zero salmon-pink!)
                    vec3 bCol = mix(vec3(1.00, 0.42, 0.04), vec3(0.95, 0.22, 0.02), smoothstep(0.0, 0.75, zRatio));
                    bCol = mix(BloomColor.rgb, bCol, 0.55);
                    bloomRgb += bCol * dens * 0.72;
                    bloomAlpha += dens * 0.32;
                }
            }
        }

        t = nextT;
    }

    // ===== Convert 3D Optical Path Lengths into Cohesive Luminous Solar-Fire Layers =====
    vec3 surfRgb = vec3(0.0);
    float surfAlpha = 0.0;
    if (path4 > 0.0) {
        float normScale = max(OuterHW * 0.62, 0.012);
        float d4 = 1.0 - exp(-path4 / (normScale * 0.46));
        float d3 = 1.0 - exp(-path3 / (normScale * 0.38));
        float d2 = 1.0 - exp(-path2 / (normScale * 0.30));
        float d1 = 1.0 - exp(-path1 / (normScale * 0.24));

        // Cohesive incandescent solar-fire palette (smooth, glowing, zero flat-paint look, zero pink/mud!)
        vec3 c4 = mix(OuterLayerColor.rgb, vec3(0.86, 0.16, 0.02), bestZ4 * 0.38);
        vec3 c3 = mix(vec3(1.00, 0.46, 0.04), OuterLayerColor.rgb * 1.05, bestZ3 * 0.24);
        vec3 c2 = mix(ColorLayerColor.rgb, vec3(1.00, 0.52, 0.05), bestZ2 * 0.22);
        // Blazing pure solar white at the rounded root smoothly transitioning into radiant sunlight gold-yellow
        float rootWhite = smoothstep(0.46, 0.02, bestZ1) * GlowStrength;
        vec3 c1 = mix(CenterColor.rgb, vec3(1.00, 1.00, 0.94), clamp(rootWhite * 0.90, 0.0, 1.0));

        vec3 flameCol = c4;
        flameCol = mix(flameCol, c3, smoothstep(0.05, 0.42, d3));
        flameCol = mix(flameCol, c2, smoothstep(0.05, 0.42, d2));
        flameCol = mix(flameCol, c1, smoothstep(0.05, 0.40, d1));

        // Luminous incandescent core boost where optical depth is thickest
        float heatBoost = 1.0 + 0.26 * d1 + 0.12 * d2;
        // Respect dynamic alpha fading cleanly across all layers (used by both Swarm & Dynamic Thermal Lance)
        float layerA = mix(OuterLayerColor.a, CenterColor.a, smoothstep(0.05, 0.55, d1));
        surfAlpha = clamp(smoothstep(0.02, 0.38, d4) * layerA, 0.0, 0.98);
        surfRgb = flameCol * heatBoost * surfAlpha;
    }

    float clampedBloomA = clamp(bloomAlpha, 0.0, 0.40);
    vec3 finalRgb = surfRgb + (1.0 - surfAlpha * 0.68) * bloomRgb;
    float finalAlpha = clamp(surfAlpha + (1.0 - surfAlpha) * clampedBloomA, 0.0, 1.0);

    if (finalAlpha <= 0.002 && dot(finalRgb, finalRgb) <= 0.0001) discard;
    fragColor = vec4(finalRgb, finalAlpha);
}
