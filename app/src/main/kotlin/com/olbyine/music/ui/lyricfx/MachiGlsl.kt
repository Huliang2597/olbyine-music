// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景的着色器（GLSL ES 3.00）。three 的卡通材质（MeshToonMaterial：半球光 + 平行光 + 点光 / 聚光，直射光按 4 阶渐变
// 量化）、积雪（snow.ts）、湿地面（ground.ts，没有倒影贴图：水洼映天色、涟漪、雨点闪光）、氛围（postPasses.ts 的
// 贴地雾、灯在雾里的光晕、雾天的远处发灰、闪电）、歌词屏（lyricScreen.ts）、LED 跑马灯（ledStrip.ts）、
// 雨 / 水花 / 滴水 / 雪（fx/weather.ts）都在这里；最后一步是 three 的 Neutral 色调映射与 sRGB 输出。
package com.olbyine.music.ui.lyricfx

internal object MachiGlsl {
    /** 片元着色器共用：噪声、光照、氛围、色调映射。 */
    private const val COMMON = """
precision highp float;
// 车只画在底座上（traffic.ts 的 clipToBase）：> 0 时 |x|、|z| 超过它的像素丢掉。
uniform float uClip;
// 月光 / 太阳的投影（skyLights.ts：正交阴影相机 ±9.5、normalBias 0.025、bias -0.0006、PCF 半径 3）
uniform highp sampler2DShadow uShadowMap;
uniform mat4 uShadowVP;
uniform float uShadowOn;
float sunShadow(vec3 p, vec3 n) {
    if (uShadowOn < 0.5) return 1.0;
    vec4 c = uShadowVP * vec4(p + n * 0.025, 1.0);
    vec3 s = c.xyz / c.w * 0.5 + 0.5;
    if (s.x <= 0.0 || s.x >= 1.0 || s.y <= 0.0 || s.y >= 1.0 || s.z >= 1.0) return 1.0;
    s.z -= 0.0006;
    float texel = 1.5 / float(textureSize(uShadowMap, 0).x);
    float sum = 0.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) sum += texture(uShadowMap, vec3(s.xy + vec2(float(x), float(y)) * texel, s.z));
    return sum / 9.0;
}
uniform vec3 uHemiSky;
uniform vec3 uHemiGround;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
// 点光 6 盏（位置 + 照到多远、颜色 × 强度）、聚光 3 盏（位置、朝光源的方向、颜色、外圈 cos / 内圈 cos / 距离）、环境光
uniform vec4 uPL[6];
uniform vec3 uPC[6];
uniform vec3 uSpotPos[3];
uniform vec3 uSpotDir[3];
uniform vec3 uSpotColor[3];
uniform vec3 uSpotParam[3];
uniform vec3 uAmbient;
uniform vec3 uMistColor;
uniform float uMistAmount;
uniform float uTime;
uniform vec2 uWind;
uniform vec4 uGlowA;
uniform vec3 uGlowColorA;
uniform vec4 uGlowB;
uniform vec3 uGlowColorB;
uniform float uHaze;
uniform float uLightning;
uniform vec3 uCamPos;
uniform vec3 uCamFwd;
uniform float uSnow;
uniform vec3 uSnowColor;
// 屋顶（雪不落在下面）：最多 4 块，x0 z0 x1 z1 + 高度
uniform vec4 uRoof[4];
uniform vec4 uRoofY;
bool kSheltered(vec3 w) {
    for (int i = 0; i < 4; i++) {
        vec4 r = uRoof[i];
        if (w.x > r.x && w.x < r.z && w.z > r.y && w.z < r.w && w.y < uRoofY[i] - 0.05) return true;
    }
    return false;
}

float pHash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float pNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(pHash(i), pHash(i + vec2(1.0, 0.0)), u.x), mix(pHash(i + vec2(0.0, 1.0)), pHash(i + vec2(1.0, 1.0)), u.x), u.y);
}
float pFbm(vec2 p) {
    float value = 0.0;
    float amplitude = 0.5;
    for (int i = 0; i < 4; i++) {
        value += amplitude * pNoise(p);
        p = p * 2.03 + vec2(17.1, 9.2);
        amplitude *= 0.5;
    }
    return value;
}
float toonStep(float dotNL) {
    float c = clamp(floor((dotNL * 0.5 + 0.5) * 4.0), 0.0, 3.0);
    return c < 0.5 ? 0.3373 : (c < 1.5 ? 0.5725 : (c < 2.5 ? 0.8078 : 1.0));
}
float attenuation(float d, float cutoff) {
    float f = 1.0 / max(d * d, 0.01);
    if (cutoff > 0.0) { float r = d / cutoff; float k = clamp(1.0 - r * r * r * r, 0.0, 1.0); f *= k * k; }
    return f;
}
// 卡通受光：返回出射光；direct 是直射部分的辐照度（湿路面的雨点闪光按它）。
vec3 toonLight(vec3 diffuse, vec3 n, vec3 p, out vec3 direct) {
    vec3 indirect = mix(uHemiGround, uHemiSky, 0.5 * n.y + 0.5) + uAmbient;
    direct = toonStep(dot(n, uSunDir)) * uSunColor * sunShadow(p, n);
    for (int i = 0; i < 6; i++) {
        vec3 l = uPL[i].xyz - p;
        float d = length(l);
        direct += toonStep(dot(n, l / d)) * uPC[i] * attenuation(d, uPL[i].w);
    }
    for (int i = 0; i < 3; i++) {
        vec3 sl = uSpotPos[i] - p;
        float sd = length(sl);
        vec3 sdir = sl / sd;
        float cone = smoothstep(uSpotParam[i].x, uSpotParam[i].y, dot(sdir, uSpotDir[i]));
        direct += toonStep(dot(n, sdir)) * uSpotColor[i] * attenuation(sd, uSpotParam[i].z) * cone;
    }
    return diffuse * (indirect + direct) * 0.31830988;
}
float snowHash(vec2 p) { return fract(sin(dot(p, vec2(41.7, 289.3))) * 43758.5453); }
float snowNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(snowHash(i), snowHash(i + vec2(1.0, 0.0)), u.x), mix(snowHash(i + vec2(0.0, 1.0)), snowHash(i + vec2(1.0, 1.0)), u.x), u.y);
}
// 积雪：朝上的面按 积雪量 × 朝上程度 × 噪声 混成雪色；屋顶下面不积。
vec3 snowCover(vec3 color, vec3 n, vec3 w) {
    if (uSnow <= 0.001) return color;
    float noise = snowNoise(w.xz * 2.6) * 0.65 + snowNoise(w.xz * 7.1) * 0.35;
    float cover = smoothstep(0.5, 0.85, n.y) * smoothstep(1.0 - uSnow * 0.9, 1.16 - uSnow * 0.9, noise + 0.25);
    if (kSheltered(w)) cover = 0.0;
    return mix(color, uSnowColor, cover * min(1.0, uSnow * 1.4));
}
// 贴地的雾、灯在雾里散开、雾天的远处发灰、闪电（postPasses.ts 的氛围 pass）。
vec3 atmosphere(vec3 rgb, vec3 world) {
    float height = max(world.y, 0.0);
    float drift = pFbm(world.xz * 0.32 + uWind * uTime) * 0.65 + pFbm(world.xz * 0.9 - uWind * uTime * 1.7) * 0.35;
    float density = uMistAmount * exp(-height / 0.55) * (0.35 + 0.9 * drift);
    vec2 da = world.xz - uGlowA.xz;
    vec2 db = world.xz - uGlowB.xz;
    vec3 lit = uMistColor
        + uGlowColorA * exp(-dot(da, da) / (uGlowA.w * uGlowA.w)) * exp(-height / 2.2)
        + uGlowColorB * exp(-dot(db, db) / (uGlowB.w * uGlowB.w)) * exp(-height / 3.0);
    rgb = mix(rgb, lit, clamp(density, 0.0, 0.85));
    float d = dot(world - uCamPos, uCamFwd);
    rgb = mix(rgb, uMistColor, uHaze * (0.3 + 0.7 * smoothstep(50.0, 70.0, d)));
    return rgb + rgb * uLightning * 0.18;
}
vec3 neutralTone(vec3 color) {
    float x = min(color.r, min(color.g, color.b));
    float offset = x < 0.08 ? x - 6.25 * x * x : 0.04;
    color -= offset;
    float peak = max(color.r, max(color.g, color.b));
    if (peak < 0.76) return color;
    float d = 0.24;
    float newPeak = 1.0 - d * d / (peak + d - 0.76);
    color *= newPeak / peak;
    float g = 1.0 - 1.0 / (0.15 * (peak - newPeak) + 1.0);
    return mix(color, vec3(newPeak), g);
}
vec3 toSrgb(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(pow(c, vec3(0.41666)) * 1.055 - 0.055, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
}
vec3 toLinear(vec3 c) {
    return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, vec3(lessThanEqual(c, vec3(0.04045))));
}
vec3 finish(vec3 c) { return toSrgb(neutralTone(max(c, 0.0))); }
"""

