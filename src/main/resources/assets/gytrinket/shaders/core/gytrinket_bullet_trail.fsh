#version 150

in vec2 vUv;
flat in float vCapRatio;
in vec4 vColor;

uniform sampler2D SceneDepth;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;
uniform vec2 DepthScale;

out vec4 fragColor;

// 蜂群短波：用连续截面近似原体积火焰，圆根、白炽核心、琥珀色外焰和收尖的辉光。
vec4 swarmWave(vec2 uv, float brightness, float fade) {
    float u = uv.x - 2.0;
    float z = max(u, 0.0);
    // (0.525 - 0.036) / (0.036 / 0.55)，与 SwarmWaveBatch 的长宽比一致。
    float radial = length(vec2(min(u, 0.0) * 7.471, uv.y));
    float radius = 0.55 * (1.0 - z * (0.38 + 0.62 * z * z));
    float edge = radial - radius;
    float aa = clamp(fwidth(edge) * 0.55, 0.018, 0.32);
    float body = 1.0 - smoothstep(-aa, aa, edge);
    float core = 1.0 - smoothstep(-0.12 - aa, 0.04 + aa, radial - radius * 0.74 + z * z * 0.64);
    float inner = 1.0 - smoothstep(0.0, 0.22, edge + z * z * 0.40 + 0.15);
    vec3 flame = mix(vec3(0.98, 0.24, 0.025), vec3(1.0, 0.68, 0.08), inner);
    vec3 hot = mix(vec3(1.0, 1.0, 0.94), vec3(1.0, 0.95, 0.34), smoothstep(0.0, 0.45, z));
    vec3 tint = mix(flame, hot, core);
    float alpha = body * mix(0.84, 0.98, core);
    float glow = max(0.0, 1.0 - max(edge, 0.0) * 2.3);
    glow *= glow * (1.0 - body) * (1.0 - z);
    float opacity = fade * (1.0 - smoothstep(0.93, 1.0, z));
    vec3 rgb = tint * alpha * (1.0 + 0.36 * core) + vec3(0.66, 0.24, 0.02) * glow;
    return vec4(rgb * brightness, alpha + 0.24 * glow) * opacity;
}

