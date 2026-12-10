#version 150

// ============================================================================
//  Gytrinket - Island dimension sky  (v20 - refined v19 deep cosmic star-sea)
//
//  Built directly on the proven v19 blue/cyan/violet star-sea aesthetic:
//    - Preserves v19's iconic dual-band nebula composition, jewel-toned
//      sapphire/teal/violet palette, Milky Way river, dark dust rifts,
//      western aurora, and world-space mirror sea.
//    - Fixes the v19 w1.z = fract(...) discontinuity seam that caused sharp
//      cutout artifacts across the nebula.
//    - Calms overly busy micro-scribbles (fine/lace/df), deepens the cosmic
//      voids & foreground dust absorption to widen near/far 3D depth, and
//      slows star twinkling for comfortable long-duration viewing.
//    - Adds 16 unclipped full-sphere 1st-magnitude hero stars, a slow ~3.5 min
//      cosmic breathing tide, rare graceful high-altitude shooting stars,
//      and horizon-aligned organic ripples on the obsidian mirror sea.
// ============================================================================

in vec2 vScreen;

uniform float SkyTime;      // game ticks, continuous
uniform float PixelAngle;   // radians per vertical pixel
uniform vec3 SkyFogColor;   // terrain fog colour (display space)
uniform float SkyTanHalfFov;
uniform float SkyAspect;
uniform float SkyHorizonElev;
uniform vec3 SkyCameraRight;
uniform vec3 SkyCameraUp;
uniform vec3 SkyCameraForward;
uniform sampler2D SkyDepth; // Iris scene depth (late pass only)
uniform float SkyDepthEnabled;
uniform sampler2D NoiseLattice;
uniform int NoiseLatticeMode; // -1: build, 0: procedural, 1: sample

out vec4 fragColor;

const float PI = 3.141592653589793;
const float TAU = 6.283185307179586;

// ----------------------------------------------------------------------------
//  Hashing / noise (preserve exact lattice layout for IslandSkyNoise)
// ----------------------------------------------------------------------------
float hashLattice(vec3 p3) {
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

float hash13(vec3 p3) {
    return hashLattice(fract(p3 * 0.1031));
}

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

vec3 hash33(vec3 p3) {
    p3 = fract(p3 * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yxx) * p3.zyx);
}

float square(float x) {
    return x * x;
}

// Match IslandSkyNoise: eight Z slices per row, with four XY corners in RGBA.
const int GRID_SIZE = 128;
const int SLICES_PER_ROW = 8;

ivec2 latticeTexel(ivec3 i) {
    return i.xy + ivec2(i.z % SLICES_PER_ROW, i.z / SLICES_PER_ROW) * GRID_SIZE;
}

float vnoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = p - i;
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);

    ivec3 index = ivec3(i) + GRID_SIZE / 4;
    if (NoiseLatticeMode > 0 && all(greaterThanEqual(index, ivec3(0)))
            && all(lessThan(index, ivec3(GRID_SIZE, GRID_SIZE, GRID_SIZE - 1)))) {
        vec4 lo = texelFetch(NoiseLattice, latticeTexel(index), 0);
        vec4 hi = texelFetch(NoiseLattice, latticeTexel(index + ivec3(0, 0, 1)), 0);
        vec4 nx = mix(vec4(lo.xz, hi.xz), vec4(lo.yw, hi.yw), f.x);
        vec2 nxy = mix(nx.xz, nx.yw, f.y);
        return mix(nxy.x, nxy.y, f.z);
    }

    vec3 lo = fract(i * 0.1031);
    vec3 hi = fract((i + 1.0) * 0.1031);

    float n000 = hashLattice(lo);
    float n100 = hashLattice(vec3(hi.x, lo.yz));
    float n010 = hashLattice(vec3(lo.x, hi.y, lo.z));
    float n110 = hashLattice(vec3(hi.xy, lo.z));
    float n001 = hashLattice(vec3(lo.xy, hi.z));
    float n101 = hashLattice(vec3(hi.x, lo.y, hi.z));
    float n011 = hashLattice(vec3(lo.x, hi.yz));
    float n111 = hashLattice(hi);

    float nx00 = mix(n000, n100, f.x);
    float nx10 = mix(n010, n110, f.x);
    float nx01 = mix(n001, n101, f.x);
    float nx11 = mix(n011, n111, f.x);
    float nxy0 = mix(nx00, nx10, f.y);
    float nxy1 = mix(nx01, nx11, f.y);
    return mix(nxy0, nxy1, f.z);
}

float fbm(vec3 p) {
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += amp * vnoise(p);
        p = p.zxy * 2.03 + vec3(3.17, 1.71, 7.33);
        amp *= 0.5;
    }
    return sum * 1.07;
}

// A masked field can stop once the remaining octaves cannot reach the mask.
float fbmMask(vec3 p, float lo, float hi) {
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += amp * vnoise(p);
        amp *= 0.5;
        if ((sum + 2.0 * amp - 0.0625) * 1.07 + 0.00001 < lo) {
            return 0.0;
        }
        p = p.zxy * 2.03 + vec3(3.17, 1.71, 7.33);
    }
    return smoothstep(lo, hi, sum * 1.07);
}

