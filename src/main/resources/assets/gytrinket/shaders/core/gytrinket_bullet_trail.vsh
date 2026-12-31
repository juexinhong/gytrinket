#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 vUv;
flat out float vCapRatio;
out vec4 vColor;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // 直线弹的四个顶点共享同一帽长比例。曲线、辉光和蜂群沿用原 UV。
    vCapRatio = max(0.0, abs(UV0.x) - 4.0);
    vUv = UV0;
    if (vCapRatio > 0.0) vUv.x = UV0.x > 0.0 ? -vCapRatio : 1.0;
    vColor = Color;
}