void main() {
    if (UseSceneDepth > 0.5) {
        vec2 depthUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv * DepthScale).r;
        if (gl_FragCoord.z > sceneZ + 0.00004) discard;
    }

    float baseAlpha = vColor.a;
    if (baseAlpha <= 0.001) discard;
    if (vUv.x > 1.5) {
        fragColor = swarmWave(vUv, vColor.r, baseAlpha);
        return;
    }

    vec3 baseTint = vColor.rgb;
    bool isCool = baseTint.b > baseTint.r;
    bool isVioletBlue = isCool && baseTint.r > baseTint.g;
    // 暖色系（无人机/爆破弹/导弹）保持原有明黄-炽橙渐变；
    // 紫蓝冷色系（蓝龙半追踪飞镖 sGlaucusProjectile）：紫粉白炽内芯-电青主体-钴靛尾迹-皇家紫光晕；
    // 碧青冷色系（蓝龙蛇形火焰 sVenomStrikeBlue）：薄荷青内芯-碧青主体-蔚蓝尾迹-电光蓝光晕
    vec3 coreWhite = isVioletBlue
            ? vec3(0.99, 0.84, 1.00)
            : (isCool ? vec3(0.76, 1.00, 0.94) : vec3(1.00, 1.00, 0.90));
    vec3 bodyHead  = isVioletBlue
            ? vec3(0.28, 0.78, 1.00)
            : (isCool ? vec3(0.28, 0.88, 0.96) : mix(baseTint, vec3(1.00, 0.97, 0.44), 0.42));
    vec3 bodyTail  = isVioletBlue
            ? vec3(0.18, 0.24, 0.88)
            : (isCool ? vec3(0.08, 0.48, 0.98) : vec3(min(1.0, baseTint.r * 1.02), baseTint.g * 0.80, baseTint.b * 0.24));
    vec3 glowNear  = isVioletBlue
            ? vec3(0.46, 0.08, 0.84)
            : (isCool ? vec3(0.04, 0.42, 1.00) : vec3(1.00, baseTint.g * 0.38, baseTint.b * 0.05));
    vec3 glowFar   = isVioletBlue
            ? vec3(0.26, 0.04, 0.72)
            : (isCool ? vec3(0.00, 0.22, 0.96) : vec3(0.96, baseTint.g * 0.20, baseTint.b * 0.02));
    vec3 edgeTint  = isVioletBlue
            ? vec3(0.68, 0.82, 1.00)
            : (isCool ? vec3(0.62, 0.98, 0.96) : vec3(1.00, 0.98, 0.56));

    // 哨兵分支：u < -0.5 => 仅在正面/背面沿弹道直视时平滑淡入的弹头补全辉光珠
    if (vCapRatio == 0.0 && vUv.x < -0.5) {
        vec2 p = vec2(vUv.x + 2.0, vUv.y);
        float r = length(p);
        if (r >= 1.0) discard;

        float bodyMask = (1.0 - smoothstep(0.48, 0.56, r));
        float coreMask = (1.0 - smoothstep(0.16, 0.32, r));
        float dOut = clamp((r - 0.52) / 0.48, 0.0, 1.0);
        float halo = pow(1.0 - dOut, 2.75) * (1.0 - bodyMask);

        vec3 bodyCol = mix(bodyHead, coreWhite, coreMask * 0.86);
        float solidA = clamp(bodyMask * 0.96 * baseAlpha, 0.0, 1.0);
        vec3 glowRgb = glowNear * halo * 0.44 * baseAlpha;
        vec3 rgb = bodyCol * solidA + glowRgb + coreWhite * coreMask * 0.12 * baseAlpha;
        float outA = clamp(solidA + halo * 0.22 * baseAlpha, 0.0, 1.0);
        if (outA <= 0.002 && dot(rgb, rgb) <= 0.0001) discard;
        fragColor = vec4(rgb, outA);
        return;
    }

    // 主光带：u ∈ [-0.14, 1.0]（圆润弹头帽 -> 锐利尾尖），v ∈ [-1.0, 1.0]
    float u = vUv.x;
    float av = abs(vUv.y);

    float radial;
    float uNorm;
    if (u < 0.0) {
        float capU = u / (vCapRatio > 0.0 ? vCapRatio : 0.14);
        radial = length(vec2(capU, av));
        uNorm = 0.0;
    } else {
        // 与原光带头、中、尾的半宽 1、0.66、0.14 一致，消除梯形三角剖分的斜缝。
        radial = vCapRatio > 0.0 ? av / min(1.0 - 0.68 * u, 1.18 - 1.04 * u) : av;
        uNorm = clamp(u, 0.0, 1.0);
    }

    if (radial >= 1.0) discard;

    float along = 1.0 - uNorm;
    float tailFade = smoothstep(0.0, 0.22, along);

    // 清晰锐利的主体边界（极窄抗锯齿过渡，杜绝泛光模糊边缘）
    float bodyEdge = mix(0.45, 0.55, pow(along, 0.35));
    float bodyMask = (1.0 - smoothstep(bodyEdge - 0.032, bodyEdge + 0.032, radial));

    // 精致的白炽内芯，集中在主光带轴心
    float coreEdge = mix(0.14, 0.28, pow(along, 0.58));
    float coreMask = (1.0 - smoothstep(coreEdge - 0.045, coreEdge + 0.055, radial)) * pow(along, 0.42);

    // 严格位于主体外侧的偏暖炽橙外泛光（零向内浸染，边界清晰锐利 + 色相区分明确）
    float dOut = clamp((radial - bodyEdge) / max(1.0 - bodyEdge, 0.01), 0.0, 1.0);
    float outerHalo = pow(1.0 - dOut, 2.75) * (1.0 - bodyMask) * pow(along, 0.55);

    // 主体梯度 + 轻度外沿提亮以强化边界精致感
    float edgeHighlight = smoothstep(bodyEdge - 0.12, bodyEdge - 0.02, radial) * bodyMask;
    vec3 bodyGrad = mix(bodyTail, bodyHead, smoothstep(0.0, 0.85, along));
    bodyGrad = mix(bodyGrad, edgeTint, edgeHighlight * 0.20 * along);
    vec3 coreCol  = mix(bodyHead, coreWhite, smoothstep(0.15, 0.82, along));
    vec3 glowCol  = mix(glowFar, glowNear, smoothstep(0.0, 0.85, along));

    vec3 solidCol = mix(bodyGrad, coreCol, clamp(coreMask * 0.88, 0.0, 1.0));
    float solidAlpha = clamp(bodyMask * (0.96 * pow(along, 0.26)) * tailFade * baseAlpha, 0.0, 1.0);

    vec3 emitGlow = glowCol * outerHalo * 0.46 * tailFade * baseAlpha
                  + coreCol * coreMask * 0.12 * pow(along, 1.5) * tailFade * baseAlpha;

    vec3 finalRgb = solidCol * solidAlpha + emitGlow;
    float finalAlpha = clamp(solidAlpha + outerHalo * 0.24 * tailFade * baseAlpha, 0.0, 1.0);

    if (finalAlpha <= 0.002 && dot(finalRgb, finalRgb) <= 0.0001) discard;
    fragColor = vec4(finalRgb, finalAlpha);
}
