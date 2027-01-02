#version 150

// Same world ray as island_sky.fsh. Only the terrain depth attachment is sampled.
const vec3 KEY = vec3(0.298368, 0.513285, 0.804683);
uniform sampler2D TerrainDepth;
uniform vec3 Eye;
uniform vec3 RightDir;
uniform vec3 UpDir;
uniform vec3 ForwardDir;
uniform vec3 Frustum; // xy: tan(half FOV), z: -1 silhouette, 0 base terrain, 1 composite
uniform vec3 DepthParams;
uniform vec3 Viewport;
in vec2 vScreen;
out vec4 fragColor;

float linearDepth(float depth) {
    return DepthParams.y / min(-1e-7, 2.0 * depth - 1.0 + DepthParams.x);
}

// Window depth is affine on a projected plane, unlike eye-space distance.
// Use the closer neighbour to stay on the face at a real depth discontinuity.
float faceSlope(float forward, float backward) {
    return abs(forward) < abs(backward) ? forward : -backward;
}

// Sample the open spaces along the projection of the incident light.
// The silhouettes in the depth attachment come from the actual world.
float morningLight(vec2 uv, vec3 ray, float dist) {
    vec3 dir = normalize(ray);
    float separation = length(dir - KEY);
    float power = smoothstep(0.625, 1.0, dot(dir, KEY));
    power *= smoothstep(34.0, 125.0, dist) * smoothstep(0.20, 1.0, DepthParams.z);
    power *= smoothstep(0.03, 0.23, dir.y) * (1.0 - smoothstep(0.35, 0.88, dir.y));
    power *= smoothstep(0.138, 0.31, separation) * (1.0 - smoothstep(0.32, 0.72, separation));
    // Above the low banks there is very little suspended mist. Without
    // this falloff an unobstructed view from the crown lights up the sky.
    power *= 1.0 - smoothstep(78.0, 146.0, Eye.y);
    if (power < 0.002) return 0.0;
    vec2 scale = Viewport.xy * vec2(textureSize(TerrainDepth, 0));
    vec2 axis = vec2(dot(RightDir, KEY), dot(UpDir, KEY))
              - Frustum.xy * vScreen * dot(ForwardDir, KEY);
    vec2 stepUV = 0.5 * axis * scale / Frustum.xy;
    float jitter = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(0.06711,0.00584))));
    float vis = 0.0;
    for (int i=0; i<18; ++i) {
        float s = (float(i) + jitter) / 18.0;
        vec2 p = uv + stepUV * (0.135 + 0.415*s);
        vec2 edge = min(p, scale-p) / scale;
        float sampleDepth = texture(TerrainDepth, clamp(p,vec2(0.0),scale)).r;
        vis += step(0.999999, sampleDepth) * smoothstep(0.0,0.055,min(edge.x,edge.y));
    }
    return power * smoothstep(0.1, 0.96, vis/18.0);
}

// Diffuse light spilling onto a real silhouette. Probe only neighbouring
// directions with visible sky, never the body or a hidden source behind a wall.
float limbSpill(vec2 uv, vec3 ray, float depth) {
    vec3 dir = normalize(ray);
    float d = length(dir - KEY);
    if (d > 0.355 || depth < 18.0) return 0.0;
    float fade = smoothstep(18.0, 61.0, depth) * (1.0 - smoothstep(0.23, 0.355, d));
    vec2 scale = Viewport.xy * vec2(textureSize(TerrainDepth, 0));
    vec2 r = vec2(dot(RightDir, KEY), dot(UpDir, KEY)) - Frustum.xy * vScreen * dot(ForwardDir, KEY);
    r /= max(length(r), 0.00001);
    vec2 s = vec2(-r.y, r.x);
    float amount = 0.0;
    for (int i=0; i<15; ++i) {
        float f = float(i / 5);
        float stepAngle = (float(i % 5) - 2.0) * 1.01;
        vec2 o = (r * cos(stepAngle) + s * sin(stepAngle)) * (0.004 + f * 0.008 + f * f * 0.003);
        vec2 p = uv + o * 0.5 * scale / Frustum.xy;
        if (any(lessThan(p, vec2(0.0))) || any(greaterThan(p, scale))) continue;
        if (textureLod(TerrainDepth, p, 0.0).r >= 0.999999) {
            float a = length(normalize(ray + RightDir * o.x + UpDir * o.y) - KEY);
            float glow = smoothstep(0.087, 0.102, a) * exp(-max(0.0, a - 0.0915) * 13.0);
            amount += glow * (1.0 - 0.225 * f);
        }
    }
    return fade * min(0.46, amount * 0.104);
}

