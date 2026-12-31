#version 150

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D SegData;

out vec3 relPos;
flat out vec4 vSegStartRad;
flat out vec4 vSegEndRad;
flat out vec4 vSegParams;
flat out vec4 vSegMeta;

void main() {
    int idx = int(UV0.x);
    vSegStartRad = texelFetch(SegData, ivec2(0, idx), 0);
    vSegEndRad   = texelFetch(SegData, ivec2(1, idx), 0);
    vSegParams   = texelFetch(SegData, ivec2(2, idx), 0);
    vSegMeta     = texelFetch(SegData, ivec2(3, idx), 0);

    relPos = Position;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
