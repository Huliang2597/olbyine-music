// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/nebbia/{nebbiaChars.ts（emoji → 图标、句尾涂鸦）, nebbiaGlyphs.ts（图标笔画）}
// 图标线稿取自 Lucide（ISC License, Copyright (c) Lucide Contributors），按 24×24 的路径在这里重写成 SVG path 字符串
// （圆写成两段弧、多边形写成闭合折线）；上游从 lucide-react 运行时取，这里没有那个包。
// 歌词里认得的 emoji 换成图标记号 `icon:<名字>`，像普通字一样一笔一笔写在雾上；没有 emoji 的句子按种子以
// 「句尾涂鸦」的概率在句尾补一个默认图标。
package com.olbyine.music.ui.lyricfx

import android.graphics.PathMeasure
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser

internal const val NEBBIA_ICON_PREFIX = "icon:"

internal fun isNebbiaIcon(ch: String) = ch.startsWith(NEBBIA_ICON_PREFIX)

private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

private val ICONS: Map<String, String> = mapOf(
    "Heart" to "M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z",
    "Star" to "M12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26Z",
    "Moon" to "M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z",
    "Sun" to circle(12f, 12f, 4f) + "M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41",
    "Music" to "M9 18V5l12-2v13" + circle(6f, 18f, 3f) + circle(18f, 16f, 3f),
    "Music2" to circle(8f, 18f, 4f) + "M12 18V2l7 4",
    "Flower" to circle(12f, 12f, 3f) +
        "M12 16.5A4.5 4.5 0 1 1 7.5 12 4.5 4.5 0 1 1 12 7.5a4.5 4.5 0 1 1 4.5 4.5 4.5 4.5 0 1 1-4.5 4.5" +
        "M12 7.5V9M7.5 12H9M16.5 12H15M12 16.5V15M8 8l1.88 1.88M14.12 9.88 16 8M8 16l1.88-1.88M14.12 14.12 16 16",
    "Flower2" to "M12 5a3 3 0 1 1 3 3m-3-3a3 3 0 1 0-3 3m3-3v1M9 8a3 3 0 1 0 3 3M9 8h1m5 0a3 3 0 1 1-3 3m3-3h-1m-2 3v-1" +
        circle(12f, 8f, 2f) + "M12 10v12M12 22c4.2 0 7-1.667 7-5-4.2 0-7 1.667-7 5ZM12 22c-4.2 0-7-1.667-7-5 4.2 0 7 1.667 7 5Z",
    "Sparkles" to "M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z" +
        "M20 3v4M22 5h-4M4 17v2M5 18H3",
    "Cloud" to "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z",
    "CloudRain" to "M4 14.899A7 7 0 1 1 15.71 8h1.79a4.5 4.5 0 0 1 2.5 8.242M16 14v6M8 14v6M12 16v6",
    "Umbrella" to "M22 12a10.06 10.06 1 0 0-20 0ZM12 12v8a2 2 0 0 0 4 0M12 2v1",
    "Cat" to "M12 5c.67 0 1.35.09 2 .26 1.78-2 5.03-2.84 6.42-2.26 1.4.58-.42 7-.42 7 .57 1.07 1 2.24 1 3.44C21 17.9 16.97 21 12 21s-9-3-9-7.56c0-1.25.5-2.4 1-3.44 0 0-1.89-6.42-.5-7 1.39-.58 4.72.23 6.5 2.23A9.04 9.04 0 0 1 12 5Z" +
        "M8 14v.5M16 14v.5M11.25 16.25h1.5L12 17l-.75-.75Z",
    "Smile" to circle(12f, 12f, 10f) + "M8 14s1.5 2 4 2 4-2 4-2M9 9h.01M15 9h.01",
    "Snowflake" to "M2 12h20M12 2v20M20 16l-4-4 4-4M4 8l4 4-4 4M16 4l-4 4-4-4M8 20l4-4 4 4",
    "Leaf" to "M11 20A7 7 0 0 1 9.8 6.1C15.5 5 17 4.48 19 2c1 2 2 4.18 2 8 0 5.5-4.78 10-10 10ZM2 21c0-3 1.85-5.36 5.08-6C9.5 14.52 12 13 13 12",
    "Feather" to "M12.67 19a2 2 0 0 0 1.416-.588l6.154-6.172a6 6 0 0 0-8.49-8.49L5.586 9.914A2 2 0 0 0 5 11.328V18a1 1 0 0 0 1 1zM16 8 2 22M17.5 15H9",
)

private val EMOJI_ICON: Map<String, String> = mapOf(
    "❤" to "Heart", "♥" to "Heart", "💗" to "Heart", "⭐" to "Star", "★" to "Star", "☆" to "Star", "🌙" to "Moon", "☀" to "Sun", "🌞" to "Sun",
    "🎵" to "Music", "♪" to "Music2", "🎶" to "Music", "🌸" to "Flower", "✿" to "Flower2", "🌷" to "Flower2", "✨" to "Sparkles",
    "☁" to "Cloud", "🌧" to "CloudRain", "☂" to "Umbrella", "☔" to "Umbrella", "🐱" to "Cat", "😊" to "Smile", "🙂" to "Smile",
    "❄" to "Snowflake", "🍃" to "Leaf", "🌿" to "Leaf", "🪶" to "Feather",
)

internal val NEBBIA_DEFAULT_DOODLES = listOf("Heart", "Star", "Moon", "Music", "Flower", "Sparkles", "CloudRain", "Umbrella", "Smile", "Leaf")

private val VARIATION = Regex("[\\uFE0F\\u200D]")

/** 认得的 emoji 换成图标记号，其余原样（去掉变体选择符与零宽连接）。 */
internal fun nebbiaIconChar(grapheme: String): String {
    val bare = grapheme.replace(VARIATION, "")
    return EMOJI_ICON[bare]?.let { NEBBIA_ICON_PREFIX + it } ?: bare
}

/** 图标的笔画：沿路径每 0.35 个视框单位取一点，坐标归一到 0..1（与字的骨架笔画同一坐标）。 */
internal fun nebbiaIconPolys(name: String): List<List<FloatArray>>? {
    val d = ICONS[name] ?: return null
    val path = runCatching { PathParser().parsePathString(d).toPath().asAndroidPath() }.getOrNull() ?: return null
    val pm = PathMeasure(path, false)
    val out = ArrayList<List<FloatArray>>()
    val pos = FloatArray(2)
    val step = .35f
    do {
        val len = pm.length
        if (len <= 0f) continue
        val cur = ArrayList<FloatArray>()
        var l = 0f
        while (l <= len + 1e-4f) {
            pm.getPosTan(minOf(l, len), pos, null)
            cur += floatArrayOf(pos[0] / 24f, pos[1] / 24f)
            l += step
        }
        if (cur.size > 1) out += cur
    } while (pm.nextContour())
    return out.takeIf { it.isNotEmpty() }
}
