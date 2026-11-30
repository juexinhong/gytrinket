#version 150

in vec2 vUv;
in vec4 vColor;

uniform sampler2D SceneDepth;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;

out vec4 fragColor;

void main() {
    if (UseSceneDepth > 0.5) {
        vec2 depthUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
        float sceneZ = texture(SceneDepth, depthUv).r;
        if (gl_FragCoord.z > sceneZ + 0.00004) discard;
    }

    float baseAlpha = vColor.a;
    if (baseAlpha <= 0.001) discard;

    vec3 baseTint = vColor.rgb;
    // 同色系高区分度配色：
    // - 中心芯线：纯净高亮淡柠檬白
    // - 光带主体：高明度明黄/柠檬金（边界锐利清晰，毫不含糊）
    // - 外层泛光：明显向暖色偏移的炽橙/橘红（紧贴主体外缘克制收拢，与明黄主体形成清晰层次而不糊边）
    vec3 coreWhite = vec3(1.00, 1.00, 0.90);
    vec3 bodyHead  = mix(baseTint, vec3(1.00, 0.97, 0.44), 0.42);
    vec3 bodyTail  = vec3(min(1.0, baseTint.r * 1.02), baseTint.g * 0.80, baseTint.b * 0.24);
    vec3 glowNear  = vec3(1.00, baseTint.g * 0.38, baseTint.b * 0.05);
    vec3 glowFar   = vec3(0.96, baseTint.g * 0.20, baseTint.b * 0.02);

    // 哨兵分支：u < -1.2 => 仅在正面/背面沿弹道直视时平滑淡入的弹头补全辉光珠
    if (vUv.x < -1.2) {
        vec2 p = vec2(vUv.x + 2.0, vUv.y);
        float r = length(p);
        if (r >= 1.0) discard;

        float bodyMask = smoothstep(0.56, 0.48, r);
        float coreMask = smoothstep(0.32, 0.16, r);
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
        float capU = u / 0.14;
        radial = length(vec2(capU, av));
        uNorm = 0.0;
    } else {
        radial = av;
        uNorm = clamp(u, 0.0, 1.0);
    }

    if (radial >= 1.0) discard;

    float along = 1.0 - uNorm;
    float tailFade = smoothstep(0.0, 0.22, along);

    // 清晰锐利的主体边界（极窄抗锯齿过渡，杜绝泛光模糊边缘）
    float bodyEdge = mix(0.45, 0.55, pow(along, 0.35));
    float bodyMask = smoothstep(bodyEdge + 0.032, bodyEdge - 0.032, radial);

    // 精致的白炽内芯，集中在主光带轴心
    float coreEdge = mix(0.14, 0.28, pow(along, 0.58));
    float coreMask = smoothstep(coreEdge + 0.055, coreEdge - 0.045, radial) * pow(along, 0.42);

    // 严格位于主体外侧的偏暖炽橙外泛光（零向内浸染，边界清晰锐利 + 色相区分明确）
    float dOut = clamp((radial - bodyEdge) / max(1.0 - bodyEdge, 0.01), 0.0, 1.0);
    float outerHalo = pow(1.0 - dOut, 2.75) * (1.0 - bodyMask) * pow(along, 0.55);

    // 明黄主体梯度 + 轻度外沿提亮以强化边界精致感
    float edgeHighlight = smoothstep(bodyEdge - 0.12, bodyEdge - 0.02, radial) * bodyMask;
    vec3 bodyGrad = mix(bodyTail, bodyHead, smoothstep(0.0, 0.85, along));
    bodyGrad = mix(bodyGrad, vec3(1.00, 0.98, 0.56), edgeHighlight * 0.20 * along);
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
