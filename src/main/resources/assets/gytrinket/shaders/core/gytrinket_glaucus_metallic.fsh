#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform vec3 Light0_Direction;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec4 vertexColor;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;
in vec3 worldPos;
in vec3 worldNormal;

out vec4 fragColor;

vec3 acesFilmic(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    vec4 tex = texture(Sampler0, texCoord0);
    if (tex.a < 0.1) {
        discard;
    }

    vec3 raw = tex.rgb;
    float maxC = max(raw.r, max(raw.g, raw.b));
    float minC = min(raw.r, min(raw.g, raw.b));
    float sat = maxC > 1e-4 ? (maxC - minC) / maxC : 0.0;
    float luma = dot(raw, vec3(0.2126, 0.7152, 0.0722));

    // Only true pure-white dorsal crystal blocks (>0.92 across all channels) stay bright white;
    // pale-cyan outer armor plates (e.g. RGB 192..224,240,240) are mapped into cool titanium-gray metal!
    float pureWhiteCore = smoothstep(0.92, 0.97, minC) * smoothstep(0.10, 0.03, sat);
    float cobaltGroove = smoothstep(0.55, 0.85, sat) * smoothstep(0.55, 0.18, luma) * smoothstep(0.35, 0.65, raw.b);

    // Calibrated cool gunmetal/titanium steel base (matches Solas cool-gray metal ~151,157,175, never washed white)
    float steelVal = 0.26 + 0.34 * pow(max(luma, 0.001), 0.85);
    vec3 coolSteel = vec3(steelVal) * vec3(0.87, 0.91, 1.00);

    float keepHue = mix(0.14, 0.45, cobaltGroove);
    vec3 rawAtten = raw * vec3(0.58, 0.58, 0.60);
    vec3 armorSrgb = mix(coolSteel, rawAtten, keepHue);
    vec3 baseSrgb = mix(armorSrgb, vec3(0.82, 0.90, 0.96), pureWhiteCore);

    vec3 albedoLin = pow(clamp(baseSrgb, 0.004, 1.0), vec3(2.2));

    // World-space surface normal & view vector
    float nLen = length(worldNormal);
    vec3 N = nLen > 1e-4 ? (worldNormal / nLen) : vec3(0.0, 1.0, 0.0);
    if (!gl_FrontFacing) {
        N = -N;
    }
    vec3 V = normalize(-worldPos);
    float NdotV = max(dot(N, V), 0.001);

    // Single dominant elevated sun-key light for strong light/shadow sculpting ("有明有暗")
    vec3 keyDir = normalize(vec3(0.42, 0.80, 0.42));
    if (dot(Light0_Direction, Light0_Direction) > 0.01) {
        keyDir = normalize(mix(keyDir, normalize(Light0_Direction), 0.30));
    }

    float NdotL = dot(N, keyDir);
    float keyDiff = pow(max(NdotL, 0.0), 0.95);

    // Calibrated linear hemisphere ambient: cool sky above, deep slate gunmetal below
    float hemi = N.y * 0.5 + 0.5;
    vec3 skyAmb = vec3(0.22, 0.25, 0.32);
    vec3 groundAmb = vec3(0.09, 0.105, 0.14);
    vec3 hemiAmb = mix(groundAmb, skyAmb, smoothstep(0.05, 0.95, hemi));

    // Brushed metallic Fresnel & tight specular highlights
    float metalness = mix(0.70, 0.15, pureWhiteCore);
    vec3 F0 = mix(vec3(0.04), clamp(albedoLin * 1.12, 0.05, 0.52), metalness);
    vec3 fresnel = F0 + (1.0 - F0) * pow(1.0 - NdotV, 4.0);

    vec3 H = normalize(keyDir + V);
    float NdotH = max(dot(N, H), 0.0);
    float specMask = smoothstep(-0.05, 0.22, NdotL);
    float specTight = pow(NdotH, 48.0) * 0.85;
    float specBroad = pow(NdotH, 10.0) * 0.14;
    vec3 specTint = mix(vec3(1.0), clamp(albedoLin * 1.70 + 0.18, 0.0, 1.0), metalness);
    vec3 directSpec = (specTight + specBroad) * specTint * specMask;

    // Grounded cool-steel environment reflection (properly scaled in linear space so metal stays cool gray)
    vec3 R = reflect(-V, N);
    vec3 envSky = vec3(0.89, 0.93, 1.00) * mix(0.18, 0.34, smoothstep(0.0, 0.80, max(R.y, 0.0)));
    vec3 envGround = vec3(0.86, 0.91, 1.00) * mix(0.12, 0.055, smoothstep(0.0, 0.80, max(-R.y, 0.0)));
    vec3 envCol = mix(envGround, envSky, smoothstep(-0.15, 0.25, R.y));
    envCol += vec3(0.12, 0.14, 0.17) * exp(-abs(R.y - 0.15) * 9.0);

    float envShadow = mix(0.45, 1.00, smoothstep(-0.40, 0.50, NdotL));
    vec3 envSpec = envCol * fresnel * (0.68 * envShadow);

    vec3 directDiff = albedoLin * (1.0 - metalness * 0.42) * (vec3(1.35) * keyDiff + hemiAmb * 1.55);

    // Follow world lightmap while keeping cool metallic visibility in midnight/Island dimension
    float envBright = clamp(dot(lightMapColor.rgb, vec3(0.299, 0.587, 0.114)), 0.0, 1.0);
    float lightScale = mix(0.55, 1.00, smoothstep(0.08, 0.92, envBright));
    vec3 litLin = (directDiff + directSpec + envSpec) * lightScale;

    // Subtle cool grazing metallic edge rim
    float rim = pow(1.0 - NdotV, 3.5) * (0.30 + 0.70 * hemi) * 0.06;
    litLin += vec3(0.55, 0.78, 1.00) * rim;

    // Pure-white dorsal energy blocks stand out cleanly against the cool-gray metal body
    litLin = mix(litLin, litLin * 0.35 + vec3(0.55, 0.72, 0.86), pureWhiteCore * 0.75);

    vec3 srgb = pow(acesFilmic(litLin), vec3(1.0 / 2.2));

    vec4 color = vec4(srgb, tex.a) * vertexColor * ColorModulator;
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
