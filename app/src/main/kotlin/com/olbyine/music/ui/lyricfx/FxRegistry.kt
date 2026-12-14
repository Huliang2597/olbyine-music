// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 样式与背景的登记表（visualizer/registry.tsx、backgrounds/registry.tsx）：控制面板的网格、步进器都按这里的顺序排。
package com.olbyine.music.ui.lyricfx

internal object FxRegistry {
    val styles: List<FxStyle> by lazy {
        listOf(
            ClassicStyle,
            TiltStyle,
            CadenzaStyle,
            PartitaStyle,
            FumeStyle,
            CladdaghStyle,
            CappellaStyle,
            MonetStyle,
            PendoloStyle,
            HanabiStyle,
            MetaphorStyle,
            NebbiaStyle,
            DioramaStyle,
            MachiStyle,
            StillStyle,
            LumiereStyle,
            SonnetStyle,
            TemperaStyle,
        ).sortedBy { it.order }
    }

    val backgrounds: List<FxBackgroundStyle> by lazy {
        listOf(
            DefaultBackground,
            CommonBackground,
            MonetBackground,
            LatentBackground,
            NomandBackground,
            SoraBackground,
        ).sortedBy { it.order }
    }

    fun style(id: String?): FxStyle? = styles.firstOrNull { it.id == id }

    fun background(id: String?): FxBackgroundStyle = backgrounds.firstOrNull { it.id == id } ?: DefaultBackground
}

/** 「默认」：不画背景，透出播放器自己的背景（流动封面 / 自定义图）。 */
internal val DefaultBackground = FxBackgroundStyle(
    id = "default",
    label = "默认",
    order = 0,
    glyph = FxGlyphs.BG_DEFAULT,
    create = null,
)
