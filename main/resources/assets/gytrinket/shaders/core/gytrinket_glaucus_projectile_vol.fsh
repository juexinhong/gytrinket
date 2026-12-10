#version 150

in vec2 texCoord;
in vec3 viewPos;

uniform mat4 InvModelViewMat;
uniform mat4 InvProjMat;
uniform sampler2D SceneDepth;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;
uniform float DetailScale;

uniform vec3 RightAxis;
uniform vec3 UpAxis;
uniform vec3 ForwardAxis;
uniform vec3 EffectCenter;

uniform float MaxSpan;
uniform float MaxBack;
uniform float MaxForward;

// Kind: 0 = Barrage Dart (sGlaucusProjectile), 1 = Venom Spit (sVenomStrikeBlue), 2 = Charge Orb (sGlaucusCharge)
uniform float Kind;
uniform float Radius;
uniform float FrontLen;
uniform float BackLen;
uniform float Time;
uniform float Alpha;
uniform float HuePhase;
uniform float Seed;

out vec4 fragColor;

vec3 toLocal(vec3 worldPos) {
    vec3 offset = worldPos - EffectCenter;
    return vec3(dot(offset, RightAxis), dot(offset, UpAxis), dot(offset, ForwardAxis));
}

// Rodrigues RGB hue rotation around (1,1,1)/sqrt(3) for authentic Nova Drift hueCycle
vec3 rotateHue(vec3 col, float angleRad) {
    float c = cos(angleRad);
    float s = sin(angleRad);
    vec3 k = vec3(0.57735027);
    return clamp(col * c + cross(k, col) * s + k * dot(k, col) * (1.0 - c), 0.0, 1.25);
}

// Analytical ray-sphere chord length inside [tStart, tFar]
float solidSphereChord(float b, float d2, float r, float tStart, float tFar) {
    if (r <= 1e-5) return 0.0;
    float r2 = r * r;
    if (d2 >= r2) return 0.0;
    float h = sqrt(r2 - d2);
    float t0 = max(b - h, tStart);
    float t1 = min(b + h, tFar);
    return max(0.0, t1 - t0);
}

float shellChord(float b, float d2, float rIn, float rOut, float tStart, float tFar) {
    return max(0.0, solidSphereChord(b, d2, rOut, tStart, tFar) - solidSphereChord(b, d2, rIn, tStart, tFar));
}

// ===== Mode 0 SDF: Nova Drift sGlaucusProjectile (Sleek Rounded Comet-Teardrop -> Razor Needle Tail) =====
// Positive inside, negative outside. +Z = forward nose, -Z = tapered tail.
float barrageDartSDF(vec3 p, float hw, float fLen, float bLen) {
    if (hw <= 1e-4) return -100.0;
    float r = length(p.xy);
    float z = p.z;
    if (z >= 0.0) {
        if (z >= fLen) return -length(vec2(r, z - fLen));
        float u = z / max(fLen, 1e-4);
        float rBound = hw * sqrt(max(1.0 - pow(u, 2.05), 0.0));
        return (r <= rBound) ? min(rBound - r, fLen - z) : -(r - rBound);
    } else {
        float bz = -z;
        if (bz >= bLen) return -length(vec2(r, bz - bLen));
        float u = bz / max(bLen, 1e-4);
        float rBound = hw * max(1.0 - 0.34 * u - 0.66 * pow(u, 1.50), 0.0);
        float drdz = (-0.34 - 0.99 * pow(max(u, 1e-4), 0.50)) * hw / max(bLen, 1e-4);
        return (rBound - r) / sqrt(1.0 + drdz * drdz);
    }
}

float barrageOuterDist(vec3 p, float hw, float fLen, float bLen) {
    float r = length(p.xy);
    float z = p.z;
    if (z >= fLen) return length(vec2(r, z - fLen));
    if (z >= 0.0) {
        float u = z / max(fLen, 1e-4);
        float rBound = hw * sqrt(max(1.0 - pow(u, 2.05), 0.0));
        return max(r - rBound, 0.0);
    }
    float bz = -z;
    if (bz >= bLen) return length(vec2(r, bz - bLen));
    float u = bz / max(bLen, 1e-4);
    float rBound = hw * max(1.0 - 0.34 * u - 0.66 * pow(u, 1.50), 0.0);
    return max(r - rBound, 0.0);
}

