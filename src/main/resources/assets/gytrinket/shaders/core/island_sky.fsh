#version 150

// Island star sea, eclipse and mirror below the old city.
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
uniform float SkyDepthScaleX;
uniform float SkyDepthScaleY;
uniform sampler2D HorizonMap;   // azimuth / elevation relief, linear filtering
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
    return i.xy + ivec2(i.z & 7, i.z >> 3) * GRID_SIZE;
}

float vnoiseCore(vec3 p, bool inCache) {
    vec3 i = floor(p);
    vec3 f = p - i;
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);

    ivec3 index = ivec3(i) + GRID_SIZE / 4;
    if (NoiseLatticeMode > 0 && (inCache || (all(greaterThanEqual(index, ivec3(0)))
            && all(lessThan(index, ivec3(GRID_SIZE, GRID_SIZE, GRID_SIZE - 1)))))) {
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

float vnoise(vec3 p) {
    return vnoiseCore(p, false);
}

// The caller guarantees floor(p) in [-32,95] x [-32,95] x [-32,94].
// NoiseLatticeMode == 0 still evaluates the original hash fallback.
float cachedNoise(vec3 p) {
    return vnoiseCore(p, true);
}

vec3 tone(vec3 x) {
    vec3 mapped = 1.0 - exp(-x * 0.90);
    return pow(mapped, vec3(1.06));
}

// ----------------------------------------------------------------------------
//  Sparse background stars
// ----------------------------------------------------------------------------
vec3 starLayer(vec3 d, float scale, float density, float size, float seed,
               float brightness, float twinkleSpeed, float visibility) {
    vec3 p = d * scale;
    vec3 cell = floor(p);
    vec3 rnd = hash33(cell + seed);
    if (rnd.z > density * visibility) return vec3(0.0);

    // A small sphere stays inside its cell. Its intersection with the celestial
    // sphere is a circular point, including on the sides of a very wide FOV.
    vec3 delta = fract(p) - 0.5 - (hash33(cell + seed + 31.73) - 0.5) * 0.41;
    float px = max(PixelAngle * scale, 0.0001);
    float radius = min(max(size * 1.38, px * 1.11), 0.290);
    float r2 = dot(delta, delta) / square(radius);
    if (r2 >= 1.0) return vec3(0.0);
    float star = (1.0 - smoothstep(0.0, 1.0, r2)) * exp(-3.0 * r2);
    float power = pow(rnd.x, 3.4) * 0.88 + 0.12;
    float twinkle = 0.87 + 0.13 * sin(SkyTime * (twinkleSpeed * 0.42) + rnd.x * 61.0);

    float temp = hash13(cell + seed + 7.17);
    vec3 tint = mix(vec3(0.52, 0.72, 1.0), vec3(0.86, 0.93, 1.0),
                    smoothstep(0.15, 0.85, temp));
    tint = mix(tint, vec3(0.62, 0.80, 1.0), smoothstep(0.93, 1.0, temp) * 0.5);
    float temp2 = hash13(cell + seed + 19.31);
    tint = mix(tint, vec3(0.45, 0.92, 0.84), smoothstep(0.82, 0.96, temp2) * 0.28);
    tint = mix(tint, vec3(1.0, 0.80, 0.48), smoothstep(0.90, 1.00, temp2) * 0.42);

    return tint * (star * power * brightness * twinkle);
}

// ----------------------------------------------------------------------------
//  Bright foreground stars with short diffraction spikes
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
        float spikes = (spikeH + spikeV) * 0.16 * (1.0 - smoothstep(0.003, 0.055, dist));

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
//  Occasional high-altitude meteor
// ----------------------------------------------------------------------------
vec3 shootingStar(vec3 d, float timeTicks) {
    const float PERIOD = 400.0; // ~20 seconds
    const float ACTIVE = 48.0;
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
                   * (1.0 - smoothstep(0.01, 0.065, headDist));

    vec3 tailCol = mix(vec3(0.76, 0.94, 1.00), vec3(0.98, 0.78, 0.52),
                       smoothstep(0.14, 0.85, tFrac));
    vec3 headCol = vec3(0.86, 0.98, 1.00);

    return (tailCol * streak * 1.52 + headCol * (headCore * 2.35 + headHalo * 1.15)) * env;
}

// World-space direction of the eclipse, shared with island_light.fsh.
// From the north landing the cloud bank partially obscures its upper limb.
const vec3 KEY = vec3(0.298368, 0.513285, 0.804683);
const float LUNAR_RADIUS = 0.0915; // chord on the celestial unit sphere

// cachedOctaves is constant for each call. The remaining octaves still
// need per-cell bounds checks. Keep all amplitudes and phases unchanged.
float fbm(vec3 p, int cachedOctaves) {
    return 0.54 * vnoiseCore(p, cachedOctaves >= 1)
         + 0.27 * vnoiseCore(p.yzx * vec3(-2.03, 2.03, 2.03) + 7.8, cachedOctaves >= 2)
         + 0.13 * vnoiseCore(p.zxy * 4.13 - 3.2, cachedOctaves >= 3)
         + 0.06 * vnoiseCore(p * 8.29 + 2.8, cachedOctaves >= 4);
}

// Two overlapping arms, with a thin dust lane through the near one.
vec3 galaxy(vec3 d, out float arm, out float knots, out float dust) {
    // q + each offset lies in [-3.94,4.94], so all four octaves fit.
    // abs(w) <= .5 and abs(p) <= 1.119. Thus body fits 3, wisps fits 2
    // and the lace input stays in [-30.507,92.507].
    vec3 q = d * 2.24;
    vec3 w = vec3(fbm(q + vec3(0.9, 1.6, 1.1), 4),
                  fbm(q.zxy - vec3(1.7, 1.3, 0.2), 4),
                  fbm(q.yzx + vec3(0.6, 2.7, 0.9), 4)) - 0.5;
    vec3 p = d + 0.238 * w;
    float body = fbm(p * 5.6 + 0.68, 3);
    float wisps = fbm(p.zxy * 13.5 + w * 3.2 + 1.8, 2);
    float lace = cachedNoise(53.0 * p.yzx + 4.4 * w + 31.0);
    float grain = vnoise(128.0 * p + 11.0 * w);
    float tide = sin(SkyTime * (TAU / 2400.0) + d.z * 3.0 + d.x * 2.0);

    float plane = dot(p, normalize(vec3(-0.48, 0.95, -1.13))) - 0.042;
    float arch = dot(p, normalize(vec3(0.88, 0.21, 0.36)));
    float strand = plane + 0.114 * (body - 0.5) + 0.038 * (wisps - 0.5);
    float veil = exp(-square(arch * 3.1));
    float belt = exp(-square(plane * 3.6));
    float river = exp(-square(strand * 9.4));
    float gas = 0.46 * body + 0.30 * wisps + 0.15 * lace + 0.09 * grain;
    float cluster = smoothstep(0.342, 0.673, gas);
    float thread = abs(body - 0.53 + (wisps - 0.5) * 0.62 + (lace - 0.5) * 0.18);
    float filament = exp(-thread * 24.0) * (0.3 + wisps);
    float rift = strand + 0.066 * (wisps - 0.5) + 0.023 * (lace - 0.5);
    float lane = exp(-square((rift + 0.010) * 34.0));
    float breaks = smoothstep(0.33, 0.65, 0.66 * body + 0.34 * lace);
    dust = clamp(0.84 * lane * (0.50 + 0.50 * breaks)
              + 0.74 * (1.0 - smoothstep(0.25, 0.465, gas)), 0.0, 0.94);
    knots = river * (0.20 + 1.20 * cluster) + 0.4 * veil * breaks;
    arm = max(river, veil * 0.55) + 0.48 * belt;

    vec3 faint = mix(vec3(0.021, 0.058, 0.162), vec3(0.006, 0.018, 0.047),
                     smoothstep(0.12, 0.94, d.y));
    vec3 hue = mix(vec3(0.253, 0.103, 0.553), vec3(0.038, 0.476, 0.681),
                   smoothstep(-0.23, 0.23, w.z + 0.12 * d.x));
    vec3 ion = mix(vec3(0.106, 0.274, 0.650), vec3(0.095, 0.73, 0.715),
                   smoothstep(0.22, 0.70, body));
    vec3 glow = hue * (belt * 0.46 + veil * 0.31) * (0.145 + 1.14 * cluster + 0.182 * filament);
    glow += ion * veil * (0.048 + 0.235 * filament + 0.23 * cluster * cluster);
    vec3 heart = mix(vec3(0.60, 0.80, 1.00), vec3(1.0, 0.684, 0.55),
                     smoothstep(0.14, 0.46, w.x - d.x * 0.27));
    glow += heart * (0.115 + 0.019 * tide + 0.452 * cluster * cluster + 0.10 * filament) * river;
    glow += vec3(0.171, 0.312, 0.724) * (0.075 + 0.09 * veil) * cluster;
    return mix(faint + tone(glow), vec3(0.0087, 0.015, 0.039), dust);
}

// A dim northern curtain, on the far side of the island. All samples follow
// a unit azimuth, so looking across the meridian never exposes a texture seam.
// A tapered stroke on the tangent plane, in lunar radii.
float stroke(vec2 p, vec2 axis, float span, float width, float aa) {
    float t = dot(p, axis) - 0.985;
    float s = abs(p.x * axis.y - p.y * axis.x);
    float u = clamp(t / span, 0.0, 1.0);
    float taper = square(1.0 - u);
    float w = width * (0.13 + 0.87 * taper);
    float core = (1.0 - smoothstep(w - aa, w + aa, s)) * min(w / aa, 1.0);
    float wash = exp(-s / (0.07 + 0.16 * u));
    return smoothstep(-0.045, 0.012, t) * (0.58 * core * (1.0 - u) + 0.46 * wash * taper);
}

// Four pointed glints, oriented to the world pole like the brighter stars.
float glint(vec2 offset, float size) {
    vec2 p = abs(offset) / size;
    float r = sqrt(p.x * 1.25) + sqrt(p.y);
    return 1.0 - smoothstep(0.82, 1.06, r) + 0.34 * exp(-3.4 * length(p));
}

// Evaluate the lunar limb in angular space. No sky sprite, UV seam or
// screen-space snapping. Azimuth is continuous even as the camera rolls.
vec3 totality(vec3 sky, vec3 d, float dist, vec3 space, float dust) {
    // Project a one-pixel footprint onto the limb. The analytic gradient also
    // works next to discarded fragments at the edge of the terrain depth mask.
    vec3 normal = (d - KEY) / max(dist, 1.0e-6);
    vec3 slope = normal - d * dot(d, normal);
    float footprint = PixelAngle * dot(d, SkyCameraForward)
                    * (abs(dot(slope, SkyCameraRight)) + abs(dot(slope, SkyCameraUp)));
    float aa = max(0.000075, 0.66 * footprint);
    vec3 right = normalize(cross(vec3(0.0, 1.0, 0.0), KEY));
    vec3 up = cross(KEY, right);
    vec2 uv = vec2(dot(d, right), dot(d, up));
    vec2 a = uv * inversesqrt(max(dot(uv, uv), 1.0e-10));
    float h = dist - LUNAR_RADIUS;
    vec2 p = uv / LUNAR_RADIUS;
    float edge = h / LUNAR_RADIUS;
    float px = max(0.0045, aa / LUNAR_RADIUS);
    float t = SkyTime * (TAU / 2400.0);
    float a1 = cachedNoise(vec3(a * 3.7, 4.2 + 0.16 * sin(t)));
    float a2 = cachedNoise(vec3(a * 8.6, 3.1));
    float strength = smoothstep(0.18, 0.84, a1 * 0.70 + a2 * 0.30);
    vec3 gold = mix(vec3(1.0, 0.544, 0.284), vec3(1.0, 0.921, 0.635), strength);
    vec3 lilac = vec3(0.544, 0.514, 0.998);
    float pulse = 0.97 + 0.03 * sin(t * 3.0);

    float rays = stroke(p, vec2(0.871, 0.491), 1.79, 0.031, px) * 0.79
               + stroke(p, vec2(0.761, 0.649), 0.61, 0.043, px) * 0.65
               + stroke(p, vec2(-0.223, 0.975), 0.85, 0.036, px) * 0.74
               + stroke(p, vec2(-0.946, 0.325), 1.62, 0.052, px)
               + stroke(p, vec2(-0.999, 0.043), 0.61, 0.038, px) * 0.44
               + stroke(p, vec2(-0.731, -0.682), 1.97, 0.027, px)
               + stroke(p, vec2(-0.531, -0.847), 0.50, 0.036, px) * 0.5
               + stroke(p, vec2(0.907, -0.421), 0.8, 0.043, px) * 0.59
               + stroke(p, vec2(0.993, -0.116), 0.53, 0.044, px) * 0.71;
    float facing = 0.5 + 0.5 * dot(a, vec2(-0.777, -0.629));
    float bend = clamp(facing * 0.76 + strength * 0.24, 0.0, 1.0);
    float ink = fbm(d * 10.0 + 1.3, 2);
    float flow = p.y * 0.89 - p.x * 0.37 + 0.44 * (ink - 0.45) - 0.22 * dust;
    vec3 moon = mix(vec3(0.052, 0.066, 0.156), vec3(0.188, 0.105, 0.228),
                    1.0 - smoothstep(-1.09, 0.45, flow));
    vec3 cool = vec3(0.065, 0.227, 0.421);
    moon += cool * (0.12 + 0.13 * ink) * smoothstep(-0.2, 0.98, flow);
    moon += space * 0.172 + vec3(0.087, 0.056, 0.141) * exp(-square((flow + 0.54) / 0.184)) * 0.5;
    // Dust crosses the limb, but the distant stars remain occulted.
    float band = p.y - p.x * 0.43 + (ink - 0.5) * 0.72 + (dust - 0.45) * 0.18 + 0.41;
    float arcGlow = exp(-square((band - 0.06) / 0.29));
    vec3 edgeColor = mix(vec3(0.59, 0.77, 1.0), vec3(1.0, 0.700, 0.310),
                         smoothstep(0.19, 0.57, bend));
    float halo = (0.167 + 0.311 * strength) * exp(-abs(edge) * 2.58);
    float width = 0.018 + 0.067 * pow(bend, 3.0);
    float open = smoothstep(-aa, aa, h);
    float line = 1.0 - smoothstep(width * 0.5 - px, width * 0.5 + px, abs(edge + width * 0.32));
    vec3 color = mix(moon, sky + mix(lilac, gold, 0.80) * (0.73 * rays * pulse), open);
    color += (0.25 + ink * 0.75) * vec3(0.133, 0.086, 0.185)
           * (arcGlow * 0.48 + 0.214 * exp(-abs(band) * 16.0)) * (1.0 - smoothstep(0.3, 2.85, length(p)));
    color += edgeColor * halo * mix(0.13, 1.0, open);
    color += edgeColor * exp(-abs(edge) * 9.8) * (0.16 + 0.155 * bend);
    color = mix(color, mix(edgeColor, vec3(1.0, 0.932, 0.652), bend), line);
    // Continue the diagonal star river across the outer corona. A cool
    // filament on the left picks up the amber of the sun on the right.
    if (dot(p, p) < 30.2501) {
        float broad = fbm(d * 9.0 + vec3(3.1, 1.41, 1.6), 2);
        float fine = fbm(d.zxy * 28.0 + broad * 1.06, 1);
        float film = 0.62 * broad + 0.38 * fine;
        float shift = p.y - p.x * 0.433 + 0.23 + 1.68 * (film - 0.52);
        float fall = 1.0 - smoothstep(1.0, 5.5, length(p));
        float river = exp(-square(shift / 0.47)) * (0.26 + 0.74 * fine);
        float vein = exp(-abs(shift - 0.035) * 16.0) * smoothstep(0.22, 0.73, fine);
        float bank = exp(-square((shift + 0.34) / 0.80)) * smoothstep(0.32, 0.72, film);
        vec3 silk = mix(vec3(0.946, 0.509, 0.366), vec3(0.243, 0.559, 0.936),
                        smoothstep(-1.3, 1.15, p.x));
        color += silk * fall * (0.118 * river + 0.068 * bank + 0.06 * vein) * (0.50 + 0.57 * open);
        color += lilac * exp(-square((shift - 0.82) / 0.324)) * 0.042 * fall * film;
    }
    float gleam = glint(p - vec2(-0.892, -0.454), 0.249);
    color += vec3(1.0, 0.919, 0.674) * gleam * pulse;
    return color;
}

// RGBA encodes distance, facets, gilt and coverage. RGB is premultiplied.
// The first row meets the water. Longitude wraps and the final rows stay clear.
vec3 headlands(vec3 sky, vec2 a, float elevation, float night, float warmth, float wet) {
    const float R = 8192.0 / TAU;
    float ph = max(0.0,elevation);
    if (ph > 381.0/R) return sky;
    float angle = atan(-a.x, a.y);
    vec4 code = textureLod(HorizonMap, vec2(angle / TAU, (ph * R + 0.5) / 384.0), 0.0);
    vec3 info = code.rgb / max(code.a,0.003);
    float near = info.x;
    float facing = info.y;
    float height = smoothstep(0.001,0.099,ph);
    vec3 tint = mix(vec3(0.265,0.188,0.470),vec3(0.062,0.146,0.341),night);
    tint = mix(tint,vec3(0.476,0.243,0.355),warmth);
    tint = mix(tint,vec3(0.034,0.048,0.132), 0.81*near);
    vec3 face = mix(vec3(0.54,0.46,0.80),vec3(0.148,0.485,0.782),night);
    face = mix(face,vec3(0.993,0.509,0.39),warmth);
    vec3 rock = tint + 0.51*face*facing;
    float opacity = mix(0.31,0.99,near) * (0.64 + 0.36 * height);
    vec3 col = mix(sky,rock,opacity * code.a * (1.0 - wet * smoothstep(0.023,0.305,ph)*0.47));
    col += vec3(1.24,0.78,0.18)*info.b*code.a*(1.0-0.43*wet);
    return col;
}


// The horizontal direction is periodic. Evaluate the folds in world space so
// a camera turn never reveals a seam at the rear of the island.
vec3 tideCurtain(vec2 a, float h, float night, float t) {
    if (night < 0.001 || h <= 0.025 || h >= 0.76) return vec3(0.0);
    float phase = t * (TAU / 9600.0);
    vec2 ad = vec2(cos(phase), sin(phase));
    vec2 b = a + vec2(a.y, -a.x) * (0.16 * h - 0.05 * h * h);
    float arm = cachedNoise(vec3(2.18 * b + 0.089 * ad, 14.26));
    float fold = cachedNoise(vec3(7.63 * b + 0.111 * ad, 1.9 + 1.5 * arm));
    float fray = cachedNoise(vec3(17.43 * b + 0.094 * ad, 17.8 + 0.5 * fold));
    float harp = vnoise(vec3(61.8 * b - 0.53 * ad, 14.65 + fold));
    float reed = vnoise(vec3(151.1 * b - 0.85 * ad, 14.25 + fold));
    float filament = vnoise(vec3(341.8 * b - ad, 10.8 + fray));
    float curtain = 0.35 + 0.34 * harp + 0.23 * reed + 0.22 * filament;
    float envelope = smoothstep(0.025,0.089,h) * (1.0 - smoothstep(0.46,0.76,h));
    float r = (0.21 * arm + 0.131 * fold + 0.044 * fray);
    float k = (h - 0.055 - r);
    float fall = exp(-square(max(0.0, -k) / (0.071 + 0.135 * fold)) - max(0.0,k) * 6.8);
    float curl = smoothstep(-0.027,0.017,k) * exp(-max(0.0,k) * 16.5);
    float thin = exp(-square((k + 0.07 + 0.046 * (harp - fray)) / 0.048));
    float strength = smoothstep(0.18,0.74,arm * 0.38 + fold * 0.42 + fray * 0.20);
    float hue = smoothstep(0.035,0.35,h - r * 0.39 + 0.15 * (arm - 0.5));
    vec3 aurora = mix(vec3(0.08,0.85,1.0), vec3(0.20,1.0,0.74), hue);
    aurora = mix(aurora,vec3(0.36,0.33,1.0),smoothstep(0.03,0.25,k + 0.08 * fold));
    float silk = 0.073 * thin + 0.23 * curl + 0.29 * fall * curtain;
    return aurora * (night * envelope * strength * curtain * silk);
}

vec3 outerShore(vec3 sky, vec3 d, float water, float el, float t) {
    float h = abs(el);
    if (h >= 0.78) return sky;
    vec2 a = normalize(d.xz + vec2(1e-6,0.0));
    vec2 key = normalize(KEY.xz);
    float warmth = exp(-square(length(a - key) / 0.538));
    float amber = exp(-square(length(a - key) / 0.195));
    float night = smoothstep(-0.54,0.78,-dot(a,key));
    float hill = cachedNoise(vec3(2.79 * a, 17.68));
    float shoal = cachedNoise(vec3(9.16 * a, 2.50 + 2.33 * hill));
    float colour = smoothstep(0.17,0.91,0.62 * hill + 0.38 * shoal);
    vec3 horizon = mix(vec3(0.395,0.419,0.788),vec3(0.22,0.64,0.825),colour);
    horizon = mix(horizon,vec3(0.777,0.628,0.831), (1.0 - night) * 0.78);
    horizon = mix(horizon,vec3(1.0,0.64,0.391),warmth * 0.93);
    horizon += vec3(0.026,0.036,0.026) * amber;
    vec3 fog = mix(vec3(0.194,0.239,0.542),vec3(0.039,0.301,0.498),colour);
    fog = mix(fog, vec3(0.605,0.416,0.597), (1.0 - night) * 0.73);
    fog = mix(fog, vec3(0.979,0.519,0.336), warmth * 0.68);
    float body = exp(-h / (0.040 + 0.067 * hill + 0.023 * warmth));
    vec3 air = mix(fog,horizon,body);
    float lift = 0.172 + 0.109 * (1.0 - night) + 0.061 * hill;
    sky = mix(sky,air,exp(-square(h/lift)));
    sky += tideCurtain(a,h,night,t);
    // A fine, direction-dependent glimmer and a broken path across the sea.
    float ribbon = exp(-h / (0.003 + 0.008 * hill));
    float path = exp(-square(length(a-key) / (0.035 + 0.15 * h)));
    vec3 shine = mix(vec3(0.288,0.90,1.0),vec3(1.0,0.67,0.33),warmth);
    sky += shine * ribbon * (0.008 + 0.122 * shoal + 0.045 * amber);
    if (water > 0.0 && h > 0.001 && h < 0.69) {
        float s = max(h,0.007);
        float z = 5.0 / (0.075 + s);
        float grain = vnoise(vec3(a * 21.0, z*7.3 - t * 0.032));
        float surf = vnoise(vec3(a * 46.22, z*4.3 + t * 0.027));
        float scatter = smoothstep(0.41,0.93,0.57 * grain + 0.43 * surf);
        float fade = (1.0 - smoothstep(0.24,0.69,h)) * smoothstep(0.001,0.045,h);
        float lane = 0.078 * colour + 0.056 * shoal + 0.126 * amber + 0.62 * path;
        sky += water * shine * fade * (0.074 + 1.05 * scatter) * lane;
    }
    // The relief map reserves its last row for the gate light. A resource
    // pack can remove the ruin, inner light and reflected path together.
    if (any(notEqual(textureSize(HorizonMap, 0), ivec2(8192, 384)))) return sky;
    const vec2 northGate = vec2(0.15212339, -0.98836151);
    float mark = length(a - northGate);
    float gate = mark < 0.48 ? texelFetch(HorizonMap, ivec2(0, 383), 0).a : 0.0;
    if (gate > 0.0) {
        float mist = exp(-square(mark / 0.174) - square((h - 0.040) / 0.150));
        float inner = exp(-square(mark / 0.096) - square(h / 0.058));
        float ray = exp(-square(mark / 0.044) - square(h / 0.019));
        sky += gate * (vec3(0.212, 0.120, 0.012) * mist
                     + vec3(0.334, 0.212, 0.026) * inner
                     + vec3(0.201, 0.158, 0.030) * ray);
    }
    // Keep the waterline still. Ripples progressively break the reflection
    // farther down, without shifting any silhouette in the sky itself.
    float rise = d.y;
    vec2 shore = a;
    float glint = 0.0;
    if (water > 0.0 && h < 0.37) {
        float rip = vnoise(vec3(a * 28.0, 54.0 / (0.134 + h) + t * 0.023)) - 0.5;
        float ripple = water * smoothstep(0.010, 0.095, h) * (1.0 - smoothstep(0.25, 0.37, h));
        rise += (0.012 + 0.084 * h) * rip * ripple;
        shore = normalize(a + vec2(a.y, -a.x) * ((0.012 + 0.067 * h) * rip * ripple));
        if (gate > 0.0) {
            float pathGlow = exp(-square(mark / (0.037 + 0.045 * h)) - square(h / 0.214));
            glint = gate * pathGlow * ripple * smoothstep(-0.08, 0.47, rip);
        }
    }
    return headlands(sky, shore, rise, night, warmth, water) + vec3(0.68, 0.415, 0.135) * glint;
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
        vec2 duv = gl_FragCoord.xy * vec2(SkyDepthScaleX, SkyDepthScaleY) / vec2(textureSize(SkyDepth, 0));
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
    //  Reflect the sky across a gently rippled horizon
    // ------------------------------------------------------------------
    float viewEl = asin(clamp(viewDir.y, -1.0, 1.0));
    float horizonElev = SkyHorizonElev;
    float horizonDelta = viewEl - horizonElev;

    float mirror = 1.0 - smoothstep(horizonElev - 0.0032, horizonElev + 0.0032, viewEl);
    vec3 d = viewDir;
    if (mirror > 0.0) {
        // Reflect across the world-space horizon.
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
    // Low stars fade into the same air as the distant terraces.
    float alt = max(d.y, 0.0);
    float dist = length(d - KEY);
    float arm, knots, dust;
    vec3 space = galaxy(d, arm, knots, dust);
    float visible = smoothstep(0.006, 0.46, alt);
    float dusk = smoothstep(-0.162, mix(0.394, 0.664, smoothstep(-0.14, 0.44, d.z)), alt);
    // The aureole and the lunar silhouette share a centre on the sky sphere.
    float glow = exp(-square(dist / 0.201));
    float outer = exp(-square(dist / 0.435));
    vec3 air = mix(SkyFogColor, vec3(0.283, 0.390, 0.648), smoothstep(0.0, 0.46, alt));
    vec3 col = mix(air, space, dusk);
    col += vec3(0.025, 0.078, 0.12) * (1.0 - dust) * outer;
    col = mix(col, vec3(0.45, 0.26, 0.53), 0.276 * outer);
    col += vec3(0.145, 0.070, 0.012) * outer;
    col = mix(col, vec3(1.0, 0.702, 0.418), 0.652 * glow);
    float dustAtten = (1.0 - 0.62 * dust) * (1.0 - 0.58 * glow);
    float starMask = (1.12 + arm) * dustAtten;
    if (dist > 0.128) {
        vec3 stars = starLayer(d, 175.0, 0.176, 0.091, 3.0, 2.20, 0.055, dustAtten);
        stars += starLayer(d, 103.0, 0.17, 0.105, 29.0, 3.60, 0.048, starMask);
        stars += starLayer(d, 44.0, 0.11, 0.123, 71.0, 6.40, 0.036, starMask);
        stars += starLayer(d, 22.0, 0.13, 0.057, 113.0, 9.0, 0.024, starMask);
        stars += starLayer(d, 129.0, 0.39, 0.107, 311.0, 2.1, 0.045, arm * dustAtten);
        stars += starLayer(d, 59.0, 0.402, 0.115, 501.0, 3.2, 0.045, (1.8 * knots + 0.3 * arm) * dustAtten);
        stars += starLayer(d, 35.0, 0.26, 0.13, 601.0, 6.4, 0.038, knots * dustAtten);
        stars += heroStars(d, dustAtten);
        stars += starLayer(d, 306.0, 0.54, 0.145, 173.0, 1.25, 0.034, (arm + knots * 0.25) * dustAtten);
        stars += shootingStar(d, t);
        col += tone(stars) * (0.07 + visible) * (smoothstep(0.128, 0.249, dist) * (1.0 - glow * 0.73));
    }
    if (dist < 0.75 && mirror < 0.5) {
        col = totality(col, d, dist, space, dust);
    } else if (mirror > 0.5 && dist < 0.8) {
        // Only a broken path of gold is visible below the horizon.
        vec2 toLight = vec2(dot(d, normalize(cross(vec3(0.0, 1.0, 0.0), KEY))), d.y - KEY.y);
        float lane = exp(-square(toLight.x * 11.0) - square(toLight.y * 4.8));
        float glitter = vnoise(vec3(d.xz * 14.0, d.y * 186.0 + 0.038 * t));
        col += vec3(0.89, 0.51, 0.21) * lane * (0.45 + 1.4 * square(glitter));
    }

    col = outerShore(col, d, mirror, horizonDelta, t);

    //  Mirror gain
    // ------------------------------------------------------------------
    float depthBelow = clamp((horizonElev - viewEl) / 0.88, 0.0, 1.0);
    float reflStrength = mix(0.77, 0.46, pow(depthBelow, 0.68));
    vec3 reflCol = col * vec3(0.82, 0.88, 1.0) * reflStrength
                 + vec3(0.006, 0.009, 0.022) + SkyFogColor * 0.036;
    col = mix(col, reflCol, mirror);

    // Temporal dither to eliminate 8-bit banding in dark gradients
    float dither = (hash13(vec3(gl_FragCoord.xy, mod(t, 100.0))) - 0.5) / 255.0;
    fragColor = vec4(max(col + dither, 0.0), 1.0);
}