    const val WORLD_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in float aSlot;
layout(location = 3) in float aShade;
uniform mat4 uViewProj;
uniform mat4 uModel;
uniform vec4 uSlots[128];
out vec3 vWorld;
out vec3 vNormal;
out vec4 vColor;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0);
    vWorld = w.xyz;
    vNormal = mat3(uModel) * aNormal;
    vec4 s = uSlots[int(aSlot + 0.5)];
    vColor = vec4(s.rgb * aShade, s.w);
    gl_Position = uViewProj * w;
}
"""

    val WORLD_FS = """#version 300 es
$COMMON
uniform float uRain;
uniform float uWet;
uniform vec3 uSky;
uniform vec2 uPuddleOffset;
uniform float uPuddleAmount;
uniform float uGlassAlpha;
// 湿路面的倒影（fx/reflection.ts + ground.ts）：镜像相机画的亮东西（灯、招牌、大屏），按 uReflectMatrix 取
uniform sampler2D uReflection;
uniform mat4 uReflectMatrix;
uniform float uReflectOn;
// 只画自发光的部分（画倒影那一遍用）
uniform float uGlowOnly;
// 底鼓涟漪：从歌词屏前的地面荡开（四圈：年龄、幅度）
uniform vec2 uKickCenter;
uniform vec4 uKickAge;
uniform vec4 uKickAmp;
in vec3 vWorld;
in vec3 vNormal;
in vec4 vColor;
out vec4 fragColor;
float kHash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float kNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(kHash(i), kHash(i + vec2(1.0, 0.0)), u.x), mix(kHash(i + vec2(0.0, 1.0)), kHash(i + vec2(1.0, 1.0)), u.x), u.y);
}
float kPuddle(vec2 p, float bias) {
    float n = kNoise(p * 0.62 + uPuddleOffset) * 0.62 + kNoise(p * 1.7 - uPuddleOffset * 1.3) * 0.38;
    float threshold = mix(0.78, 0.46, uPuddleAmount) + bias;
    return smoothstep(threshold, threshold + 0.05, n);
}
vec3 kRippleLayer(vec2 p, float scale, float t, float salt) {
    vec2 q = p * scale;
    vec2 cell = floor(q);
    vec2 center = cell + 0.22 + 0.56 * vec2(kHash(cell + salt), kHash(cell + salt + 7.13));
    float period = 0.75 + 0.9 * kHash(cell + salt + 3.31);
    float phase = fract(t / period + kHash(cell + salt + 11.7));
    float alive = step(kHash(cell + salt + floor(t / period + kHash(cell + salt + 11.7)) * 0.37), uRain);
    vec2 d = q - center;
    float dist = length(d);
    float radius = phase * 0.46;
    float band = 1.0 - smoothstep(0.0, 0.07, abs(dist - radius));
    float fade = (1.0 - phase) * alive;
    float wave = sin((dist - radius) * 48.0) * band * fade;
    return vec3(normalize(d + 1e-4) * wave, band * fade);
}
float kGlint(vec2 p, float t) {
    vec2 q = p * 14.0;
    vec2 cell = floor(q);
    float h = kHash(cell + 3.7);
    float period = 0.5 + h * 1.1;
    float beat = t / period + h * 7.0;
    float drop = floor(beat);
    vec2 center = cell + 0.2 + 0.6 * vec2(kHash(cell + drop * 0.71), kHash(cell + drop * 1.37 + 9.1));
    float d = length(q - center);
    float aa = fwidth(d) + 1e-4;
    return (1.0 - smoothstep(0.16 - aa, 0.16 + aa, d)) * (1.0 - fract(beat)) * step(0.45, h);
}
vec3 kKick(vec2 p, float age, float amp) {
    float a = max(age, 0.0);
    vec2 d = p - uKickCenter;
    float dist = length(d);
    float radius = a * 6.5;
    float band = 1.0 - smoothstep(0.0, 0.18 + 0.3 * a, abs(dist - radius));
    float left = clamp(1.0 - a / 1.3, 0.0, 1.0);
    float fade = amp * left * left * step(0.0, age);
    float wave = sin((dist - radius) * 7.0) * band * fade;
    return vec3(normalize(d + 1e-4) * wave, band * fade);
}
vec3 kReflect(vec2 uv, float rough) {
    float bias = mix(0.6, 1.8, rough);
    float reach = mix(10.0, 26.0, rough) / float(textureSize(uReflection, 0).y);
    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (int i = -4; i <= 4; i++) {
        float t = float(i) / 4.0;
        float w = 1.0 - abs(t) * 0.75;
        sum += toLinear(texture(uReflection, uv + vec2(0.0, t * reach), bias).rgb) * w;
        total += w;
    }
    return sum / (total * 0.6);
}
void main() {
    if (uClip > 0.0 && (abs(vWorld.x) > uClip || abs(vWorld.z) > uClip)) discard;
    float mode = vColor.w;
    if (uGlowOnly > 0.5 && !(mode > 0.5 && mode < 1.5)) discard;
    vec3 rgb;
    float alpha = 1.0;
    if (mode > 0.5 && mode < 1.5) {
        rgb = vColor.rgb;
    } else {
        vec3 n = normalize(vNormal);
        if (!gl_FrontFacing && mode > 2.5) n = -n;
        vec3 diffuse = vColor.rgb;
        if (mode < 2.5) diffuse = snowCover(diffuse, n, vWorld);
        vec3 direct;
        rgb = toonLight(diffuse, n, vWorld, direct);
        if (mode > 1.5 && mode < 2.5 && (uWet > 0.0 || uRain > 0.0)) {
            vec2 kp = vWorld.xz;
            float bias = vWorld.y > 0.06 ? 0.06 : 0.0;
            float puddle = kPuddle(kp, bias) * smoothstep(0.15, 0.85, uWet) * (1.0 - min(1.0, uSnow * 1.5));
            vec3 ripple = kRippleLayer(kp, 2.3, uTime, 0.0) + kRippleLayer(kp, 3.9, uTime * 1.13, 19.0) * 0.7;
            float lit = dot(direct, vec3(0.299, 0.587, 0.114)) * 0.31830988;
            float glint = kGlint(kp, uTime) * uRain * smoothstep(0.03, 0.4, lit) * (1.0 - min(1.0, uSnow * 1.5));
            vec3 kick = vec3(0.0);
            if (any(greaterThan(uKickAmp, vec4(0.0)))) {
                kick = kKick(kp, uKickAge.x, uKickAmp.x) + kKick(kp, uKickAge.y, uKickAmp.y)
                    + kKick(kp, uKickAge.z, uKickAmp.z) + kKick(kp, uKickAge.w, uKickAmp.w);
                kick *= smoothstep(0.10, 0.60, uWet) * (1.0 - min(1.0, uSnow * 1.5));
            }
            vec3 reflection = vec3(0.0);
            if (uReflectOn > 0.5) {
                vec4 rc = uReflectMatrix * vec4(vWorld, 1.0);
                reflection = kReflect(rc.xy / rc.w + ripple.xy * mix(0.004, 0.018, puddle) + kick.xy * mix(0.09, 0.15, puddle), 1.0 - puddle);
            }
            vec3 wet = rgb * mix(1.0, 0.62, uWet) + uSky * 0.05 * uWet + reflection * 0.75 * 0.7 * uWet;
            vec3 pool = rgb * 0.36 + uSky * 0.16 + reflection * 0.75 * 1.35 + ripple.z * uSky * 0.6;
            rgb = mix(wet, pool, puddle) + glint * (vec3(lit) * 3.0 + reflection);
            rgb += kick.z * (reflection * 0.75 * 3.6 + uSky * 2.4 + 0.24) * mix(0.6, 1.0, puddle);
        }
        if (mode > 2.5) alpha = uGlassAlpha;
    }
    rgb = atmosphere(rgb, vWorld);
    fragColor = vec4(finish(rgb), alpha);
}
"""

    /** 贴图招牌：0 自发光（贴图 × 亮度）、1 受光（卡通 + 一点自发光）、2 加色（贴图 × 亮度 × α）、3 / 4 地上的光斑（圆 / 条）。 */
    const val SIGN_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
uniform mat4 uViewProj;
out vec3 vWorld;
out vec3 vNormal;
out vec2 vUv;
void main() {
    vWorld = aPos;
    vNormal = aNormal;
    vUv = aUv;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    val SIGN_FS = """#version 300 es