void main() {
    vec2 uv = gl_FragCoord.xy * Viewport.xy;
    vec2 xy = Frustum.xy * vScreen;
    vec3 ray = ForwardDir + RightDir * xy.x + UpDir * xy.y;
    if (Frustum.z < 0.0 && dot(normalize(ray), KEY) < 0.936) discard;
    float d = texture(TerrainDepth, uv).r;
    float z = linearDepth(d);
    float nearby = 1.0 - smoothstep(225.0, 285.0, length(Eye.xz));
    float spill = 0.0;
    if (Frustum.z != 0.0 && d < 0.999999)
        spill = limbSpill(uv, ray, z) * nearby;
    const vec3 amber = vec3(1.0, 0.765, 0.502);
    if (Frustum.z < 0.0) {
        if (spill < 0.002) discard;
        fragColor = vec4(amber, spill);
        return;
    }
    float beams = morningLight(uv, ray, z) * nearby;
    if (d >= 0.999999) {
        if (beams < 0.002) discard;
        fragColor = vec4(1.0, 0.84, 0.54, 0.335 * beams);
        return;
    }
    vec3 rel = ray * z;
    vec3 pos = Eye + rel;
    float dist = length(rel);
    float city = (1.0 - smoothstep(225.0, 274.0, length(pos.xz))) *
                 (1.0 - smoothstep(246.0, 300.0, length(Eye.xz)));
    city *= smoothstep(1.2, 9.0, dist) * smoothstep(-20.0, 18.0, pos.y);
    // A distant block already carries terrain fog. Continue the blue air
    // into the seaward silhouettes without darkening the nearby streets.
    float beyond = smoothstep(0.71, 1.01, length(rel.xz) / Viewport.z) * nearby;
    float coast = 0.0;
    vec3 coastTint = vec3(0.0);
    if (beyond > 0.002) {
        float away = -dot(normalize(ray.xz), normalize(KEY.xz));
        float low = smoothstep(0.02, 0.43, -normalize(ray).y);
        coastTint = mix(vec3(0.134, 0.288, 0.525), vec3(0.031, 0.111, 0.216), low);
        coast = beyond * smoothstep(-0.52, 0.72, away) * mix(0.64, 0.945, low);
    }
    if (city < 0.001) {
        if (coast < 0.002) discard;
        fragColor = vec4(coastTint, coast);
        return;
    }

    vec2 texel = 1.0 / vec2(textureSize(TerrainDepth,0));
    vec2 dx = vec2(texel.x, 0.0), dy = vec2(0.0, texel.y);
    float l = textureLod(TerrainDepth, uv - dx, 0.0).r - d;
    float r = textureLod(TerrainDepth, uv + dx, 0.0).r - d;
    float b = textureLod(TerrainDepth, uv - dy, 0.0).r - d;
    float t = textureLod(TerrainDepth, uv + dy, 0.0).r - d;
    vec2 slope = vec2(faceSlope(r, l), faceSlope(t, b));
    float dz = -2.0 * z * z / DepthParams.y;
    vec3 tx = RightDir * (2.0 * Frustum.x * texel.x * z) + ray * (slope.x * dz);
    vec3 ty = UpDir * (2.0 * Frustum.y * texel.y * z) + ray * (slope.y * dz);
    vec3 normal = normalize(cross(tx, ty));
    // Direct light follows the eclipse. A diffuse western fill keeps the
    // opposite stonework readable without casting another set of rays.
    vec3 sun = KEY;
    vec2 east = vec2(dot(RightDir - xy.x * ForwardDir, sun),
                     dot(UpDir - xy.y * ForwardDir, sun));
    vec2 offset = east / max(0.1, length(east));
    float unit = max(0.04, z * 2.0 * Frustum.y * dy.y);
    // Subtract the depth of this face at the actual nearest texel. Comparing
    // to d directly turns every 1-to-2-pixel step into a stripe on flat paving.
    vec2 nearTap = round(offset * 1.6);
    vec2 farTap = round(offset * 6.0);
    float nearDiff = textureLod(TerrainDepth, uv + nearTap * texel, 0.0).r - d;
    float farDiff = textureLod(TerrainDepth, uv + farTap * texel, 0.0).r - d;
    float ridge = smoothstep(unit * 1.4, unit * 4.5, (nearDiff - dot(slope, nearTap)) * dz);
    float shade = smoothstep(unit * 3.0, unit * 10.0, (dot(slope, farTap) - farDiff) * dz);
    float facing = max(0.0, dot(normal, sun));
    float fill = max(0.0, dot(normal, normalize(vec3(0.81, 0.51, -0.325))));
    float sky = mix(0.16, 1.0, smoothstep(0.0, 0.8, DepthParams.z));
    float open = mix(sky, 1.0, smoothstep(24.0, 92.0, dist));
    float light = (0.32 * facing * facing + 0.23 * fill * fill + 0.202 * ridge) * (1.0 - 0.70 * shade);
    light *= open * (1.0 - 0.78 * smoothstep(0.72, 1.10, length(rel.xz) / Viewport.z));

    // Aerial perspective is strongest between the lower terraces. Retain
    // amber highlights in the crown and detail in the near slate roofs.
    float heightFade = 1.0 - smoothstep(42.0, 160.0, pos.y);
    float haze = (0.012 + 0.113 * heightFade) * smoothstep(30.0, 171.0, dist);
    haze *= mix(1.15, 0.72, Frustum.z);
    float bounce = 0.021 * open * max(0.0, 0.45 + 0.55 * normal.y);
    float warm = open * (1.0 - smoothstep(26.0, 72.0, dist)) * 0.065;
    warm *= (0.55 + 0.45 * normal.y) * (1.0 - 0.7 * shade);
    light += warm;
    haze += 0.172 * (1.0 - smoothstep(25.0, 66.0, pos.y)) * smoothstep(73.0, 130.0, dist)
            * (1.0 - smoothstep(78.0, 146.0, Eye.y));
    float shaft = 0.405 * beams;
    float rim = smoothstep(0.73, 0.983, dot(normalize(ray),KEY));
    light += open * rim * ridge * 0.11 * smoothstep(55.0, 155.0, dist);
    // Keep the recessed sides of distant vaults blue when the view
    // distance is short and the external pack has already fogged the stone.
    float farCity = (1.0 - smoothstep(200.0, 291.0, Viewport.z)) * Frustum.z;
    float pier = smoothstep(0.72, 1.0, dist / Viewport.z) * (1.0 - smoothstep(1.13, 1.35, dist / Viewport.z));
    float cool = farCity * pier * smoothstep(0.42, 1.0, shade + max(0.0, -normal.y) + max(0.0, -normal.x))
            * (1.0 - ridge) * 0.18;
    float alpha = light + haze + bounce + shaft + cool;
    vec3 col = (vec3(1.0, 0.79, 0.459) * light + vec3(1.0, 0.791, 0.48) * shaft +
                vec3(0.734, 0.778, 0.945) * (haze + bounce) + vec3(0.166,0.206,0.333) * cool) / max(0.0001, alpha);
    float body = city * min(0.73, alpha) * (1.0 - spill);
    vec3 base = (col * body + amber * spill) * (1.0 - coast);
    float opacity = (body + spill) * (1.0 - coast) + coast;
    fragColor = vec4((base + coastTint * coast) / max(opacity, 0.0001), opacity);
}
