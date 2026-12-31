#version 150

in vec2 texCoord;
in vec3 viewPos;

uniform mat4 ViewProjMat;
uniform mat4 InvModelViewMat;
uniform mat4 InvProjMat;
uniform sampler2D SceneDepth;
uniform sampler2D SceneColor;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;
uniform vec2 DepthScale;
uniform float UseSceneColor;
uniform float DetailScale;

uniform vec3 MaelstromCenter;
uniform vec3 CamUp;
uniform vec3 SpinAxis;
uniform sampler2D VolumeLayer;
uniform float VolumePass; // 0: direct, 1: half-resolution volume, 2: full-resolution composite
uniform float VortexRadius;
uniform float Time;
uniform float ChargeProgress;
uniform float IsReleased; // Smooth 0.0 (charging) -> 1.0 (released) transition over ~18 ticks
uniform float Seed;

out vec4 fragColor;

const float PI = 3.14159265;
const float TAU = 6.28318530;

// Exact analytical ray-sphere clipped chord length inside [tStart, tFar]
float solidSphereChord(float b, float d2, float r, float tStart, float tFar) {
    if (r <= 1e-5) return 0.0;
    float r2 = r * r;
    if (d2 >= r2) return 0.0;
    float h = sqrt(r2 - d2);
    float t0 = max(b - h, tStart);
    float t1 = min(b + h, tFar);
    return max(0.0, t1 - t0);
}

// Exact analytical hollow spherical shell chord length [rIn, rOut] clipped to [tStart, tFar]
float shellChord(float b, float d2, float rIn, float rOut, float tStart, float tFar) {
    return max(0.0, solidSphereChord(b, d2, rOut, tStart, tFar) - solidSphereChord(b, d2, rIn, tStart, tFar));
}

// Smooth broad overlapping Nova Drift logarithmic spiral blade profile:
// Sleek sharp leading crescent arc + broad silky translucent sweep + soft trailing feather.
vec2 evalSpiralBlade(float logR, float theta, float arms, float twist, float spin, float edgeSharpness) {
    float ph = fract((theta * arms) / TAU + twist * logR - spin);
    float lead = smoothstep(0.0, edgeSharpness, ph);
    float body = smoothstep(1.0, edgeSharpness * 1.10, ph);
    float blade = lead * body * pow(max(body, 1e-4), 0.16);
    float crest = smoothstep(0.0, edgeSharpness * 0.90, ph) * smoothstep(edgeSharpness * 3.2, edgeSharpness * 0.95, ph);
    return vec2(blade, crest);
}

// Asymmetric swept gear-tooth / sawtooth vortex silhouette profile matching sGlaucusMaelstrom's
// overlapping tangential outer spiral petals (returns [0..1] tooth extension + [0..1] crisp tip ridge).
vec2 evalGearEdge(float logR, float theta, float teeth, float twist, float spin) {
    float ph = fract((theta * teeth) / TAU + twist * logR - spin);
    float rise = smoothstep(0.0, 0.13, ph);
    float tail = smoothstep(1.0, 0.16, ph);
    float tooth = rise * tail;
    float ridge = smoothstep(0.0, 0.10, ph) * smoothstep(0.32, 0.11, ph);
    return vec2(tooth, ridge);
}

