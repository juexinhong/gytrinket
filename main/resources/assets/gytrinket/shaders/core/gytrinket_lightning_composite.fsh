#version 150

in vec2 texCoord;

uniform sampler2D LightningField;

out vec4 fragColor;

void main() {
    vec4 field = texture(LightningField, texCoord);
    float whiteCore = field.r;
    float cyanCore  = field.g;
    float inner     = field.b * field.b;
    float outer     = field.a * field.a;

    if (cyanCore + inner + outer < 0.0012) discard;

    // Physically inspired air-ionization lightning palette:
    //   outer bloom : rich ionized nitrogen cobalt / subtle indigo-violet fringe
    //   inner corona: intense electric sky-cyan plasma sheath
    //   core        : blinding incandescent pure white cooling to ice-cyan
    vec3 outerCol = mix(vec3(0.14, 0.24, 0.96), vec3(0.18, 0.52, 1.00), clamp(outer * 1.45, 0.0, 1.0));
    vec3 innerCol = mix(vec3(0.20, 0.62, 1.00), vec3(0.72, 0.94, 1.00), clamp(whiteCore * 0.85 + inner * 0.35, 0.0, 1.0));

    float hotness = cyanCore > 0.001 ? clamp(whiteCore / max(cyanCore, 0.001), 0.0, 1.0) : 0.0;
    vec3 coreCol  = mix(vec3(0.48, 0.82, 1.00), vec3(1.00, 1.00, 1.00), smoothstep(0.08, 0.78, hotness));

    // Soft-shoulder bloom accumulation: lush wide atmospheric aura around a razor-hot core
    vec3 glowRgb = outerCol * (outer * 0.72) + innerCol * (inner * 1.05);
    glowRgb = glowRgb / (1.0 + glowRgb * 0.30);

    vec3 finalRgb = mix(glowRgb, coreCol * (1.0 + 0.16 * hotness), clamp(cyanCore, 0.0, 1.0));
    finalRgb = clamp(finalRgb + innerCol * (cyanCore * inner * 0.18), 0.0, 1.0);

    // Premultiplied-alpha composite (GL_ONE, GL_ONE_MINUS_SRC_ALPHA):
    //   - Over pitch-black night: full luminous atmospheric radiance
    //   - Over bright daytime clouds: vivid electric-blue inner sheath frames the pure white filament
    float outAlpha = clamp(cyanCore * 0.97 + inner * 0.54 + outer * 0.18, 0.0, 0.98);
    fragColor = vec4(finalRgb, outAlpha);
}
