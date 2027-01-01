package com.olbyine.music.ui

/**
 * 播放页（封面页、歌词页）背景里除 Apple Music 流光和 AMLL 流体以外的几套效果。
 * 颜色全部取自封面：[FLOW_PRESETS] 里的程序和 AMLL 流体用同一组参数（imageA / imageB 是上一首、这一首的封面色块），
 * 所以切歌时的渐变、跟着低音起伏、暂停时停住都和原来的背景一样。
 */
internal val BACKGROUND_STYLES: List<Pair<String, String>> = buildList {
    add("ios" to "Apple Music 流光")
    add("amll" to "AMLL 流体")
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        add("aurora" to "极光")
        add("silk" to "丝绸")
        add("water" to "水波")
        add("stars" to "星河")
        add("bokeh" to "光斑")
    }
    add("still" to "静止的模糊封面")
    add("off" to "关闭")
}

internal const val BACKGROUND_STYLE_HINT = "流光、流体、极光、丝绸、水波、星河、光斑，颜色都来自封面，封面页和歌词页共用；关闭时底色跟随深浅模式，不显示图片、动态视频和背景特效"

private const val HEAD = """
uniform shader imageA;
uniform shader imageB;
uniform float2 resolution;
uniform float2 texSize;
uniform float time;
uniform float mixT;
uniform float pulse;

half3 cover(float2 uv) {
    float2 p = uv * texSize;
    return mix(imageA.eval(p).rgb, imageB.eval(p).rgb, half(mixT));
}

half3 lift(half3 c, float target) {
    float top = max(float(c.r), max(float(c.g), float(c.b)));
    return c * half(clamp(target / max(top, 0.05), 0.7, 2.6));
}

float hash(float2 p) {
    float3 q = fract(float3(p.x, p.y, p.x) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
        mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}

half4 finish(half3 c, float2 p) {
    float grain = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
    return half4(clamp(c + half3(half(grain / 255.0)), half3(0.03), half3(0.66)), 1.0);
}
"""

/** 极光：三道光幕从上往下错开，下沿亮、往上散开，竖纹慢慢移动 */
private const val AURORA = HEAD + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float x = uv.x * resolution.x / resolution.y;
    half3 color = cover(float2(0.5 + 0.3 * sin(time * 0.05), 0.2 + 0.6 * uv.y)) * half(mix(0.40, 0.22, uv.y));
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float drift = time * (0.06 + 0.02 * fi);
        float wave = noise(float2(x * 3.0 + fi * 7.3 + drift, drift * 1.7));
        float edge = 0.30 + 0.21 * fi + (wave - 0.5) * 0.36;
        float rays = 0.55 + 0.45 * noise(float2(x * 24.0 + wave * 6.0 + drift * 5.0, fi * 3.1 + drift));
        float above = edge - uv.y;
        float body = smoothstep(-0.06, 0.03, above) * exp(-max(above, 0.0) * (4.0 + 1.2 * fi));
        half3 ink = lift(cover(float2(0.15 + 0.33 * fi + 0.1 * sin(time * 0.07 + fi * 2.0), 0.25 + 0.2 * fi)), 0.78);
        color += ink * half(body * rays * (0.62 + 0.35 * pulse));
    }
    return finish(color, fragCoord);
}
"""

/** 丝绸：几层扭曲叠成的褶皱，亮面有一条细细的反光 */
private const val SILK = HEAD + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float2 p = float2(uv.x * resolution.x / resolution.y, uv.y) * 2.3;
    float t = time * 0.12;
    float2 q = float2(noise(p + float2(t, -t * 0.6)), noise(p + float2(5.2 - t * 0.7, 1.3 + t)));
    float2 r = p + 1.6 * q;
    float shade = 0.5 + 0.5 * sin((r.x * 1.3 + r.y * 2.1 + noise(r * 1.4 + float2(t, 0.0)) * 2.4) * 2.6 + t * 2.0);
    half3 deep = cover(q * 0.7 + 0.15) * half(0.42);
    half3 bright = lift(cover(float2(0.95, 0.95) - q * 0.6), 0.62);
    half3 color = mix(deep, bright * half(0.88), half(smoothstep(0.08, 0.98, shade)));
    color += lift(bright, 0.8) * half(pow(shade, 16.0) * 0.20 * (1.0 + pulse));
    color *= half(1.0 - 0.25 * uv.y);
    return finish(color, fragCoord);
}
"""

