// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/light/lightFieldShader.ts, src/components/visualizer/pixi/bloomFilter.ts
// 光场（多束体积光 × 烟雾、焦散、干涉、眩光）、精灵批渲染、两段式 bloom（降采样阈值 + 升采样叠加 + 合成）。
package com.olbyine.music.ui.lyricfx

internal object LumiereGlsl {
    const val MAX_BEAMS = 6

    /** 全屏三角形：vUv 0..1，原点在左下（与 FBO 纹理一致）。 */
    const val FULL_VS = """#version 300 es
out vec2 vUv;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    vUv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
"""

    /**
     * 光场：按像素反推舞台坐标（运镜的逆变换），光束公式与 LumiereLight.kt 的 beamMask 相同。
     * 输出预乘颜色，alpha = 三通道最大值。
     */
    const val FIELD_FS = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
#define MAX_BEAMS 6
uniform vec4 uBeamA[MAX_BEAMS]; // ox, oy, dx, dy
uniform vec4 uBeamB[MAX_BEAMS]; // halfWidth, tanSpread, softness, length
uniform vec4 uBeamC[MAX_BEAMS]; // intensity, streaks, streakFreq, streakPhase
uniform vec4 uBeamD[MAX_BEAMS]; // r, g, b, core
uniform vec4 uBeamE[MAX_BEAMS]; // gobo pattern, frequency, duty, phase
uniform vec4 uBeamF[MAX_BEAMS]; // spectrum, reach
uniform vec4 uFrame;            // width, height, time, beamCount（舞台逻辑像素）
uniform vec4 uCam;              // 运镜：x, y, pivotX, pivotY
uniform vec2 uCamB;             // scale, rotation
uniform vec4 uFogA;             // density, tyndallBase, scale, warp
uniform vec4 uFogB;             // driftX, driftY, ambient, octaves
uniform vec3 uFogColor;
uniform vec4 uGlare;            // x, y, radius, intensity
uniform vec4 uGlareB;           // streak
uniform vec3 uGlareColor;
uniform vec4 uCaustic;          // scale, speed, inBeam, enabled
uniform vec4 uCausticFloor;     // cx, cy, rx, ry
uniform vec4 uCausticB;         // floor strength
uniform vec4 uWave;             // mode, frequency, speed, strength
uniform vec4 uWaveB;            // cx, cy, radius, separation
uniform vec4 uShield;           // 文字区：cx, cy, rx, ry
uniform vec4 uShieldB;          // x：文字区里条纹压暗多少

float hash11(float x) {
    float p = fract(x * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}
float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float valueNoise1(float x) {
    float i = floor(x);
    float f = x - i;
    float u = f * f * (3.0 - 2.0 * f);
    return mix(hash11(i), hash11(i + 1.0), u);
}
float valueNoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = p - i;
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}
float fbm(vec2 p, float octaves) {
    float sum = 0.0;
    float amp = 0.5;
    float norm = 0.0;
    mat2 rot = mat2(0.8, -0.6, 0.6, 0.8);
    for (int i = 0; i < 6; i++) {
        if (float(i) >= octaves) break;
        sum += amp * valueNoise2(p);
        norm += amp;
        p = rot * p * 2.03 + vec2(17.1, 9.2);
        amp *= 0.5;
    }
    return sum / max(norm, 1e-4);
}
float fog(vec2 p, float t) {
    vec2 drift = uFogB.xy * t;
    vec2 q = (p - drift) * uFogA.z;
    vec2 w = vec2(
        fbm(q + vec2(0.0, t * 0.07), 3.0),
        fbm(q + vec2(5.2, 1.3) - vec2(t * 0.05, 0.0), 3.0)
    );
    float n = fbm(q + uFogA.w * (w - 0.5) * 2.0, uFogB.w);
    return smoothstep(0.28, 0.82, n);
}
float band(float x, float duty) {
    float f = fract(x);
    return min(1.0, 1.0 - smoothstep(duty - 0.06, duty + 0.06, f) + smoothstep(0.94, 1.0, f));
}
float goboPattern(vec4 E, float u, float v) {
    float pattern = E.x;
    if (pattern < 1.5) return band(u * E.y * 0.5 + E.w, E.z);
    if (pattern < 2.5) return smoothstep(E.z * 0.5, E.z * 0.5 + 0.08, abs(u));
    if (pattern < 3.5) return band(u * E.y * 0.5 + v * E.y * 0.8 + E.w, E.z) * band(u * E.y * 0.5 - v * E.y * 0.8 - E.w, E.z);
    return smoothstep(E.z - 0.12, E.z + 0.12, valueNoise2(vec2(u * E.y, v * E.y * 0.6 + E.w)));
}
float goboMask(vec4 E, float u, float v) {
    if (E.x < 0.5) return 1.0;
    return 0.12 + 0.88 * goboPattern(E, u, v);
}
vec2 beamMask(vec4 A, vec4 B, vec4 C, float coreAmount, vec4 E, float reach, vec2 p) {
    vec2 d = p - A.xy;
    float along = dot(d, A.zw);
    if (along <= 0.0) return vec2(0.0);
    float signedPerp = d.x * -A.w + d.y * A.z;
    float half_ = abs(B.x + along * B.y) + 1e-4;
    float s = abs(signedPerp) / half_;
    float edge = smoothstep(1.0, 1.0 - max(B.z, 0.02), s);
    if (edge <= 0.0) return vec2(0.0);
    float signedS = s * sign(signedPerp);
    float streak = 1.0 - C.y + C.y * valueNoise1(signedS * C.z + C.w);
    float core = 1.0 - coreAmount + coreAmount * (1.0 - s * s);
    float falloff = exp(-along / max(B.w, 0.001));
    float reachMask = reach > 0.0 ? 1.0 - smoothstep(reach - max(0.04, half_ * 2.5), reach, along) : 1.0;
    float start = smoothstep(0.0, abs(B.x) * 2.0 + 0.01, along);
    return vec2(edge * streak * core * falloff * goboMask(E, signedS, along) * reachMask * start * C.x, signedS);
}
vec3 spectrumColor(float u) {
    float h = clamp(0.5 + 0.5 * u, 0.0, 1.0) * 0.8;
    vec3 k = clamp(abs(fract(vec3(h) + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    return mix(vec3(1.0), k, 0.85);
}
float causticField(vec2 p, float t) {
    vec2 q = p * uCaustic.x * 6.2831853 - 250.0;
    vec2 i = q;
    float c = 1.0;
    float inten = 0.005;
    for (int n = 0; n < 4; n++) {
        float tt = t * (1.0 - (3.5 / float(n + 1)));
        i = q + vec2(cos(tt - i.x) + sin(tt + i.y), sin(tt - i.y) + cos(tt + i.x));
        c += 1.0 / length(vec2(q.x / (sin(i.x + tt) / inten), q.y / (cos(i.y + tt) / inten)));
    }
    c /= 4.0;
    c = 1.17 - pow(c, 1.4);
    return clamp(pow(abs(c), 8.0), 0.0, 3.0);
}
float wavePattern(vec2 p, float t) {
    vec2 d = p - uWaveB.xy;
    float radius = max(uWaveB.z, 1e-3);
    float r = length(d) / radius;
    float mask = smoothstep(1.0, 0.55, r);
    float mode = uWave.x;
    float f = uWave.y;
    float phase = t * uWave.z;
    float v;
    if (mode < 1.5) {
        v = 0.5 + 0.5 * cos(r * r * f * 6.0 - phase);
    } else if (mode < 2.5) {
        float x = d.x / radius;
        float y = d.y / radius;
        float xc = x * (1.0 + 0.35 * y * y);
        v = pow(cos(xc * f * 3.0 - phase * 0.3), 2.0) * exp(-xc * xc * 2.5);
        mask = smoothstep(1.0, 0.25, length(vec2(x * 0.85, y * 1.5)));
    } else if (mode < 3.5) {
        vec2 s1 = vec2(-uWaveB.w * 0.5, 0.0);
        float d1 = length(d - s1);
        float d2 = length(d + s1);
        v = (0.5 + 0.5 * cos((d1 - d2) * f * 20.0)) * (0.5 + 0.5 * cos((d1 + d2) * f * 6.0 - phase));
    } else {
        float x = r * f * 4.0 + 1e-3;
        float sc = sin(x) / x;
        v = min(sc * sc * 4.0, 1.5);
    }
    vec2 q = (p - uShield.xy) / max(uShield.zw, vec2(1e-3));
    float shield = 1.0 - uShieldB.x * smoothstep(1.0, 0.35, length(q));
    return v * mask * shield * uWave.w;
}
void main() {
    float W = uFrame.x;
    float H = uFrame.y;
    float t = uFrame.z;
    // 屏幕像素（左上为原点）→ 舞台像素（运镜的逆变换）。
    vec2 screen = vec2(vUv.x * W, (1.0 - vUv.y) * H);
    vec2 rel = (screen - uCam.xy) / max(uCamB.x, 1e-4);
    float cr = cos(uCamB.y);
    float sr = sin(uCamB.y);
    vec2 stagePx = uCam.zw + vec2(rel.x * cr + rel.y * sr, -rel.x * sr + rel.y * cr);
    vec2 p = stagePx / H;
    float density = fog(p, t);
    float tyndall = uFogA.y + (1.0 - uFogA.y) * density * uFogA.x;
    float caustic = uCaustic.w > 0.5 ? causticField(p, t * uCaustic.y + 23.0) : 0.0;
    float causticLift = mix(1.0, 0.25 + 1.5 * caustic, uCaustic.w > 0.5 ? uCaustic.z : 0.0);
    vec3 light = vec3(0.0);
    int count = int(uFrame.w + 0.5);
    for (int i = 0; i < MAX_BEAMS; i++) {
        if (i >= count) break;
        vec4 D = uBeamD[i];
        vec2 m = beamMask(uBeamA[i], uBeamB[i], uBeamC[i], D.w, uBeamE[i], uBeamF[i].y, p);
        vec3 color = D.rgb;
        float spectrum = uBeamF[i].x;
        if (spectrum > 0.0) color = mix(color, spectrumColor(m.y) * max(max(color.r, color.g), color.b), spectrum);
        light += color * m.x;
    }
    light *= tyndall * causticLift;
    if (uCaustic.w > 0.5 && uCausticB.x > 0.0) {
        vec2 e = (p - uCausticFloor.xy) / max(uCausticFloor.zw, vec2(1e-3));
        light += uFogColor * caustic * uCausticB.x * smoothstep(1.0, 0.6, length(e));
    }
    if (uWave.x > 0.5) light += uFogColor * wavePattern(p, t);
    light += uFogColor * density * uFogB.z;
    if (uGlare.w > 0.0) {
        vec2 g = p - uGlare.xy;
        float r = max(uGlare.z, 1e-3);
        float dist = length(g);
        float glare = exp(-dist / r) * 0.55 + exp(-(dist * dist) / (r * r * 0.03));
        float streak = exp(-abs(g.y) / (r * 0.035)) * exp(-abs(g.x) / (r * 7.0)) * uGlareB.x;
        light += uGlareColor * (glare + streak) * uGlare.w;
    }
    float peak = max(max(light.r, light.g), light.b);
    float mapped = 1.0 - exp(-peak);
    vec3 c = peak > 1e-5 ? light / peak * mapped : vec3(0.0);
    c = mix(c, vec3(mapped), 0.3 * mapped * mapped * mapped);
    c += (hash12(gl_FragCoord.xy) - 0.5) / 255.0;
    c = clamp(c, 0.0, 1.0);
    fragColor = vec4(c, max(max(c.r, c.g), c.b));
}
"""

    /** 精灵：舞台像素坐标，uCam 把舞台变换到屏幕（不跟运镜的层传单位变换）。颜色已预乘。 */
    const val SPRITE_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aColor;
uniform vec4 uCam;   // x, y, pivotX, pivotY
uniform vec2 uCamB;  // scale, rotation
uniform vec2 uScreen;
out vec2 vUv;
out vec4 vColor;
void main() {
    vec2 d = (aPos - uCam.zw) * uCamB.x;
    float c = cos(uCamB.y);
    float s = sin(uCamB.y);
    vec2 screen = uCam.xy + vec2(d.x * c - d.y * s, d.x * s + d.y * c);
    gl_Position = vec4(screen.x / uScreen.x * 2.0 - 1.0, 1.0 - screen.y / uScreen.y * 2.0, 0.0, 1.0);
    vUv = aUv;
    vColor = aColor;
}
"""

    /** 贴图都是白色 + 透明度（单通道），颜色全靠 tint。 */
    const val SPRITE_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
in vec4 vColor;
uniform sampler2D uTex;
out vec4 fragColor;
void main() {
    fragColor = vColor * texture(uTex, vUv).r;
}
"""

    /** 降采样（第一级带软阈值）。 */
    const val DOWN_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTex;
uniform vec2 uHalf;      // 输入半个像素（uv）
uniform vec3 uParams;    // threshold, knee, 是否第一级
void main() {
    vec2 hp = uHalf;
    vec4 sum = texture(uTex, vUv) * 4.0;
    sum += texture(uTex, vUv - hp);
    sum += texture(uTex, vUv + hp);
    sum += texture(uTex, vUv + vec2(hp.x, -hp.y));
    sum += texture(uTex, vUv - vec2(hp.x, -hp.y));
    vec4 c = sum / 8.0;
    if (uParams.z > 0.5) {
        float br = max(c.r, max(c.g, c.b));
        float knee = max(uParams.y, 1e-4);
        float soft = clamp(br - uParams.x + knee, 0.0, 2.0 * knee);
        soft = soft * soft / (4.0 * knee);
        float contrib = max(soft, br - uParams.x) / max(br, 1e-4);
        c *= clamp(contrib, 0.0, 1.0);
    }
    fragColor = c;
}
"""

    /** 升采样（帐篷滤波）叠上同级的降采样结果 × spread。 */
    const val UP_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTex;
uniform sampler2D uAdd;
uniform vec2 uHalf;
uniform float uSpread;
void main() {
    vec2 hp = uHalf;
    vec4 sum = texture(uTex, vUv + vec2(-hp.x * 2.0, 0.0));
    sum += texture(uTex, vUv + vec2(-hp.x, hp.y)) * 2.0;
    sum += texture(uTex, vUv + vec2(0.0, hp.y * 2.0));
    sum += texture(uTex, vUv + vec2(hp.x, hp.y)) * 2.0;
    sum += texture(uTex, vUv + vec2(hp.x * 2.0, 0.0));
    sum += texture(uTex, vUv + vec2(hp.x, -hp.y)) * 2.0;
    sum += texture(uTex, vUv + vec2(0.0, -hp.y * 2.0));
    sum += texture(uTex, vUv + vec2(-hp.x, -hp.y)) * 2.0;
    fragColor = sum / 12.0 + texture(uAdd, vUv) * uSpread;
}
"""

    /** 合成：原图 + 辉光（按最亮通道压回 1，保留色相），输出预乘。 */
    const val COMBINE_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTex;
uniform sampler2D uAdd;
uniform float uStrength;
uniform float uOpacity;
void main() {
    vec4 base = texture(uTex, vUv);
    vec3 g = texture(uAdd, vUv).rgb * uStrength;
    vec3 rgb = base.rgb + g * (1.0 - base.a * 0.5);
    float peak = max(max(rgb.r, rgb.g), rgb.b);
    if (peak > 1.0) rgb = mix(rgb / peak, vec3(1.0), 0.2 * (1.0 - 1.0 / peak));
    float a = base.a + max(max(g.r, g.g), g.b) * (1.0 - base.a);
    fragColor = vec4(rgb, min(max(a, max(max(rgb.r, rgb.g), rgb.b)), 1.0)) * uOpacity;
}
"""

    /** 一层场景贴到屏幕：绕画面中心缩放，再乘不透明度（预乘）。 */
    const val LAYER_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTex;
uniform float uAlpha;
uniform float uScale;
void main() {
    vec2 uv = (vUv - 0.5) / uScale + 0.5;
    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) { fragColor = vec4(0.0); return; }
    fragColor = texture(uTex, uv) * uAlpha;
}
"""

    /** 一维高斯（13 抽头，步长 = σ/2，覆盖 ±3σ）；uStep 为一个抽头的贴图坐标位移。 */
    const val BLUR_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTex;
uniform vec2 uStep;
void main() {
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int k = -6; k <= 6; k++) {
        float w = exp(-0.125 * float(k * k));
        sum += texture(uTex, vUv + uStep * float(k)) * w;
        total += w;
    }
    fragColor = sum / total;
}
"""

    /** 纯色（暗场底），预乘。 */
    const val SOLID_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
uniform vec4 uColor;
void main() {
    fragColor = uColor;
}
"""
}