float fbm2(vec3 p) {
    float sum = 0.0;
    float amp = 0.62;
    for (int i = 0; i < 2; i++) {
        sum += amp * vnoise(p);
        p = p.zxy * 2.11 + vec3(2.73, 1.19, 6.41);
        amp *= 0.5;
    }
    return sum * 1.26;
}

float fbm3(vec3 p) {
    float sum = 0.0;
    float amp = 0.55;
    for (int i = 0; i < 3; i++) {
        sum += amp * vnoise(p);
        p = p.zxy * 2.07 + vec3(1.37, 4.79, 2.11);
        amp *= 0.5;
    }
    return sum * 1.12;
}

float ridged(vec3 p) {
    float sum = 0.0;
    float amp = 0.58;
    for (int i = 0; i < 3; i++) {
        float n = 1.0 - abs(vnoise(p) * 2.0 - 1.0);
        n *= n;
        sum += n * amp;
        p = p.zyx * 2.11 + vec3(5.31, 0.73, 3.97);
        amp *= 0.5;
    }
    return sum * 1.10;
}

// Smooth nocturnal tone mapping: preserves deeper velvet blacks & soft highlights.
vec3 tone(vec3 x) {
    // Gentle S-curve toe deepens dark cosmic pockets without crushing stars
    vec3 mapped = 1.0 - exp(-x * 0.90);
    return pow(mapped, vec3(1.06));
}

// ----------------------------------------------------------------------------
//  Star layers (v19 style, calmer twinkle & cleaner pinpoint contrast)
// ----------------------------------------------------------------------------
vec3 starLayer(vec3 d, float scale, float density, float size, float seed,
               float brightness, float twinkleSpeed, float visibility) {
    // Slightly cleaner overall density than v19 so nebulae breathe
    density *= 0.50;
    vec3 p = d * scale;
    vec3 cell = floor(p);
    vec3 rnd = hash33(cell + seed);
    if (rnd.z > density * visibility) {
        return vec3(0.0);
    }

    vec3 starDir = normalize(cell + 0.5 + (hash33(cell + seed + 31.73) - 0.5) * 0.55);
    float dist = length(d - starDir) * scale;

    float px = max(PixelAngle * scale, 0.0001);
    float radius = min(max(size, px * 0.86), 0.38);
    if (dist >= radius) {
        return vec3(0.0);
    }
    float star = 1.0 - smoothstep(radius * 0.10, radius, dist);
    star = star * star * (0.35 + 0.65 * star);

    float power = pow(rnd.x, 3.4) * 0.88 + 0.12;
    // Calmer, slower twinkling (~2.4x slower & gentler) for long-viewing comfort
    float twinkle = 0.87 + 0.13 * sin(SkyTime * (twinkleSpeed * 0.42) + rnd.x * 61.0);

    float temp = hash13(cell + seed + 7.17);
    vec3 tint = mix(vec3(0.52, 0.72, 1.0), vec3(0.86, 0.93, 1.0),
                    smoothstep(0.15, 0.85, temp));
    tint = mix(tint, vec3(0.62, 0.80, 1.0), smoothstep(0.93, 1.0, temp) * 0.5);
    float temp2 = hash13(cell + seed + 19.31);
    tint = mix(tint, vec3(0.45, 0.92, 0.84), smoothstep(0.82, 0.96, temp2) * 0.28);
    tint = mix(tint, vec3(1.00, 0.80, 0.48), smoothstep(0.90, 1.00, temp2) * 0.42);

    return tint * (star * power * brightness * twinkle);
}

// ----------------------------------------------------------------------------
//  Unclipped full-sphere 1st-magnitude hero stars (jewel depth!)
// ----------------------------------------------------------------------------
vec3 heroStars(vec3 d, float dustAtten) {
    vec3 acc = vec3(0.0);
    float px = max(PixelAngle, 0.0005);

    for (int i = 0; i < 16; i++) {
        float fi = float(i);
        float az = fract(fi * 0.61803399 + 0.17) * TAU - PI;
        float sinEl = mix(0.14, 0.93, hash11(fi * 19.37 + 2.7));
        float cosEl = sqrt(max(1.0 - sinEl * sinEl, 0.0));
        vec3 sDir = vec3(cosEl * cos(az), sinEl, cosEl * sin(az));

        if (dot(d, sDir) < 0.996) {
            continue;
        }

        vec3 delta = d - sDir;
        float dist = length(delta);

        vec3 refUp = abs(sDir.y) < 0.94 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
        vec3 sRight = normalize(cross(refUp, sDir));
        vec3 sUp = cross(sDir, sRight);

        float rot = hash11(fi * 31.1 + 5.3) * 0.78;
        float cr = cos(rot);
        float sr = sin(rot);
        vec2 uv = vec2(dot(delta, sRight), dot(delta, sUp));
        vec2 ruv = vec2(uv.x * cr - uv.y * sr, uv.x * sr + uv.y * cr);

        float sizeScale = mix(0.82, 1.25, hash11(fi * 43.7 + 1.1));
        float coreR = max(0.0018, px * 1.32) * sizeScale;

        float core = exp(-square(dist / (coreR * 0.65)));
        float halo = exp(-dist / (coreR * 3.6)) * 0.22;

        float spikeW = max(0.00062, px * 0.46);
        float spikeL = max(0.011, coreR * 4.6) * sizeScale;
        float spikeH = exp(-abs(ruv.y) / spikeW) * exp(-abs(ruv.x) / spikeL);
        float spikeV = exp(-abs(ruv.x) / spikeW) * exp(-abs(ruv.y) / spikeL);
        float spikes = (spikeH + spikeV) * 0.16 * smoothstep(0.055, 0.003, dist);

        float twinkle = 0.89 + 0.11 * sin(SkyTime * (0.013 + 0.005 * hash11(fi * 11.9)) + fi * 13.7);
        float temp = hash11(fi * 59.3 + 4.2);
        vec3 tint = mix(vec3(0.58, 0.80, 1.00), vec3(0.95, 0.97, 1.00), smoothstep(0.10, 0.60, temp));
        tint = mix(tint, vec3(1.00, 0.82, 0.54), smoothstep(0.72, 0.98, temp));

        float vis = (0.50 + 0.50 * dustAtten) * mix(0.78, 1.30, hash11(fi * 71.1 + 9.4));
        vec3 sCol = mix(tint, vec3(1.0), 0.58) * core * 1.60
                  + tint * (halo + spikes);
        acc += sCol * (vis * twinkle);
    }
    return acc;
}

