#version 150

uniform sampler2D SceneDepth;
uniform sampler2D NoiseTex;
uniform float Time;
uniform float Mode;
uniform float UseSceneDepth;
uniform vec2 ViewportSize;
uniform vec2 DepthScale;
in vec2 field;
in vec4 material;
in vec3 viewPos;
out vec4 fragColor;

const float TAU = 6.28318530718;
const float PI  = 3.14159265359;

// ---------------------------------------------------------------------------
// Smooth procedural noise & seamless polar-periodic fBM
// ---------------------------------------------------------------------------
float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 34.53);
    return fract(p.x * p.y);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm3(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + vec2(11.3, 5.7);
        a *= 0.5;
    }
    return v;
}

float polarFbm(float angle, float freq, float axial, float seed) {
    vec2 circle = vec2(cos(angle), sin(angle)) * freq;
    float n1 = vnoise(circle + vec2(axial, seed * 7.3));
    float n2 = vnoise(circle * 2.07 + vec2(axial * 2.15 + 3.7, seed * 13.1 - axial * 0.4));
    float n3 = vnoise(circle * 4.13 + vec2(axial * 4.20 - 5.1, seed * 19.7 + axial * 0.9));
    return n1 * 0.54 + n2 * 0.30 + n3 * 0.16;
}

// Gentle near-camera softening so 1st-person view stays clean and comfortable
float camComfort(float nearDist, float farDist, float minFactor) {
    return mix(minFactor, 1.0, smoothstep(nearDist, farDist, length(viewPos)));
}

// Helper for Screen-blend passes (GL_ONE, GL_ONE_MINUS_SRC_COLOR): output premultiplied light
vec4 screenLight(vec3 col, float energy) {
    return vec4(col * clamp(energy, 0.0, 0.95), 1.0);
}

// ===========================================================================
// MODE 0: AURA — Organic Molten-Ember Perimeter Base (Alpha Blend)
//   field.x = angle [0..1], field.y = cross [-1..1]
//   material.r = seed, material.a = opacity
// ===========================================================================
vec4 auraRing(float t) {
    float angle = field.x * TAU;
    float v = field.y;
    float seed = material.r * 17.0;

    float flow1 = polarFbm(angle - t * 0.20, 3.0, t * 0.72, seed);
    float flow2 = polarFbm(angle + t * 0.30, 6.2, -t * 1.15 + flow1 * 1.6, seed + 4.3);
    float lick  = polarFbm(angle - t * 0.12, 9.5, t * 1.45, seed + 8.7);
    float meander = (flow1 - 0.5) * 0.42 + (flow2 - 0.5) * 0.22;
    float dv = v + meander;
    float av = abs(dv);

    // Organic, uneven fiery ember bed (never a rigid uniform wire)
    float widthMod = 0.62 + 0.52 * flow2;
    float body = 1.0 - smoothstep(0.10 * widthMod, 0.92 * widthMod, av);
    float core = 1.0 - smoothstep(0.015, 0.24 + 0.16 * flow1, av);
    float vein = 1.0 - smoothstep(0.012, 0.12, abs(dv + 0.18 * sin(angle * 9.0 - t * 2.8 + flow1 * 4.5)));
    float boundaryFade = 1.0 - smoothstep(0.70, 1.0, abs(v));

    float surge = 0.74 + 0.26 * sin(angle * 5.0 - t * 1.9 + flow1 * 3.8);
    float heat = clamp(body * (0.42 + 0.58 * flow2) + core * 0.62 + vein * 0.34 * lick, 0.0, 1.0);

    // Rich molten crimson -> vivid fire orange -> solar amber -> pale gold heart
    vec3 col = mix(vec3(0.66, 0.08, 0.01), vec3(0.98, 0.32, 0.03), smoothstep(0.06, 0.48, heat));
    col = mix(col, vec3(1.00, 0.68, 0.14), smoothstep(0.42, 0.80, heat));
    col = mix(col, vec3(1.00, 0.94, 0.64), smoothstep(0.74, 1.00, core * (0.72 + 0.38 * vein) * surge));

    float alpha = material.a * boundaryFade * (body * 0.58 + core * 0.42 + vein * 0.16) * surge;
    alpha = clamp(alpha, 0.0, 0.84) * camComfort(0.45, 1.5, 0.55);
    return vec4(col, alpha);
}

// ===========================================================================
// MODE 1: AURA — Volumetric Rising & Flared Flame Curtains (Alpha Blend)
//   field.x = angle [0..1], field.y = height/reach [0..1]
//   material.r = seed
//   material.g = layer (0.0 = inner warm veil, 0.5 = flared outer licks, 1.0 = tall dancing crown)
//   material.a = opacity
// ===========================================================================
vec4 auraCurtain(float t) {
    float angle = field.x * TAU;
    float h = clamp(field.y, 0.0, 1.0);
    float seed = material.r * 23.0 + material.g * 13.7;
    float layer = material.g;
    float isTall = step(0.75, layer);
    float isFlared = step(0.25, layer) * (1.0 - isTall);

    // Soft grazing fade only on vertical layers (flared layer is viewed from above too!)
    vec3 n = cross(dFdx(viewPos), dFdy(viewPos));
    float nLen = dot(n, n);
    float facing = nLen > 1.0e-12 ? abs(dot(n * inversesqrt(nLen), normalize(-viewPos))) : 1.0;
    float viewSoft = mix(mix(0.42, 0.72, isFlared), 1.0, smoothstep(0.04, 0.45, facing));

    float riseSpeed = mix(1.75, 2.55, isTall);
    float swirlDir = mix(0.28, -0.38, isTall);
    float swirlAngle = angle + h * swirlDir + sin(h * 4.0 - t * 1.8) * 0.05;

    float baseNoise = polarFbm(swirlAngle, mix(4.0, 5.8, isTall), h * 2.2 - t * riseSpeed, seed);
    float detailNoise = polarFbm(swirlAngle + (baseNoise - 0.5) * 0.52, mix(8.0, 12.0, isTall),
            h * 4.6 - t * (riseSpeed * 1.55), seed + 5.7);

    // Distinct dancing flame peaks around the perimeter
    float peakWave = polarFbm(angle - t * 0.14 * (1.0 - 2.0 * isTall), mix(5.5, 7.8, isTall),
            t * 0.48, seed + 11.4);
    float maxHeight = mix(0.28, 0.98, smoothstep(0.18, 0.80, peakWave));

    float flameField = baseNoise * 0.52 + detailNoise * 0.48;
    // Taper flame tips organically into curling wisps
    float heightMask = 1.0 - smoothstep(maxHeight * 0.18, maxHeight, h + (0.50 - flameField) * 0.50);
    float rootFade = smoothstep(0.0, 0.12, h);
    float topFade = 1.0 - smoothstep(0.74, 1.0, h);
    float carve = smoothstep(0.22 + h * 0.36, 0.68 + h * 0.16, flameField + (1.0 - h) * 0.28);

    float body = heightMask * rootFade * topFade * carve;
    if (body < 0.005) return vec4(0.0);

    // Rich fiery temperature gradient with saturated crimson-orange outline framing golden heart
    float coreMask = smoothstep(0.30, 0.80, body) * (1.0 - h * 0.72);
    float temp = clamp((1.0 - h * 0.80) * (0.44 + 0.66 * flameField) + coreMask * 0.26, 0.0, 1.0);
    vec3 col = mix(vec3(0.84, 0.12, 0.012), vec3(1.00, 0.36, 0.03), smoothstep(0.04, 0.42, temp));
    col = mix(col, vec3(1.00, 0.72, 0.16), smoothstep(0.38, 0.76, temp));
    col = mix(col, vec3(1.00, 0.96, 0.72), smoothstep(0.74, 0.98, temp) * (1.0 - h * 0.85));

    float layerStrength = isTall > 0.5 ? 0.78 : (isFlared > 0.5 ? 0.62 : 0.54);
    float alpha = material.a * body * viewSoft * layerStrength * camComfort(0.55, 1.7, 0.42);
    return vec4(col, clamp(alpha, 0.0, 0.84));
}

