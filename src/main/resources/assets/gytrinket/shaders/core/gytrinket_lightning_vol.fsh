#version 150

in vec3 relPos;
flat in vec4 vSegStartRad; // xyz = segStart (cam-relative), w = radiusStart
flat in vec4 vSegEndRad;   // xyz = segEnd   (cam-relative), w = radiusEnd
flat in vec4 vSegParams;   // x = alpha, y = heat, z = glowRange, w = noiseSeed
flat in vec4 vSegMeta;     // x = boltFracA, y = boltFracB, z = coolFade, w = branchDepth

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D SceneDepth;
uniform vec2 ViewportSize;
uniform float Time;
uniform float UseSceneDepth;
uniform vec2 DepthScale;

out vec4 fragColor;

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

// Piecewise-linear jagged 1D noise (angular micro-kinks instead of soft sine waves)
float jagNoise1D(float x) {
    float i = floor(x);
    float f = fract(x);
    return mix(hash11(i), hash11(i + 1.0), f);
}

float electricCrackle(float u, float seed, float timeStep) {
    float n1 = jagNoise1D(u * 26.0 + seed * 37.1 + timeStep * 3.7) - 0.5;
    float n2 = jagNoise1D(u * 61.0 - seed * 61.7 + timeStep * 7.9) - 0.5;
    return n1 * 0.65 + n2 * 0.35;
}

void main() {
    vec3 ray = normalize(relPos);
    vec3 segA = vSegStartRad.xyz;
    vec3 segB = vSegEndRad.xyz;
    vec3 axis = segB - segA;

    // Analytical closest point between camera ray (origin -> ray) and 3D segment [segA, segB]
    vec3 projA = segA - ray * dot(segA, ray);
    vec3 projAxis = axis - ray * dot(axis, ray);
    float denom = dot(projAxis, projAxis);
    float along = denom > 1e-8 ? clamp(-dot(projA, projAxis) / denom, 0.0, 1.0) : 0.5;

    vec3 center = mix(segA, segB, along);
    float depthAlongRay = dot(center, ray);
    if (depthAlongRay <= 0.02) discard;

    vec3 offsetVec = projA + along * projAxis;
    float rawDist = length(offsetVec);

    float radius = mix(vSegStartRad.w, vSegEndRad.w, along);
    float alpha = vSegParams.x;
    float heat = vSegParams.y;
    float glowRange = max(vSegParams.z, 0.05);
    float seed = vSegParams.w;
    float boltU = mix(vSegMeta.x, vSegMeta.y, along);
    float coolFade = vSegMeta.z;

    // Exact 3D depth occlusion against world terrain/entities (works identically in Vanilla & Iris)
    if (UseSceneDepth > 0.5) {
        vec3 depthSamplePos = center - ray * min(radius * 1.25, depthAlongRay * 0.35);
        vec4 clipPos = ProjMat * ModelViewMat * vec4(depthSamplePos, 1.0);
        if (clipPos.w <= 0.0) discard;
        float boltDepth = (clipPos.z / clipPos.w) * 0.5 + 0.5;
        vec2 depthUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv * DepthScale).r;
        if (boltDepth > sceneZ + 0.000045) discard;
    }

    // Endpoint-pinned high-voltage micro-crackle (strictly 0 at along=0 and along=1 => 100% seamless joints)
    float pin = 4.0 * along * (1.0 - along);
    float timeStep = floor(Time * 1.8);
    float segLen = length(axis);
    float crackle = electricCrackle(boltU, seed, timeStep);
    vec3 sideVec = cross(ray, axis);
    float sideLen = length(sideVec);
    float distToAxis = rawDist;
    if (sideLen > 1e-4 && pin > 0.001) {
        vec3 sideDir = sideVec / sideLen;
        float signedSide = dot(offsetVec, sideDir);
        float crackleAmp = min(segLen * 0.044, max(radius * 1.45, 0.075)) * pin;
        float shiftedSide = signedSide - crackle * crackleAmp;
        float ortho = sqrt(max(rawDist * rawDist - signedSide * signedSide, 0.0));
        distToAxis = sqrt(shiftedSide * shiftedSide + ortho * ortho);
    }

    // Subtle organic plasma pinch-and-swell along the channel (also pinned at joints)
    float widthPulse = 1.0 + 0.20 * (jagNoise1D(boltU * 38.0 + seed * 19.3 + timeStep * 2.1) - 0.5) * pin;
    float localRadius = radius * widthPulse;

    // Continuous plasma current energy variation along boltU (organic incandescent knots, never tied to joints)
    float energyVar = 0.86 + 0.14 * jagNoise1D(boltU * 19.0 + seed * 53.1 + timeStep * 1.3);

    // Pixel-coverage AA: preserves razor-sharp continuous thin branches even 40+ blocks away
    float pixelWorld = max(fwidth(rawDist), depthAlongRay * 0.00105);
    float effRadius = max(localRadius, pixelWorld * 0.62);
    float coverage = clamp(localRadius / effRadius, 0.44, 1.0);
    float aa = max(pixelWorld * 0.68, 0.0007);

    // Organic electric breakup during late cooling decay (continuous in boltU across joints)
    float breakup = 1.0;
    if (coolFade > 0.50) {
        float late = (coolFade - 0.50) / 0.50;
        float wisp = jagNoise1D(boltU * 26.0 + seed * 43.7) * 0.65
                   + jagNoise1D(boltU * 58.0 - seed * 13.1) * 0.35;
        breakup = smoothstep(late * 0.70 - 0.16, late * 0.70 + 0.24, wisp);
    }
    float effAlpha = clamp(alpha * breakup * energyVar, 0.0, 1.0);
    if (effAlpha < 0.003) discard;

    // 1) Razor-sharp plasma core (blinding white-hot spine + electric ice-cyan core body)
    float coreMask = (1.0 - smoothstep(effRadius - aa, effRadius + aa * 1.15, distToAxis)) * coverage;
    float spineMask = 1.0 - smoothstep(0.0, effRadius * 0.82 + aa, distToAxis);
    float whiteCore = clamp(coreMask * (0.58 + 0.42 * spineMask) * heat * effAlpha, 0.0, 1.0);
    float cyanCore  = clamp(coreMask * effAlpha, 0.0, 1.0);

    // 2) Tight electric-cyan inner corona + wide atmospheric sky-illuminating bloom
    float edge = max(distToAxis - effRadius * 0.60, 0.0);
    float boxWindow = 1.0 - smoothstep(glowRange * 0.56, glowRange, edge);
    if (boxWindow <= 0.0005 && cyanCore <= 0.0005) discard;

    float innerSigma = max(effRadius * 2.6, glowRange * 0.15);
    float outerSigma = max(glowRange * 0.38, 0.055);

    float innerCorona = clamp(exp(-edge / innerSigma) * boxWindow * effAlpha * (0.74 + 0.26 * heat), 0.0, 1.0);
    float outerBloom  = clamp(exp(-edge / outerSigma) * boxWindow * effAlpha * (0.62 + 0.38 * heat), 0.0, 1.0);

    // Written under GL_MAX into the offscreen field buffer:
    // max(f(d_1), f(d_2)) == f(min(d_1, d_2)) => exact seamless SDF union with ZERO joint bright spots!
    fragColor = vec4(whiteCore, cyanCore, sqrt(innerCorona), sqrt(outerBloom));
}
