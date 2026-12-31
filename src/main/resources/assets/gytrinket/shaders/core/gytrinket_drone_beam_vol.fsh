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
uniform vec3 BeamOrigin;

uniform float MaxSpan;
uniform float MaxBack;
uniform float MaxForward;
uniform float BeamLength;
uniform float Progress;
uniform float Seed;
uniform float DetailScale;
uniform float IsCommander;

out vec4 fragColor;

const float PI = 3.14159265;
const float TWO_PI = 6.28318530;
const float SECTOR_3 = 2.09439510; // 2*PI / 3

// Local beam space: BeamOrigin = muzzle (0,0,0), CamRight = +X, CamUp = +Y, Forward = +Z
vec3 toLocal(vec3 worldPos) {
    vec3 offset = worldPos - BeamOrigin;
    return vec3(dot(offset, CamRight), dot(offset, CamUp), dot(offset, Forward));
}

// Exact ray vs finite Z-aligned cylinder intersection: returns vec2(tIn, tOut), invalid if tOut <= tIn
vec2 intersectCylinder(vec3 ro, vec3 rd, float R, float zMin, float zMax, float tMin, float tMax) {
    float tIn = tMin;
    float tOut = tMax;

    if (abs(rd.z) < 1e-6) {
        if (ro.z < zMin || ro.z > zMax) return vec2(1.0, -1.0);
    } else {
        float tz0 = (zMin - ro.z) / rd.z;
        float tz1 = (zMax - ro.z) / rd.z;
        tIn = max(tIn, min(tz0, tz1));
        tOut = min(tOut, max(tz0, tz1));
        if (tOut <= tIn) return vec2(1.0, -1.0);
    }

    float a = dot(rd.xy, rd.xy);
    float c = dot(ro.xy, ro.xy) - R * R;
    if (a < 1e-7) {
        if (c > 0.0) return vec2(1.0, -1.0);
        return vec2(tIn, tOut);
    }
    float b = dot(ro.xy, rd.xy);
    float disc = b * b - a * c;
    if (disc <= 0.0) return vec2(1.0, -1.0);
    float s = sqrt(disc);
    float tc0 = (-b - s) / a;
    float tc1 = (-b + s) / a;
    tIn = max(tIn, tc0);
    tOut = min(tOut, tc1);
    return vec2(tIn, tOut);
}

// Continuous local beam radius along Z (shared by body & sheath so there is NEVER a seam at rBodyBound)
float computeLocalRadius(float z, float rBodyBase, float surgeZ, float surgeVis,
                         float burnT, float headZ, float tailZ) {
    float surgeAt     = exp(-pow((z - surgeZ) / 1.45, 2.0)) * surgeVis;
    float muzzleFlare = exp(-max(z, 0.0) / 0.45) * 0.16 * (1.0 - burnT);
    float tipPinch    = smoothstep(headZ, max(headZ - 0.85, 0.15), z);
    float tailPinch   = smoothstep(tailZ - 0.35, tailZ + 0.95, z);
    return rBodyBase * (1.0 + 0.18 * surgeAt + muzzleFlare)
                     * (0.25 + 0.75 * tipPinch)
                     * (0.30 + 0.70 * tailPinch);
}

