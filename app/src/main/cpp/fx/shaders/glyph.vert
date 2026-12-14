#version 450
// 隐喻的字形（Vulkan 版，对应 FxMetaphor.kt 的 GLYPH_VS）
#include "glyph_pc.glsl"
layout(location = 0) in vec3 position;
layout(location = 1) in vec2 aOffset;
layout(location = 2) in vec2 uv;
layout(location = 3) in vec2 aTime;
layout(location = 4) in vec3 aMeta;
layout(location = 5) in vec3 aTint;
layout(location = 0) out vec2 vUv;
layout(location = 1) out vec2 vTime;
layout(location = 2) out vec3 vMeta;
layout(location = 3) out vec2 vWorld;
layout(location = 4) out vec2 vQuad;
layout(location = 5) out vec3 vTint;
void main() {
    float dt = pc.time - aTime.x;
    float on = step(0.0, dt);
    float scale = mix(0.94, 1.0 + pc.pop * 0.18 * exp(-max(dt, 0.0) * 2.2), on);
    vec3 p = position;
    float away = aMeta.x * 6.2832;
    p.xy += vec2(cos(away), sin(away)) * pc.melt * pc.melt * (0.4 + fract(aMeta.x * 7.31) * 0.9) * aMeta.z;
    scale *= 1.0 + pc.melt * 0.25;
    p.xy += aOffset * scale;
    vUv = uv;
    vTime = aTime;
    vMeta = aMeta;
    vTint = aTint;
    vWorld = p.xy;
    int corner = gl_VertexIndex - (gl_VertexIndex / 4) * 4;
    vQuad = vec2(corner == 0 || corner == 3 ? -1.0 : 1.0, corner < 2 ? -1.0 : 1.0);
    gl_Position = pc.viewProj * vec4(p, 1.0);
    // Vulkan 的裁剪空间 y 朝下：翻过来，和 GLES 版的画面方向一致
    gl_Position.y = -gl_Position.y;
}
