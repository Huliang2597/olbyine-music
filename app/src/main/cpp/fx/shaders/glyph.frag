#version 450
// 隐喻的字形（Vulkan 版，对应 FxMetaphor.kt 的 GLYPH_FS）
#include "glyph_pc.glsl"
#include "shake.glsl"
layout(set = 0, binding = 0) uniform sampler2D uAtlas;
layout(location = 0) in vec2 vUv;
layout(location = 1) in vec2 vTime;
layout(location = 2) in vec3 vMeta;
layout(location = 3) in vec2 vWorld;
layout(location = 4) in vec2 vQuad;
layout(location = 5) in vec3 vTint;
layout(location = 0) out vec4 outField;
layout(location = 1) out vec4 outTint;
const float NOTE_SHAKE = 0.6;
const float NOTE_FRINGE = 0.05;
void main() {
    float note = step(vTime.y, -10000.0);
    vec2 shake = metaShake(vWorld, pc.shakeTime) * pc.wobble * NOTE_SHAKE * note;
    vec2 wx = dFdx(vWorld);
    vec2 wy = dFdy(vWorld);
    float det = wx.x * wy.y - wx.y * wy.x;
    float inv = abs(det) > 1e-12 ? 1.0 / det : 0.0;
    vec2 ux = dFdx(vUv);
    vec2 uy = dFdy(vUv);
    vec2 qx = dFdx(vQuad);
    vec2 qy = dFdy(vQuad);
    vec2 st = vec2(shake.x * wy.y - shake.y * wy.x, shake.y * wx.x - shake.x * wx.y) * inv;
    vec2 uv = vUv + ux * st.x + uy * st.y;
    vec2 s = texture(uAtlas, uv).rg;
    float fringe = 0.0;
    if (note > 0.5) {
        for (int i = 0; i < 6; i++) {
            float a = float(i) * 1.0472 + 0.3;
            vec2 o = vec2(cos(a), sin(a)) * NOTE_FRINGE;
            vec2 k = vec2(o.x * wy.y - o.y * wy.x, o.y * wx.x - o.x * wx.y) * inv;
            vec2 q = vQuad + qx * k.x + qy * k.y;
            float inside = step(max(abs(q.x), abs(q.y)), 1.0);
            fringe = max(fringe, textureLod(uAtlas, uv + ux * k.x + uy * k.y, 0.0).g * inside);
        }
    }
    float dt = pc.time - vTime.x;
    float on = step(0.0, dt);
    float age = max(dt, 0.0);
    float set = on * (1.0 - exp(-age * 4.5));
    float bulge = on * exp(-age * 1.5);
    float keep = 1.0 - pc.melt;
    float ink = s.r * set * keep * keep + s.g * (bulge * 1.25 + 0.3 * set + 0.9 * pc.melt * set) * keep;
    float tone = (s.r * (1.0 - set) * 0.85 + s.g * (0.3 + 0.45 * set)) * pc.reveal * keep;
    ink = mix(ink, s.r * on * keep * keep * 1.12, note);
    tone = mix(tone, min(0.55, max(s.g, fringe) * 1.6) * on * keep, note);
    outField = vec4(ink * (1.0 - vMeta.y), tone, ink * vMeta.y, 1.0);
    outTint = vec4(vTint * (ink * vMeta.y), ink * vMeta.y);
}