// ===========================================================================
// MODE 2: AURA — Screen-Blend Embers & Inner Thermal Waves (GL_ONE, 1-SRC_COLOR)
//   material.g < 0.5 -> Glowing rising ember spark (field in [-1..1]^2)
//   material.g >= 0.5 -> Expanding inner thermal wave & ground caustics (field.x=ang, field.y=r)
// ===========================================================================
vec4 auraGlowAccent(float t) {
    if (material.g > 0.5) {
        float angle = field.x * TAU;
        float r = clamp(field.y, 0.0, 1.0);
        float seed = material.r * 17.0;
        float warp = polarFbm(angle, 2.5, r * 3.2 - t * 0.8, seed) - 0.5;
        float w1 = fract(t * 0.26 + seed * 0.13);
        float w2 = fract(t * 0.26 + 0.5 + seed * 0.13);
        float d1 = abs((r + warp * 0.055) - w1);
        float d2 = abs((r + warp * 0.055) - w2);
        float ring1 = exp(-d1 * d1 * 110.0) * sin(w1 * PI);
        float ring2 = exp(-d2 * d2 * 110.0) * sin(w2 * PI);
        float caustic = polarFbm(angle + t * 0.16, 4.0, r * 4.8 - t * 0.9, seed + 3.1);
        float edgeGlow = smoothstep(0.62, 0.97, r) * (1.0 - smoothstep(0.96, 1.0, r));
        float energy = ((ring1 + ring2) * 0.34 * (0.60 + 0.60 * caustic) + edgeGlow * (0.14 + 0.22 * caustic))
                * smoothstep(0.18, 0.44, r);
        vec3 col = mix(vec3(0.95, 0.26, 0.04), vec3(1.0, 0.68, 0.20), clamp(energy * 1.5, 0.0, 1.0));
        return screenLight(col, material.a * energy * 0.42 * camComfort(0.6, 1.8, 0.45));
    }

    // Drifting glowing ember cinder with subtle teardrop updraft tail
    vec2 p = field;
    vec2 q = vec2(p.x * 1.24, p.y * (1.0 - 0.28 * p.y));
    float d = length(q);
    if (d > 1.0) return vec4(0.0);
    float core = exp(-d * d * 5.8);
    float halo = exp(-d * d * 2.1) * (1.0 - smoothstep(0.58, 1.0, d));
    vec3 col = mix(vec3(1.0, 0.34, 0.04), vec3(1.0, 0.84, 0.38), clamp(core + material.r * 0.50, 0.0, 1.0));
    col = mix(col, vec3(1.0, 0.98, 0.86), smoothstep(0.46, 0.90, core));
    float energy = material.a * clamp(core * 1.0 + halo * 0.56, 0.0, 0.96) * camComfort(0.4, 1.3, 0.42);
    return screenLight(col, energy);
}

// ===========================================================================
// MODE 3: SIPHON — Hardware-LUT Interior-Raymarched 3D Sunken Volumetric Whirlpool
//   kind < 0.30  -> Distance-adaptive (6/4-slice) interior parallax raymarching DOWNWARD
//                   using hardware-filtered tileable NoiseTex (replaces 1,200+ ALU hashes/px!)
//   kind < 0.80  -> Low water-surface calligraphic foam/silk crest sweeps
//   kind >= 0.80 -> Sleek target-to-whirlpool swirling mist wake
// ===========================================================================
const float NOISE_UV_SCALE = 0.125;

