#version 150

in vec2 texCoord;
in vec3 viewPos;

uniform mat4 InvModelViewMat;
uniform mat4 InvProjMat;
uniform sampler2D SceneDepth;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;
uniform vec2 DepthScale;

uniform vec3 ExplosionCenter;
uniform float MaxExtent;
uniform float BlastRadius;
uniform float Progress;
uniform float Seed;
uniform float DetailScale;

out vec4 fragColor;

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

// Deterministic 3D orthonormal basis from per-explosion seed
void buildSeedBasis(float seed, out vec3 u, out vec3 v, out vec3 w) {
    float a1 = seed * 6.2831853;
    float a2 = fract(seed * 17.319 + 0.413) * 6.2831853;
    float z = fract(seed * 31.713 + 0.197) * 1.4 - 0.7;
    float xy = sqrt(max(1.0 - z * z, 0.0001));
    w = normalize(vec3(cos(a1) * xy, z, sin(a1) * xy));
    vec3 ref = abs(w.y) < 0.85 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 t1 = normalize(cross(ref, w));
    vec3 t2 = cross(w, t1);
    float ca = cos(a2);
    float sa = sin(a2);
    u = t1 * ca + t2 * sa;
    v = -t1 * sa + t2 * ca;
}

void main() {
    float p = clamp(Progress, 0.0, 1.0);
    if (p >= 1.0 || BlastRadius <= 1e-4) discard;

    vec3 worldPos = (InvModelViewMat * vec4(viewPos, 1.0)).xyz;
    vec3 camWorld = (InvModelViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;

    // Local space centered at explosion origin
    vec3 ro = camWorld - ExplosionCenter;
    vec3 rd = normalize(worldPos - camWorld);

    // Exact ray-AABB intersection in local space (back-face culling -> 1 evaluation per pixel)
    vec3 boxMin = vec3(-MaxExtent);
    vec3 boxMax = vec3( MaxExtent);
    vec3 safeRd = vec3(
        abs(rd.x) < 1e-6 ? (rd.x < 0.0 ? -1e-6 : 1e-6) : rd.x,
        abs(rd.y) < 1e-6 ? (rd.y < 0.0 ? -1e-6 : 1e-6) : rd.y,
        abs(rd.z) < 1e-6 ? (rd.z < 0.0 ? -1e-6 : 1e-6) : rd.z
    );
    vec3 t0v = (boxMin - ro) / safeRd;
    vec3 t1v = (boxMax - ro) / safeRd;
    vec3 tMinV = min(t0v, t1v);
    vec3 tMaxV = max(t0v, t1v);
    float tNear = max(max(tMinV.x, tMinV.y), tMinV.z);
    float tFar  = min(min(tMaxV.x, tMaxV.y), tMaxV.z);

    float tStart = max(tNear, 0.0);
    if (tFar <= tStart) discard;

    // Exact pixel-level terrain & entity occlusion (Vanilla & Iris)
    bool hasSceneDepth = false;
    float tScene = 1e9;
    if (UseSceneDepth > 0.5) {
        vec2 depthUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv * DepthScale).r;
        if (sceneZ < 0.99999) {
            vec4 clipP = vec4(depthUv * 2.0 - 1.0, sceneZ * 2.0 - 1.0, 1.0);
            vec4 viewP = InvProjMat * clipP;
            tScene = length(viewP.xyz / max(abs(viewP.w), 1e-6));
            hasSceneDepth = true;
            tFar = min(tFar, tScene);
            if (tFar <= tStart) discard;
        }
    }

    // Ray closest approach to explosion center
    float b = -dot(ro, rd);
    float roLen2 = dot(ro, ro);
    float d2 = max(roLen2 - b * b, 0.0);
    float d = sqrt(d2);

    float tClosest = clamp(b, tStart, tFar);
    float dVis = length(ro + rd * tClosest);

    // Extra attenuation when camera is inside the pulse sphere so player vision stays completely clear
    float camDist = sqrt(roLen2);
    float insideScale = mix(0.45, 1.0, smoothstep(0.0, BlastRadius * 0.65, camDist));

    // ===== Nova Drift Warm Thermal Pulse Palette =====
    vec3 colWhite   = vec3(1.00, 0.98, 0.88);
    vec3 colSolar   = vec3(1.00, 0.86, 0.36);
    vec3 colAmber   = vec3(1.00, 0.58, 0.16);
    vec3 colOrange  = vec3(0.98, 0.38, 0.12);
    vec3 colVermil  = vec3(0.90, 0.18, 0.05);
    vec3 colCrimson = vec3(0.72, 0.08, 0.08);

    // Immediate monotonic decay from p = 0 (starts sharpest/highest at impact, immediately drops off)
    float decayMain  = pow(1.0 - p, 1.55);
    float decayInner = pow(1.0 - p, 2.30);
    float decayFlash = pow(max(1.0 - p / 0.28, 0.0), 2.10);

    // ===== Layer 1: Primary Hollow 3D Spherical Pulse Shell (clear center, crisp readable outer rim) =====
    float pulseEase = 1.0 - pow(1.0 - p, 2.9);
    float rPulse = BlastRadius * (0.24 + 0.76 * pulseEase);
    // Thin hollow shell: center stays clear so mobs/projectiles inside are always readable
    float rPulseIn = rPulse * mix(0.80, 0.95, p);

    vec3 rgb = vec3(0.0);
    float alpha = 0.0;

    float cPulse = shellChord(b, d2, rPulseIn, rPulse, tStart, tFar);
    if (cPulse > 0.0) {
        float rho = d / max(rPulse, 1e-4);
        // Grazing-angle optical thickness naturally spikes right along the spherical silhouette edge
        float optDepth = 1.0 - exp(-cPulse / max(rPulse * 0.36, 0.03));

        // Crisp outer rim definition vs ultra-clear interior
        float rimFocus = pow(clamp(rho, 0.0, 1.0), 4.2);
        float crispBand = smoothstep(0.84, 0.96, rho);
        float edgeAA = smoothstep(1.0, 0.965, rho);

        // Thermal cooling along the pulse: bright golden-orange at impact -> vermilion-crimson as it expands
        vec3 bodyCol = mix(colAmber, colCrimson, smoothstep(0.0, 0.75, p));
        vec3 edgeCol = mix(colSolar, colOrange, smoothstep(0.0, 0.55, p));
        edgeCol = mix(edgeCol, colVermil, smoothstep(0.45, 1.0, p));
        vec3 pulseCol = mix(bodyCol, edgeCol, crispBand);

        // Center stays nearly transparent (~0.03), outer rim stays clearly defined (~0.56 at p=0 -> decays immediately)
        float centerFill = 0.035 * (1.0 - p);
        float rimStrength = 0.44 * rimFocus * optDepth + 0.28 * crispBand;
        float shellA = clamp((centerFill + rimStrength) * edgeAA * decayMain * insideScale, 0.0, 0.62);

        rgb = pulseCol * (1.0 + 0.14 * crispBand) * shellA;
        alpha = shellA;
    }

    // Subtle crisp outer rim halo right outside the spherical boundary (zero center obstruction)
    if (dVis > rPulse * 0.96 && dVis < rPulse * 1.12) {
        float w = clamp(1.0 - (dVis - rPulse * 0.98) / max(rPulse * 0.14, 0.03), 0.0, 1.0);
        float halo = w * w * w * decayMain * 0.14 * insideScale;
        vec3 haloCol = mix(colOrange, colCrimson, smoothstep(0.0, 0.80, p));
        rgb += haloCol * halo;
        alpha = clamp(alpha + halo * 0.45, 0.0, 1.0);
    }

    // ===== Layer 2: Secondary Trailing Thin Inner Spherical Pulse Wave =====
    if (decayInner > 0.01) {
        float rTrail = rPulse * 0.74;
        float rTrailIn = rTrail * mix(0.84, 0.95, p);
        float cTrail = shellChord(b, d2, rTrailIn, rTrail, tStart, tFar);
        if (cTrail > 0.0) {
            float rhoT = d / max(rTrail, 1e-4);
            float rimT = smoothstep(0.82, 0.96, rhoT) * smoothstep(1.0, 0.965, rhoT);
            float trailA = clamp(rimT * 0.24 * decayInner * insideScale, 0.0, 0.28);
            vec3 trailCol = mix(colSolar, colOrange, smoothstep(0.0, 0.65, p));
            rgb = trailCol * trailA + (1.0 - trailA * 0.6) * rgb;
            alpha = clamp(trailA + (1.0 - trailA) * alpha, 0.0, 1.0);
        }
    }

    // ===== Layer 3: Brief Translucent Impact Flash Nucleus + Delicate Micro-Spikes (p < 0.28) =====
    if (decayFlash > 0.005) {
        float pF = clamp(p / 0.28, 0.0, 1.0);
        float rCore = BlastRadius * 0.28 * (1.0 - 0.65 * pF);
        float cCore = solidSphereChord(b, d2, rCore, tStart, tFar);
        if (cCore > 0.0) {
            float rhoC = d / max(rCore, 1e-4);
            float softBall = smoothstep(1.0, 0.15, rhoC);
            float coreA = clamp(softBall * 0.36 * decayFlash * insideScale, 0.0, 0.38);
            vec3 coreCol = mix(colAmber, colWhite, smoothstep(0.75, 0.0, rhoC) * (1.0 - pF * 0.6));
            rgb = coreCol * (1.05 * coreA) + (1.0 - coreA * 0.7) * rgb;
            alpha = clamp(coreA + (1.0 - coreA) * alpha, 0.0, 1.0);
        }

        // 4 delicate short-lived Nova Drift impact needles (subtle accent, never obstructive)
        float s0 = rCore * 0.55;
        float s1 = BlastRadius * (0.34 + 0.42 * (1.0 - pow(1.0 - pF, 2.0))) * (1.0 - 0.35 * pF);
        if (DetailScale > 0.005 && s1 > s0 + 0.02) {
            vec3 bu, bv, bw;
            buildSeedBasis(Seed, bu, bv, bw);
            float dRoRd = dot(ro, rd);
            float aa = max(BlastRadius * 0.006, 0.003);
            for (int k = 0; k < 4; k++) {
                vec3 dir = (k == 0) ? bw : ((k == 1) ? -bw : ((k == 2) ? bu : -bu));
                float dirDotRd = dot(rd, dir);
                float dRoDir = dot(ro, dir);
                float denom = max(1.0 - dirDotRd * dirDotRd, 1e-5);
                float s = clamp((dRoDir - dirDotRd * dRoRd) / denom, s0, s1);
                float tRay = clamp(s * dirDotRd - dRoRd, tStart, tFar);
                if (tRay <= tStart + 1e-4 || tRay >= tFar - 1e-4) continue;

                float perp = length((ro + rd * tRay) - dir * s);
                float tSp = clamp((s - s0) / max(s1 - s0, 0.001), 0.0, 1.0);
                float rad = BlastRadius * 0.018 * pow(max(1.0 - tSp, 0.0), 1.3);
                float mask = smoothstep(rad + aa, max(rad - aa, 0.0), perp);
                float cov = mask * smoothstep(0.0, 0.12, tSp) * (1.0 - tSp * 0.7) * 0.30 * decayFlash * insideScale * DetailScale;
                if (cov > 0.002) {
                    vec3 spCol = mix(colAmber, colWhite, 1.0 - tSp * 0.7);
                    rgb += spCol * cov;
                    alpha = clamp(alpha + cov * 0.65, 0.0, 1.0);
                }
            }
        }
    }

    // ===== Layer 4: Crisp Thin 3D Terrain / Entity Intersection Ring (exact blast boundary readout) =====
    if (hasSceneDepth && tScene >= tStart && tScene <= tFar + 0.02) {
        vec3 pScene = ro + rd * tScene;
        float rScene = length(pScene);
        float bandW = max(BlastRadius * 0.055, 0.055);
        float dRing = abs(rScene - rPulse);
        float seam = smoothstep(bandW, 0.0, dRing);
        seam = seam * seam * decayMain * 0.42 * insideScale;
        if (seam > 0.002) {
            vec3 seamCol = mix(colSolar, colVermil, smoothstep(0.0, 0.75, p));
            rgb += seamCol * seam;
            alpha = clamp(alpha + (1.0 - alpha) * seam * 0.75, 0.0, 1.0);
        }
    }

    if (alpha <= 0.002 && dot(rgb, rgb) <= 0.0001) discard;
    fragColor = vec4(rgb, alpha);
}