/** 水波：几组方向不同的波叠在一起，水面折弯底下的封面颜色，波峰连成流动的光纹 */
private const val WATER = HEAD + """
float swell(float2 p, float t) {
    float v = 0.0;
    float a = 0.5;
    float f = 1.0;
    float2 d = float2(0.8, 0.6);
    for (int i = 0; i < 4; i++) {
        v += a * sin(dot(p, d) * f * 3.0 + t * (1.0 + 0.3 * float(i)) + v * 1.3);
        d = float2(-0.1288 * d.x - 0.9917 * d.y, 0.9917 * d.x - 0.1288 * d.y);
        f *= 1.55;
        a *= 0.62;
    }
    return v;
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float2 p = float2(uv.x * resolution.x / resolution.y, uv.y) * 2.6;
    float t = time * 0.55;
    float h = swell(p, t);
    float2 slope = float2(swell(p + float2(0.05, 0.0), t) - h, swell(p + float2(0.0, 0.05), t) - h);
    half3 water = cover(uv * 0.8 + 0.1 + slope * 0.55);
    float crest = pow(clamp(1.0 - abs(h), 0.0, 1.0), 7.0);
    half3 color = water * half(mix(0.86, 0.50, uv.y));
    color += lift(water, 0.85) * half(crest * (0.26 + 0.22 * pulse) * (1.0 - 0.55 * uv.y));
    return finish(color, fragCoord);
}
"""

/** 星河：斜着的一条星云，两层远近不同的星星各自明灭 */
private const val STARS = HEAD + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float aspect = resolution.x / resolution.y;
    float2 p = float2(uv.x * aspect, uv.y);
    float t = time * 0.05;
    float2 flow = p * 2.4 + float2(t, -t * 0.6);
    float cloud = 0.55 * noise(flow) + 0.30 * noise(flow * 2.1 + 3.7) + 0.15 * noise(flow * 4.3 + float2(-t, 9.1));
    float across = dot(p - float2(aspect * 0.5, 0.42), float2(0.80, 0.60));
    float band = exp(-across * across * 7.0);
    half3 tint = lift(cover(float2(cloud, 0.2 + 0.6 * uv.y)), 0.72);
    half3 color = cover(float2(0.5, 0.9)) * half(0.20) + tint * half(cloud * cloud * (0.28 + 1.05 * band) * (1.0 + 0.3 * pulse));
    for (int i = 0; i < 2; i++) {
        float fi = float(i);
        float2 g = p * (20.0 + 16.0 * fi) + float2(t * (2.0 - fi), fi * 11.0);
        float2 cell = floor(g);
        float r = hash(cell + fi * 37.0);
        if (r > 0.76) {
            float2 at = 0.25 + 0.5 * float2(hash(cell + 3.1), hash(cell + 7.7));
            float d = length(fract(g) - at);
            float twinkle = 0.5 + 0.5 * sin(time * (0.6 + 2.0 * r) + r * 90.0);
            float star = (1.0 - smoothstep(0.0, 0.11, d)) * (0.25 + 0.75 * twinkle) * (r - 0.70) * 2.6;
            color += mix(half3(1.0), tint, half(0.35)) * half(star * (0.55 + 0.35 * pulse));
        }
    }
    return finish(color, fragCoord);
}
"""

/** 光斑：一颗颗虚化的圆光缓慢飘移，边缘比中间亮一点，像镜头里没对上焦的灯 */
private const val BOKEH = HEAD + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float aspect = resolution.x / resolution.y;
    float2 p = float2(uv.x * aspect, uv.y);
    half3 color = cover(float2(0.2 + 0.6 * uv.x, 0.15 + 0.7 * uv.y)) * half(mix(0.56, 0.34, uv.y));
    for (int i = 0; i < 10; i++) {
        float fi = float(i);
        float s = hash(float2(fi * 1.7 + 0.3, 4.1));
        float u = hash(float2(fi * 3.1 + 0.9, 9.2));
        float2 at = float2(aspect * (0.5 + 0.60 * sin(time * (0.030 + 0.045 * s) + fi * 2.4)), 0.5 + 0.55 * cos(time * (0.026 + 0.038 * u) + fi * 1.7));
        float d = length(p - at) / (mix(0.06, 0.19, s) * (1.0 + 0.12 * pulse));
        float soft = mix(0.55, 0.86, u);
        float disc = 1.0 - smoothstep(soft, 1.0, d);
        float rim = smoothstep(0.5, 0.95, d) * disc;
        color += lift(cover(float2(s, u)), 0.80) * half(disc * (0.09 + 0.10 * u) + rim * 0.07);
    }
    return finish(color, fragCoord);
}
"""

internal val FLOW_PRESETS: Map<String, String> = mapOf(
    "aurora" to AURORA,
    "silk" to SILK,
    "water" to WATER,
    "stars" to STARS,
    "bokeh" to BOKEH,
)
