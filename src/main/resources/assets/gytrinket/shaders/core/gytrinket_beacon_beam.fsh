#version 150

in vec2 vUv;
in vec4 vColor;
in float vVertexDist;

uniform sampler2D Sampler0;
uniform sampler2D SceneDepth;
uniform sampler2D CloudsDepth;
uniform vec2 ViewportSize;
uniform float UseSceneDepth;
uniform float UseCloudsDepth;
uniform float BeamFogStart;
uniform float BeamFogEnd;

out vec4 fragColor;

void main() {
    if (UseSceneDepth > 0.5 || UseCloudsDepth > 0.5) {
        vec2 depthUv = clamp(gl_FragCoord.xy / max(ViewportSize, vec2(1.0)), vec2(0.0), vec2(1.0));
        if (UseSceneDepth > 0.5) {
            float sceneZ = texture(SceneDepth, depthUv).r;
            if (gl_FragCoord.z > sceneZ + 0.00004) discard;
        }
        if (UseCloudsDepth > 0.5) {
            float cloudsZ = texture(CloudsDepth, depthUv).r;
            if (gl_FragCoord.z > cloudsZ + 0.00004) discard;
        }
    }

    vec4 tex = texture(Sampler0, vUv) * vColor;
    if (tex.a < 0.01) discard;

    // 与原版 RenderType.eyes 一致：远距雾效向黑色平滑衰减（适配加色混合）
    float fogFade = 1.0;
    if (BeamFogEnd > BeamFogStart + 0.001) {
        fogFade = 1.0 - smoothstep(BeamFogStart, BeamFogEnd, vVertexDist);
    }
    vec3 rgb = tex.rgb * fogFade;
    if (dot(rgb, rgb) <= 0.00001) discard;
    fragColor = vec4(rgb, tex.a);
}
