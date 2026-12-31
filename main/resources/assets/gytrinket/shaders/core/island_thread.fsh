#version 150

uniform sampler2D TerrainDepth;
uniform vec3 Viewport;
uniform float Seconds;
in vec2 band;
in float strength;
out vec4 fragColor;

void main() {
    if (strength <= 0.001) discard;
    float depth = texture(TerrainDepth, gl_FragCoord.xy * Viewport.xy).r;
    if (gl_FragCoord.z > depth + 0.0000001) discard;
    float v = abs(band.y);
    float d = max(0.012, 0.5 * fwidth(band.y));
    float core = 1.0 - smoothstep(0.055 - d, 0.055 + d, v);
    float flow = fract(band.x * 5.0 - Seconds * 0.17) - 0.5;
    float spark = exp(-700.0 * flow * flow - 24.0 * v * v);
    float halo = 0.26 * exp(-v * 5.0);
    float fade = smoothstep(0.0, 0.16, band.x) * (1.0 - smoothstep(0.75, 1.0, band.x));
    vec3 colour = mix(vec3(1.0, 0.43, 0.07), vec3(1.0, 0.84, 0.34), spark);
    fragColor = vec4(colour, strength * fade * (0.7 * core + spark + halo));
}