// ----------------------------------------------------------------------------
//  Rare graceful high-altitude shooting star (Plan 4 living wonder)
// ----------------------------------------------------------------------------
vec3 shootingStar(vec3 d, float timeTicks) {
    const float PERIOD = 400.0; // ~20 seconds
    const float ACTIVE = 48.0;  // ~2.4 seconds graceful glide
    float cycle = floor(timeTicks / PERIOD);
    float phase = mod(timeTicks, PERIOD);
    if (phase > ACTIVE) {
        return vec3(0.0);
    }
    if (hash11(cycle * 17.31 + 3.7) < 0.20) {
        return vec3(0.0);
    }

    float u = phase / ACTIVE;
    float env = smoothstep(0.0, 0.16, u) * (1.0 - smoothstep(0.66, 1.0, u));

    float az = hash11(cycle * 41.17 + 1.3) * TAU - PI;
    float el = mix(0.46, 1.12, hash11(cycle * 29.53 + 9.1));
    vec3 startDir = vec3(cos(el) * cos(az), sin(el), cos(el) * sin(az));

    vec3 east = normalize(vec3(-sin(az), 0.0, cos(az)));
    vec3 north = normalize(cross(startDir, east));
    float side = hash11(cycle * 63.11 + 5.9) > 0.5 ? 1.0 : -1.0;
    float slope = mix(-0.46, -0.20, hash11(cycle * 19.73 + 2.1));
    vec3 glide = normalize(east * side + north * slope);

    float totalArc = mix(0.38, 0.52, hash11(cycle * 53.71 + 4.4));
    float headPos = totalArc * mix(u, sqrt(u), 0.20);
    float tailLen = mix(0.18, 0.26, env);

    vec3 midDir = normalize(startDir + glide * (headPos - tailLen * 0.5));
    if (dot(d, midDir) < 0.80) {
        return vec3(0.0);
    }

    float along = dot(d - startDir, glide);
    float distBehind = headPos - along;
    if (distBehind < -0.07 || distBehind > tailLen + 0.03) {
        return vec3(0.0);
    }

    vec3 closest = normalize(startDir + glide * clamp(along, headPos - tailLen, headPos));
    float perp = length(d - closest);

    float px = max(PixelAngle, 0.0005);
    float tFrac = clamp(distBehind / max(tailLen, 0.001), 0.0, 1.0);

    float width = mix(max(0.0015, px * 1.35), max(0.0004, px * 0.40), tFrac);
    float streak = exp(-square(perp / width))
                 * pow(1.0 - tFrac, 2.0)
                 * smoothstep(-0.003, 0.004, distBehind);

    vec3 headDir = normalize(startDir + glide * headPos);
    float headDist = length(d - headDir);
    float headCore = exp(-square(headDist / max(0.0024, px * 2.0)));
    float headHalo = exp(-headDist / max(0.0095, px * 7.2)) * 0.24
                   * smoothstep(0.065, 0.01, headDist);

    vec3 tailCol = mix(vec3(0.76, 0.94, 1.00), vec3(0.98, 0.78, 0.52),
                       smoothstep(0.14, 0.85, tFrac));
    vec3 headCol = vec3(0.86, 0.98, 1.00);

    return (tailCol * streak * 1.52 + headCol * (headCore * 2.35 + headHalo * 1.15)) * env;
}

