#version 450
// 隐喻的融球、线条、圆环（Vulkan 版，对应 FxMetaphor.kt 的 SHAPE_VS）
#include "shape_pc.glsl"
layout(location = 0) in vec2 position;
layout(location = 1) in vec2 iPos;
layout(location = 2) in vec2 iScale;
layout(location = 3) in float iRot;
layout(location = 4) in vec3 iMix;
layout(location = 5) in float iShape;
layout(location = 6) in float iParam;
layout(location = 0) out vec2 vL;
layout(location = 1) out vec2 vWorld;
layout(location = 2) out vec2 vTurn;
layout(location = 3) out vec3 vMix;
layout(location = 4) out float vShape;
layout(location = 5) out float vParam;
layout(location = 6) out vec2 vScale;
const float MARGIN = 0.2;
void main() {
    vec2 scale = iShape > 2.5 && iShape < 3.5 ? vec2(iScale.x) : iScale;
    vec2 local = position * (scale + MARGIN);
    float c = cos(iRot);
    float s = sin(iRot);
    vec2 o = vec2(local.x * c - local.y * s, local.x * s + local.y * c);
    vL = local;
    vWorld = iPos + o;
    vTurn = vec2(c, s);
    vMix = iMix;
    vShape = iShape;
    vParam = iParam;
    vScale = iScale;
    gl_Position = pc.viewProj * vec4(iPos + o, 0.0, 1.0);
    gl_Position.y = -gl_Position.y;
}
