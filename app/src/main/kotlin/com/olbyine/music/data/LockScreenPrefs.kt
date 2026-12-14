package com.olbyine.music.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** 律动（频谱）锁屏和设计器里频谱图层共用的参数。 */
data class SpectrumConfig(
    /** circle 环形 / bars 条形 / mirror 镜像 / wave 波形 / dots 点阵 */
    val shape: String = "circle",
    val bars: Int = 72,
    val minHz: Float = 35f,
    val maxHz: Float = 14_000f,
    /** 灵敏度：越大条越高。 */
    val sensitivity: Float = 1.25f,
    /** 回落平滑：0 立刻落下，越大越缓。 */
    val smoothing: Float = .62f,
    /** 画面抖动：低音来时整个频谱跟着晃，0 关闭（默认关）。 */
    val shake: Float = 0f,
    /** 封面跳动：环形中间的封面随低音放大一下，0 关闭。 */
    val pulse: Float = 1f,
    /** 低音上限频率：多少赫兹以下算“低音”，用来驱动震动。 */
    val bassHz: Float = 150f,
    val particles: Boolean = true,
    val peaks: Boolean = true,
    /** cover 封面取色 / rainbow 彩虹 / white 白色 */
    val color: String = "cover",
    val rotate: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("shape", shape).put("bars", bars).put("minHz", minHz.toDouble()).put("maxHz", maxHz.toDouble())
        .put("sensitivity", sensitivity.toDouble()).put("smoothing", smoothing.toDouble()).put("shake", shake.toDouble()).put("pulse", pulse.toDouble())
        .put("bassHz", bassHz.toDouble()).put("particles", particles).put("peaks", peaks).put("color", color).put("rotate", rotate)

    companion object {
        fun fromJson(json: JSONObject?): SpectrumConfig {
            val d = SpectrumConfig()
            if (json == null) return d
            return SpectrumConfig(
                shape = json.optString("shape", d.shape),
                bars = json.optInt("bars", d.bars).coerceIn(16, 160),
                minHz = json.optDouble("minHz", d.minHz.toDouble()).toFloat().coerceIn(20f, 2_000f),
                maxHz = json.optDouble("maxHz", d.maxHz.toDouble()).toFloat().coerceIn(500f, 20_000f),
                sensitivity = json.optDouble("sensitivity", d.sensitivity.toDouble()).toFloat().coerceIn(.3f, 3f),
                smoothing = json.optDouble("smoothing", d.smoothing.toDouble()).toFloat().coerceIn(0f, .95f),
                // 旧版本没有 pulse，那时 shake 同时管封面跳动和画面抖动；升级后抖动一律先关掉
                shake = if (json.has("pulse")) json.optDouble("shake", d.shake.toDouble()).toFloat().coerceIn(0f, 3f) else 0f,
                pulse = json.optDouble("pulse", d.pulse.toDouble()).toFloat().coerceIn(0f, 3f),
                bassHz = json.optDouble("bassHz", d.bassHz.toDouble()).toFloat().coerceIn(40f, 400f),
                particles = json.optBoolean("particles", d.particles),
                peaks = json.optBoolean("peaks", d.peaks),
                color = json.optString("color", d.color),
                rotate = json.optBoolean("rotate", d.rotate),
            )
        }
    }
}

/** 锁屏专用的设置：频谱参数、当前使用的自定义设计。单独存一份，不挤进主设置。 */
class LockScreenPrefs private constructor(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("lock_screen", Context.MODE_PRIVATE)

    private val _spectrum = MutableStateFlow(
        SpectrumConfig.fromJson(runCatching { preferences.getString(KEY_SPECTRUM, null)?.let(::JSONObject) }.getOrNull()),
    )
    val spectrum: StateFlow<SpectrumConfig> = _spectrum.asStateFlow()

    private val _customDesign = MutableStateFlow(preferences.getString(KEY_CUSTOM, null))
    /** 锁屏样式选“自定义”时用哪个设计（设计目录名）。 */
    val customDesign: StateFlow<String?> = _customDesign.asStateFlow()

    fun setSpectrum(value: SpectrumConfig) {
        _spectrum.value = value
        preferences.edit().putString(KEY_SPECTRUM, value.toJson().toString()).apply()
    }

    fun updateSpectrum(change: (SpectrumConfig) -> SpectrumConfig) = setSpectrum(change(_spectrum.value))

    fun setCustomDesign(id: String?) {
        _customDesign.value = id
        preferences.edit().putString(KEY_CUSTOM, id).apply()
    }

    companion object {
        private const val KEY_SPECTRUM = "spectrum"
        private const val KEY_CUSTOM = "custom_design"

        @Volatile private var instance: LockScreenPrefs? = null

        fun get(context: Context): LockScreenPrefs =
            instance ?: synchronized(this) { instance ?: LockScreenPrefs(context).also { instance = it } }
    }
}