$COMMON
uniform sampler2D uMap;
uniform int uMode;
uniform vec3 uTint;
uniform float uEmissive;
// 全息屏（kowloon/hologram.ts）：面板的扫描线、撕裂、边框，光束的条纹
uniform float uGlitch;
uniform float uAspect;
in vec3 vWorld;
in vec3 vNormal;
in vec2 vUv;
out vec4 fragColor;
vec4 sampleMap(vec2 uv) {
    vec4 t = texture(uMap, vec2(uv.x, 1.0 - uv.y));
    if (t.a > 0.0) t.rgb /= t.a;
    t.rgb = toLinear(t.rgb);
    return t;
}
void main() {
    if (uClip > 0.0 && (abs(vWorld.x) > uClip || abs(vWorld.z) > uClip)) discard;
    if (uMode == 5) {
        vec2 uv = vUv;
        float band = floor(uv.y * 26.0);
        float tear = fract(sin((band + floor(uTime * 24.0) * 3.1) * 91.7) * 43758.5453);
        uv.x += (tear - 0.5) * 0.06 * uGlitch * step(0.55, tear);
        float text = texture(uMap, vec2(uv.x, 1.0 - uv.y)).r;
        float scan = 0.82 + 0.18 * sin(vUv.y * 190.0 - uTime * 8.0);
        float sweepAt = (fract(vUv.y - uTime * 0.22) - 0.5) * 7.0;
        float sweep = exp(-sweepAt * sweepAt) * 0.35;
        vec2 edge = min(vUv, 1.0 - vUv) * vec2(uAspect, 1.0);
        float frame = 1.0 - smoothstep(0.006, 0.016, min(edge.x, edge.y));
        float corner = step(min(edge.x, edge.y), 0.035) * step(max(edge.x, edge.y), 0.12);
        float fill = 0.07 + 0.06 * (1.0 - vUv.y);
        float flicker = 0.9 + 0.1 * fract(sin(floor(uTime * 14.0) * 91.7) * 43758.5453);
        float intensity = (text * 1.35 + frame * 0.5 + corner * 0.6 + fill) * scan * flicker + sweep * (0.15 + text * 0.4);
        fragColor = vec4(finish(uTint * intensity * (1.0 - 0.4 * uGlitch)), 1.0);
        return;
    }
    if (uMode == 6) {
        float across = max(0.0, 1.0 - abs(vUv.x - 0.5) * 2.0);
        float streak = 0.75 + 0.25 * sin(vUv.x * 40.0 + uTime * 1.3) * sin(vUv.y * 9.0 - uTime * 3.0);
        float alpha = pow(across, 1.5) * (0.35 + 0.65 * (1.0 - vUv.y)) * streak;
        fragColor = vec4(finish(uTint * alpha * 0.3), 1.0);
        return;
    }
    if (uMode >= 3) {
        vec2 c = vUv * 2.0 - 1.0;
        float d = uMode == 3 ? length(c) : max(abs(c.x) * 0.9, abs(c.y));
        float falloff = max(0.0, 1.0 - d);
        float bias = uMode == 3 ? 1.0 : 0.55 + 0.45 * (c.y + 1.0) / 2.0;
        fragColor = vec4(finish(uTint * falloff * falloff * bias), 1.0);
        return;
    }
    vec4 t = sampleMap(vUv);
    if (uMode == 0) {
        fragColor = vec4(finish(atmosphere(t.rgb * uTint, vWorld)), 1.0);
    } else if (uMode == 1) {
        vec3 n = normalize(vNormal);
        if (!gl_FrontFacing) n = -n;
        vec3 direct;
        vec3 rgb = toonLight(t.rgb, n, vWorld, direct) + t.rgb * uEmissive;
        fragColor = vec4(finish(atmosphere(rgb, vWorld)), 1.0);
    } else {
        fragColor = vec4(finish(t.rgb * uTint) * t.a, 1.0);
    }
}
"""

    val SCREEN_FS = """#version 300 es
