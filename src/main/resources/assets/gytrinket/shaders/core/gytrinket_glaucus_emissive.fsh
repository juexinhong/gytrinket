#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec4 vertexColor;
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
    float alpha = tex.a * vertexColor.a * ColorModulator.a;
    if (alpha < 0.02) {
        discard;
    }

    vec3 raw = tex.rgb;
    float luma = dot(raw, vec3(0.2126, 0.7152, 0.0722));
    float maxC = max(raw.r, max(raw.g, raw.b));
    float minC = min(raw.r, min(raw.g, raw.b));
    float sat = maxC > 1e-4 ? (maxC - minC) / maxC : 0.0;

    float nLen = length(worldNormal);
    vec3 N = nLen > 1e-4 ? (worldNormal / nLen) : vec3(0.0, 1.0, 0.0);
    if (!gl_FrontFacing) {
        N = -N;
    }
    vec3 V = normalize(-worldPos);
    float NdotV = max(dot(N, V), 0.0);

    // Keep crystal finger tips crisp sky-ice blue and only the brightest inner cores luminous ice-white
    vec3 deepSapphire = vec3(0.18, 0.44, 0.92);
    vec3 skyCyan      = vec3(0.38, 0.78, 0.98);
    vec3 iceWhite     = vec3(0.88, 0.96, 1.00);

    vec3 energy = mix(deepSapphire, skyCyan, smoothstep(0.18, 0.62, luma));
    float whiteCore = smoothstep(0.74, 0.94, luma) * smoothstep(0.36, 0.08, sat);
    energy = mix(energy, iceWhite, whiteCore);

    float glowBoost = mix(0.68, 1.15, smoothstep(0.20, 0.92, luma)) * (0.90 + 0.16 * pow(NdotV, 1.1));
    vec3 glowLin = pow(clamp(energy, 0.01, 1.0), vec3(2.2)) * glowBoost;
    vec3 srgb = pow(acesFilmic(glowLin), vec3(1.0 / 2.2));

    vec4 outColor = vec4(srgb * vertexColor.rgb * ColorModulator.rgb, alpha);
    fragColor = linear_fog(outColor, vertexDistance, FogStart, FogEnd, FogColor);
}