vec4 siphonRibbon(float t) {
    float seed = material.r;
    float kind = material.g;
    float intensity = material.b;

    // Rich Tri-Analogous Multi-Hue Palette:
    //   ~62% Deep Sapphire-Indigo / Prussian Ocean -> ~31% Cerulean-Teal / Jewel Jade / Viridian -> ~7% Razor Specular!
    vec3 abyssIndigo  = vec3(0.012, 0.028, 0.135); // Deep midnight sapphire-indigo drain core
    vec3 oceanShadow  = vec3(0.020, 0.108, 0.305); // Deep sapphire-Prussian funnel walls & trailing troughs
    vec3 ceruleanTeal = vec3(0.025, 0.305, 0.435); // Rich submerged cerulean-teal mid-layer
    vec3 causticBlue  = vec3(0.075, 0.565, 0.740); // Cool azure-cyan underwater arcane caustics
    vec3 jewelJade    = vec3(0.038, 0.485, 0.360); // Deep saturated emerald-jade water body
    vec3 viridianEdge = vec3(0.095, 0.595, 0.335); // Lush sea-viridian outer spiral wisps
    vec3 aquaLip      = vec3(0.095, 0.725, 0.680); // Saturated turquoise subsurface funnel-lip glow
    vec3 specGlint    = vec3(0.840, 1.000, 0.965); // Razor-sparse wet specular & micro-sparkle (strictly tiny area!)

    // -----------------------------------------------------------------------
    // 1. Interior-Raymarched 3D Sunken Volumetric Whirlpool (kind < 0.30)
    //    Single continuous periodic flow via NoiseTex + 6/4 adaptive slices!
    // -----------------------------------------------------------------------
    if (kind < 0.30) {
        // Compute screen-space derivatives before non-uniform early return (GLSL spec-safe)
        vec3 dp1 = dFdx(viewPos);
        vec3 dp2 = dFdy(viewPos);
        vec2 duv1 = dFdx(field);
        vec2 duv2 = dFdy(field);

        vec2 p0 = field;
        float r0 = length(p0);
        if (r0 > 1.0) return vec4(0.0);

        float camDist = length(viewPos);
        float det = duv1.x * duv2.y - duv1.y * duv2.x;

        vec2 parallaxDir = vec2(0.0);
        vec3 viewToCamLocal = vec3(0.0, 0.0, 1.0);
        float worldRadius = 3.5;
        if (abs(det) > 1.0e-8) {
            float invDet = 1.0 / det;
            vec3 T = (dp1 * duv2.y - dp2 * duv1.y) * invDet;
            vec3 B = (dp2 * duv1.x - dp1 * duv2.x) * invDet;
            float lenT = length(T);
            float lenB = length(B);
            worldRadius = clamp(0.5 * (lenT + lenB), 1.0, 12.0);
            T /= max(lenT, 1.0e-5);
            B /= max(lenB, 1.0e-5);
            vec3 N = normalize(cross(T, B));
            vec3 viewToCam = -viewPos / max(camDist, 1.0e-4);
            if (dot(N, viewToCam) < 0.0) N = -N;
            float ndv = max(dot(N, viewToCam), 0.30);
            parallaxDir = vec2(dot(-viewToCam, T), dot(-viewToCam, B)) / ndv;
            viewToCamLocal = normalize(vec3(dot(viewToCam, T), dot(viewToCam, B), ndv));
        }

        // Key-light half-vector for wet liquid specular glints along curving wave ridges!
        vec3 keyLight = normalize(vec3(0.45, -0.52, 0.72));
        vec3 halfVec = normalize(keyLight + viewToCamLocal);

        float maxDepthUV = clamp(2.20 / worldRadius, 0.26, 0.78);
        // Seamless continuous periodic advection (GL_REPEAT on NoiseTex => zero crossfade, zero jump!)
        float flowT = t * 0.24 + seed * 0.7;

        int slices = camDist > 16.0 ? 4 : 6;
        float invSlices = 1.0 / float(slices - 1);
        float densityBoost = camDist > 16.0 ? 2.05 : 1.55;
        // 显式 LOD 避免非一致分支（continue/break）内隐式梯度产生 2x2 像素接缝，同时远距离自动命中低级 mipmap 提速
        float noiseLod = clamp(log2(max(camDist * 0.22, 1.0)), 0.0, 2.5);

        vec3 accumCol = vec3(0.0);
        float accumA = 0.0;

        for (int i = 0; i < 6; i++) {
            if (i >= slices) break;
            float zFrac = float(i) * invSlices;
            float zCurve = zFrac * zFrac * 0.74 + zFrac * 0.26;

            vec2 pz = p0 + parallaxDir * (zCurve * maxDepthUV);
            float rz = length(pz);
            if (rz > 0.995) continue;

            float cavityProfile = exp(-rz * rz * 3.8);
            float sliceBounds = smoothstep(zCurve * 0.88 - 0.14, zCurve * 0.88 + 0.18, cavityProfile + (1.0 - zFrac) * 0.22);
            if (sliceBounds < 0.004) continue;

            float logR = log(max(rz, 0.032));
            float twistK = 2.75 + zFrac * 1.65;
            float depthTwist = zFrac * 2.40;
            float sliceSeed = seed + float(i) * 0.31;

            float ang = twistK * logR - depthTwist - flowT * 1.15;
            float ca = cos(ang), sa = sin(ang);
            vec2 sw = mat2(ca, -sa, sa, ca) * pz;
            vec2 dir = sw / max(rz, 0.035);

            float pull = logR * 0.90 + flowT * 1.60;
            vec2 wqUv = (dir * 1.45 + vec2(pull * 0.55 + sliceSeed * 7.3, -pull * 0.35 + sliceSeed * 3.1)) * NOISE_UV_SCALE;
            vec2 warp = textureLod(NoiseTex, wqUv, noiseLod).rg - 0.5;
            vec2 wDir = dir + warp * (0.44 + 0.14 * (1.0 - min(rz, 1.0)));

            vec2 bfUv = (wDir * 1.65 + vec2(pull * 0.42 + sliceSeed * 11.1, sliceSeed * 5.7)) * NOISE_UV_SCALE;
            vec4 bf = textureLod(NoiseTex, bfUv, noiseLod);
            float bodyN = bf.r;
            float foamN = bf.b;

            float fluid = bodyN * 0.62 + foamN * 0.38;
            float outerSoft = 1.0 - smoothstep(0.74, 0.995, rz + (bodyN - 0.5) * 0.12);

            float invZ = 1.0 - zFrac;
            float surfaceWeight = invZ * invZ * invZ;
            float lipDiff = (rz - 0.30) * 6.6667;
            float lipWeight = exp(-lipDiff * lipDiff) * (1.0 - zFrac * 0.55);
            float midVolWeight = sin(zFrac * PI);
            float abyssWeight = zFrac * sqrt(zFrac);

            // Clean open troughs on surface, deep sumptuous indigo-blue liquid walls inside funnel!
            float carveThreshold = mix(0.47, 0.26, zFrac * 0.62 + cavityProfile * 0.38);
            float liquidBody = smoothstep(carveThreshold, carveThreshold + 0.28, fluid);

            // Underwater submerged arcane caustic shimmer (deep inside mid slices, cool azure-cyan!)
            float causticBase = clamp(1.0 - abs(2.0 * foamN - 1.0), 0.0, 1.0);
            float causticSq = causticBase * causticBase;
            float subCaustic = causticSq * causticSq * causticSq * midVolWeight * smoothstep(0.30, 0.72, fluid);

            // Sparse, razor-thin surface ridge foam (drastically reduced bright-area footprint!)
            float foamDiff = (bodyN - 0.57) * 38.46;
            float thinFoam = exp(-foamDiff * foamDiff) * smoothstep(0.48, 0.86, foamN) * surfaceWeight;

            // Directional wet Blinn-Phong specular glint + pinpoint micro-sparkle on top slice ONLY!
            float wetSpec = 0.0;
            float microSparkle = 0.0;
            if (i == 0) {
                const float eps = 0.012;
                float hx = textureLod(NoiseTex, bfUv + vec2(eps, 0.0), noiseLod).r;
                float hy = textureLod(NoiseTex, bfUv + vec2(0.0, eps), noiseLod).r;
                vec2 localGrad = vec2(hx - bodyN, hy - bodyN) * (1.0 / eps);
                vec2 grad = mat2(ca, sa, -sa, ca) * localGrad;
                vec2 slope = (pz / max(rz, 0.04)) * (cavityProfile * 1.25);
                vec3 waterN = normalize(vec3(-grad.x * 0.075 - slope.x * 0.58, -grad.y * 0.075 - slope.y * 0.58, 1.0));
                float ndh = max(dot(waterN, halfVec), 0.0);
                float ndh2 = ndh * ndh;
                float ndh4 = ndh2 * ndh2;
                float ndh16 = ndh4 * ndh4 * ndh4 * ndh4;
                float specRaw = ndh16 * ndh16 * ndh16;
                wetSpec = specRaw * smoothstep(0.38, 0.74, fluid) * (0.85 + 0.90 * lipWeight);

                float spVal = textureLod(NoiseTex, wDir * 0.80 + vec2(pull * 0.24 + seed * 3.1, -flowT * 0.16), noiseLod).a;
                microSparkle = smoothstep(0.54, 0.72, spVal)
                        * smoothstep(0.46, 0.76, fluid) * (0.35 + 0.95 * lipWeight);
            }

            // Subtle viridian-jade outer AoE ripple (rich analogous emerald-teal)
            float rimDiff = (rz - 0.91 + (bodyN - 0.5) * 0.08) * 22.73;
            float rimRipple = exp(-rimDiff * rimDiff) * smoothstep(0.38, 0.74, fluid) * surfaceWeight;

            // Deep midnight-indigo abyssal vortex drain right under the player's boots
            float drainDark = exp(-rz * rz * 21.0) * (0.50 + 0.50 * abyssWeight);

            // Rich Tri-Analogous Hue Progression across Depth (zFrac), Radius (rz), AND Swirling Phase
            float radialHue = smoothstep(0.22, 0.86, rz);
            float streamHue = smoothstep(0.34, 0.72, bodyN * 0.65 + (1.0 - foamN) * 0.35);
            vec3 surfaceHue = mix(ceruleanTeal, mix(jewelJade, viridianEdge, clamp(radialHue * 0.85 + 0.15, 0.0, 1.0)),
                    clamp(0.32 + 0.68 * streamHue, 0.0, 1.0));
            vec3 midHue     = mix(oceanShadow, ceruleanTeal, clamp(liquidBody * 0.78 + radialHue * 0.25, 0.0, 1.0));

            vec3 sliceCol = mix(abyssIndigo, midHue, clamp(liquidBody * 0.88 + midVolWeight * 0.24, 0.0, 1.0));
            float upperMix = clamp(invZ * invZ * (0.45 + 0.55 * liquidBody), 0.0, 0.90);
            sliceCol = mix(sliceCol, surfaceHue, upperMix);
            sliceCol = mix(sliceCol, causticBlue, clamp(subCaustic * 0.82, 0.0, 0.85));
            sliceCol = mix(sliceCol, aquaLip, clamp(lipWeight * liquidBody * 0.42 + rimRipple * 0.36 + thinFoam * 0.52, 0.0, 0.84));
            float specMask = clamp(wetSpec * (1.05 + 0.40 * intensity) + thinFoam * smoothstep(0.58, 0.90, foamN) * 0.56
                    + microSparkle * 0.95, 0.0, 0.94);
            sliceCol = mix(sliceCol, specGlint, specMask);
            sliceCol = mix(sliceCol, abyssIndigo, clamp(drainDark * 0.95, 0.0, 0.95));

            float sliceAlpha = sliceBounds * outerSoft * (
                    liquidBody * (0.14 + 0.15 * midVolWeight + 0.10 * cavityProfile) * densityBoost
                    + drainDark * 0.48
                    + subCaustic * 0.28
                    + thinFoam * 0.36
                    + wetSpec * 0.68
                    + microSparkle * 0.60
                    + rimRipple * 0.34
            );
            sliceAlpha = clamp(sliceAlpha, 0.0, 0.76);

            accumCol += (1.0 - accumA) * sliceCol * sliceAlpha;
            accumA   += (1.0 - accumA) * sliceAlpha;
            if (accumA > 0.94) break;
        }

        float discEdge = 1.0 - smoothstep(0.88, 1.0, r0);
        float comfort = mix(0.48, 1.0, smoothstep(0.45, 1.50, camDist));
        float finalA = material.a * accumA * discEdge * comfort;
        vec3 finalCol = accumA > 0.001 ? (accumCol / accumA) : oceanShadow;
        return vec4(finalCol, clamp(finalA, 0.0, 0.94));
    }

    // -----------------------------------------------------------------------
    // 2. Delicate Analogous Water-Surface Foam & Specular Glints (0.30 <= kind < 0.80)
    //    Uses NoiseTex LUT (2 fetches instead of 24 ALU hashes!)
    // -----------------------------------------------------------------------
    if (kind < 0.80) {
        float u = field.x;
        float v = field.y;
        float rawEdge = 1.0 - smoothstep(0.24, 0.98, abs(v));
        float envV = rawEdge * rawEdge;
        float endFade = smoothstep(0.0, 0.16, u) * (1.0 - smoothstep(0.76, 1.0, u));
        if (envV * endFade < 0.004) return vec4(0.0);

        float flowU = u * 4.8 - t * 0.78;
        float n1 = texture(NoiseTex, vec2(flowU, v * 1.6 + seed * 11.7) * NOISE_UV_SCALE).r;
        float n2 = texture(NoiseTex, vec2(flowU * 1.25 + n1 * 0.55, v * 1.75 - seed * 7.3) * NOISE_UV_SCALE).b;

        float dv = v - 0.18 * (n1 - 0.5) - 0.08 * (n2 - 0.5);

        float breakup = smoothstep(0.42, 0.86, n1 * 0.52 + n2 * 0.48);
        float crestWave = smoothstep(0.32, 0.94, 0.5 + 0.5 * sin(u * 6.28318 * 1.4 - t * 0.95 + seed * TAU) * 0.60 + n1 * 0.40);
        float sweepD = (dv - 0.14) * 4.545;
        float tealSweep = exp(-sweepD * sweepD) * envV * breakup * (0.28 + 0.72 * crestWave);
        float specD = (dv - 0.16) * 15.38;
        float bc = breakup * crestWave;
        float razorSpec = exp(-specD * specD) * envV * bc * sqrt(bc);

        vec3 col = mix(ceruleanTeal, mix(jewelJade, aquaLip, u * 0.65), clamp(tealSweep * 0.90, 0.0, 1.0));
        col = mix(col, specGlint, clamp(razorSpec * 0.92, 0.0, 0.90));

        float alpha = material.a * envV * endFade * clamp(tealSweep * 0.34 + razorSpec * 0.48, 0.0, 0.56);
        return vec4(col, alpha * camComfort(0.45, 1.50, 0.34));
    }

    // -----------------------------------------------------------------------
    // 3. Target-to-Whirlpool Short Swirling Mist Wake (kind >= 0.80)
    //    Uses NoiseTex LUT (3 fetches instead of 36 ALU hashes!)
    // -----------------------------------------------------------------------
    float u = field.x;
    float v = field.y;
    float endFade = smoothstep(0.0, 0.11, u) * (1.0 - smoothstep(0.56, 1.0, u));
    float rawEnv = clamp(1.0 - smoothstep(0.08, 0.98, abs(v)), 0.0, 1.0);
    float envV = rawEnv * sqrt(rawEnv);
    if (envV * endFade < 0.004) return vec4(0.0);

    float flowU = u * 3.8 - t * 1.55;
    float n1 = texture(NoiseTex, vec2(flowU, v * 1.45 + seed * 11.3) * NOISE_UV_SCALE).r;
    float n2 = texture(NoiseTex, vec2(flowU * 1.10 + n1 * 0.62, v * 1.45 - seed * 7.1) * NOISE_UV_SCALE).b;
    float n3 = texture(NoiseTex, vec2(flowU * 1.80 - n2 * 0.45, v * 2.20 + seed * 5.3) * NOISE_UV_SCALE).b;

    float meander = (n1 - 0.5) * (0.24 + 0.16 * u) + (n2 - 0.5) * 0.10;
    float dv = v - meander;

    float mistBody = (1.0 - smoothstep(0.02, 0.94, abs(dv))) * smoothstep(0.16, 0.74, n1 * 0.54 + n2 * 0.46);
    float wispBase = clamp(1.0 - abs(2.0 * n2 - 1.0), 0.0, 1.0);
    float wispStream = wispBase * wispBase * sqrt(wispBase) * smoothstep(0.24, 0.78, n1);
    float fineVapor = smoothstep(0.34, 0.84, n3) * mistBody;

    vec3 baseMist = mix(oceanShadow, ceruleanTeal, clamp(mistBody * 0.85 + 0.22, 0.0, 1.0));
    vec3 jadeMist = mix(jewelJade, viridianEdge, clamp(0.28 + 0.52 * n1 - 0.20 * u, 0.0, 1.0));
    vec3 col = mix(baseMist, jadeMist, clamp(mistBody * 0.84 + fineVapor * 0.35, 0.0, 1.0));
    col = mix(col, aquaLip, clamp(wispStream * 0.72 + fineVapor * 0.38, 0.0, 0.86));
    col = mix(col, specGlint, clamp(wispStream * wispStream * smoothstep(0.42, 0.86, n3) * 0.72, 0.0, 0.78));

    float alpha = material.a * envV * endFade * clamp(mistBody * 0.76 + wispStream * 0.46 + fineVapor * 0.24, 0.0, 0.84);
    return vec4(col, alpha * camComfort(0.45, 1.50, 0.42));
}

