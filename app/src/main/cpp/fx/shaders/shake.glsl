// 字和线条的手抖（同 FxMetaphor.kt 的 SHAKE）：需要 w（世界坐标）和 T（量化时间）。
vec2 metaShake(vec2 w, float T) {
    return vec2(sin(w.y * 1.7 + T * 0.35) + sin(w.x * 0.9 - T * 0.2), sin(w.x * 1.3 - T * 0.3) + sin(w.y * 1.1 + T * 0.25)) * 0.5
        + 0.32 * vec2(sin(w.y * 7.1 + w.x * 2.3 + T * 0.6), sin(w.x * 6.3 - w.y * 1.9 - T * 0.5))
        + 0.12 * vec2(sin(w.y * 37.0 + w.x * 17.0) + sin(w.x * 53.0), sin(w.x * 41.0 - w.y * 13.0) + sin(w.y * 59.0));
}
