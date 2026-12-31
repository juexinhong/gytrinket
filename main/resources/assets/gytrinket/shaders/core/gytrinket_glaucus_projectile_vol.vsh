#version 150

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 InvModelViewMat;
uniform mat4 ProjectileData[48];
uniform mat4 BoxTransform;

out vec3 localPos;
flat out vec3 localEye;
flat out vec4 boundsKind;
flat out vec4 shapeTime;
flat out vec4 appearance;

void main() {
    int slot = int(UV0.x);
    mat4 box = ProjectileData[slot];
    mat3 axes = mat3(box);
    vec3 center = box[3].xyz;
    vec4 world = vec4(center + axes * Position, 1.0);
    gl_Position = ProjMat * (ModelViewMat * (BoxTransform * world));
    localPos = Position;
    localEye = transpose(axes) * (InvModelViewMat[3].xyz - center);
    boundsKind = vec4(box[0].w, box[1].w, box[2].w, box[3].w);
    mat4 params = ProjectileData[32 + slot / 2];
    int col = 2 * (slot % 2);
    shapeTime = params[col];
    appearance = params[col + 1];
}