$COMMON
uniform sampler2D uMap;
uniform vec3 uBase;
uniform float uBright;
uniform float uLitGain;
uniform float uUnlitGain;
uniform vec3 uRowBottom;
uniform vec3 uReveal;
uniform float uSoft;
uniform vec2 uCells;
uniform float uGlitch;
uniform float uPeak;
uniform vec3 uSheen;
uniform vec4 uSwellAt;
uniform vec4 uSwellAmp;
uniform vec3 uCamDir;
in vec3 vWorld;
in vec3 vNormal;
in vec2 vUv;
out vec4 fragColor;
float bHash(float n) { return fract(sin(n * 127.1) * 43758.5453); }
vec4 tex(vec2 uv) {
    vec4 t = texture(uMap, vec2(uv.x, 1.0 - uv.y));
    if (t.a > 0.0) t.rgb /= t.a;
    t.rgb = toLinear(t.rgb);
    return t;
}
void main() {
    vec2 uv = vUv;
    float tear = bHash(floor(vUv.y * 22.0) + floor(uTime * 24.0) * 7.0);
    uv.x += (tear - 0.5) * 0.08 * uGlitch * step(0.62, tear);
    vec2 cellUv = vUv * uCells;
    vec2 perPixel = fwidth(cellUv);
    float grid = 1.0 - smoothstep(0.3, 0.55, max(perPixel.x, perPixel.y));
    float y = 1.0 - vUv.y;
    float split = 0.0008 + 0.006 * uGlitch;
    vec4 unlit = tex(vec2(uv.x, 0.5 + uv.y * 0.5));
    vec4 litR = tex(vec2(uv.x + split, uv.y * 0.5));
    vec4 litG = tex(vec2(uv.x, uv.y * 0.5));
    vec4 litB = tex(vec2(uv.x - split, uv.y * 0.5));
    float reveal = y < uRowBottom.x ? uReveal.x : (y < uRowBottom.y ? uReveal.y : uReveal.z);
    float snapped = (floor(vUv.x * uCells.x) + 0.5) / uCells.x;
    float on = 1.0 - smoothstep(reveal - uSoft, reveal + uSoft, mix(vUv.x, snapped, grid));
    float edge = smoothstep(0.0, 0.03, vUv.x) * smoothstep(1.0, 0.97, vUv.x) * smoothstep(0.0, 0.06, vUv.y) * smoothstep(1.0, 0.94, vUv.y);
    vec3 base = uBase * (0.92 + 0.08 * smoothstep(1.0, 0.0, y)) * (0.8 + 0.2 * edge);
    vec3 color = mix(base, unlit.rgb * uUnlitGain, unlit.a);
    color = mix(color, vec3(litR.r, litG.g, litB.b) * uLitGain, vec3(litR.a, litG.a, litB.a) * on);
    vec2 f = fract(cellUv) - 0.5;
    float gap = smoothstep(0.5, 0.38, abs(f.x)) * smoothstep(0.5, 0.36, abs(f.y));
    vec3 stripe = clamp(1.6 - abs(vec3(fract(cellUv.x) * 3.0) - vec3(0.5, 1.5, 2.5)) * 1.1, 0.0, 1.0) * 2.0;
    vec3 mask = gap * mix(vec3(1.0), stripe, 0.35) / 0.78;
    color *= mix(vec3(1.0), mask, grid * 0.8);
    float roll = fract(vUv.y + uTime * 0.07);
    color *= (1.0 + 0.045 * exp(-pow((roll - 0.5) * 9.0, 2.0))) * (1.0 - 0.3 * uGlitch);
    color += (bHash(dot(floor(cellUv), vec2(1.0, 157.0)) + floor(uTime * 30.0)) - 0.5) * 0.12 * uGlitch;
    color = max(color * uBright, 0.0);
    vec4 swellDx = vec4(vUv.x) - uSwellAt;
    float swell = 1.0 - exp(-dot(uSwellAmp, 0.2 + 0.8 * exp(-swellDx * swellDx * 10.0)));
    color = color * (1.0 + 0.85 * swell) + uBase * 0.5 * swell;
    float peak = max(max(color.r, color.g), color.b);
    color *= min(1.0, (uPeak + 0.55 * swell) / max(peak, 1e-4));
    float fresnel = pow(1.0 - clamp(dot(normalize(vNormal), uCamDir), 0.0, 1.0), 3.0);
    float glare = smoothstep(0.22, 0.0, abs(vUv.x * 0.7 + vUv.y * 0.9 - 1.05));
    color += uSheen * (0.035 + 0.22 * fresnel + 0.05 * glare);
    fragColor = vec4(finish(atmosphere(color, vWorld)), 1.0);
}
"""

    val LED_FS = """#version 300 es