// ===========================================================================
// MODE 4: SIPHON — Chest Contact Sparks (g < 0.4) & Analogous Suction Droplets (g >= 0.4)
// ===========================================================================
vec4 siphonAccent(float t) {
    vec2 p = field;
    float kind = material.g;

    // Velocity-stretched ground-skimming suction droplets with subtle analogous hue variation (cyan / turquoise / viridian)!
    if (kind >= 0.4) {
        vec2 q = vec2(p.x * (p.x < 0.0 ? 0.92 : 1.60), p.y * 1.18);
        float d = length(q);
        if (d > 1.0) return vec4(0.0);
        float core = exp(-d * d * 8.2);
        float tail = exp(-p.y * p.y * 6.8) * smoothstep(-1.0, 0.25, p.x) * (1.0 - smoothstep(0.15, 0.92, p.x));
        float huePick = material.r;
        vec3 baseTint = mix(vec3(0.08, 0.58, 0.76), vec3(0.12, 0.74, 0.52), huePick);
        vec3 col = mix(baseTint, vec3(0.76, 0.98, 0.95), clamp(core * 0.82, 0.0, 0.85));
        float energy = material.a * clamp(core * 0.82 + tail * 0.38, 0.0, 0.86);
        return screenLight(col, energy * camComfort(0.45, 1.40, 0.35));
    }

    // Crisp tiny white-aqua chest contact pinprick spark (kind < 0.4)
    float d = length(p);
    if (d > 1.0) return vec4(0.0);

    float core = exp(-d * d * 22.0);
    float halo = exp(-d * d * 4.8) * (1.0 - smoothstep(0.56, 1.0, d));
    float star = exp(-abs(p.x) * 16.0 - abs(p.y) * 4.5) + exp(-abs(p.y) * 16.0 - abs(p.x) * 4.5);
    float pulse = 0.90 + 0.10 * sin(t * 5.0 + material.r * TAU);

    vec3 col = mix(vec3(0.09, 0.72, 0.70), vec3(0.88, 1.00, 0.97), clamp(core * 1.10 + star * 0.32, 0.0, 1.0));
    float energy = material.a * pulse * clamp(core * 0.96 + halo * 0.36 + star * 0.18, 0.0, 0.94);
    return screenLight(col, energy * camComfort(0.40, 1.25, 0.40));
}

