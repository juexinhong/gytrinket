#version 150

in vec2 texCoord;
in vec3 viewPos;

uniform mat4 InvModelViewMat;
uniform mat4 InvProjMat;
uniform sampler2D SceneDepth;
uniform sampler2D SceneColor;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;
uniform vec2 DepthScale;
uniform float UseSceneColor;
uniform float DetailScale;

uniform vec3 BoxMin;
uniform vec3 BoxMax;
uniform mat4 Spine0; // [0]=head, [1]=seg2(foreFinHost), [2]=seg5, [3]=seg8(hindFinHost)
uniform mat4 Spine1; // [0]=seg12, [1]=seg16, [2]=seg21, [3]=seg26
uniform mat4 Fins0;  // [0]=foreL, [1]=foreR, [2]=hindL, [3]=hindR
uniform float AuraRadius;
uniform float Intensity;
uniform float Time;
uniform float Seed;

out vec4 fragColor;

float smin(float a, float b, float k) {
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

float sdCapsuleNode(vec3 p, vec4 a, vec4 b) {
    if (a.w <= 0.001 && b.w <= 0.001) return 1e5;
    if (a.w <= 0.001) return length(p - b.xyz) - b.w;
    if (b.w <= 0.001) return length(p - a.xyz) - a.w;
    vec3 ab = b.xyz - a.xyz;
    float abLen2 = dot(ab, ab);
    float h = abLen2 > 1e-5 ? clamp(dot(p - a.xyz, ab) / abLen2, 0.0, 1.0) : 0.0;
    float r = mix(a.w, b.w, h);
    return length(p - (a.xyz + ab * h)) - r;
}

float evalDragonSDF(vec3 p) {
    float k = 0.72;
    float d = sdCapsuleNode(p, Spine0[0], Spine0[1]);
    d = smin(d, sdCapsuleNode(p, Spine0[1], Spine0[2]), k);
    d = smin(d, sdCapsuleNode(p, Spine0[2], Spine0[3]), k);
    d = smin(d, sdCapsuleNode(p, Spine0[3], Spine1[0]), k);
    d = smin(d, sdCapsuleNode(p, Spine1[0], Spine1[1]), k);
    d = smin(d, sdCapsuleNode(p, Spine1[1], Spine1[2]), k);
    d = smin(d, sdCapsuleNode(p, Spine1[2], Spine1[3]), k);

    // Sweeping fore & hind floating fins connected smoothly to their host spine segments
    d = smin(d, sdCapsuleNode(p, Spine0[1], Fins0[0]), k);
    d = smin(d, sdCapsuleNode(p, Spine0[1], Fins0[1]), k);
    d = smin(d, sdCapsuleNode(p, Spine0[3], Fins0[2]), k);
    d = smin(d, sdCapsuleNode(p, Spine0[3], Fins0[3]), k);
    return d;
}

void main() {
    if (Intensity <= 0.005 || AuraRadius <= 0.05) discard;

    vec3 worldPos = (InvModelViewMat * vec4(viewPos, 1.0)).xyz;
    vec3 camWorld = (InvModelViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;

    vec3 ro = camWorld;
    vec3 rd = normalize(worldPos - camWorld);

    vec3 safeRd = vec3(
        abs(rd.x) < 1e-6 ? (rd.x < 0.0 ? -1e-6 : 1e-6) : rd.x,
        abs(rd.y) < 1e-6 ? (rd.y < 0.0 ? -1e-6 : 1e-6) : rd.y,
        abs(rd.z) < 1e-6 ? (rd.z < 0.0 ? -1e-6 : 1e-6) : rd.z
    );
    vec3 t0v = (BoxMin - ro) / safeRd;
    vec3 t1v = (BoxMax - ro) / safeRd;
    vec3 tMinV = min(t0v, t1v);
    vec3 tMaxV = max(t0v, t1v);
    float tNear = max(max(tMinV.x, tMinV.y), tMinV.z);
    float tBoxFar = min(min(tMaxV.x, tMaxV.y), tMaxV.z);

    float tStart = max(tNear, 0.0);
    if (tBoxFar <= tStart) discard;

    vec2 screenUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
    bool hasSceneDepth = false;
    float tScene = 1e9;
    float tFar = tBoxFar;
    if (UseSceneDepth > 0.5) {
        float sceneZ = texture(SceneDepth, screenUv * DepthScale).r;
        if (sceneZ < 0.99999) {
            vec4 clipP = vec4(screenUv * 2.0 - 1.0, sceneZ * 2.0 - 1.0, 1.0);
            vec4 viewP = InvProjMat * clipP;
            tScene = length(viewP.xyz / max(abs(viewP.w), 1e-6));
            hasSceneDepth = true;
            tFar = min(tFar, tScene);
            if (tFar <= tStart) discard;
        }
    }

    // Do NOT brighten or haze pixels belonging to the dragon's own 3D model surface;
    // only illuminate the surrounding air and nearby environment surfaces (terrain, walls, pillars, entities).
    float dSurf = 1e5;
    float envSurfaceMask = 1.0;
    if (hasSceneDepth && tScene >= tStart && tScene <= tBoxFar + 0.35) {
        vec3 pScene = ro + rd * tScene;
        dSurf = evalDragonSDF(pScene);
        envSurfaceMask = smoothstep(0.65, 1.35, dSurf);
        if (envSurfaceMask <= 0.002) {
            discard;
        }
    }

    // Restrained light-blue (浅蓝色) volumetric light palette
    vec3 colInner = vec3(0.56, 0.85, 1.00);
    vec3 colMid   = vec3(0.34, 0.72, 1.00);
    vec3 colOuter = vec3(0.16, 0.50, 0.94);

    // Gently reduce glare if camera is directly inside the dragon's body
    float dCam = evalDragonSDF(ro);
    float camScale = mix(0.42, 1.0, smoothstep(-0.6, 2.8, dCam));

    // Adaptive sphere-traced volumetric integration along [tStart, tFar]
    float span = tFar - tStart;
    int maxSteps = int(mix(18.0, 28.0, DetailScale));
    float baseStep = clamp(span / float(maxSteps), 0.26, 1.10);
    float jitter = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233)) + Seed * 47.0) * 43758.5453);

    vec3 volAccumRgb = vec3(0.0);
    float volWeight = 0.0;
    float t = tStart + jitter * min(baseStep * 0.5, span * 0.25);

    for (int i = 0; i < 32; i++) {
        if (i >= maxSteps || t >= tFar) break;
        vec3 p = ro + rd * t;
        float d = evalDragonSDF(p);

        if (d >= AuraRadius) {
            float jump = max(baseStep, d - AuraRadius * 0.85);
            t += jump;
            continue;
        }

        float stepSz = clamp(baseStep * 0.78, 0.22, min(0.75, AuraRadius * 0.25));
        float dt = min(stepSz, tFar - t);
        if (dt <= 1e-4) break;

        float u = clamp(d / AuraRadius, 0.0, 1.0);
        float fall = 1.0 - u;
        float coreBoost = d < 0.0 ? 0.85 : (fall * fall * exp(-u * 2.15));
        float wave = 0.93 + 0.07 * sin(p.x * 0.35 + p.y * 0.28 - p.z * 0.35 - Time * 2.0 + Seed * 6.28318);
        float dens = coreBoost * wave * (dt / max(AuraRadius, 0.5));

        vec3 sampleCol = mix(colInner, colMid, smoothstep(0.0, 0.42, u));
        sampleCol = mix(sampleCol, colOuter, smoothstep(0.38, 1.0, u));

        volAccumRgb += sampleCol * dens;
        volWeight += dens;
        t += dt;
    }

    vec3 volRgb = vec3(0.0);
    if (volWeight > 1e-5) {
        vec3 avgCol = volAccumRgb / volWeight;
        float optical = 1.0 - exp(-volWeight * 0.52 * Intensity * camScale);
        volRgb = avgCol * (optical * 0.24 * envSurfaceMask);
    }

    // Cast light-blue volumetric bounce illumination onto surrounding environment (ground, walls, pillars)
    vec3 envLitRgb = vec3(0.0);
    float envReach = AuraRadius * 1.05;
    if (hasSceneDepth && dSurf < envReach && envSurfaceMask > 0.002) {
        float uEnv = clamp((dSurf - 0.65) / max(envReach - 0.65, 0.5), 0.0, 1.0);
        float envProx = exp(-uEnv * 2.35) * smoothstep(1.0, 0.0, uEnv) * envSurfaceMask;

        if (UseSceneColor > 0.5) {
            vec3 sceneCol = texture(SceneColor, screenUv).rgb;
            float luma = dot(sceneCol, vec3(0.299, 0.587, 0.114));
            float headroom = 1.0 - 0.60 * smoothstep(0.60, 1.00, luma);
            // Albedo-modulated light-blue illumination + gentle sky-blue bounce on dark night ground
            vec3 albedoBounce = sceneCol * vec3(0.44, 0.78, 1.12) * (envProx * 0.42 * Intensity * headroom * camScale);
            vec3 darkGroundFill = vec3(0.22, 0.56, 0.94) * (envProx * 0.085 * Intensity * headroom * camScale);
            envLitRgb = albedoBounce + darkGroundFill;
        } else {
            envLitRgb = vec3(0.32, 0.68, 0.98) * (envProx * 0.14 * Intensity * camScale);
        }
    }

    vec3 outRgb = volRgb + envLitRgb;
    if (dot(outRgb, outRgb) <= 0.00001) discard;
    fragColor = vec4(outRgb, 0.0);
}
