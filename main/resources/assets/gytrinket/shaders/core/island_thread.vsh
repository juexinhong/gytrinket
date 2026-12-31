#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 Eye;
uniform vec3 Viewport;
out vec2 band;
out float strength;

void main() {
    vec3 rel = Position - Eye;
    vec3 side = cross(rel, 2.0 * Color.xyz - 1.0);
    side /= max(0.001, length(side));
    float width = clamp(length(rel) * 11.0 * Viewport.y / ProjMat[1][1], 0.22, 2.0);
    gl_Position = ProjMat * ModelViewMat * vec4(rel + width * side * UV0.y, 1.0);
    band = UV0;
    float fade = 1.0 - smoothstep(0.80, 1.02, length(rel.xz) / Viewport.z);
    fade *= 1.0 - smoothstep(234.0, 265.0, length(Eye.xz));
    strength = fade * Color.a * smoothstep(1.0, 6.0, length(rel));
}