void main() {
    if (NoiseLatticeMode < 0) {
        ivec2 pos = ivec2(gl_FragCoord.xy);
        ivec2 tile = pos / GRID_SIZE;
        vec3 cell = vec3(ivec3(pos % GRID_SIZE, tile.x + SLICES_PER_ROW * tile.y) - GRID_SIZE / 4);
        fragColor = vec4(hash13(cell), hash13(cell + vec3(1.0, 0.0, 0.0)),
                         hash13(cell + vec3(0.0, 1.0, 0.0)), hash13(cell + vec3(1.0, 1.0, 0.0)));
        return;
    }

    if (SkyDepthEnabled > 0.5) {
        vec2 duv = gl_FragCoord.xy / vec2(textureSize(SkyDepth, 0));
        if (texture(SkyDepth, duv).r < 0.999999) {
            discard;
        }
    }

    vec3 viewRay = vec3(
            vScreen.x * SkyAspect * SkyTanHalfFov,
            vScreen.y * SkyTanHalfFov,
            1.0);
    vec3 viewDir = normalize(
            SkyCameraForward * viewRay.z
            + SkyCameraRight * viewRay.x
            + SkyCameraUp * viewRay.y);
    float t = SkyTime;
    float ts = t * 0.05;

    // Gentle ~3.5-minute cosmic tide breathing (subtle living evolution)
    float tide = 0.5 + 0.5 * sin(t * 0.0015);
    float tideWarm = 0.5 + 0.5 * sin(t * 0.00095 + 1.3);

    // ------------------------------------------------------------------
    //  World-space horizon-aligned organic mirror sea
    // ------------------------------------------------------------------
    float viewEl = asin(clamp(viewDir.y, -1.0, 1.0));
    float horizonElev = SkyHorizonElev;
    float horizonDelta = viewEl - horizonElev;

    float mirror = 1.0 - smoothstep(horizonElev - 0.0032, horizonElev + 0.0032, viewEl);
    vec3 d = viewDir;
    if (mirror > 0.0) {
        // Mirror accurately across the world-space horizon elevation (no clamping!)
        float reflEl = horizonElev + (horizonElev - viewEl);
        vec2 horizXZ = normalize(viewDir.xz + vec2(1e-6, 0.0));

        // Isotropic horizon-aligned perspective water swells (sleek horizontal glass ripples)
        float downDepth = max(-horizonDelta, 0.008);
        float radialDist = 1.0 / (downDepth + 0.055);
        float w1Sea = vnoise(vec3(horizXZ.x * 2.1, horizXZ.y * 2.1, radialDist * 3.1 - t * 0.015)) - 0.5;
        float w2Sea = vnoise(vec3(horizXZ.x * 4.8 + 3.1, horizXZ.y * 4.8 - 2.4, radialDist * 6.4 + t * 0.022)) - 0.5;
        float wave = w1Sea * 0.62 + w2Sea * 0.38;

        float rippleAmp = mix(0.0012, 0.013, smoothstep(0.018, 0.18, downDepth))
                        * exp(-square(downDepth / 0.65));
        float perturbedEl = reflEl + wave * rippleAmp * 1.35;
        float azShift = (w2Sea - w1Sea) * rippleAmp * 0.24;
        vec2 sideXZ = vec2(-horizXZ.y, horizXZ.x);
        vec2 pertXZ = normalize(horizXZ + sideXZ * azShift);
        vec3 mirrorDir = vec3(pertXZ.x * cos(perturbedEl), sin(perturbedEl), pertXZ.y * cos(perturbedEl));
        d = normalize(mix(viewDir, mirrorDir, mirror));
    }

    // ------------------------------------------------------------------
    //  Galactic frame: v19's curved, tilted band
    // ------------------------------------------------------------------
    vec3 N = normalize(vec3(0.96, 0.06, 0.28));
    vec3 T = normalize(cross(N, vec3(0.0, 1.0, 0.0)));
    float along = dot(d, T);
    float bandCurve = 0.15 * sin(along * 2.3 + 0.7)
                    + 0.10 * (vnoise(d * 2.2 + vec3(2.1, 7.7, 4.3)) - 0.5);
    float bd = dot(d, N) - bandCurve;
    float band = exp(-bd * bd * 7.5);

    // Three hearts from v19, rebalanced slightly so coreA/mwCore lead cleanly
    vec3 coreA = normalize(vec3(-0.52, 0.38, -0.76));
    vec3 coreB = normalize(vec3(0.82, 0.22, -0.52));
    vec3 coreC = normalize(vec3(0.05, 0.30, 0.95));
    float angA = acos(clamp(dot(d, coreA), -1.0, 1.0));
    float angB = acos(clamp(dot(d, coreB), -1.0, 1.0));
    float angC = acos(clamp(dot(d, coreC), -1.0, 1.0));
    float heartA = exp(-pow(angA / 0.56, 1.75));
    float heartB = exp(-pow(angB / 0.44, 1.85)) * 0.82;
    float heartC = exp(-pow(angC / 0.60, 1.9)) * 0.48;

    // ------------------------------------------------------------------
    //  Layer 1 (Deepest): Velvety deep-space canvas with deeper cosmic voids
    // ------------------------------------------------------------------
    float hue = fbm2(d * 1.2 + vec3(3.1, 1.7, 8.2));
    float baseN1 = fbm2(d * 2.1 + vec3(4.0, 2.0, 9.0));
    float baseN2 = fbm2(d * 4.3 + vec3(-2.0, 7.0, 1.0));
    // Deeper zenith indigo so dark pockets truly feel fathomless & restful
    vec3 base = mix(vec3(0.012, 0.023, 0.052), vec3(0.002, 0.007, 0.022),
                    smoothstep(-0.10, 0.82, d.y));
    base += mix(vec3(0.008, 0.014, 0.048), vec3(0.002, 0.026, 0.042),
                smoothstep(0.30, 0.74, baseN1)) * (0.45 + 0.65 * baseN2) * 0.68;

    float veil = fbm2(d * 1.0 + vec3(ts * 0.003, 4.0, 1.0));
    // Carve deeper dark windows into the negative space so depth contrast pops
    float voidMask = smoothstep(0.28, 0.60, veil);
    vec3 col = base + mix(vec3(0.008, 0.018, 0.054), vec3(0.003, 0.032, 0.048),
                          smoothstep(0.34, 0.72, veil)) * veil * 0.58;

    float mist = fbm2(d * 2.6 + vec3(1.0, 5.0, 8.0) + vec3(0.0, ts * 0.0015, 0.0));
    float mistMask = smoothstep(0.42, 0.74, mist) * (0.35 + 0.65 * voidMask);
    col += mix(vec3(0.006, 0.018, 0.060), vec3(0.003, 0.032, 0.046),
               smoothstep(0.30, 0.75, baseN2)) * mistMask * 0.55;

    // ------------------------------------------------------------------
    //  Layer 2: Nebula clouds (v19 soul + FIXED continuous warp, zero tears!)
    // ------------------------------------------------------------------
    float wA = fbm3(d * 2.0 + vec3(1.7, 8.2, 4.1) + vec3(0.0, 0.0, ts * 0.005));
    float wB = fbm3(d * 2.0 + vec3(5.2, 1.3, 2.8) - vec3(ts * 0.0035, 0.0, 0.0));
    // Continuous 3rd warp channel: fixes the v19 fract() sharp cutout artifact!
    float wC = fbm2(d * 1.85 + vec3(8.7, 3.9, 6.4) + vec3(0.0, ts * 0.0025, 0.0));
    vec3 w1 = vec3(wA, wB, wC);
    vec3 np = d * 4.8 + (w1 - 0.5) * 1.75;

    float cloud = fbm3(np);
    float cloudMask = smoothstep(0.36, 0.65, cloud);

    // Stronger large-scale dark voids -> clearer composition & visual rest
    cloudMask *= 0.16 + 0.84 * smoothstep(0.28, 0.56, veil);

    // Dim wide outer haze anchored closer to the galactic plane & hearts
    float wideMask = smoothstep(0.42, 0.72, mist) * voidMask
                   * (0.16 + 0.72 * band + 0.40 * heartA + 0.28 * heartB);
    col += mix(vec3(0.015, 0.032, 0.125), vec3(0.012, 0.068, 0.098),
               smoothstep(0.30, 0.75, baseN2)) * wideMask * 0.62;

    // Keep v19's jewel-toned palette, gently harmonised so fewer stray blobs clash
    float sel = smoothstep(0.38, 0.62, hue);
    vec3 cVio   = vec3(0.09, 0.16, 0.68);
    vec3 cMag   = vec3(0.34, 0.14, 0.72);
    vec3 cCyan  = vec3(0.02, 0.44, 0.94);
    vec3 cTeal  = vec3(0.02, 0.74, 0.68);
    vec3 cGreen = vec3(0.04, 0.58, 0.42);
    vec3 cLav   = vec3(0.36, 0.28, 0.68);
    vec3 cPale  = vec3(0.46, 0.66, 0.96);

    vec3 neb = mix(cVio, cMag, sel * 0.85);
    neb = mix(neb, cCyan, smoothstep(0.48, 0.66, w1.y) * 0.92);
    neb = mix(neb, cTeal, fbmMask(d * 3.0 + vec3(7.0, 2.0, 9.0), 0.52, 0.68) * 0.72);
    neb = mix(neb, cGreen, fbmMask(d * 4.2 + vec3(2.0, 8.0, 5.0), 0.60, 0.78) * 0.20);
    neb = mix(neb, cLav, fbmMask(d * 2.5 + vec3(9.0, 3.0, 1.0), 0.56, 0.76) * 0.26);
    neb = mix(neb, cPale, heartA * smoothstep(0.44, 0.72, cloud) * 0.52);
    neb = mix(neb, mix(cCyan, cTeal, 0.5), heartC * 0.38);

    float emission = cloudMask * (0.07 + 0.54 * band + 0.48 * heartA + 0.26 * heartB + 0.20 * heartC);
    col += neb * emission * (0.50 + 0.05 * tide);

    // ------------------------------------------------------------------
    //  Layer 3: Luminous nebula ribbons (v19's crisp structure, less busy!)
    // ------------------------------------------------------------------
    float fil = ridged(np * 1.65 + w1 * 1.25);
    fil = pow(fil, 1.9);
    float filMask = smoothstep(0.34, 0.66, fil) * smoothstep(0.32, 0.60, cloud) * 0.62;
    vec3 filCol = mix(vec3(0.08, 0.48, 0.95), vec3(0.42, 0.26, 0.78),
                      smoothstep(0.30, 0.72, w1.z));
    filCol = mix(filCol, vec3(0.62, 0.80, 1.00), heartA * 0.45);
    filCol = mix(filCol, vec3(0.10, 0.82, 0.78), heartB * 0.46);
    col += filCol * filMask * (0.14 + 0.24 * band + 0.30 * heartA + 0.24 * heartB
                               + 0.18 * heartC) * 0.36;

    // Fine texture: dialed back ~38% so clouds stay crisp without feeling noisy
    float fine = fbm(np * 7.0 + vec3(w1.z * 2.0, w1.x * 1.6, ts * 0.004));
    float fineMask = smoothstep(0.58, 0.76, fine) * smoothstep(0.38, 0.62, cloud) * 0.52;
    vec3 fineCol = mix(vec3(0.10, 0.50, 0.95), vec3(0.40, 0.56, 0.90),
                       smoothstep(0.3, 0.7, w1.x));
    fineCol = mix(fineCol, vec3(0.58, 0.78, 1.00), heartA * 0.45);
    col += fineCol * fineMask * (0.12 + 0.18 * band + 0.24 * heartA + 0.18 * heartB
                                 + 0.14 * heartC) * 0.28;

    // Long, stretched ionised ropes (signature v19 cosmic flow, slightly refined)
    if (cloud > 0.28) {
        float strand = ridged(vec3(np.x * 0.55, np.y * 0.55, np.z * 2.10) + w1 * 0.75);
        strand = pow(strand, 2.4);
        float strandMask = smoothstep(0.44, 0.72, strand) * smoothstep(0.28, 0.58, cloud) * 0.58;
        vec3 strandCol = mix(vec3(0.08, 0.44, 0.95), vec3(0.35, 0.30, 0.85),
                             smoothstep(0.30, 0.70, w1.z));
        col += strandCol * strandMask * (0.11 + 0.22 * band + 0.24 * heartA + 0.16 * heartB)
               * 0.34;
    }

    // Fine lace: toned down ~50% so it whispers delicate scale instead of scribbling
    if (cloud > 0.34) {
        float lace = ridged(np * 5.8 + w1 * 2.6 + vec3(ts * 0.008, 0.0, 0.0));
        lace = pow(lace, 3.6);
        float laceMask = smoothstep(0.52, 0.72, lace) * smoothstep(0.34, 0.64, cloud) * 0.48;
        vec3 laceCol = mix(vec3(0.15, 0.50, 0.95), vec3(0.45, 0.36, 0.90),
                           smoothstep(0.30, 0.70, w1.x));
        col += laceCol * laceMask * (0.08 + 0.12 * band + 0.18 * heartA + 0.12 * heartB)
               * 0.20;
    }

    // Bright heart cores (breathing gently with the slow cosmic tide)
    float heartShape = smoothstep(0.55, 0.84, cloud * (0.52 + 0.70 * fil));
    vec3 heartCol = mix(vec3(0.35, 0.65, 1.00), vec3(0.72, 0.88, 1.00),
                        smoothstep(0.30, 0.78, fine));
    float coreBreath = 0.92 + 0.14 * tide;
    col += heartCol * heartShape * heartA * 0.22 * coreBreath;
    col += vec3(0.22, 0.55, 1.00) * heartShape * heartB * 0.13 * coreBreath;
    col += vec3(0.35, 0.45, 1.00) * heartShape * heartC * 0.09;
    col += vec3(0.76, 0.90, 1.00) * pow(heartShape, 4.0) * heartA * 0.17 * coreBreath;
    col += vec3(0.92, 0.96, 1.00) * pow(max(heartShape, 0.0), 6.0)
           * pow(heartA, 2.2) * 0.24 * coreBreath;

    // ------------------------------------------------------------------
    //  Layer 4: Galactic band & Milky Way star river (silky + warm core accent)
    // ------------------------------------------------------------------
    float bandTex = fbm(d * 6.0 + vec3(2.0, 9.0, 4.0));
    col += mix(vec3(0.07, 0.13, 0.26), vec3(0.16, 0.30, 0.48), hue)
           * band * (0.07 + 0.13 * bandTex);
    col += vec3(0.05, 0.32, 0.52)
           * fbmMask(d * 9.5 + vec3(5.0, 1.0, 7.0), 0.60, 0.90)
           * band * 0.24;
    col += mix(vec3(0.012, 0.026, 0.110), vec3(0.008, 0.076, 0.112),
               smoothstep(0.35, 0.70, w1.y)) * band * (0.18 + 0.11 * bandTex);
    col += vec3(0.03, 0.34, 0.32)
           * fbmMask(d * 8.0 + vec3(4.0, 1.0, 6.0), 0.62, 0.86)
           * band * 0.15;

    // Sweeping Milky Way river: luminous silver-blue star clouds & Great Rift
    vec3 mwN = normalize(vec3(0.75, 0.55, 0.35));
    float mwD = dot(d, mwN) + 0.07 * (fbm(d * 2.2 + vec3(4.0, 8.0, 1.0)) - 0.5);
    float mwHalo = exp(-mwD * mwD * 4.2);
    float mwRidge = exp(-mwD * mwD * 11.5);
    float mwTex = fbm(d * 6.2 + vec3(3.0, 7.0, 1.0));
    float mwCloud = smoothstep(0.32, 0.64, mwTex);
    vec3 mwTint = mix(vec3(0.26, 0.44, 0.70), vec3(0.82, 0.90, 1.00),
                      smoothstep(0.30, 0.72, mwTex));
    float mwGreen = fbmMask(d * 4.1 + vec3(8.0, 2.0, 6.0), 0.58, 0.82);
    mwTint = mix(mwTint, vec3(0.28, 0.72, 0.62), mwGreen * 0.26);
    col += mwTint * (mwHalo * 0.11 + mwRidge * mwCloud * 0.38) * (0.94 + 0.10 * tide);

    float mwKnots = fbmMask(d * 12.5 + vec3(6.0, 2.0, 9.0), 0.56, 0.80) * mwRidge;
    col += vec3(0.78, 0.88, 1.00) * mwKnots * 0.32;

    float mwDust = fbmMask(d * 10.5 + vec3(2.0, 6.0, 9.0), 0.45, 0.64)
                 * (mwHalo * 0.92);
    col *= 1.0 - 0.42 * mwDust;

    // The Great Rift: deeper dark absorption carves dramatic 3D depth through the Milky Way
    if (abs(mwD) < 0.4) {
        float mwRift = exp(-square(mwD / 0.044))
                     * fbmMask(d * 8.5 + vec3(5.0, 1.0, 3.0), 0.24, 0.56);
        col *= 1.0 - 0.52 * mwRift;
    }

    // Restrained warm champagne-gold galactic core (subtle cool/warm depth dialogue)
    vec3 mwCoreDir = normalize(vec3(0.55, 0.30, -0.78));
    float mwCore = exp(-square(acos(clamp(dot(d, mwCoreDir), -1.0, 1.0)) / 0.34));
    vec3 mwCoreCol = mix(vec3(0.56, 0.74, 0.96), vec3(1.00, 0.74, 0.44),
                         smoothstep(0.38, 0.82, mwTex) * 0.65);
    col += mwCoreCol * mwCore * 0.26 * (0.90 + 0.18 * tideWarm);

    // ------------------------------------------------------------------
    //  Layer 5: Foreground dark dust lanes & coherent rift (deep 3D layering)
    // ------------------------------------------------------------------
    float dust = fbmMask(np * 2.0 + vec3(4.4, 0.7, 8.8), 0.50, 0.72);
    if (band > 0.10) {
        dust = max(dust, fbmMask(d * 3.3 + vec3(11.0, 2.0, 5.0), 0.60, 0.80)
                             * smoothstep(0.10, 0.62, band));
    }
    if (heartA > 0.20) {
        dust = max(dust, fbmMask(np * 4.8 + vec3(1.0, 6.0, 2.0), 0.58, 0.78)
                             * smoothstep(0.20, 0.70, heartA));
    }
    float dustAmt = clamp(dust * (0.45 + 0.55 * band + 0.25 * heartA), 0.0, 1.0);
    // Deeper, cleaner abyssal indigo dust (removes muddy washed-out grey/pink film)
    vec3 dustCol = vec3(0.006, 0.009, 0.024);
    col = mix(col, dustCol + col * 0.10, dustAmt * 0.64);
    col += vec3(0.045, 0.018, 0.036) * dustAmt * 0.09;

    // Subtle internal dust veins (softened vs v19 so they add volume without clutter)
    if (cloud > 0.32) {
        float df = ridged(np * 3.2 + w1 * 1.8 + vec3(5.0, 1.0, 8.0));
        df = pow(df, 3.2);
        float dfMask = smoothstep(0.54, 0.72, df) * smoothstep(0.32, 0.64, cloud);
        col = mix(col, vec3(0.008, 0.010, 0.026), dfMask * 0.18);
        float dfRim = smoothstep(0.40, 0.48, df) * (1.0 - smoothstep(0.48, 0.58, df));
        col += mix(vec3(0.42, 0.16, 0.24), vec3(0.08, 0.38, 0.58),
                   smoothstep(0.30, 0.70, w1.x)) * dfRim * smoothstep(0.32, 0.70, cloud) * 0.045;
    }

    // Coherent foreground rift slicing across bright clouds for unmistakable near/far depth
    vec3 riftN = normalize(vec3(0.28, 0.12, 0.95));
    float riftD = dot(d, riftN)
                + 0.10 * (fbm(d * 2.0 + vec3(5.0, 1.0, 7.0)) - 0.5);
    float rift = exp(-riftD * riftD * 52.0)
               * smoothstep(0.24, 0.64, cloud * 0.7 + fil * 0.3);
    col = mix(col, vec3(0.006, 0.009, 0.024), rift * 0.58);
    float riftRim = exp(-pow(abs(riftD) / 0.085, 3.0))
                  * (1.0 - rift) * smoothstep(0.30, 0.70, cloud);
    col += mix(vec3(0.48, 0.16, 0.22), vec3(0.06, 0.36, 0.66),
               smoothstep(0.30, 0.70, w1.z)) * riftRim * 0.13;

    // ------------------------------------------------------------------
    //  Layer 6: Western silk-veil aurora (v19 position, silkier + breathing tide)
    // ------------------------------------------------------------------
    if (d.y < 0.80) {
        float az = atan(d.z, d.x);
        float el = asin(clamp(d.y, -1.0, 1.0));
        float da = mod(az - (-2.55) + PI, TAU) - PI;
        float region = exp(-square(da / 1.08))
                     * smoothstep(-0.04, 0.12, el)
                     * (1.0 - smoothstep(0.46, 0.86, el));
        float a1 = fbm(vec3(da * 3.0, el * 1.2 - ts * 0.010, 2.0 + ts * 0.005));
        float a2 = fbm(vec3(da * 8.5 + a1 * 1.6, el * 1.6 - ts * 0.016, 7.0));
        float auroraVeil = smoothstep(0.38, 0.72, a1) * (0.50 + 0.50 * smoothstep(0.32, 0.72, a2));
        vec3 auroraCol = mix(vec3(0.03, 0.84, 0.60), vec3(0.16, 0.42, 0.98),
                             smoothstep(0.02, 0.58, el));
        float auroraBreath = 0.74 + 0.26 * tide;
        col += auroraCol * auroraVeil * region * 0.34 * auroraBreath;
    }

    // ------------------------------------------------------------------
    //  Layer 7: Deep multi-tier starfield + 16 unclipped hero stars + meteor
    // ------------------------------------------------------------------
    float dustAtten = 1.0 - 0.82 * dustAmt;
    float starMask = dustAtten * (0.85 + 0.80 * band + 0.42 * heartA + 0.28 * heartC);
    float skyClear = smoothstep(0.0, 0.22, max(d.y, 0.0));

    vec3 stars = vec3(0.0);
    stars += starLayer(d, 195.0, 0.032, 0.062, 3.0,   1.65, 0.055, dustAtten);
    stars += starLayer(d, 98.0,  0.034, 0.088, 29.0,  3.20, 0.048, starMask);
    stars += starLayer(d, 44.0,  0.026, 0.115, 71.0,  6.40, 0.036, starMask);
    stars += starLayer(d, 22.0,  0.018, 0.032, 113.0, 11.00, 0.024, starMask * 0.85);
    // Galactic plane & Milky Way star river
    stars += starLayer(d, 85.0,  0.080, 0.082, 5.0,   1.55, 0.060, band * 1.15 * dustAtten);
    stars += starLayer(d, 55.0,  0.240, 0.125, 501.0, 4.10, 0.045, (mwRidge * 2.7 + mwHalo * 0.65) * dustAtten);
    stars += starLayer(d, 30.0,  0.145, 0.135, 601.0, 6.20, 0.038, (mwKnots * 2.1 + mwHalo * 0.22) * dustAtten);
    stars += starLayer(d, 120.0, 0.115, 0.092, 311.0, 1.55, 0.045, mwHalo * 1.6 * dustAtten);
    stars += starLayer(d, 19.0,  0.038, 0.082, 701.0, 11.00, 0.028, mwRidge * 1.35 * dustAtten);
    stars += starLayer(d, 55.0,  0.110, 0.075, 211.0, 1.90, 0.050, cloudMask * 1.15 * dustAtten);

    // 16 jewel-like unclipped 1st-magnitude hero stars with delicate bloom & cross glints
    stars += heroStars(d, dustAtten);

    // Soft atmospheric extinction near the horizon pulls dome depth
    col += stars * 1.12 * (0.28 + 0.72 * skyClear);

    // Sparse unresolved starlight tucked along the galactic spine
    float dustStars = pow(vnoise(d * 215.0 + w1 * 3.5), 10.0);
    col += vec3(0.58, 0.74, 1.0) * dustStars * (band * 0.22 + mwRidge * 0.16) * (0.25 + 0.75 * skyClear);

    // Rare graceful high-altitude shooting star (automatically mirrored in the sea!)
    col += shootingStar(d, t) * (0.35 + 0.65 * skyClear);

    // ------------------------------------------------------------------
    //  Tone mapping & nocturnal colour harmony
    // ------------------------------------------------------------------
    float lum = dot(col, vec3(0.299, 0.587, 0.114));
    col = mix(vec3(lum), col, 1.06);
    col = tone(col);
    float lum2 = dot(col, vec3(0.299, 0.587, 0.114));
    col = mix(vec3(lum2), col, 1.04);
    col = vec3(col.r * 0.92, col.g * 0.99, col.b * 1.05);

    // ------------------------------------------------------------------
    //  Obsidian mirror sea + seamless horizon fog
    // ------------------------------------------------------------------
    float depthBelow = clamp((horizonElev - viewEl) / 0.88, 0.0, 1.0);
    float reflStrength = mix(0.72, 0.34, pow(depthBelow, 0.78));
    vec3 reflCol = col * vec3(0.58, 0.70, 0.92) * reflStrength
                 + vec3(0.006, 0.009, 0.022) + SkyFogColor * 0.18;
    col = mix(col, reflCol, mirror);

    // Broader atmospheric haze hugging the horizon for deep dome perspective
    float horizonBand = exp(-square(horizonDelta / 0.048));
    float lowSky = exp(-square(horizonDelta / 0.36)) * (1.0 - horizonBand);
    col = mix(col, col * 0.74 + SkyFogColor * 0.12, lowSky * 0.28);

    // Exact terrain fog colour seam
    col = mix(col, SkyFogColor, horizonBand * 0.48);

    // Soft horizon sheen
    vec3 hCol = SkyFogColor * 1.22 + vec3(0.010, 0.010, 0.022);
    col += hCol * 0.34 * exp(-square(horizonDelta / 0.012));

    // Temporal dither to eliminate 8-bit banding in dark gradients
    float dither = (hash13(vec3(gl_FragCoord.xy, mod(t, 100.0))) - 0.5) / 255.0;
    fragColor = vec4(max(col + dither, 0.0), 1.0);
}
