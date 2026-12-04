#version 150

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform float Time;
uniform float UseSceneDepth;
uniform vec2 DepthScale;
in vec2 field;
in vec4 material;
out vec4 fragColor;

const float TAU = 6.28318530718;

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

float polarTurbulence(float angle, float rise, float freq, float seed) {
    vec2 ring = vec2(cos(angle), sin(angle)) * freq;
    float n1 = vnoise(ring + vec2(seed * 7.3, rise));
    float n2 = vnoise(ring * 2.15 + vec2(-seed * 4.7, rise * 1.95 + n1 * 1.1));
    return (n1 * 0.62 + n2 * 0.38) * 2.0 - 1.0;
}

void main() {
    vec2 size = vec2(textureSize(SceneColor, 0));
    vec2 pixel = gl_FragCoord.xy;
    vec2 uv = pixel / size;

    if (UseSceneDepth > 0.75) {
        vec2 depthUv = clamp(uv * DepthScale, vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv).r;
        if (gl_FragCoord.z > sceneZ + 0.000015) discard;
    }

    // -----------------------------------------------------------------------
    // Branch B (material.g > 0.5): SIPHON — Liquid-Arcane Whirlpool Floor Refraction
    //   field = rotating polar-cartesian (x, z) in [-1..1]^2
    // -----------------------------------------------------------------------
    if (material.g > 0.5) {
        vec2 p = field;
        float r = length(p);
        if (r < 0.04 || r > 0.99) discard;

        float t = Time * 0.05;
        float logR = log(max(r, 0.04));
        float ang = atan(p.y, p.x);
        float swirl = sin(ang * 3.0 - logR * 5.5 - t * 2.4 + material.r * 14.0)
                    + 0.45 * sin(ang * 5.0 - logR * 9.0 + t * 1.8);

        // Strongest liquid-lens bend around the sunken funnel shoulder, fading cleanly to zero at rim
        float mask = smoothstep(0.05, 0.22, r) * (1.0 - smoothstep(0.55, 0.98, r)) * material.a;
        if (mask < 0.006) discard;

        // Tangential + inward pull liquid-lens refraction bending underlying blocks into the whirlpool!
        vec2 tang = vec2(-p.y, p.x) / max(r, 0.04);
        vec2 rad  = p / max(r, 0.04);
        vec2 disp = (tang * (1.85 + 1.05 * swirl) - rad * (0.75 + 0.55 * swirl)) * (4.8 * mask);
        vec2 bentUv = clamp((pixel + disp) / size, vec2(0.001), vec2(0.999));
        if (UseSceneDepth > 0.25) {
            float bentZ = texture(SceneDepth, clamp(bentUv * DepthScale, vec2(0.0), vec2(1.0))).r;
            if (bentZ < gl_FragCoord.z - 0.00025) bentUv = uv;
        }

        vec3 base = texture(SceneColor, uv).rgb;
        vec3 bent = texture(SceneColor, bentUv).rgb;
        // Deep ocean-teal aquatic absorption tint inside the refracted basin (analogous blue-teal depth)
        vec3 tinted = mix(bent, bent * vec3(0.64, 0.92, 1.02), mask * 0.44);
        fragColor = vec4(mix(base, tinted, min(0.84, mask * 0.98)), 1.0);
        return;
    }

    // -----------------------------------------------------------------------
    // Branch A (material.g <= 0.5): AURA — Buoyant Flame Heat-Haze Distortion
    //   Warps background environment & entities seen through and above the flames!
    //   g < 0.12  -> Tall rising convection plume curtain
    //   g >= 0.12 -> Flared overhead thermal shimmer band over the flame bed
    // -----------------------------------------------------------------------
    float angle = field.x * TAU;
    float h = clamp(field.y, 0.0, 1.0);
    float isCanopy = step(0.12, material.g);
    float t = Time * 0.05;
    float seed = material.r * 17.0;

    // Seamless edge envelopes (zero geometric border!)
    float envPlume  = smoothstep(0.0, 0.10, h) * (1.0 - smoothstep(0.32, 1.0, h));
    float envCanopy = smoothstep(0.0, 0.20, h) * (1.0 - smoothstep(0.55, 1.0, h));
    float env = mix(envPlume, envCanopy, isCanopy);

    // Coherent rising heat-convection eddies + multi-octave turbulence (normalized to full [-1..1] swing!)
    float rise = h * mix(6.2, 4.2, isCanopy) - t * 4.8;
    float turbX = clamp(polarTurbulence(angle, rise, 3.8, seed) * 2.25, -1.0, 1.0);
    float turbY = clamp(polarTurbulence(angle + 1.5708, rise * 1.25 + 3.1, 4.6, seed + 2.9) * 2.25, -1.0, 1.0);
    float fineRip = clamp(polarTurbulence(angle, rise * 2.20 - 1.7, 8.5, seed + 6.4) * 2.0, -1.0, 1.0);
    // Buoyant upward wave shimmer that clearly bends brick lines, silhouettes & entities behind the flames
    float waveX = sin(rise * 2.4 + cos(angle * 3.0 + seed) * 2.6 + turbX * 2.2);
    float waveY = cos(rise * 1.9 - sin(angle * 4.0 - seed) * 2.2 + turbY * 2.0);

    // Flame-synchronized heat intensity pulses around the ring
    float thermalMod = 0.74 + 0.26 * smoothstep(-0.5, 0.7, polarTurbulence(angle, -t * 1.8, 2.8, seed + 1.1));
    float pressure = env * thermalMod * material.a;
    if (pressure < 0.008) discard;

    // Resolution-proportional pixel displacement: crisp buoyant shimmer rising off flames, gentler on ground canopy
    float resScale = clamp(size.y / 1080.0, 0.55, 2.25);
    float strength = mix(13.8, 7.2, isCanopy) * resScale * pressure;
    vec2 disp = vec2(
            waveX * 0.58 + turbX * 0.42 + fineRip * 0.24,
            waveY * 0.36 + turbY * 0.30 + fineRip * 0.16
    ) * strength;

    vec2 bentUv = clamp((pixel + disp) / size, vec2(0.002), vec2(0.998));
    // Subtle optical heat dispersion (tiny warm R/B channel micro-split strictly proportional to peak shimmer)
    vec2 chromaOff = disp * (0.14 / max(length(disp), 0.001)) * 1.6 * resScale * pressure;
    vec2 uvR = clamp(bentUv + chromaOff / size, vec2(0.002), vec2(0.998));
    vec2 uvB = clamp(bentUv - chromaOff / size, vec2(0.002), vec2(0.998));
    if (UseSceneDepth > 0.25) {
        float minBgZ = gl_FragCoord.z - 0.00025;
        if (texture(SceneDepth, clamp(bentUv * DepthScale, vec2(0.0), vec2(1.0))).r < minBgZ) bentUv = uv;
        if (texture(SceneDepth, clamp(uvR * DepthScale, vec2(0.0), vec2(1.0))).r < minBgZ) uvR = bentUv;
        if (texture(SceneDepth, clamp(uvB * DepthScale, vec2(0.0), vec2(1.0))).r < minBgZ) uvB = bentUv;
    }

    vec3 bent = vec3(
            texture(SceneColor, uvR).r,
            texture(SceneColor, bentUv).g,
            texture(SceneColor, uvB).b
    );

    // Subtle scorching mirage sheen right near the flame core, pure clear refractive air rising above
    float coreHeat = (1.0 - smoothstep(0.0, 0.48, h)) * (1.0 - isCanopy) * pressure;
    float shimmerCrest = pow(clamp(abs(waveX * turbX), 0.0, 1.0), 1.6) * pressure;
    bent = mix(bent, bent * vec3(1.08, 1.01, 0.91) + vec3(0.045, 0.018, 0.0), clamp(coreHeat * 0.48 + shimmerCrest * 0.14, 0.0, 0.55));

    // Smooth edge fade to 0 at boundary, reaching 1.0 inside core so warped background has ZERO double-vision ghosting!
    float outAlpha = smoothstep(0.0, 0.16, pressure);
    fragColor = vec4(bent, outAlpha);
}