// 3-fold sculpted variable-thickness crescent blade ring + inward focus prongs (muzzle only).
vec4 evalSculptedOuterAperture(vec3 ro, vec3 rd, float zPlane, float baseR, float maxThick,
                               float spin, float intensity,
                               vec3 colWhite, vec3 colLemon, vec3 colGold, vec3 colAmber,
                               float tStart, float tFar) {
    float az = abs(rd.z);
    // Cleanly fade out near edge-on views so the 2D plane never collapses into a stray thin sliver
    if (az < 0.10 || intensity <= 0.004) return vec4(0.0);

    float tR = (zPlane - ro.z) / rd.z;
    if (tR <= tStart || tR >= tFar) return vec4(0.0);

    vec3 p = ro + rd * tR;
    float r = length(p.xy);
    if (r < baseR * 0.55 || r > baseR + maxThick * 3.8) return vec4(0.0);

    float viewFade = smoothstep(0.10, 0.30, az);
    float ang = atan(p.y, p.x) - spin;

    // 3-fold symmetric sector [-PI/3, +PI/3]
    float sectorAng = mod(ang + SECTOR_3 * 0.5, SECTOR_3) - SECTOR_3 * 0.5;

    // 1) Variable-thickness sculpted crescent blades
    float arcHalf = SECTOR_3 * 0.33;
    float u = clamp(sectorAng / arcHalf, -1.0, 1.0);
    float taper = pow(max(1.0 - u * u, 0.0), 0.74);
    float crestFlare = pow(taper, 2.2) * (maxThick * 0.36);

    float rInner = baseR - maxThick * 0.14 * taper;
    float rOuter = baseR + maxThick * (0.10 + 0.90 * taper) + crestFlare;
    float rMid   = 0.5 * (rInner + rOuter);
    float rHalf  = 0.5 * (rOuter - rInner);

    float dr = abs(r - rMid) - rHalf;
    float dAngExcess = max(abs(sectorAng) - arcHalf, 0.0) * max(r, baseR * 0.5);
    float dBlade = length(vec2(max(dr, 0.0), dAngExcess)) + min(max(dr, dAngExcess), 0.0);

    float aa = 0.004;
    float bladeMask = smoothstep(aa, -aa, dBlade);
    float bladeHalo = exp(-max(dBlade, 0.0) / 0.020) * (1.0 - bladeMask) * (0.28 + 0.72 * taper);

    // Smooth internal thermal gradient across crescent width
    float radialAcross = clamp((r - rInner) / max(rOuter - rInner, 0.004), 0.0, 1.0);
    float tipCool = 1.0 - taper;
    vec3 bladeCol = mix(colWhite, colLemon, smoothstep(0.05, 0.45, radialAcross));
    bladeCol = mix(bladeCol, colGold, smoothstep(0.32, 0.78, radialAcross));
    bladeCol = mix(bladeCol, colAmber, clamp(smoothstep(0.72, 1.0, radialAcross) * 0.85 + tipCool * 0.35, 0.0, 1.0));
    float innerBevel = exp(-pow(radialAcross / 0.28, 1.8)) * taper;
    bladeCol += colWhite * innerBevel * 0.20;

    // 2) 3 sleek inward-pointing focusing prongs nested in the gaps
    float gapAng = mod(ang + SECTOR_3, SECTOR_3) - SECTOR_3 * 0.5;
    float prongR0 = baseR * 0.76;
    float prongR1 = baseR * 1.18;
    float prongMidR = baseR * 0.98;
    float prongMask = 0.0;
    float prongHalo = 0.0;
    float prongHeat = 0.0;
    if (r >= prongR0 - 0.025 && r <= prongR1 + 0.025) {
        float tProng = (r < prongMidR)
                ? clamp((r - prongR0) / max(prongMidR - prongR0, 0.005), 0.0, 1.0)
                : clamp((prongR1 - r) / max(prongR1 - prongMidR, 0.005), 0.0, 1.0);
        float prongHalfW = maxThick * 0.34 * pow(tProng, 0.85);
        float dSide = abs(gapAng) * r - prongHalfW;
        float dRadEx = max(prongR0 - r, r - prongR1);
        float dProng = length(vec2(max(dSide, 0.0), max(dRadEx, 0.0))) + min(max(dSide, dRadEx), 0.0);
        prongMask = smoothstep(aa, -aa, dProng);
        prongHalo = exp(-max(dProng, 0.0) / 0.015) * (1.0 - prongMask);
        prongHeat = smoothstep(prongR1, prongR0, r);
    }
    vec3 prongCol = mix(colGold, colWhite, clamp(prongHeat * 0.75 + 0.15, 0.0, 1.0));

    float solidMask = max(bladeMask, prongMask);
    vec3 solidCol = (prongMask > bladeMask) ? prongCol : bladeCol;
    float haloSum = max(bladeHalo, prongHalo * 0.85);

    float vis = viewFade * intensity;
    float solidA = clamp(solidMask * 0.88 * vis, 0.0, 0.92);
    vec3 rgb = solidCol * (1.12 * solidA) + mix(colAmber, colGold, 0.45) * (haloSum * 0.42 * vis);
    float outA = clamp(solidA + haloSum * 0.16 * vis, 0.0, 0.94);
    return vec4(rgb, outA);
}

