// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 歌词样式与背景的设置仓库：独立的 SharedPreferences("lyric_fx")，每个样式 / 背景一份 JSON。
// 按 schema 读写（FxTuning），设置页、快捷控件都改这里；Compose 里读的是快照状态，改了立刻重画。
package com.olbyine.music.ui.lyricfx

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

internal object FxSettings {
    private const val PREFS = "lyric_fx"
    private const val KEY_BACKGROUND = "background"
    private const val KEY_INTENSITY = "intensity"
    private const val KEY_COVER_ONLY = "cover_only"
    private const val KEY_FONT_SCALE = "font_scale"
    private const val KEY_SUBTITLE = "subtitle_mode"

    private var prefs: SharedPreferences? = null
    private val styleValues = mutableStateMapOf<String, Map<String, Any?>>()
    private val backgroundValues = mutableStateMapOf<String, Map<String, Any?>>()

    /** 背景类型 id（FxRegistry.backgrounds）；"default" = 沿用播放器背景。 */
    var background by mutableStateOf("default")
        private set
    var intensity by mutableStateOf(FxIntensity.NORMAL)
        private set
    /** 主题颜色只从封面取（folia「仅封面取色」），不往 App 主题色偏。 */
    var coverOnly by mutableStateOf(false)
        private set
    var fontScale by mutableStateOf(1f)
        private set
    var subtitleMode by mutableStateOf(FxSubtitleMode.TRANSLATION)
        private set

    /** 应用的 assets（群唱的内置表情、头像从这里读）。 */
    @Volatile var assets: android.content.res.AssetManager? = null
        private set

    fun init(context: Context) {
        if (assets == null) assets = context.applicationContext.assets
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        background = p.getString(KEY_BACKGROUND, null) ?: "default"
        intensity = runCatching { FxIntensity.valueOf(p.getString(KEY_INTENSITY, null) ?: "") }.getOrDefault(FxIntensity.NORMAL)
        coverOnly = p.getBoolean(KEY_COVER_ONLY, false)
        fontScale = p.getFloat(KEY_FONT_SCALE, 1f)
        subtitleMode = runCatching { FxSubtitleMode.valueOf(p.getString(KEY_SUBTITLE, null) ?: "") }.getOrDefault(FxSubtitleMode.TRANSLATION)
        for ((key, value) in p.all) {
            val json = value as? String ?: continue
            when {
                key.startsWith("style.") -> styleValues[key.removePrefix("style.")] = parse(json)
                key.startsWith("bg.") -> backgroundValues[key.removePrefix("bg.")] = parse(json)
            }
        }
    }

    private fun parse(json: String): Map<String, Any?> = runCatching {
        val o = JSONObject(json)
        o.keys().asSequence().associateWith { k ->
            when (val v = o.get(k)) {
                is Int -> v.toFloat()
                is Long -> v.toFloat()
                is Double -> v.toFloat()
                JSONObject.NULL -> null
                else -> v
            }
        }
    }.getOrDefault(emptyMap())

    private fun write(key: String, values: Map<String, Any?>) {
        val o = JSONObject()
        values.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        prefs?.edit()?.putString(key, o.toString())?.apply()
    }

    fun tuning(style: FxStyle): FxTuning = FxTuning(styleValues[style.id] ?: emptyMap(), style.settings)

    fun tuning(background: FxBackgroundStyle): FxTuning = FxTuning(backgroundValues[background.id] ?: emptyMap(), background.settings)

    fun setStyleValue(style: FxStyle, key: String, value: Any?) {
        val next = (styleValues[style.id] ?: emptyMap()) + (key to value)
        styleValues[style.id] = next
        write("style.${style.id}", next)
    }

    fun resetStyle(style: FxStyle) {
        styleValues.remove(style.id)
        prefs?.edit()?.remove("style.${style.id}")?.apply()
    }

    fun setBackgroundValue(background: FxBackgroundStyle, key: String, value: Any?) {
        val next = (backgroundValues[background.id] ?: emptyMap()) + (key to value)
        backgroundValues[background.id] = next
        write("bg.${background.id}", next)
    }

    fun resetBackground(background: FxBackgroundStyle) {
        backgroundValues.remove(background.id)
        prefs?.edit()?.remove("bg.${background.id}")?.apply()
    }

    fun selectBackground(id: String) {
        background = id
        prefs?.edit()?.putString(KEY_BACKGROUND, id)?.apply()
    }

    fun selectIntensity(value: FxIntensity) {
        intensity = value
        prefs?.edit()?.putString(KEY_INTENSITY, value.name)?.apply()
    }

    fun selectCoverOnly(value: Boolean) {
        coverOnly = value
        prefs?.edit()?.putBoolean(KEY_COVER_ONLY, value)?.apply()
    }

    fun selectFontScale(value: Float) {
        fontScale = value.coerceIn(.6f, 1.6f)
        prefs?.edit()?.putFloat(KEY_FONT_SCALE, fontScale)?.apply()
    }

    fun selectSubtitleMode(value: FxSubtitleMode) {
        subtitleMode = value
        prefs?.edit()?.putString(KEY_SUBTITLE, value.name)?.apply()
    }
}