// ===========================================================================
// MODE 5: AMPLIFIER — Precision AA Holographic Crimson-Ruby Circuitry (Alpha Blend)
//   field.x = distance along trace (world blocks), field.y = cross [-1..1]
//   material.r = charge [0..1], material.g = trace kind (0=secondary, 0.5=perimeter rail, 1.0=active signal)
//   material.b = phase [0..1], material.a = opacity
// ===========================================================================
vec4 ampCircuit(float t) {
    float dist = field.x;
    float v = field.y;
    float av = abs(v);
    float charge = material.r;
    float kind = material.g;
    float phase = material.b;

    float isSignal = step(0.75, kind);
    float isRim    = step(0.25, kind) * (1.0 - isSignal);
    float isSub    = 1.0 - isSignal - isRim;

    float aa = max(fwidth(v), 0.014);

    float coreHalf = mix(0.14, mix(0.23, 0.21, isSignal), 1.0 - isSub);
    float core = 1.0 - smoothstep(max(0.0, coreHalf - aa * 1.1), coreHalf + aa * 1.4, av);
    float innerHalo = exp(-av * av * 6.8) * (1.0 - smoothstep(0.62, 1.0, av));
    float outerSkirt = (1.0 - smoothstep(0.20, 1.0, av)) * 0.22;

    // Travelling smooth Gaussian data pulses (strictly constant speed so charge changes NEVER jump phase!)
    float speed = isSignal > 0.5 ? 3.25 : 1.50;
    float period = isSignal > 0.5 ? 2.05 : 3.90;
    float wavePos = fract((dist - t * speed) / period + phase);
    float head = exp(-pow((wavePos - 0.14) / 0.046, 2.0));
    float tail = smoothstep(0.46, 0.14, wavePos) * step(0.14, wavePos);
    float pulse = clamp(head + tail * 0.55, 0.0, 1.0);
    float microDash = isRim > 0.5 ? (0.86 + 0.14 * smoothstep(-0.18, 0.18, sin(dist * 7.2))) : 1.0;

    // Signature Crimson-Ruby Energy Palette (clearly distinct from Aura's amber-gold!)
    vec3 deepRuby   = mix(vec3(0.56, 0.05, 0.12), vec3(0.76, 0.08, 0.16), charge);
    vec3 scarletMid = mix(vec3(0.92, 0.14, 0.22), vec3(1.00, 0.20, 0.24), charge);
    vec3 roseCore   = mix(vec3(1.00, 0.38, 0.36), vec3(1.00, 0.54, 0.44), charge);
    vec3 pulseGold  = mix(vec3(1.00, 0.72, 0.56), vec3(1.00, 0.90, 0.72), charge);

    vec3 col = mix(deepRuby, scarletMid, clamp(innerHalo * 0.75 + core * 0.55, 0.0, 1.0));
    col = mix(col, roseCore, core * (0.52 + 0.26 * charge));
    col = mix(col, pulseGold, pulse * (core * 0.90 + innerHalo * 0.45) * (isSignal * 0.95 + isRim * 0.65));

    float baseAlpha = core * mix(0.56, 0.86, 1.0 - isSub)
            + innerHalo * (0.32 + 0.18 * charge + 0.30 * pulse * isSignal)
            + outerSkirt * (0.42 + 0.30 * charge);
    float alpha = material.a * microDash * clamp(baseAlpha, 0.0, 0.90) * camComfort(0.45, 1.5, 0.46);
    return vec4(col, alpha);
}