// Subtle recessed inner focusing collar right in front of the muzzle.
vec4 evalInnerFocusCollar(vec3 ro, vec3 rd, float zPlane, float radius, float baseThick,
                          float spin, float intensity,
                          vec3 colWhite, vec3 colGold, vec3 colAmber,
                          float tStart, float tFar) {
    float az = abs(rd.z);
    if (az < 0.10 || intensity <= 0.004) return vec4(0.0);

    float tR = (zPlane - ro.z) / rd.z;
    if (tR <= tStart || tR >= tFar) return vec4(0.0);

    vec3 p = ro + rd * tR;
    float r = length(p.xy);
    if (abs(r - radius) > baseThick * 6.0) return vec4(0.0);

    float viewFade = smoothstep(0.10, 0.30, az);
    float ang = atan(p.y, p.x) - spin;
    float swell = pow(0.5 + 0.5 * cos(3.0 * ang), 2.5);
    float halfW = baseThick * (0.28 + 0.92 * swell);
    float sectorAng = mod(ang + SECTOR_3 * 0.5, SECTOR_3) - SECTOR_3 * 0.5;
    float gapFade = smoothstep(SECTOR_3 * 0.47, SECTOR_3 * 0.36, abs(sectorAng));

    float dr = abs(r - radius) - halfW;
    float aa = 0.0034;
    float mask = smoothstep(aa, -aa, dr) * gapFade;
    float halo = exp(-max(dr, 0.0) / 0.013) * (1.0 - mask) * gapFade;

    float vis = viewFade * intensity;
    vec3 col = mix(colGold, colWhite, clamp(swell * 0.72 + smoothstep(halfW, 0.0, abs(r - radius)) * 0.35, 0.0, 1.0));
    float solidA = clamp(mask * 0.72 * vis, 0.0, 0.80);
    vec3 rgb = col * (1.06 * solidA) + colAmber * (halo * 0.30 * vis);
    float outA = clamp(solidA + halo * 0.12 * vis, 0.0, 0.84);
    return vec4(rgb, outA);
}