void main() {
    if (VortexRadius <= 0.01) discard;

    vec3 worldPos = (InvModelViewMat * vec4(viewPos, 1.0)).xyz;
    vec3 camWorld = (InvModelViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;

    // Local space centered at maelstrom origin
    vec3 ro = camWorld - MaelstromCenter;
    vec3 rd = normalize(worldPos - camWorld);

    // The entire effect fits inside the lens sphere, itself inside the rasterized box.
    float R = VortexRadius;
    float b = -dot(ro, rd);
    float roLen2 = dot(ro, ro);
    float d2 = max(roLen2 - b * b, 0.0);
    float lensOuterR = R * 1.48;
    if (d2 >= lensOuterR * lensOuterR) discard;
    // The split volume target is cleared to zero. Only the full pass needs the lens annulus.
    if (VolumePass == 1.0 && d2 >= (R * 1.18) * (R * 1.18)) discard;
    float hLens = sqrt(lensOuterR * lensOuterR - d2);
    float tStart = max(b - hLens, 0.0);
    float tFar = b + hLens;
    if (tFar <= tStart) discard;

    // Exact pixel-level terrain & entity occlusion (Vanilla & Iris)
    vec2 screenUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
    bool hasSceneDepth = false;
    float tScene = 1e9;
    float sceneZ = 1.0;
    if (UseSceneDepth > 0.5) {
        sceneZ = texture(SceneDepth, screenUv * DepthScale).r;
        if (sceneZ < 0.99999) {
            vec4 clipP = vec4(screenUv * 2.0 - 1.0, sceneZ * 2.0 - 1.0, 1.0);
            vec4 viewP = InvProjMat * clipP;
            tScene = length(viewP.xyz / max(abs(viewP.w), 1e-6));
            hasSceneDepth = true;
            tFar = min(tFar, tScene);
            if (tFar <= tStart) discard;
        }
    }

    float d = sqrt(d2);
    float outerR = R * 1.24;
    bool hitVortex = d < outerR;
    float sStart = 0.0;
    float sEnd = 0.0;
    if (hitVortex) {
        float hOuter = sqrt(max(outerR * outerR - d2, 0.0));
        sStart = max(tStart, b - hOuter);
        sEnd   = min(tFar,   b + hOuter);
        if (sEnd <= sStart) {
            hitVortex = false;
        }
    }

    // Keep player vision clear when pulled directly inside the singularity
    float camDist = sqrt(roLen2);
    float insideScale = mix(0.60, 1.0, smoothstep(0.0, R * 0.58, camDist));

    // ===== Exact Measured Nova Drift sGlaucusMaelstrom + sRailBlastBlue Palette =====
    vec3 colCoreHot     = vec3(1.00, 0.68, 1.00); // Luminous hot orchid-pink heart (#ffadff)
    vec3 colCoreMagenta = vec3(0.84, 0.22, 1.00); // #d638ff electric magenta core
    vec3 colCoreViolet  = vec3(0.50, 0.16, 1.00); // #8029ff deep violet core mantle
    vec3 colCoreRing    = vec3(0.18, 0.36, 0.98); // #2e5cfa crisp royal cobalt containment ring
    vec3 colCoreRingHi  = vec3(0.42, 0.64, 1.00); // #6ba3ff luminous ice-periwinkle ring highlight
    vec3 colVoidMoat    = vec3(0.015, 0.025, 0.12); // Deep abyssal indigo gravity moat
    vec3 colSwirlCobalt = vec3(0.28, 0.54, 1.00); // #478aff bright cobalt-cornflower leading blade
    vec3 colSwirlRoyal  = vec3(0.16, 0.25, 0.95); // #2940f2 electric royal blue swirl body
    vec3 colSwirlIndigo = vec3(0.23, 0.08, 0.74); // #3b14bd deep royal indigo-violet outer sweep
    vec3 colSwirlViolet = vec3(0.32, 0.07, 0.78); // #5212c7 violet outer vortex glow
    vec3 colLaceViolet  = vec3(0.40, 0.13, 0.88); // Subtle violet-indigo lace accent on outer serrated tips
    vec3 colRailBlue    = vec3(0.05, 0.17, 0.56); // #0d2b8f soft diffuse sapphire outer mist
    vec3 colRailRim     = vec3(0.14, 0.34, 0.88); // #2457e0 soft cobalt mist accent

    // Restrained, smooth charging -> released transition (zero abrupt pop, never overpowering)
    float releaseT = clamp(IsReleased, 0.0, 1.0);
    float chargeEffectFade = 1.0 - smoothstep(0.0, 0.85, releaseT);
    float burstT = smoothstep(0.0, 0.88, releaseT);
    float releaseBurstEnv = sin(burstT * PI) * (1.0 - 0.40 * burstT) * step(0.001, releaseT) * step(releaseT, 0.999);
    float releaseWaveR = mix(0.26, 1.08, pow(max(burstT, 1e-4), 0.80));

    float pulse = 1.0 + sin(Time * 4.2 + Seed * TAU) * 0.022 + releaseBurstEnv * 0.035;
    float chargeBoost = mix(0.86 + 0.18 * clamp(ChargeProgress, 0.0, 1.0), 1.0, smoothstep(0.0, 1.0, releaseT))
            + releaseBurstEnv * 0.08;

    // Stable view-facing 3D swirl basis (zero pole flip from any 360° angle)
    vec3 viewZ = camDist > 1e-4 ? (ro / camDist) : -rd;
    vec3 upRef = abs(dot(viewZ, CamUp)) < 0.96
            ? CamUp
            : (abs(viewZ.y) < 0.90 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0));
    vec3 vRight = normalize(cross(upRef, viewZ));
    vec3 vUp = cross(viewZ, vRight);

    // Primary world-space tilted equatorial accretion basis (true 3D parallax!)
    vec3 wAxis = normalize(SpinAxis);
    vec3 wRef = abs(wAxis.y) < 0.90 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 wRight = normalize(cross(wRef, wAxis));
    vec3 wFwd = cross(wAxis, wRight);

    // Secondary cross-inclined 3D orbital basis (~58° inclination, slowly counter-precessing)
    float crossAng = Time * 0.26 + Seed * TAU + 1.2;
    vec3 wAxis2 = normalize(wAxis * 0.53 + (wRight * cos(crossAng) + wFwd * sin(crossAng)) * 0.85);
    vec3 wRef2 = abs(wAxis2.y) < 0.90 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 wRight2 = normalize(cross(wRef2, wAxis2));
    vec3 wFwd2 = cross(wAxis2, wRight2);

    // ===== 1) Front-to-Back 3D Volumetric Raymarch (only inside 1.24 R) =====
    vec3 accumRgb = vec3(0.0);
    float accumA = 0.0;

    if (hitVortex && VolumePass < 1.5) {
    // Hold the sampling interval roughly constant instead of paying for 48 samples
    // even on grazing rays, inside the vortex or when clipped by a foreground surface.
    float rayLen = sEnd - sStart;
    int steps = int(clamp(ceil(rayLen / R * mix(13.0, 18.0, DetailScale)), 8.0, 45.0));
    float dt = rayLen / float(steps);
    float dtNorm = dt / R;

    float jitter = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233)) + Seed * 37.0) * 43758.5453);

    float spinPrimary = Time * 0.48 + Seed;
    float spinSecondary = Time * 0.68 + Seed * 1.73 + 0.42;
    float spinInner = Time * 1.04 + Seed * 2.41;
    float spinWorld1 = Time * 0.62 + Seed * 0.91;
    float spinWorld2 = -Time * 0.46 + Seed * 1.37 + 0.31;
    float spinGear = Time * 0.54 + Seed * 1.13;
    float petalBreath = 0.24 + 0.04 * sin(Time * 1.45 + Seed * TAU);

    // Subtle inward charging ripples (fading smoothly out after release)
    float chargeRippleR1 = mix(1.06, 0.22, fract(Time * 0.56 + Seed));
    float chargeRippleR2 = mix(1.06, 0.22, fract(Time * 0.56 + Seed + 0.50));

    // ro is parallel to viewZ, so the projected angle stays constant along a ray.
    float theta = atan(dot(rd, vUp), dot(rd, vRight));
    float rimShimmer = 0.88 + 0.16 * sin(theta * 3.0 - Time * 2.2 + Seed * TAU);
    for (int i = 0; i < 45; i++) {
        if (i >= steps || accumA > 0.978) break;

        float t = sStart + (float(i) + jitter) * dt;
        vec3 p = ro + rd * t;
        float r3d = length(p) / R;
        if (r3d >= (releaseBurstEnv > 0.005 ? 1.16 : 1.12)) continue;

        float vz = dot(p, viewZ) / R;
        // Front-hemisphere (+vz) catches bright cobalt rim lighting; far-hemisphere (-vz) cools into deep indigo
        float frontShade = smoothstep(-0.78, 0.72, vz);

        // World-space primary & secondary coordinates
        float wy = dot(p, wAxis) / R;
        float wx = dot(p, wRight) / R;
        float wz = dot(p, wFwd) / R;
        float wRadSq = wx * wx + wz * wz;

        float wy2 = dot(p, wAxis2) / R;
        float wx2 = dot(p, wRight2) / R;
        float wz2 = dot(p, wFwd2) / R;

        // --- A. True 3D Multi-Axis Swirling Vortex Structure with Serrated Gear-Tooth Outer Edge ---
        if (r3d > 0.28 && r3d < 1.12) {
            // All nine spiral/gear samples are outside their minimum log radius here.
            float logR = log(r3d);
            float innerLip = smoothstep(0.30, 0.43, r3d);

            // A1. Primary 3D flared world-space accretion funnel (serrated gear-tooth outer edge!)
            float wTheta1 = atan(wz, wx) + wy * 2.1;
            vec2 gearW1 = evalGearEdge(logR, wTheta1, 6.0, 1.15, spinWorld1);
            float outerLimW1 = 0.83 + petalBreath * gearW1.x;
            float outerFadeW1 = smoothstep(outerLimW1, outerLimW1 - 0.17, r3d);
            float funnelHalfH = 0.13 + 0.23 * smoothstep(0.32, 0.96, r3d);
            float wDisk1 = exp(-(wy * wy) / (funnelHalfH * funnelHalfH)) * innerLip * outerFadeW1;

            float swirlWeight = 0.0;
            float crestWeight = 0.0;
            if (wDisk1 > 0.008) {
                vec2 bw1 = evalSpiralBlade(logR, wTheta1, 2.0, 1.72, spinWorld1, 0.10);
                float outerTeethBand = smoothstep(0.64, 0.84, r3d) * gearW1.x;
                swirlWeight += (bw1.x * 0.88 + outerTeethBand * 0.48) * wDisk1;
                crestWeight += (bw1.y * 0.90 + gearW1.y * outerTeethBand * 0.72) * wDisk1;
            }

            // A2. Secondary cross-tilted 3D world-space orbital swirl (serrated edge for edge-on views!)
            float wTheta2 = atan(wz2, wx2) - wy2 * 1.8;
            vec2 gearW2 = evalGearEdge(logR + log(1.02), wTheta2, 6.0, 1.25, spinWorld2);
            float outerLimW2 = 0.82 + (petalBreath - 0.01) * gearW2.x;
            float outerFadeW2 = smoothstep(outerLimW2, outerLimW2 - 0.17, r3d);
            float funnelHalfH2 = 0.11 + 0.19 * smoothstep(0.34, 0.94, r3d);
            float wDisk2 = exp(-(wy2 * wy2) / (funnelHalfH2 * funnelHalfH2)) * innerLip * outerFadeW2;
            if (wDisk2 > 0.008) {
                vec2 bw2 = evalSpiralBlade(logR + log(1.03), wTheta2, 2.0, 1.95, spinWorld2, 0.12);
                float outerTeethBand2 = smoothstep(0.66, 0.84, r3d) * gearW2.x;
                swirlWeight += (bw2.x * 0.64 + outerTeethBand2 * 0.36) * wDisk2;
                crestWeight += (bw2.y * 0.68 + gearW2.y * outerTeethBand2 * 0.55) * wDisk2;
            }

            // A3. Sculpted 3D spherical-shell view-assisted swirl with serrated gear-tooth silhouette
            //     (Directly mirrors sGlaucusMaelstrom's overlapping swept crescent petals at the outer rim!)
            float depthProfile = exp(-vz * vz * 2.5);
            float helicalPhase = vz * 0.72;
            vec2 gearV = evalGearEdge(logR, theta + helicalPhase * 0.65, 6.0, 1.18, spinGear);
            vec2 gearV2 = evalGearEdge(logR + log(1.04), theta - helicalPhase * 0.45 + 0.52, 6.0, 1.45, spinGear * 1.18 + 0.35);
            float gearProfile = max(gearV.x, gearV2.x * 0.78);
            float outerLimV = 0.82 + (petalBreath + 0.02) * gearProfile;
            float outerFadeV = smoothstep(outerLimV, outerLimV - 0.16, r3d);
            float radEnvV = innerLip * outerFadeV;

            vec2 b1 = evalSpiralBlade(logR, theta + helicalPhase, 2.0, 1.55, spinPrimary, 0.095);
            vec2 b2 = evalSpiralBlade(logR + log(1.04), theta - helicalPhase * 0.65, 2.0, 2.05, spinSecondary, 0.115);
            float innerRingEnv = smoothstep(0.32, 0.42, r3d) * smoothstep(0.68, 0.45, r3d);
            vec2 b3 = evalSpiralBlade(logR, theta + helicalPhase * 0.40, 3.0, 2.65, spinInner, 0.13);
            // Swept serrated outer petal blades with gentle living shimmer variation
            float outerPetalEnv = smoothstep(0.62, 0.80, r3d) * outerFadeV * rimShimmer;
            float petalBody = gearProfile * outerPetalEnv;
            float petalCrest = max(gearV.y, gearV2.y * 0.70) * outerPetalEnv;

            swirlWeight += ((b1.x * 0.46 + b2.x * 0.32 + b3.x * 0.34 * innerRingEnv) * radEnvV + petalBody * 0.54) * depthProfile;
            crestWeight += ((b1.y * 0.48 + b2.y * 0.30 + b3.y * 0.40 * innerRingEnv) * radEnvV + petalCrest * 0.68) * depthProfile;

            // A4. Subtle 3D polar energy wisps along ±wAxis (anchors 3D spin axis)
            float polarCone = exp(-wRadSq / max(0.012, (0.06 + 0.16 * abs(wy)) * (0.06 + 0.16 * abs(wy))));
            float polarEnv = polarCone * smoothstep(0.24, 0.38, abs(wy)) * smoothstep(0.84, 0.42, abs(wy));
            if (polarEnv > 0.01) {
                float pWave = 0.55 + 0.45 * sin(abs(wy) * 14.0 - Time * 6.5 + Seed * TAU);
                swirlWeight += polarEnv * pWave * 0.22;
                crestWeight += polarEnv * pWave * 0.28;
            }

            if (swirlWeight > 0.002) {
                float outerShift = smoothstep(0.44, 0.90, r3d);
                float laceMask = smoothstep(0.74, 1.04, r3d);
                float flowWave = 0.92 + 0.12 * sin(r3d * 9.0 - Time * 3.4 + theta * 2.0);
                vec3 sCol = mix(colSwirlRoyal, colSwirlIndigo, outerShift * 0.86);
                sCol = mix(sCol, colSwirlViolet, smoothstep(0.66, 0.98, r3d) * 0.50);
                // Very gentle violet tint strictly along the serrated outer lace edge
                sCol = mix(sCol, colLaceViolet, laceMask * 0.28);
                // Front-hemisphere blades gleam bright cobalt/periwinkle; far-hemisphere stays richer indigo
                float crestFactor = clamp(crestWeight * (0.82 + 0.45 * frontShade) + (1.0 - outerShift) * 0.24 * frontShade, 0.0, 1.0);
                sCol = mix(sCol, colSwirlCobalt, crestFactor * (1.0 - laceMask * 0.24));
                sCol = mix(sCol, colCoreRingHi, clamp(crestWeight * frontShade * 0.34, 0.0, 0.46));

                float stepA = clamp(swirlWeight * dtNorm * 2.05 * insideScale * chargeBoost, 0.0, 0.62);
                float lumBoost = (mix(0.86, 1.16, frontShade) + 0.44 * clamp(crestWeight, 0.0, 1.0)) * flowWave;
                vec3 stepRgb = sCol * lumBoost * stepA;

                accumRgb += (1.0 - accumA) * stepRgb;
                accumA += (1.0 - accumA) * stepA;
            }
        }

        // --- B. True 3D World-Space Inner Containment Ring (passes in front of & behind core!) ---
        // Distance to a torus is at least the radial distance to its major radius.
        // Their disjoint bands avoid computing both torus SDFs and an atan on every step.
        if (abs(r3d - 0.265) < 0.035 || abs(r3d - 0.68) < 0.037) {
            float ring1 = 0.0, ring2 = 0.0;
            if (r3d < 0.5) {
                float dTorus1 = length(vec2(sqrt(wRadSq) - 0.265, wy));
                ring1 = smoothstep(0.034, 0.006, dTorus1);
            } else {
                float dTorus2 = length(vec2(length(vec2(wx2, wz2)) - 0.68, wy2));
                float arcMask = smoothstep(0.15, 0.85, sin(atan(wz2, wx2) * 3.0 + Time * 4.2));
                ring2 = smoothstep(0.036, 0.008, dTorus2) * arcMask * 0.26;
            }
            float gyro = ring1 * 1.05 + ring2;
            if (gyro > 0.01) {
                vec3 gCol = mix(colCoreRing, colCoreRingHi, clamp(ring1 * 0.65 + frontShade * 0.35, 0.0, 1.0));
                float gA = clamp(gyro * dtNorm * 4.2 * insideScale * chargeBoost, 0.0, 0.52);
                accumRgb += (1.0 - accumA) * (gCol * (1.14 + 0.28 * frontShade) * gA);
                accumA += (1.0 - accumA) * (gA * 0.74);
            }
        }

        // --- C. Dark Cosmic Gravity Moat (r3d in [0.20, 0.43]) ---
        // Genuinely occludes far-side spiral arms & rings behind the core for unmistakable 3D depth
        if (r3d > 0.19 && r3d < 0.44) {
            float moatEnv = smoothstep(0.19, 0.25, r3d) * smoothstep(0.44, 0.32, r3d);
            float moatA = clamp(moatEnv * dtNorm * 1.85 * insideScale, 0.0, 0.46);
            accumRgb += (1.0 - accumA) * (colVoidMoat * moatA);
            accumA += (1.0 - accumA) * moatA;
        }

        // --- D. Blazing 3D Magenta-Violet Singularity Core with Internal Plasma Swirl (r3d < 0.228) ---
        if (r3d < 0.228 * pulse) {
            float rCore = r3d / (0.218 * pulse);
            float coreDens = smoothstep(1.0, 0.08, rCore);
            float plasma = 0.5 + 0.5 * sin(wx * 16.0 + wy * 13.0 - Time * 5.8) * cos(wz * 16.0 - Time * 4.4);
            vec3 cCol = mix(colCoreViolet, colCoreMagenta, smoothstep(0.88, 0.24, rCore));
            cCol = mix(cCol, colCoreHot, smoothstep(0.50, 0.0, rCore) * (0.72 + 0.28 * plasma) * (0.86 + 0.14 * chargeBoost));
            float innerEdge = smoothstep(0.74, 0.92, rCore) * smoothstep(1.02, 0.92, rCore);
            cCol = mix(cCol, colCoreRing, innerEdge * 0.65);

            float coreA = clamp(coreDens * dtNorm * 8.6 * insideScale, 0.0, 0.90);
            vec3 coreRgb = cCol * (1.22 + 0.38 * smoothstep(0.55, 0.0, rCore) + releaseBurstEnv * 0.14) * coreA;

            accumRgb += (1.0 - accumA) * coreRgb;
            accumA += (1.0 - accumA) * coreA;
        }

        // --- E. Restrained, Smoothly Fading Charging Ripples & Faint Suction Wisps ---
        if (chargeEffectFade > 0.005 && r3d > 0.19 && r3d < 1.09) {
            float rip1 = smoothstep(0.028, 0.0, abs(r3d - chargeRippleR1))
                    * smoothstep(1.06, 0.80, chargeRippleR1) * smoothstep(0.22, 0.34, chargeRippleR1);
            float rip2 = smoothstep(0.028, 0.0, abs(r3d - chargeRippleR2))
                    * smoothstep(1.06, 0.80, chargeRippleR2) * smoothstep(0.22, 0.34, chargeRippleR2);
            float rip = max(rip1, rip2) * 0.42;

            float lat = wy / max(r3d, 0.05);
            float eqBand = exp(-lat * lat * 5.2) * smoothstep(0.26, 0.44, r3d) * smoothstep(1.06, 0.80, r3d);
            float filBase = 0.5 + 0.5 * sin(atan(wz, wx) * 6.0 + r3d * 9.0 + Time * 6.5);
            float filWave = filBase * filBase;
            filWave *= filWave;
            float suction = eqBand * filWave * 0.18;

            float chargeField = (rip + suction) * chargeEffectFade;
            if (chargeField > 0.004) {
                vec3 ripCol = mix(colSwirlCobalt, colCoreMagenta, smoothstep(0.78, 0.24, r3d) * 0.65);
                float ripA = clamp(chargeField * dtNorm * 1.15 * insideScale, 0.0, 0.18);
                accumRgb += (1.0 - accumA) * (ripCol * 0.98 * ripA);
                accumA += (1.0 - accumA) * (ripA * 0.50);
            }
        }

        // --- F. Subtle Release Expansion Pulse (smoothly bridges charging -> free flight) ---
        if (releaseBurstEnv > 0.005 && abs(r3d - releaseWaveR) < 0.075) {
            float dWave = abs(r3d - releaseWaveR);
            float wave = smoothstep(0.075, 0.0, dWave) * releaseBurstEnv;
            if (wave > 0.004) {
                vec3 waveCol = mix(colCoreRingHi, colCoreHot, smoothstep(0.75, 0.25, r3d) * 0.50);
                float waveA = clamp(wave * dtNorm * 1.35 * insideScale, 0.0, 0.18);
                accumRgb += (1.0 - accumA) * (waveCol * 1.08 * waveA);
                accumA += (1.0 - accumA) * (waveA * 0.45);
            }
        }
    }

    }
    if (VolumePass == 1.0) {
        fragColor = vec4(accumRgb, accumA);
        return;
    }
    if (hitVortex) {
    if (VolumePass == 2.0) {
        vec4 volume = texture(VolumeLayer, screenUv);
        accumRgb = volume.rgb;
        accumA = volume.a;
    }

    // ===== 2) Analytical Crisp Double Concentric Royal-Cobalt Containment Rim Around Singularity Eye =====
    float rRing1Out = R * 0.232 * pulse;
    float rRing1In  = R * 0.206 * pulse;
    float cRing1 = shellChord(b, d2, rRing1In, rRing1Out, tStart, tFar);
    if (cRing1 > 0.0) {
        float rhoC = d / max(rRing1Out, 1e-4);
        float rim1 = smoothstep(0.78, 0.93, rhoC) * smoothstep(1.01, 0.94, rhoC);
        float rhoInner = d / max(R * 0.194 * pulse, 1e-4);
        float rim2 = smoothstep(0.84, 0.95, rhoInner) * smoothstep(1.01, 0.95, rhoInner);
        float opt = 1.0 - exp(-cRing1 / max(R * 0.085, 0.01));
        float ringGlow = clamp((rim1 * 0.56 + rim2 * 0.34) * opt * insideScale, 0.0, 0.72);
        vec3 ringCol = mix(colCoreRing, colCoreRingHi, smoothstep(0.85, 0.97, rhoC) * 0.65);
        accumRgb += ringCol * (1.08 * ringGlow);
        accumA = clamp(accumA + ringGlow * 0.34, 0.0, 1.0);
    }

    // ===== 3) Soft Diffuse Outer Mist (replaces rigid spherical bubble rim so serrated vortex blades define the edge!) =====
    float tClosest = clamp(b, tStart, tFar);
    float dVis = length(ro + rd * tClosest) / R;
    if (dVis > 0.66 && dVis < 1.22) {
        float innerMist = smoothstep(0.66, 0.88, dVis);
        float outerFall = clamp(1.0 - (dVis - 0.84) / 0.38, 0.0, 1.0);
        float halo = innerMist * outerFall * outerFall * 0.16 * insideScale * chargeBoost;
        vec3 hCol = mix(colRailBlue, colSwirlViolet, smoothstep(0.72, 1.12, dVis) * 0.62);
        hCol = mix(hCol, colLaceViolet, smoothstep(0.82, 1.16, dVis) * 0.20);
        accumRgb += (1.0 - accumA * 0.72) * (hCol * halo);
        accumA = clamp(accumA + (1.0 - accumA) * halo * 0.38, 0.0, 1.0);
    }

    // ===== 4) Subtle 3D Terrain / Entity Intersection Contact Ring (SceneDepth) =====
    if (hasSceneDepth && tScene >= tStart && tScene <= tFar + 0.04) {
        vec3 pScene = ro + rd * tScene;
        float rScene = length(pScene) / R;
        float seamOut = smoothstep(0.075, 0.0, abs(rScene - 0.96));
        float seamMid = smoothstep(0.065, 0.0, abs(rScene - 0.56)) * 0.40;
        float seam = (seamOut * seamOut * 0.36 + seamMid * seamMid * 0.24) * insideScale * chargeBoost;
        if (seam > 0.002) {
            vec3 seamCol = mix(colSwirlCobalt, colCoreMagenta, seamMid * 0.85);
            accumRgb += seamCol * (1.05 * seam);
            accumA = clamp(accumA + (1.0 - accumA) * seam * 0.55, 0.0, 1.0);
        }
    }
    } // end if (hitVortex)

    // ===== 5) Black-Hole Gravitational Lensing & Frame-Dragging Space Distortion =====
    float lensBlend = 0.0;
    vec3 lensedBg = vec3(0.0);
    if (UseSceneColor > 0.5 && b > 0.05) {
        float u = d / max(R, 1e-4);
        float outerEnv = smoothstep(1.48, 0.56, u);
        // Only warp background genuinely behind the vortex center plane:
        // prevents underground / occluded halves of the vortex from distorting foreground ground blocks.
        float depthGate = hasSceneDepth
                ? smoothstep(b - R * 0.05, b + R * 0.65, tScene)
                : 1.0;
        float lensPower = outerEnv * outerEnv * depthGate * insideScale * mix(0.45, 1.0, clamp(ChargeProgress, 0.0, 1.0));

        if (lensPower > 0.003) {
            vec3 pClosest = ro + rd * b;
            float pLen = length(pClosest);
            vec3 radialOut = pLen > 1e-4 ? (pClosest / pLen) : vRight;
            // Kerr-like frame-dragging tangent aligned with vortex spin axis
            vec3 dragTan = cross(rd, radialOut);
            float dragLen = length(dragTan);
            dragTan = dragLen > 1e-4 ? (dragTan / dragLen) : vUp;
            float spinSense = dot(wAxis, rd) >= 0.0 ? 1.0 : -1.0;

            // Restrained gravitational deflection (~1/r^2 smoothed at core) + subtle frame-dragging swirl
            float ripple = 1.0 + 0.05 * sin(u * 12.0 - Time * 4.0 + Seed * TAU);
            float radialBend = clamp((0.0595 / (u * u + 0.22)) * lensPower * ripple, 0.0, 0.14);
            float swirlBend = clamp((0.0266 / (u + 0.32)) * lensPower * spinSense, -0.063, 0.063);

            float sampleDist = hasSceneDepth ? max(tScene, b + R * 0.5) : max(b + R * 2.5, 48.0);
            vec3 rdG = normalize(rd - radialOut * radialBend + dragTan * swirlBend);
            vec3 rdR = normalize(rd - radialOut * (radialBend * 0.972) + dragTan * (swirlBend * 0.979));
            vec3 rdB = normalize(rd - radialOut * (radialBend * 1.028) + dragTan * (swirlBend * 1.021));

            vec4 clipG = ViewProjMat * vec4(camWorld + rdG * sampleDist, 1.0);
            vec4 clipR = ViewProjMat * vec4(camWorld + rdR * sampleDist, 1.0);
            vec4 clipB = ViewProjMat * vec4(camWorld + rdB * sampleDist, 1.0);

            if (clipG.w > 1e-4 && clipR.w > 1e-4 && clipB.w > 1e-4) {
                vec2 uvG = clamp((clipG.xy / clipG.w) * 0.5 + 0.5, vec2(0.001), vec2(0.999));
                vec2 uvR = clamp((clipR.xy / clipR.w) * 0.5 + 0.5, vec2(0.001), vec2(0.999));
                vec2 uvB = clamp((clipB.xy / clipB.w) * 0.5 + 0.5, vec2(0.001), vec2(0.999));

                // Prevent bleeding foreground terrain/entities that sit in front of the vortex center
                if (UseSceneDepth > 0.5) {
                    float zG = texture(SceneDepth, uvG * DepthScale).r;
                    vec4 cpG = vec4(uvG * 2.0 - 1.0, zG * 2.0 - 1.0, 1.0);
                    vec4 vpG = InvProjMat * cpG;
                    float tBent = zG < 0.99999 ? length(vpG.xyz / max(abs(vpG.w), 1e-6)) : 1e9;
                    float sampleValid = smoothstep(b - R * 0.20, b + R * 0.25, tBent);
                    uvG = mix(screenUv, uvG, sampleValid);
                    uvR = mix(screenUv, uvR, sampleValid);
                    uvB = mix(screenUv, uvB, sampleValid);
                }

                vec3 warped;
                warped.r = texture(SceneColor, uvR).r;
                warped.g = texture(SceneColor, uvG).g;
                warped.b = texture(SceneColor, uvB).b;

                // Subtle gravitational darkening & cool photon-ring tint
                float photonRing = smoothstep(0.18, 0.36, u) * smoothstep(0.72, 0.38, u) * lensPower;
                float gravDim = 1.0 - smoothstep(0.55, 0.16, u) * 0.14 * lensPower;
                lensedBg = warped * gravDim + vec3(0.08, 0.15, 0.38) * (photonRing * 0.112);
                lensBlend = clamp(smoothstep(0.003, 0.22, lensPower), 0.0, 1.0);
            }
        }
    }

    // Exact premultiplied-alpha composite: output = accumRgb + (1 - accumA) * mix(dstBg, lensedBg, lensBlend)
    vec3 outRgb = accumRgb + (1.0 - accumA) * lensBlend * lensedBg;
    float outA = clamp(1.0 - (1.0 - accumA) * (1.0 - lensBlend), 0.0, 0.995);

    if (outA <= 0.002 && dot(outRgb, outRgb) <= 0.0001) discard;
    fragColor = vec4(outRgb, outA);
}