// ===== Mode 1 SDF: Nova Drift sVenomStrikeBlue (View-Stabilized 3D Deep Concave Crescent Flame Wave) =====
// Positive inside the crescent dome, negative outside. +Z = leading arch, -Z = deep concave bay & electric blue plume.
// Uses view-plane lateral coordinate (sideXY) for the concave notch so the iconic crescent silhouette stays crisp
// from every 360° side, top, bottom, and oblique angle while remaining a smooth rounded 3D dome head-on!
float venomCrescentSDF(vec3 p, float rad, float fLen, vec2 sideXY, float sideWeight) {
    if (rad <= 1e-4 || fLen <= 1e-4) return -100.0;
    float rRad = length(p.xy) / rad;
    float rSide = abs(dot(p.xy, sideXY)) / rad;
    // Smoothly blend circular radial distance (head-on) with screen-lateral width (side/top/oblique)
    float rCurv = mix(rRad, rSide, sideWeight);
    float zN = p.z / fLen;
    if (rRad >= 1.0) {
        return -length(vec2((rRad - 1.0) * rad, (zN + 0.52) * fLen));
    }
    // Forward parabolic dome + deep sweeping concave crescent bay meeting smoothly at rCurv = 1.0
    float zFront = 1.00 - 1.52 * pow(rRad, 1.80);
    float zBack  = 0.14 - 0.66 * pow(rCurv, 1.65);
    float dFront = (zFront - zN) * fLen * 0.56;
    float dBack  = (zN - zBack) * fLen * 0.68;
    float dRim   = (1.0 - rRad) * rad;
    return min(min(dFront, dBack), dRim);
}

// Smoothly rounded incandescent mint-aqua heart nested cleanly inside the crescent nose (matches sVenomStrikeBlue!)
float venomHeartSDF(vec3 p, float rad, float fLen, vec2 sideXY, float sideWeight) {
    float rRad = length(p.xy) / (rad * 0.58);
    float rSide = abs(dot(p.xy, sideXY)) / (rad * 0.58);
    float rCurv = mix(rRad, rSide, sideWeight);
    float zN = p.z / fLen;
    if (rRad >= 1.0) return -length(vec2((rRad - 1.0) * rad * 0.58, (zN - 0.16) * fLen));
    float zFront = 0.84 - 0.66 * pow(rRad, 1.85);
    float zBack  = 0.24 - 0.10 * pow(rCurv, 1.80) - 0.08 * sqrt(max(1.0 - rRad * rRad, 0.0));
    return min(min((zFront - zN) * fLen * 0.62, (zN - zBack) * fLen * 0.68), (1.0 - rRad) * rad * 0.58);
}