$COMMON
uniform sampler2D uMap;
uniform vec3 uLed;
uniform float uScroll;
uniform float uUsed;
uniform float uWindow;
uniform float uDots;
uniform float uAspect;
uniform float uBright;
in vec3 vWorld;
in vec3 vNormal;
in vec2 vUv;
out vec4 fragColor;
void main() {
    vec2 grid = vec2(floor(uDots * uAspect), uDots);
    vec2 cell = floor(vUv * grid);
    vec2 f = fract(vUv * grid) - 0.5;
    vec2 sampleUv = (cell + 0.5) / grid;
    float u = fract(uScroll + sampleUv.x * uWindow) * uUsed;
    float a = texture(uMap, vec2(u, 1.0 - sampleUv.y)).r;
    float dotMask = 1.0 - smoothstep(0.28, 0.42, length(f));
    vec3 off = vec3(0.025, 0.022, 0.03);
    vec3 color = mix(off, mix(uLed * 0.08, uLed * 2.2, a) * uBright, dotMask);
    fragColor = vec4(finish(atmosphere(color, vWorld)), 1.0);
}
"""

    const val SKY_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.9999, 1.0);
}
"""

    val SKY_FS = """#version 300 es
$COMMON
uniform vec3 uSkyTop;
uniform vec3 uSkyBottom;
uniform vec3 uCloudColor;
uniform float uCloudAmount;
uniform float uAspect;
in vec2 vUv;
out vec4 fragColor;
void main() {
    // 天空：sRGB 里的竖向渐变（上游是一张 canvas 渐变贴图），两层慢慢漂的云，闪电时从云里亮起来。
    vec3 rgb = toLinear(mix(uSkyBottom, uSkyTop, vUv.y));
    vec2 p = vec2(vUv.x * uAspect, vUv.y) * 2.4 + vec2(uTime * 0.012, 0.0);
    float cloud = smoothstep(mix(0.62, 0.38, uCloudAmount), 0.85, pFbm(p)) * smoothstep(0.0, 0.55, vUv.y) * (0.35 + 0.65 * uCloudAmount);
    float wisp = smoothstep(0.55, 0.9, pFbm(p * 2.3 + vec2(uTime * 0.02, 3.1))) * (0.5 + 0.5 * uCloudAmount);
    rgb += uCloudColor * (cloud * 0.55 + wisp * 0.18);
    rgb += vec3(0.578, 0.687, 1.0) * uLightning * (0.18 + 1.1 * cloud + 0.4 * wisp);
    rgb = mix(rgb, uMistColor, uHaze * 0.7);
    fragColor = vec4(finish(rgb), 1.0);
}
"""

    private const val GROUND = """
uniform vec4 uRoof[4];
uniform vec4 uRoofY;
uniform float uGroundY;
uniform float uHalf;
float kGround(vec2 p) {
    float ground = uGroundY;
    for (int i = 0; i < 4; i++) {
        vec4 r = uRoof[i];
        if (p.x > r.x && p.x < r.z && p.y > r.y && p.y < r.w) ground = max(ground, uRoofY[i]);
    }
    return ground;
}
float kHash1(float n) { return fract(sin(n) * 43758.5453123); }
"""

    val RAIN_VS = """#version 300 es
layout(location = 0) in vec4 aSeed;
layout(location = 1) in float aEnd;
uniform mat4 uViewProj;
uniform float uTime;
uniform vec2 uWind;
uniform float uLength;
uniform float uSpeed;
uniform float uDensity;
uniform vec4 uGlints[3];
$GROUND
out float vAlpha;
out float vGlint;
void main() {
    vec2 base = aSeed.xy;
    float ground = kGround(base);
    float fall = 9.5 - ground;
    float speed = uSpeed * (0.85 + 0.3 * aSeed.w);
    float y = 9.5 - mod(uTime * speed + aSeed.z * fall, fall);
    float drop = 9.5 - y;
    vec3 head = vec3(base.x + uWind.x * drop, y, base.y + uWind.y * drop);
    vec3 dir = normalize(vec3(-uWind.x, 1.0, -uWind.y));
    vec3 position = head + dir * uLength * aEnd * (0.75 + 0.5 * aSeed.w);
    position.y = max(position.y, ground);
    float inside = step(abs(head.x), uHalf + 0.1) * step(abs(head.z), uHalf + 0.1);
    float visible = step(aSeed.w, uDensity);
    vAlpha = (1.0 - aEnd * 0.85) * inside * visible * smoothstep(0.0, 0.6, y - ground);
    vGlint = 0.0;
    for (int i = 0; i < 3; i++) {
        vec3 d = head - uGlints[i].xyz;
        vGlint += exp(-dot(d, d) / (uGlints[i].w * uGlints[i].w));
    }
    gl_Position = uViewProj * vec4(position, 1.0);
}
"""

    const val RAIN_FS = """#version 300 es
precision highp float;
uniform vec3 uColor;
uniform vec3 uGlintColor;
uniform float uOpacity;
in float vAlpha;
in float vGlint;
out vec4 fragColor;
void main() {
    float glint = min(1.0, vGlint);
    vec3 color = mix(uColor, uGlintColor, glint) * (1.0 + 2.2 * glint);
    fragColor = vec4(pow(color * vAlpha * uOpacity, vec3(0.4545)), 1.0);
}
"""

    val SPLASH_VS = """#version 300 es
layout(location = 0) in vec2 aCorner;
layout(location = 1) in vec4 aSeed;
uniform mat4 uViewProj;
uniform float uTime;
uniform float uRate;
uniform float uDensity;
$GROUND
out vec2 vUv;
out float vLife;
void main() {
    float cycle = uTime * uRate * (0.8 + 0.4 * aSeed.w) + aSeed.z;
    float index = floor(cycle);
    float life = fract(cycle);
    vec2 p = vec2(kHash1(index * 12.9898 + aSeed.x * 78.233), kHash1(index * 39.346 + aSeed.y * 11.135)) * 2.0 - 1.0;
    p *= uHalf - 0.05;
    float ground = kGround(p);
    float visible = step(aSeed.w, uDensity);
    float size = (0.06 + 0.24 * life) * visible;
    vUv = aCorner + 0.5;
    vLife = life;
    vec3 local = vec3(aCorner.x * size, 0.0, aCorner.y * size);
    gl_Position = uViewProj * vec4(local + vec3(p.x, ground + 0.012, p.y), 1.0);
}
"""

    const val SPLASH_FS = """#version 300 es
precision highp float;
uniform vec3 uColor;
in vec2 vUv;
in float vLife;
out vec4 fragColor;
void main() {
    float d = length(vUv - 0.5) * 2.0;
    float ring = smoothstep(0.62, 0.86, d) * (1.0 - smoothstep(0.86, 1.0, d));
    fragColor = vec4(pow(uColor * ring * (1.0 - vLife) * 1.1, vec3(0.4545)), 1.0);
}
"""

    const val DRIP_VS = """#version 300 es
layout(location = 0) in vec2 aCorner;
layout(location = 1) in vec4 aDrip;
layout(location = 2) in vec2 aTiming;
uniform mat4 uViewProj;
uniform float uTime;
uniform vec3 uCamRight;
out vec2 vUv;
out float vMode;
out float vFade;
void main() {
    float height = aDrip.z - aDrip.w;
    float fallTime = sqrt(2.0 * height / 9.8);
    float splashTime = 0.28;
    float t = mod(uTime + aTiming.y * aTiming.x, aTiming.x);
    vec3 world;
    if (t < fallTime) {
        float y = aDrip.z - 0.5 * 9.8 * t * t;
        float stretch = 0.03 + 0.05 * (t / fallTime);
        world = vec3(aDrip.x, y, aDrip.y) + uCamRight * aCorner.x * 0.026 + vec3(0.0, 1.0, 0.0) * aCorner.y * stretch;
        vMode = 0.0;
        vFade = 1.0;
    } else if (t < fallTime + splashTime) {
        float s = (t - fallTime) / splashTime;
        world = vec3(aDrip.x + aCorner.x * (0.05 + 0.16 * s), aDrip.w + 0.014, aDrip.y + aCorner.y * (0.05 + 0.16 * s));
        vMode = 1.0;
        vFade = 1.0 - s;
    } else {
        world = vec3(0.0, -50.0, 0.0);
        vMode = 0.0;
        vFade = 0.0;
    }
    vUv = aCorner + 0.5;
    gl_Position = uViewProj * vec4(world, 1.0);
}
"""

    const val DRIP_FS = """#version 300 es
precision highp float;
uniform vec3 uColor;
uniform float uAmount;
in vec2 vUv;
in float vMode;
in float vFade;
out vec4 fragColor;
void main() {
    vec2 c = vUv - 0.5;
    float alpha;
    if (vMode < 0.5) {
        alpha = 1.0 - smoothstep(0.3, 0.5, length(c * vec2(1.0, 0.55)));
    } else {
        float d = length(c) * 2.0;
        alpha = smoothstep(0.6, 0.85, d) * (1.0 - smoothstep(0.85, 1.0, d)) * 0.8;
    }
    fragColor = vec4(pow(uColor * alpha * vFade * 1.3 * uAmount, vec3(0.4545)), 1.0);
}
"""

    val SNOW_VS = """#version 300 es
layout(location = 0) in vec4 aSeed;
uniform mat4 uViewProj;
uniform float uTime;
uniform vec2 uWind;
uniform float uDensity;
uniform float uPixelsPerUnit;
uniform vec4 uGlints[3];
$GROUND
out float vAlpha;
out float vGlint;
void main() {
    vec2 base = aSeed.xy;
    float ground = kGround(base);
    float fall = 9.5 - ground;
    float speed = 0.75 + 0.45 * aSeed.w;
    float y = 9.5 - mod(uTime * speed + aSeed.z * fall, fall);
    float drop = 9.5 - y;
    float sway = sin(uTime * 1.1 + aSeed.z * 40.0) * 0.22 + sin(uTime * 2.3 + aSeed.w * 23.0) * 0.08;
    vec3 position = vec3(base.x + uWind.x * drop * 0.6 + sway, y, base.y + uWind.y * drop * 0.6 + sway * 0.6);
    float inside = step(abs(position.x), uHalf + 0.1) * step(abs(position.z), uHalf + 0.1);
    float visible = step(aSeed.w, uDensity);
    vAlpha = inside * visible * smoothstep(0.0, 0.35, y - ground);
    vGlint = 0.0;
    for (int i = 0; i < 3; i++) {
        vec3 d = position - uGlints[i].xyz;
        vGlint += exp(-dot(d, d) / (uGlints[i].w * uGlints[i].w));
    }
    gl_Position = uViewProj * vec4(position, 1.0);
    gl_PointSize = (0.05 + 0.06 * aSeed.w) * uPixelsPerUnit * visible;
}
"""

    const val SNOW_FS = """#version 300 es
precision highp float;
uniform vec3 uColor;
uniform vec3 uGlintColor;
in float vAlpha;
in float vGlint;
out vec4 fragColor;
vec3 toSrgb(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(pow(c, vec3(0.41666)) * 1.055 - 0.055, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
}
void main() {
    float d = length(gl_PointCoord - 0.5) * 2.0;
    float alpha = (1.0 - smoothstep(0.35, 1.0, d)) * vAlpha;
    if (alpha < 0.01) discard;
    vec3 color = mix(uColor, uGlintColor, min(1.0, vGlint) * 0.6);
    fragColor = vec4(toSrgb(color), alpha * 0.9);
}
"""
}
