#version 450
// 显影成网点印刷（Vulkan 版，对应 FxMetaphor.kt 的 DEVELOP_FS）。
// vUv 沿用 GLES 的方向（y 朝上）；墨场在 Vulkan 里按 y 朝下存，采样时把 v 翻过来。
layout(set = 0, binding = 0) uniform sampler2D uField;
layout(set = 0, binding = 1) uniform sampler2D uTint;
layout(push_constant) uniform DevelopPC {
    vec4 a;     // uRes.xy, uPixelRatio, uTime
    vec4 b;     // uFlow, uGrain, uDot, uAngle
    vec4 c;     // uFlood, uInvert, uSeed, -
    vec4 paper;
    vec4 ink;
    vec4 accent;
    vec4 tone;
} pc;
layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;
float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
void main() {
    vec2 uRes = pc.a.xy;
    float uPixelRatio = pc.a.z;
    float uTime = pc.a.w;
    float uFlow = pc.b.x;
    float uGrain = pc.b.y;
    float uDot = pc.b.z;
    float uAngle = pc.b.w;
    float uFlood = pc.c.x;
    float uInvert = pc.c.y;
    float uSeed = pc.c.z;
    vec3 uPaper = pc.paper.rgb;
    vec3 uInk = pc.ink.rgb;
    vec3 uAccent = pc.accent.rgb;
    vec3 uTone = pc.tone.rgb;

    vec2 frag = vUv * uRes / uPixelRatio;
    float aspect = uRes.x / uRes.y;
    vec2 p = vec2(vUv.x * aspect, vUv.y);
    float tq = floor(uTime * 8.0) / 8.0;
    float beat = floor(uTime * 6.0);
    vec2 warp = (vec2(vnoise(p * 3.2 + vec2(0.0, tq * 0.16)), vnoise(p * 3.2 + vec2(17.3, -tq * 0.13))) - 0.5) * 0.024
        + (vec2(vnoise(p * 9.0 + vec2(tq * 0.3, 3.0)), vnoise(p * 9.0 + vec2(31.7, -tq * 0.27))) - 0.5) * 0.007;
    warp *= uFlow;
    warp.x /= aspect;
    vec2 uv = vUv + warp;
    uv.y = 1.0 - uv.y;
    vec4 field = texture(uField, uv);
    vec4 tint = texture(uTint, uv);
    vec3 accentColor = tint.a > 0.002 ? clamp(tint.rgb / tint.a, 0.0, 1.0) : uAccent;
    float rough = (vnoise(frag * 0.45 + uSeed * 91.0) - 0.5) * 0.16 + (hash(floor(frag * 0.9) + uSeed * 13.0) - 0.5) * 0.08;
    float threshold = 0.5 + rough * uGrain;
    float inkField = field.r + uFlood;
    float inkEdge = max(fwidth(inkField), 0.0001) * 0.75;
    float ink = smoothstep(threshold - inkEdge, threshold + inkEdge, inkField);
    float accentEdge = max(fwidth(field.b), 0.0001) * 0.75;
    float accent = smoothstep(threshold - accentEdge, threshold + accentEdge, field.b);
    vec2 centered = vUv - 0.5;
    float vignette = smoothstep(0.42, 1.0, length(centered) * 1.3);
    float tone = clamp(field.g * 0.9 + (field.r + field.b) * 0.5 + vignette * 0.3, 0.0, 1.0);
    float ca = cos(uAngle);
    float sa = sin(uAngle);
    vec2 grid = vec2(frag.x * ca - frag.y * sa, frag.x * sa + frag.y * ca) / uDot;
    float radius = sqrt(tone) * 0.58;
    float soft = 0.9 / uDot;
    float dots = (1.0 - smoothstep(radius - soft, radius + soft, length(fract(grid) - 0.5))) * step(0.015, tone);
    vec3 paper = mix(uPaper, uInk, uInvert);
    vec3 inkColor = mix(uInk, uPaper, uInvert);
    vec3 color = mix(paper, mix(paper, uTone, 0.82), dots);
    color = mix(color, accentColor, accent);
    color = mix(color, mix(accentColor, inkColor, 0.4), dots * accent * smoothstep(0.85, 1.0, field.g));
    color = mix(color, inkColor, ink);
    vec2 edge = min(frag, uRes / uPixelRatio - frag);
    float mark = max(
        step(abs(edge.x - 18.0), 0.75) * step(18.0, edge.y) * step(edge.y, 34.0),
        step(abs(edge.y - 18.0), 0.75) * step(18.0, edge.x) * step(edge.x, 34.0));
    color = mix(color, inkColor, mark * 0.85);
    float fine = hash(floor(frag / 1.4) + beat * 7.13 + uSeed * 3.0);
    float mottle = vnoise(frag * 0.12 + uSeed * 50.0);
    float speck = step(0.988, hash(floor(frag / 2.2) + beat * 3.7 + 0.5));
    color *= 1.0 + ((fine - 0.5) * 0.22 + (mottle - 0.5) * 0.1) * uGrain;
    color = mix(color, mix(inkColor, paper, ink), speck * 0.55 * min(uGrain, 1.5));
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