void main() {
    if (Progress >= 1.0) discard;

    vec3 worldPos = (InvModelViewMat * vec4(viewPos, 1.0)).xyz;
    vec3 camWorld = (InvModelViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;

    vec3 localOrigin = toLocal(worldPos);
    vec3 localCamPos = toLocal(camWorld);
    vec3 rd = normalize(localOrigin - localCamPos);

    // Exact ray-AABB intersection in local beam space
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

    vec3 ro = localCamPos;

    // ===== Cohesive Solar-Gold Thermal Palette =====
    vec3 colWhiteCore  = mix(vec3(1.00, 0.995, 0.94), vec3(1.00, 1.00, 0.98), IsCommander);
    vec3 colCreamLemon = vec3(1.00, 0.96, 0.58);
    vec3 colBodyYellow = mix(vec3(1.00, 0.89, 0.19), vec3(1.00, 0.85, 0.24), IsCommander);
    vec3 colRimGold    = mix(vec3(1.00, 0.66, 0.07), vec3(1.00, 0.56, 0.08), IsCommander);
    vec3 colSheathGlow = mix(vec3(0.98, 0.38, 0.03), vec3(1.00, 0.28, 0.04), IsCommander);

    // ===== 4-Beat High-Impact Railgun Choreography (6 ticks = 0.30s) =====
    // Beat 1 (0.00 -> 0.11): Instant full-length sighting needle + aperture pre-compression
    // Beat 2 (0.11 -> 0.28): Violent overpressure punch overshoot + blinding white flash + hypersonic surge wave + muzzle recoil
    // Beat 3 (0.28 -> 0.62): High-tension exponential pinch into razor-sleek plasma lance with soft integrated ionization eddies
    // Beat 4 (0.62 -> 1.00): Directional muzzle-to-tip burnout collapse into a vanishing incandescent thread
    float cmdBoost = 1.0 + 0.14 * IsCommander;

    // Speed-of-light strike extension
    float headZ = mix(3.2, BeamLength, smoothstep(0.0, 0.09, Progress));

    // Directional burnout tail sweeping smoothly from behind muzzle forward during final collapse
    float burnT = clamp((Progress - 0.60) / 0.40, 0.0, 1.0);
    float tailZ = mix(-1.2, BeamLength * 0.88, pow(burnT, 1.65));

    // Impact overpressure flash & width envelope (30% slimmer base radius: 0.132 -> 0.092)
    float punchRise = smoothstep(0.04, 0.15, Progress);
    float overshoot = exp(-pow((Progress - 0.165) / 0.075, 2.0));
    float pinchT    = clamp((Progress - 0.26) / 0.72, 0.0, 1.0);
    float pinchKeep = pow(1.0 - pinchT, 1.75);

    float widthEnv  = mix(0.28, 1.0, punchRise) * (0.09 + 0.91 * pinchKeep) + 0.28 * overshoot;
    float baseR     = 0.092 * cmdBoost;
    float rBodyBase = baseR * widthEnv;
    float rBodyBound = rBodyBase * 1.38; // strictly bounds muzzle flare + hypersonic surge swell
    float rSheath    = max(rBodyBound * 1.90, baseR * 1.25 * (1.0 - burnT));

    // Hypersonic internal shock-crest racing from muzzle to tip in ~1.5 ticks
    float surgeT   = clamp((Progress - 0.08) / 0.30, 0.0, 1.0);
    float surgeZ   = mix(-0.6, BeamLength + 1.6, pow(surgeT, 0.78));
    float surgeVis = smoothstep(0.05, 0.13, Progress) * (1.0 - smoothstep(0.30, 0.44, Progress));

    // Brightness / opacity envelopes
    float flashPunch = exp(-pow((Progress - 0.165) / 0.085, 2.0));
    float corePinch  = 1.0 - smoothstep(0.38, 0.86, Progress);
    float bodyFade   = 1.0 - smoothstep(0.68, 0.99, Progress);
    float sheathFade = (0.35 + 0.65 * punchRise) * (1.0 - smoothstep(0.45, 1.00, Progress));
    float muzzleFade = (0.45 + 0.55 * punchRise) * (1.0 - smoothstep(0.30, 0.82, Progress));

    // ===== 1) Dynamic-Profile Volumetric Plasma Beam =====
    // Crisp outer silhouette with smooth internal white -> lemon -> yellow -> amber transition,
    // plus localized hypersonic surge swell, directional burnout, and seamless outer aura
    // with subtle sparse plasma ionization eddies (no detached floating lines!).
    float zMinBody = max(0.0, tailZ - 0.45);
    vec2 bodyHit   = intersectCylinder(ro, rd, rBodyBound, zMinBody, headZ, tStart, tFar);
    vec2 sheathHit = intersectCylinder(ro, rd, rSheath, max(-0.04, tailZ - 0.8), headZ + 0.14, tStart, tFar);

    float bodyChord   = max(0.0, bodyHit.y   - bodyHit.x);
    float sheathChord = max(0.0, sheathHit.y - sheathHit.x);

    vec3 beamRgb = vec3(0.0);
    float beamAlpha = 0.0;

    if (sheathChord > 0.0) {
        float rdXY2 = dot(rd.xy, rd.xy);
        float tClosestS = rdXY2 > 1e-7
                ? clamp(-dot(ro.xy, rd.xy) / rdXY2, sheathHit.x, sheathHit.y)
                : 0.5 * (sheathHit.x + sheathHit.y);
        vec3 pClosestS = ro + rd * tClosestS;
        float rMinS = length(pClosestS.xy);

        // Continuous local radius at sheath sample point (eliminates any discontinuity at rBodyBound!)
        float rLocalAtS = computeLocalRadius(pClosestS.z, rBodyBase, surgeZ, surgeVis, burnT, headZ, tailZ);
        float surgeAtS  = exp(-pow((pClosestS.z - surgeZ) / 1.55, 2.0)) * surgeVis;
        float energyFlux = 0.94 + 0.34 * surgeAtS + 0.24 * flashPunch;

        float tipTaperS  = smoothstep(headZ + 0.12, max(headZ - 0.55, 0.10), pClosestS.z);
        float tailTaperS = smoothstep(tailZ - 0.65, tailZ + 0.85, pClosestS.z);
        float rootSoftS  = smoothstep(-0.04, 0.06, pClosestS.z);
        float endMaskS   = tipTaperS * tailTaperS * rootSoftS;

        float solidA = 0.0;
        vec3 solidRgb = vec3(0.0);
        if (bodyChord > 0.0) {
            float tClosestB = rdXY2 > 1e-7
                    ? clamp(-dot(ro.xy, rd.xy) / rdXY2, bodyHit.x, bodyHit.y)
                    : 0.5 * (bodyHit.x + bodyHit.y);
            vec3 pClosestB = ro + rd * tClosestB;
            float rMinB = length(pClosestB.xy);

            float surgeAtB = exp(-pow((pClosestB.z - surgeZ) / 1.45, 2.0)) * surgeVis;
            float rLocal   = computeLocalRadius(pClosestB.z, rBodyBase, surgeZ, surgeVis, burnT, headZ, tailZ);

            float rho = rMinB / max(rLocal, 0.001);
            if (rho < 1.0) {
                // Crisp outer silhouette (tight anti-aliased boundary, never smudged)
                float aaRho = clamp(0.068 * (0.092 / max(rLocal, 0.018)), 0.035, 0.14);
                float crispEdge = smoothstep(1.0, 1.0 - aaRho, rho);
                float depthGate = smoothstep(0.0, max(rLocal * 0.20, 0.006), bodyChord);
                float endMaskB  = smoothstep(headZ + 0.01, max(headZ - 0.22, 0.08), pClosestB.z)
                                * smoothstep(tailZ - 0.30, tailZ + 0.55, pClosestB.z);

                // Smooth, softly blurred internal white -> lemon -> yellow -> amber thermal gradient
                float coreSigma = mix(0.24, 0.50, corePinch) + 0.26 * flashPunch + 0.18 * surgeAtB;
                float coreHeat  = exp(-pow(rho / max(coreSigma, 0.08), 1.68));
                float innerScatter = pow(clamp(1.0 - rho, 0.0, 1.0), 1.30);

                float rimToBody = smoothstep(0.98, 0.48, rho);
                vec3 beamCol = mix(colRimGold, colBodyYellow, rimToBody);
                beamCol = mix(beamCol, colCreamLemon,
                        smoothstep(0.04, 0.66, coreHeat * 0.86 + innerScatter * 0.22) * clamp(0.35 + 0.65 * corePinch + 0.35 * flashPunch, 0.0, 1.0));
                beamCol = mix(beamCol, colWhiteCore,
                        smoothstep(0.36, 0.94, coreHeat) * clamp(corePinch + 0.65 * flashPunch + 0.40 * surgeAtB, 0.0, 1.0));

                float luminance = (1.04 + 0.38 * coreHeat * corePinch + 0.42 * flashPunch + 0.28 * surgeAtB)
                                * (0.96 + 0.08 * innerScatter);
                solidA = clamp(crispEdge * depthGate * endMaskB * 0.98 * bodyFade, 0.0, 0.99);
                solidRgb = beamCol * luminance * solidA;
            }
        }

        // Seamless warm-amber outer aura strictly outside the crisp beam body edge,
        // subtly modulated by sparse flowing plasma ionization eddies (soft organic sheen, zero stray lines).
        float dOut = clamp((rMinS - rLocalAtS * 0.96) / max(rSheath - rLocalAtS * 0.96, 0.01), 0.0, 1.0);
        float outsideBody = 1.0 - smoothstep(0.96, 0.86, rMinS / max(rLocalAtS, 0.001));
        float eddyPhase = pClosestS.z * 0.85 - Progress * 14.0 + Seed * TWO_PI;
        float eddy = 0.82 + 0.28 * pow(0.5 + 0.5 * sin(eddyPhase), 2.2);
        float outerHalo = pow(1.0 - dOut, 2.85) * outsideBody * eddy;
        float sheathOpt = 1.0 - exp(-sheathChord / max(rSheath * 1.45, 0.04));
        float dSheath = outerHalo * sheathOpt * sheathFade * endMaskS;

        vec3 sheathCol = mix(colRimGold, colSheathGlow, smoothstep(0.0, 0.72, dOut));
        vec3 sheathRgb = sheathCol * (0.58 * dSheath * energyFlux);
        float sheathA  = clamp(dSheath * 0.24, 0.0, 0.30);

        beamRgb = solidRgb + (1.0 - solidA * 0.78) * sheathRgb;
        beamAlpha = clamp(solidA + (1.0 - solidA) * sheathA, 0.0, 0.99);
    }

    vec3 accumRgb = beamRgb;
    float accumA  = beamAlpha;

    // ===== 2) Sculpted Muzzle Aperture with Compression & Recoil Kick (Emitter Only) =====
    float ringVis = smoothstep(0.0, 0.05, Progress) * (1.0 - smoothstep(0.42, 0.86, Progress));
    float baseSpin = Seed * SECTOR_3 + Progress * 0.32;
    if (ringVis > 0.005) {
        float preCompress = 1.0 - 0.22 * exp(-pow((Progress - 0.07) / 0.055, 2.0));
        float kickOpen    = 1.0 + 0.22 * exp(-pow((Progress - 0.20) / 0.095, 2.0));
        float scaleCurve  = preCompress * kickOpen * (0.96 + 0.08 * smoothstep(0.20, 0.85, Progress));
        float recoilZ     = -0.09 * exp(-pow((Progress - 0.19) / 0.085, 2.0));

        // Subordinate recessed inner precision collar
        vec4 innerCollar = evalInnerFocusCollar(
                ro, rd, 0.09 + recoilZ * 0.45, 0.138 * scaleCurve * cmdBoost, 0.012 * cmdBoost,
                baseSpin + SECTOR_3 * 0.5, ringVis * 0.68,
                colWhiteCore, colBodyYellow, colRimGold, tStart, tFar);
        accumRgb = innerCollar.rgb + (1.0 - innerCollar.a * 0.50) * accumRgb;
        accumA   = clamp(innerCollar.a + (1.0 - innerCollar.a) * accumA, 0.0, 1.0);

        // Primary sculpted variable-thickness crescent aperture + 3 inward focusing prongs
        vec4 outerAperture = evalSculptedOuterAperture(
                ro, rd, 0.24 + recoilZ, 0.188 * scaleCurve * cmdBoost, 0.036 * cmdBoost,
                baseSpin, ringVis * (0.86 + 0.18 * flashPunch),
                colWhiteCore, colCreamLemon, colBodyYellow, colRimGold, tStart, tFar);
        accumRgb = outerAperture.rgb + (1.0 - outerAperture.a * 0.50) * accumRgb;
        accumA   = clamp(outerAperture.a + (1.0 - outerAperture.a) * accumA, 0.0, 1.0);
    }

    // ===== 3) High-Impact Muzzle Core Flash + 3 Snap-Ignition Needles (z = 0) =====
    if (muzzleFade > 0.005) {
        float burstR = (0.135 * cmdBoost) * (0.45 + 0.55 * punchRise + 0.35 * overshoot) * (0.28 + 0.72 * muzzleFade);
        float tOrbCenter = -dot(ro, rd);
        float tClamped = clamp(tOrbCenter, tStart, tFar);
        float dCenter = length(ro + rd * tClamped);
        float sphereOuter = burstR * 2.15;

        if (dCenter < sphereOuter && tFar > max(tOrbCenter - burstR * 0.9, 0.0)) {
            float rho = dCenter / max(burstR, 0.001);
            float orbCoreHeat = exp(-pow(rho / (0.52 + 0.20 * flashPunch), 1.75));
            float rimMask     = smoothstep(1.02, 0.82, rho);
            float haloW       = clamp(1.0 - max(rho - 0.80, 0.0) / 1.35, 0.0, 1.0);
            float halo        = pow(haloW, 2.8) * muzzleFade;

            vec3 sphCol = mix(colRimGold, colBodyYellow, smoothstep(1.0, 0.52, rho));
            sphCol = mix(sphCol, colCreamLemon, smoothstep(0.06, 0.62, orbCoreHeat));
            sphCol = mix(sphCol, colWhiteCore,  smoothstep(0.42, 0.94, orbCoreHeat));

            float sAlpha = clamp(rimMask * 0.94 * muzzleFade, 0.0, 0.96);
            vec3 orbRgb = sphCol * (1.12 + 0.40 * orbCoreHeat + 0.35 * flashPunch) * sAlpha + colSheathGlow * halo * 0.42;
            float orbA  = clamp(sAlpha + halo * 0.16, 0.0, 0.97);

            accumRgb = orbRgb + (1.0 - orbA * 0.68) * accumRgb;
            accumA   = clamp(orbA + (1.0 - orbA) * accumA, 0.0, 1.0);
        }

        // 3 razor-crisp ignition flash needles bursting only during the impact punch
        float spikeVis = smoothstep(0.06, 0.14, Progress) * (1.0 - smoothstep(0.22, 0.52, Progress)) * DetailScale;
        if (spikeVis > 0.005) {
            float dRoRd = dot(ro, rd);
            float aa = 0.0035;
            vec3 spikeRgb = vec3(0.0);
            float spikeA = 0.0;

            for (int k = 0; k < 3; k++) {
                float a = baseSpin + SECTOR_3 * 0.5 + float(k) * SECTOR_3;
                float elev = 0.20;
                float ce = cos(elev);
                vec3 dir = normalize(vec3(cos(a) * ce, sin(a) * ce, sin(elev)));

                float s0 = burstR * 0.58;
                float s1 = burstR * 2.25 * (0.62 + 0.38 * spikeVis);

                float b = dot(rd, dir);
                float dRoDir = dot(ro, dir);
                float denom = max(1.0 - b * b, 1e-5);
                float s = clamp((dRoDir - b * dRoRd) / denom, s0, s1);
                float tRay = clamp(s * b - dRoRd, tStart, tFar);
                if (tRay <= tStart + 1e-5 || tRay >= tFar - 1e-5) continue;

                float perp = length((ro + rd * tRay) - dir * s);
                float tSp = clamp((s - s0) / max(s1 - s0, 0.001), 0.0, 1.0);
                float rad = burstR * 0.082 * pow(max(1.0 - tSp, 0.0), 1.25);

                float mask = smoothstep(rad + aa, max(rad - aa, 0.0), perp);
                float cov = mask * smoothstep(0.0, 0.12, tSp) * (0.35 + 0.65 * (1.0 - tSp)) * spikeVis;
                if (cov > 0.003) {
                    float cLine = exp(-pow(perp / max(rad * 0.65, 0.002), 1.8));
                    vec3 spCol = mix(colBodyYellow, colWhiteCore, clamp(cLine * 0.82 + (1.0 - tSp) * 0.18, 0.0, 1.0));
                    spikeRgb = max(spikeRgb, spCol * 1.22 * cov);
                    spikeA = max(spikeA, cov * 0.80);
                }
            }

            if (spikeA > 0.002) {
                accumRgb = spikeRgb + (1.0 - spikeA * 0.55) * accumRgb;
                accumA   = clamp(spikeA + (1.0 - spikeA) * accumA, 0.0, 1.0);
            }
        }
    }

    // ===== 4) Energized Beam Tip Flare (z = headZ) =====
    float tipVis = bodyFade * (0.40 + 0.60 * punchRise);
    if (tipVis > 0.008) {
        vec3 tipCenter = vec3(0.0, 0.0, headZ);
        vec3 roTip = ro - tipCenter;
        float tipR = (0.105 * cmdBoost) * (0.45 + 0.55 * tipVis + 0.25 * overshoot);
        float tTipC = clamp(-dot(roTip, rd), tStart, tFar);
        float dTip = length(roTip + rd * tTipC);
        if (dTip < tipR * 2.1) {
            float rhoT = dTip / max(tipR, 0.001);
            float tHeat = exp(-pow(rhoT / 0.55, 1.75));
            float tHalo = pow(clamp(1.0 - rhoT / 2.1, 0.0, 1.0), 2.5);
            vec3 tipCol = mix(colBodyYellow, colCreamLemon, smoothstep(0.08, 0.62, tHeat));
            tipCol = mix(tipCol, colWhiteCore, smoothstep(0.42, 0.94, tHeat));
            vec3 tipRgb = (tipCol * tHeat * (1.08 + 0.30 * flashPunch) + colRimGold * tHalo * 0.45) * tipVis;
            float tipA  = clamp((tHeat * 0.68 + tHalo * 0.16) * tipVis, 0.0, 0.84);
            accumRgb = tipRgb + (1.0 - tipA * 0.55) * accumRgb;
            accumA   = clamp(tipA + (1.0 - tipA) * accumA, 0.0, 1.0);
        }
    }

    if (accumA <= 0.002 && dot(accumRgb, accumRgb) <= 0.0001) discard;
    fragColor = vec4(accumRgb, clamp(accumA, 0.0, 1.0));
}