void main() {
    if (Alpha <= 0.002 || Radius <= 0.004) discard;

    vec3 worldPos = (InvModelViewMat * vec4(viewPos, 1.0)).xyz;
    vec3 camWorld = (InvModelViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;

    vec3 localOrigin = toLocal(worldPos);
    vec3 ro = toLocal(camWorld);
    vec3 rd = normalize(localOrigin - ro);

    // Exact ray-AABB intersection in local space
    vec3 boxMin = vec3(-MaxSpan, -MaxSpan, -MaxBack);
    vec3 boxMax = vec3( MaxSpan,  MaxSpan,  MaxForward);
    vec3 safeRd = vec3(
        abs(rd.x) < 1e-6 ? (rd.x < 0.0 ? -1e-6 : 1e-6) : rd.x,
        abs(rd.y) < 1e-6 ? (rd.y < 0.0 ? -1e-6 : 1e-6) : rd.y,
        abs(rd.z) < 1e-6 ? (rd.z < 0.0 ? -1e-6 : 1e-6) : rd.z
    );
    vec3 t0 = (boxMin - ro) / safeRd;
    vec3 t1 = (boxMax - ro) / safeRd;
    vec3 tMinV = min(t0, t1);
    vec3 tMaxV = max(t0, t1);
    float tNear = max(max(tMinV.x, tMinV.y), tMinV.z);
    float tFar  = min(min(tMaxV.x, tMaxV.y), tMaxV.z);

    float tStart = max(tNear, 0.0);
    if (tFar <= tStart) discard;

    // Exact pixel-level terrain & entity occlusion (Vanilla & Iris)
    if (UseSceneDepth > 0.5) {
        vec2 depthUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv).r;
        if (sceneZ < 0.99999) {
            vec4 clipP = vec4(depthUv * 2.0 - 1.0, sceneZ * 2.0 - 1.0, 1.0);
            vec4 viewP = InvProjMat * clipP;
            float tScene = length(viewP.xyz / max(abs(viewP.w), 1e-6));
            tFar = min(tFar, tScene);
            if (tFar <= tStart) discard;
        }
    }

    // =========================================================================
    // MODE 2: GLAUCUS CHARGE ORB (exact analytical 3D Nova Drift sGlaucusCharge)
    // =========================================================================
    if (Kind >= 1.5) {
        float b = -dot(ro, rd);
        float roLen2 = dot(ro, ro);
        float d2 = max(roLen2 - b * b, 0.0);
        float d = sqrt(d2);
        float R = Radius;
        if (d >= R * 1.28) discard;

        float tClamped = clamp(b, tStart, tFar);
        float dVis = length(ro + rd * tClamped);
        float rho = dVis / R;
        if (rho >= 1.28) discard;

        float pulse = 1.0 + sin(Time * 9.0 + Seed * 6.28318) * 0.04;
        float rScaled = rho / pulse;

        // Measured Nova Drift sGlaucusCharge palette (HuePhase=0: violet-cobalt-white, HuePhase=1: aqua-cerulean Venom shift)
        vec3 vWhite  = vec3(1.00, 1.00, 1.00);
        vec3 vOrchid = mix(vec3(0.92, 0.64, 1.00), vec3(0.65, 1.00, 0.91), HuePhase);
        vec3 vViolet = mix(vec3(0.52, 0.20, 1.00), vec3(0.18, 0.78, 0.96), HuePhase);
        vec3 vCobalt = mix(vec3(0.15, 0.26, 1.00), vec3(0.05, 0.46, 1.00), HuePhase);
        vec3 vIndigo = mix(vec3(0.14, 0.04, 0.92), vec3(0.02, 0.28, 0.96), HuePhase);

        float cCore = solidSphereChord(b, d2, R * 0.36 * pulse, tStart, tFar);
        float cBody = solidSphereChord(b, d2, R * 0.78 * pulse, tStart, tFar);
        float cRing = shellChord(b, d2, R * 0.66 * pulse, R * 0.78 * pulse, tStart, tFar);

        vec3 rgb = vec3(0.0);
        float outA = 0.0;

        // Soft outer indigo bloom (0.70..1.25 R)
        float bloomW = clamp(1.0 - max(rScaled - 0.68, 0.0) / 0.58, 0.0, 1.0);
        float bloom = bloomW * bloomW * bloomW * 0.46 * Alpha;
        rgb += vIndigo * bloom;
        outA = clamp(outA + bloom * 0.36, 0.0, 1.0);

        // Luminous violet body sphere (0..0.78 R)
        if (cBody > 0.0) {
            float optBody = 1.0 - exp(-cBody / max(R * 0.52, 0.01));
            float bodyFall = smoothstep(0.80, 0.28, rScaled);
            vec3 bodyCol = mix(vCobalt, vViolet, smoothstep(0.72, 0.36, rScaled));
            float bodyA = clamp(bodyFall * optBody * 0.84 * Alpha, 0.0, 0.88);
            rgb = bodyCol * bodyA + (1.0 - bodyA * 0.65) * rgb;
            outA = clamp(bodyA + (1.0 - bodyA) * outA, 0.0, 1.0);
        }

        // Silky electric cobalt-blue outer containment ring (r = 0.66..0.78 R)
        if (cRing > 0.0) {
            float optRing = 1.0 - exp(-cRing / max(R * 0.26, 0.008));
            float rimPeak = smoothstep(0.60, 0.72, rScaled) * smoothstep(0.82, 0.73, rScaled);
            float ringA = clamp(rimPeak * optRing * 0.74 * Alpha, 0.0, 0.78);
            vec3 ringCol = mix(vCobalt, vec3(0.36, 0.56, 1.00), rimPeak * 0.38);
            rgb += ringCol * (1.10 * ringA);
            outA = clamp(outA + (1.0 - outA) * ringA * 0.52, 0.0, 1.0);
        }

        // Blazing pure white core + hot orchid-magenta inner corona ring (r = 0..0.34 R)
        if (cCore > 0.0) {
            float optCore = 1.0 - exp(-cCore / max(R * 0.22, 0.006));
            float whiteMask = smoothstep(0.24, 0.13, rScaled);
            float coronaRing = smoothstep(0.14, 0.24, rScaled) * smoothstep(0.36, 0.25, rScaled);
            vec3 coreCol = mix(vOrchid, vWhite, whiteMask);
            float coreA = clamp((whiteMask * 0.98 + coronaRing * 0.85) * optCore * Alpha, 0.0, 0.98);
            rgb = coreCol * (1.24 * coreA) + (1.0 - coreA * 0.80) * rgb;
            outA = clamp(coreA + (1.0 - coreA) * outA, 0.0, 1.0);
        }

        if (outA <= 0.002 && dot(rgb, rgb) <= 0.0001) discard;
        fragColor = vec4(rgb, clamp(outA, 0.0, 0.98));
        return;
    }

    // =========================================================================
    // MODE 0: BARRAGE DART (exact 3D volumetric Nova Drift sGlaucusProjectile)
    // =========================================================================
    if (Kind < 0.5) {
        float hw4 = Radius;             float f4 = FrontLen;          float b4 = BackLen;
        float hw3 = Radius * 0.64;      float f3 = FrontLen * 0.82;   float b3 = BackLen * 0.64;
        float hw2 = Radius * 0.78;      float f2 = FrontLen * 0.88;   float b2 = BackLen * 0.24;
        float hw1 = Radius * 0.46;      float f1 = FrontLen * 0.64;   float b1 = BackLen * 0.14;

        float spanLen = tFar - tStart;
        int maxSteps = int(mix(26.0, 44.0, DetailScale));
        float baseStep = max(spanLen / float(maxSteps), 0.006);
        float minStep  = max(baseStep * 0.22, 0.002);

        float path4 = 0.0, path3 = 0.0, path2 = 0.0, path1 = 0.0;
        float bestTailU = 0.0;
        float bloomAcc = 0.0;
        float bloomTail = 0.0;

        float t = tStart;
        for (int i = 0; i < 48; i++) {
            if (i >= maxSteps || t >= tFar) break;
            vec3 pCur = ro + rd * t;
            float s4 = barrageDartSDF(pCur, hw4, f4, b4);

            float stepSz = s4 > -Radius * 0.30
                    ? clamp(baseStep * 0.62, minStep, max(Radius * 0.20, 0.014))
                    : clamp(abs(s4) * 0.72, minStep, baseStep * 1.8);
            float nextT = min(t + stepSz, tFar);
            float dt = nextT - t;
            if (dt <= 1e-5) break;

            vec3 p = ro + rd * (t + dt * 0.5);
            float m4 = barrageDartSDF(p, hw4, f4, b4);
            float tailU = clamp(-p.z / max(b4, 1e-4), 0.0, 1.0);

            if (m4 > 0.0) {
                float e4 = smoothstep(0.0, max(Radius * 0.11, 0.004), m4);
                path4 += e4 * dt * (1.0 - tailU * 0.36);
                bestTailU = max(bestTailU, tailU);

                float m3 = barrageDartSDF(p, hw3, f3, b3);
                if (m3 > 0.0) {
                    path3 += smoothstep(0.0, max(Radius * 0.10, 0.004), m3) * dt;
                }
                float m2 = barrageDartSDF(p, hw2, f2, b2);
                if (m2 > 0.0) {
                    path2 += smoothstep(0.0, max(Radius * 0.10, 0.004), m2) * dt;
                    float m1 = barrageDartSDF(p, hw1, f1, b1);
                    if (m1 > 0.0) {
                        path1 += smoothstep(0.0, max(Radius * 0.10, 0.004), m1) * dt;
                    }
                }
            } else {
                float dOut = barrageOuterDist(p, hw4, f4, b4);
                float localAura = Radius * mix(0.98, 0.42, tailU);
                if (dOut < localAura) {
                    float w = 1.0 - dOut / localAura;
                    bloomAcc += w * w * dt / max(localAura, 0.04);
                    bloomTail = max(bloomTail, tailU);
                }
            }
            t = nextT;
        }

        // Measured Nova Drift sGlaucusProjectile colors:
        vec3 colAura   = vec3(0.48, 0.04, 0.82); // #7a0ad1 royal violet outer halo
        vec3 colIndigo = vec3(0.32, 0.11, 0.82); // #521cd1 deep indigo-violet shoulders
        vec3 colCobalt = vec3(0.14, 0.28, 0.82); // #2447d1 royal cobalt tail casing
        vec3 colCyan   = vec3(0.09, 0.79, 1.00); // #17c9ff vivid electric cyan inner spear
        vec3 colIce    = vec3(0.56, 0.80, 1.00); // #8fccff luminous sky-ice nose mantle
        vec3 colPink   = vec3(1.00, 0.76, 1.00); // #ffc2ff signature orchid-pink comet core

        vec3 surfRgb = vec3(0.0);
        float surfA = 0.0;
        if (path4 > 0.0) {
            float nrm = max(Radius * 0.65, 0.02);
            float d4 = 1.0 - exp(-path4 / (nrm * 0.44));
            float d3 = 1.0 - exp(-path3 / (nrm * 0.32));
            float d2 = 1.0 - exp(-path2 / (nrm * 0.32));
            float d1 = 1.0 - exp(-path1 / (nrm * 0.24));

            vec3 col = mix(colIndigo, colCobalt, smoothstep(0.10, 0.62, bestTailU));
            col = mix(col, colCyan, smoothstep(0.06, 0.44, d3));
            col = mix(col, colIce,  smoothstep(0.08, 0.46, d2));
            col = mix(col, colPink, smoothstep(0.10, 0.50, d1));

            // Keep orchid-pink hue vivid instead of clipping to flat white
            float boost = 1.05 + 0.16 * d1 + 0.14 * d3;
            float tailFade = smoothstep(1.0, 0.48, bestTailU);
            surfA = clamp(smoothstep(0.02, 0.36, d4) * (0.28 + 0.72 * tailFade) * 0.96 * Alpha, 0.0, 0.98);
            surfRgb = col * boost * surfA;
        }

        float bDens = 1.0 - exp(-bloomAcc * 1.18);
        vec3 bCol = mix(colAura, vec3(0.24, 0.14, 0.80), bloomTail * 0.65);
        float bAlpha = clamp(bDens * 0.46 * Alpha, 0.0, 0.50);
        vec3 bRgb = bCol * (bDens * 0.70 * Alpha);

        vec3 finalRgb = surfRgb + (1.0 - surfA * 0.68) * bRgb;
        float finalA = clamp(surfA + (1.0 - surfA) * bAlpha, 0.0, 0.98);
        if (finalA <= 0.002 && dot(finalRgb, finalRgb) <= 0.0001) discard;
        fragColor = vec4(finalRgb, finalA);
        return;
    }

    // =========================================================================
    // MODE 1: VENOM SPIT (exact 3D volumetric Nova Drift sVenomStrikeBlue crescent)
    // =========================================================================
    {
        float R = Radius;
        float fLen = FrontLen;
        float bLen = BackLen;

        float spanLen = tFar - tStart;
        int maxSteps = int(mix(32.0, 56.0, DetailScale));
        float baseStep = max(spanLen / float(maxSteps), 0.005);
        float minStep  = max(baseStep * 0.20, 0.002);

        float pathShell = 0.0;
        float pathHeart = 0.0;
        float pathWake  = 0.0;
        float bestRN    = 0.0;
        float bestWakeU = 0.0;

        float rayXYLen = length(rd.xy);
        vec2 rayXYDir = rayXYLen > 1e-4 ? (rd.xy / rayXYLen) : vec2(1.0, 0.0);
        vec2 sideXY = vec2(-rayXYDir.y, rayXYDir.x);
        float sideWeight = smoothstep(0.10, 0.42, rayXYLen);

        // Adaptive SDF stepping eliminates any jaggedness along the razor-sharp concave crescent rim!
        float t = tStart;
        for (int i = 0; i < 64; i++) {
            if (i >= maxSteps || t >= tFar) break;
            vec3 pCur = ro + rd * t;
            float sS = venomCrescentSDF(pCur, R, fLen, sideXY, sideWeight);
            float stepSz = abs(sS) < R * 0.24
                    ? clamp(baseStep * 0.55, minStep, max(R * 0.12, 0.012))
                    : clamp(abs(sS) * 0.62, minStep, baseStep * 1.5);
            float nextT = min(t + stepSz, tFar);
            float dt = nextT - t;
            if (dt <= 1e-5) break;

            vec3 p = ro + rd * (t + dt * 0.5);
            float mS = venomCrescentSDF(p, R, fLen, sideXY, sideWeight);
            if (mS > 0.0) {
                float eS = smoothstep(0.0, max(R * 0.09, 0.004), mS);
                pathShell += eS * dt;
                bestRN = max(bestRN, clamp(length(p.xy) / R, 0.0, 1.0));

                float mH = venomHeartSDF(p, R, fLen, sideXY, sideWeight);
                if (mH > 0.0) {
                    pathHeart += smoothstep(0.0, max(R * 0.11, 0.004), mH) * dt;
                }
            } else {
                // Soft luminous electric-blue trailing comet wake streaming out of the deep concave crescent bay
                float rN = length(p.xy) / R;
                float rCurv = mix(rN, abs(dot(p.xy, sideXY)) / R, sideWeight);
                float zBack = (0.14 - 0.66 * pow(min(rCurv, 1.0), 1.65)) * fLen;
                if (p.z <= zBack + fLen * 0.20 && p.z > -bLen && rN < 1.35) {
                    float wakeU = clamp((zBack - p.z) / max(bLen + zBack, 0.05), 0.0, 1.0);
                    float radW = exp(-rN * rN * mix(1.9, 3.4, wakeU));
                    float lenW = smoothstep(1.0, 0.04, wakeU) * smoothstep(-0.18, 0.10, wakeU);
                    pathWake += radW * lenW * dt;
                    bestWakeU = max(bestWakeU, wakeU);
                } else if (mS > -R * 0.45) {
                    float rimW = 1.0 - clamp(-mS / (R * 0.45), 0.0, 1.0);
                    pathWake += rimW * rimW * 0.44 * dt;
                }
            }
            t = nextT;
        }

        // Measured Nova Drift sVenomStrikeBlue colors + authentic hueCycle modulation
        float hueAngle = sin(Time * 2.6 + HuePhase * 6.28318) * 0.34;
        vec3 colHeart   = rotateHue(vec3(0.65, 1.00, 0.91), hueAngle * 0.65); // #a5ffe7 blazing mint-aqua heart
        vec3 colTurq    = rotateHue(vec3(0.24, 0.74, 0.90), hueAngle);        // #3dbde6 vivid turquoise mid-crescent
        vec3 colCerul   = rotateHue(vec3(0.08, 0.48, 0.96), hueAngle);        // #147af5 deep cerulean swept wings
        vec3 colWakeHot = rotateHue(vec3(0.05, 0.46, 1.00), hueAngle * 0.8);  // #0d75ff electric blue concave wake
        vec3 colWakeFar = rotateHue(vec3(0.00, 0.24, 1.00), hueAngle * 0.5);  // #003dff deep royal blue tail wash

        vec3 surfRgb = vec3(0.0);
        float surfA = 0.0;
        if (pathShell > 0.0) {
            float nrm = max(R * 0.66, 0.02);
            float dS = 1.0 - exp(-pathShell / (nrm * 0.42));
            float dH = 1.0 - exp(-pathHeart / (nrm * 0.28));

            vec3 cShell = mix(colTurq, colCerul, smoothstep(0.24, 0.94, bestRN));
            vec3 col = mix(cShell, colHeart, smoothstep(0.06, 0.46, dH));
            float boost = 1.06 + 0.24 * dH;
            surfA = clamp(smoothstep(0.02, 0.34, dS) * 0.94 * Alpha, 0.0, 0.96);
            surfRgb = col * boost * surfA;
        }

        vec3 wakeRgb = vec3(0.0);
        float wakeA = 0.0;
        if (pathWake > 0.0) {
            float wDens = 1.0 - exp(-pathWake / max(R * 0.78, 0.03));
            vec3 wCol = mix(colWakeHot, colWakeFar, smoothstep(0.0, 0.85, bestWakeU));
            wakeA = clamp(wDens * 0.62 * Alpha, 0.0, 0.66);
            wakeRgb = wCol * (wDens * 0.92 * Alpha);
        }

        vec3 finalRgb = surfRgb + (1.0 - surfA * 0.70) * wakeRgb;
        float finalA = clamp(surfA + (1.0 - surfA) * wakeA, 0.0, 0.97);
        if (finalA <= 0.002 && dot(finalRgb, finalRgb) <= 0.0001) discard;
        fragColor = vec4(finalRgb, finalA);
    }
}