// ===========================================================================
// MODE 6: AMPLIFIER — Precision Core Socket, Target Lock-On Brackets & Terminal Pads (Alpha Blend)
//   field = local quad [-1..1]^2
//   material.r = charge [0..1]
//   material.g = shape kind:
//       0.00 = terminal node pad (octagonal crimson-gold pad)
//       0.35 = player center core socket (concentric precision octagonal ring)
//       0.70 = enemy tactical lock-on bracket ring
//       0.92 = player foot dynamic enemy-amplification percentage gauge ring (0%..100% circumference)
//   material.b = seed/phase, material.a = opacity
// ===========================================================================
vec4 ampNodes(float t) {
    vec2 p = field;
    float r = length(p);
    if (r > 1.0) return vec4(0.0);

    float charge = material.r;
    float kind = material.g;
    float seed = material.b * TAU;
    float ang = atan(p.y, p.x);
    float aa = max(fwidth(r), 0.012);

    vec3 crimson  = mix(vec3(0.88, 0.12, 0.20), vec3(1.00, 0.19, 0.24), charge);
    vec3 roseEdge = mix(vec3(1.00, 0.42, 0.38), vec3(1.00, 0.58, 0.46), charge);
    vec3 goldGlint = mix(vec3(1.00, 0.74, 0.56), vec3(1.00, 0.92, 0.74), charge);

    // 0.00: Glowing circuit terminal pad
    if (kind < 0.20) {
        float oct = max(abs(p.x), abs(p.y));
        float diag = (abs(p.x) + abs(p.y)) * 0.70710678;
        float d = max(oct, diag);
        float ring = 1.0 - smoothstep(0.08, 0.22 + aa, abs(d - 0.56));
        float dotCore = 1.0 - smoothstep(0.16, 0.32 + aa, d);
        float glow = exp(-r * r * 4.2) * (1.0 - smoothstep(0.62, 1.0, r));
        vec3 col = mix(crimson, goldGlint, clamp(dotCore * 0.85 + ring * 0.35, 0.0, 1.0));
        float alpha = material.a * clamp(ring * 0.74 + dotCore * 0.88 + glow * 0.34, 0.0, 0.88);
        return vec4(col, alpha * camComfort(0.4, 1.3, 0.4));
    }

    // 0.35: Player center core socket (crisp crimson-ruby octagonal collar, clean interior!)
    if (kind < 0.55) {
        float rot = ang + t * 0.18;
        float octMod = 1.0 / cos(mod(rot + PI / 8.0, PI / 4.0) - PI / 8.0);
        float dr = r * mix(1.0, octMod, 0.45);
        float mainRing = 1.0 - smoothstep(0.022, 0.056 + aa * 1.4, abs(dr - 0.78));
        float innerRing = 1.0 - smoothstep(0.016, 0.042 + aa * 1.3, abs(dr - 0.60));
        float sector = abs(sin(rot * 4.0));
        float ticks = smoothstep(0.92, 0.99, sector) * (1.0 - smoothstep(0.02, 0.15, abs(dr - 0.86)));
        float breathe = 0.84 + 0.16 * sin(t * 2.2 + seed);

        vec3 col = mix(crimson, roseEdge, clamp(mainRing * 0.7, 0.0, 1.0));
        col = mix(col, goldGlint, clamp(ticks * (0.65 + 0.35 * charge), 0.0, 1.0));
        float alpha = material.a * breathe * clamp(mainRing * 0.76 + innerRing * 0.42 + ticks * 0.72, 0.0, 0.84);
        return vec4(col, alpha * camComfort(0.6, 1.8, 0.28));
    }

    // 0.70: Enemy tactical lock-on ring + 4 crisp rotating brackets
    if (kind < 0.85) {
        float rot = ang - t * 0.46 + seed;
        float ringDist = abs(r - 0.72);
        float thinRing = 1.0 - smoothstep(0.016, 0.044 + aa * 1.5, ringDist);
        float bracketArc = smoothstep(0.44, 0.58, abs(cos(rot * 2.0)));
        float bracket = bracketArc * (1.0 - smoothstep(0.030, 0.068 + aa * 1.5, abs(r - 0.78)));
        float pointer = smoothstep(0.96, 0.995, abs(cos(rot * 2.0))) * (1.0 - smoothstep(0.02, 0.15, abs(r - 0.63)));

        vec3 col = mix(crimson, roseEdge, clamp(bracket * 0.75, 0.0, 1.0));
        col = mix(col, goldGlint, clamp(pointer * 0.90 + bracket * 0.25 * charge, 0.0, 1.0));
        float alpha = material.a * clamp(thinRing * 0.48 + bracket * 0.84 + pointer * 0.80, 0.0, 0.88);
        return vec4(col, alpha * camComfort(0.45, 1.4, 0.45));
    }

    // 0.92: Player foot dynamic enemy-amplification percentage gauge ring (0%..100% circumference!)
    //   Compact, bold-thickness tactical ring with recessed 360-deg reference track,
    //   25%/10% calibration ticks, micro-segmented glowing fill bar, and crisp leading-edge cursor.
    float frac = fract(atan(p.x, -p.y) / TAU); // 0.0 at -Z, sweeps clockwise 0% -> 100%
    float aaR = max(aa, 0.008);
    float aaAng = max(aaR / max(r, 0.25) / TAU, 0.0022);

    // Recessed full-360 reference track & double containment hairlines
    float trackBand = smoothstep(0.70 - aaR, 0.70 + aaR, r) * (1.0 - smoothstep(0.89 - aaR, 0.89 + aaR, r));
    float railIn  = 1.0 - smoothstep(0.006, 0.018 + aaR, abs(r - 0.685));
    float railOut = 1.0 - smoothstep(0.006, 0.018 + aaR, abs(r - 0.905));

    // Crisp percentage calibration ticks: 4 major quadrant marks (0%/25%/50%/75%) + 12 minor ticks
    float majorAngleDist = abs(fract(frac * 4.0 + 0.5) - 0.5) / 4.0;
    float minorAngleDist = abs(fract(frac * 12.0 + 0.5) - 0.5) / 12.0;
    float majorTick = (1.0 - smoothstep(0.004, 0.009 + aaAng, majorAngleDist))
            * smoothstep(0.90 - aaR, 0.91 + aaR, r) * (1.0 - smoothstep(0.97 - aaR, 0.985 + aaR, r));
    float minorTick = (1.0 - smoothstep(0.0025, 0.006 + aaAng, minorAngleDist))
            * smoothstep(0.905 - aaR, 0.915 + aaR, r) * (1.0 - smoothstep(0.945 - aaR, 0.96 + aaR, r));
    // Extra crisp 0% origin anchor marker at 12 o'clock (-Z)
    float originDist = min(frac, 1.0 - frac);
    float originMark = (1.0 - smoothstep(0.005, 0.012 + aaAng, originDist))
            * smoothstep(0.64 - aaR, 0.65 + aaR, r) * (1.0 - smoothstep(0.98 - aaR, 0.995 + aaR, r));

    // Dynamic circumference arc mask (strictly 0% -> 100% by hostile amplification charge)
    float arcMask = 0.0;
    if (charge > 0.002) {
        float afterZero  = smoothstep(0.0, aaAng * 1.6, frac);
        float beforeZero = 1.0 - smoothstep(1.0 - aaAng * 1.6, 1.0, frac);
        float endCut     = 1.0 - smoothstep(charge - aaAng * 1.2, charge + aaAng * 1.2, frac);
        float openArc    = afterZero * beforeZero * endCut;
        arcMask = mix(openArc, 1.0, smoothstep(0.988, 0.999, charge));
    }

    // Thick glowing active gauge band (r in [0.72..0.87]) with sleek holographic micro-segments
    float barRadial = smoothstep(0.72 - aaR, 0.72 + aaR, r) * (1.0 - smoothstep(0.87 - aaR, 0.87 + aaR, r));
    float barCore   = exp(-pow((r - 0.795) / 0.052, 2.0)) * barRadial;
    float barHalo   = exp(-pow((r - 0.795) / 0.115, 2.0)) * smoothstep(0.58, 0.72, r) * (1.0 - smoothstep(0.87, 0.99, r));
    float segGap    = 0.84 + 0.16 * smoothstep(0.06, 0.22, abs(fract(frac * 24.0 + 0.5) - 0.5));
    float flowWave  = 0.88 + 0.12 * sin((frac * 4.0 - t * 0.42) * TAU);
    float activeBar = barRadial * arcMask * segGap;
    float activeHalo = barHalo * arcMask;

    // Luminous leading-edge progress cursor right at frac == charge (when 1.5% < charge < 99.2%)
    float tipDist = abs(frac - charge);
    tipDist = min(tipDist, 1.0 - tipDist);
    float tipActive = smoothstep(0.008, 0.025, charge) * (1.0 - smoothstep(0.985, 0.998, charge));
    float tipCursor = tipActive * (1.0 - smoothstep(0.004, 0.014 + aaAng * 1.4, tipDist))
            * smoothstep(0.675 - aaR, 0.685 + aaR, r) * (1.0 - smoothstep(0.91 - aaR, 0.92 + aaR, r));
    float tipBloom = tipActive * exp(-pow(tipDist / 0.026, 2.0)) * exp(-pow((r - 0.795) / 0.095, 2.0));

    // Full-charge (100%) refined ruby-gold resonance
    float fullBoost = smoothstep(0.96, 1.0, charge) * (0.78 + 0.22 * sin(t * 3.0));

    vec3 trackCol = vec3(0.42, 0.04, 0.09);
    vec3 fillCol  = mix(crimson, roseEdge, clamp(barCore * 0.72 + (flowWave - 0.88) * 2.5, 0.0, 1.0));
    fillCol = mix(fillCol, goldGlint, clamp(fullBoost * (0.42 + 0.35 * barCore), 0.0, 0.78));

    vec3 col = mix(trackCol, crimson, clamp(railIn * 0.55 + railOut * 0.65 + minorTick * 0.70, 0.0, 1.0));
    col = mix(col, roseEdge, clamp(majorTick * 0.85 + originMark * 0.75 + activeHalo * 0.50, 0.0, 1.0));
    col = mix(col, fillCol, clamp(activeBar * 0.96, 0.0, 1.0));
    col = mix(col, goldGlint, clamp(tipCursor * 0.96 + tipBloom * 0.65 + originMark * 0.40 * (0.4 + 0.6 * charge), 0.0, 1.0));

    float alpha = material.a * clamp(
            trackBand * 0.22
            + (railIn + railOut) * 0.38
            + minorTick * 0.42
            + majorTick * 0.74
            + originMark * 0.80
            + activeHalo * 0.34
            + activeBar * (0.84 + 0.10 * fullBoost) * flowWave
            + tipCursor * 0.95
            + tipBloom * 0.42,
            0.0, 0.94);
    return vec4(col, alpha * camComfort(0.55, 1.65, 0.34));
}

// ===========================================================================
// MODE 7: AMPLIFIER — Screen-Blend Crimson Ground Light & Vertical Holo Collar (GL_ONE, 1-SRC_COLOR)
//   material.g < 0.40 -> Radial ground glow (perimeter halo / socket light / target light)
//   material.g >= 0.40 -> Subtle vertical holographic rise collar around player core & locked threats
// ===========================================================================
vec4 ampGlow(float t) {
    float charge = material.r;
    float kind = material.g;
    float seed = material.b * TAU;

    vec3 crimsonLight = mix(vec3(0.85, 0.10, 0.18), vec3(1.00, 0.22, 0.22), charge);
    vec3 warmEdge     = mix(vec3(1.00, 0.42, 0.34), vec3(1.00, 0.76, 0.54), charge);

    if (kind < 0.40) {
        vec2 p = field;
        float r = length(p);
        if (r > 1.0) return vec4(0.0);
        float ang = atan(p.y, p.x);

        // Perimeter ambient light (kind ~ 0.0) vs compact node light (kind ~ 0.25)
        if (kind < 0.15) {
            float rimBand = exp(-pow((r - 0.93) / 0.10, 2.0));
            float scanPos = fract(t * 0.20 + seed * 0.1);
            float scanWave = exp(-pow((r - scanPos) / 0.07, 2.0)) * sin(scanPos * PI);
            float shimmer = 0.78 + 0.22 * polarFbm(ang + t * 0.14, 3.2, r * 3.0, seed);
            float mask = (rimBand * 0.38 + scanWave * 0.16) * shimmer
                    * smoothstep(0.22, 0.48, r) * (1.0 - smoothstep(0.95, 1.0, r));
            vec3 col = mix(crimsonLight, warmEdge, clamp(charge * 0.35 + rimBand * 0.25, 0.0, 1.0));
            return screenLight(col, material.a * mask * (0.28 + 0.18 * charge) * camComfort(0.6, 1.8, 0.45));
        }

        // Compact node glow under player core socket or locked enemy
        float ringHalo = exp(-pow((r - 0.74) / 0.24, 2.0)) * (1.0 - smoothstep(0.82, 1.0, r));
        vec3 col = mix(crimsonLight, warmEdge, charge * 0.35);
        return screenLight(col, material.a * ringHalo * (0.26 + 0.14 * charge) * camComfort(0.5, 1.6, 0.30));
    }

    // Delicate low vertical holographic collar rising off player socket / locked targets
    float angle = field.x * TAU;
    float h = clamp(field.y, 0.0, 1.0);
    float ticks = smoothstep(0.74, 0.96, abs(sin(angle * 4.0 + t * 0.35 + seed)));
    float scanLine = 0.72 + 0.28 * sin(h * 18.0 - t * 3.4);
    float vEnv = smoothstep(0.0, 0.15, h) * (1.0 - smoothstep(0.20, 1.0, h));
    vec3 col = mix(crimsonLight, warmEdge, ticks * 0.55 + (1.0 - h) * 0.25);
    float energy = material.a * vEnv * (0.18 + 0.38 * ticks) * scanLine * (0.45 + 0.35 * charge);
    return screenLight(col, energy * camComfort(0.65, 1.8, 0.20));
}

void main() {
    if (UseSceneDepth > 0.5) {
        vec2 vpSize = max(ViewportSize, vec2(1.0));
        vec2 depthUv = clamp((gl_FragCoord.xy / vpSize) * DepthScale, vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv).r;
        if (gl_FragCoord.z > sceneZ + 0.000015) discard;
    }

    float t = Time * 0.05;
    vec4 ink;
    if (Mode < 0.5)      ink = auraRing(t);
    else if (Mode < 1.5) ink = auraCurtain(t);
    else if (Mode < 2.5) ink = auraGlowAccent(t);
    else if (Mode < 3.5) ink = siphonRibbon(t);
    else if (Mode < 4.5) ink = siphonAccent(t);
    else if (Mode < 5.5) ink = ampCircuit(t);
    else if (Mode < 6.5) ink = ampNodes(t);
    else if (Mode < 7.5) ink = ampGlow(t);
    else                 ink = material;

    if (ink.a < 0.003 || (ink.r + ink.g + ink.b < 0.003 && ink.a > 0.99)) discard;
    fragColor = ink;
}
