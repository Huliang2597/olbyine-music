// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 「空」背景（backgrounds/sora）：纯黑（日间纯白）的天幕上，150 颗星点缓缓横漂、明灭。
// 上游用 WebGL 点精灵画；这里只有 150 个点，用 Canvas 贴一张预先画好的软点更省电，位置、大小、闪烁公式照搬。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal val SoraBackground = FxBackgroundStyle(
    id = "sora",
    label = "空",
    order = 50,
    glyph = FxGlyphs.BG_SORA,
    settings = listOf(
        FxSettingGroup("空背景", listOf(
            FxSetting.Toggle("blank", "完全空白", false, hint = "不再画星空，只显示纯色画面：夜间纯黑，日间纯白"),
        )),
    ),
    quickControls = listOf("blank"),
    create = ::SoraRenderer,
)

private const val SORA_COUNT = 150
private const val SPRITE = 64

private fun soraHash(x: Double, y: Double): Double {
    val v = sin(x * 127.1 + y * 311.7) * 43758.5453123
    return v - floor(v)
}

private class SoraStar(index: Int) {
    private val seed = index * 123.456
    val speed = .008 + soraHash(seed, 1.1) * .024
    val size = .0006 + .0032 * soraHash(seed, 2.2).pow(3.8)
    val yRand = soraHash(seed, 3.3)
    val xRand = soraHash(seed, 4.4)
    val blinkRand = soraHash(seed, 5.5)
    val accent = soraHash(seed, 6.6) > .9
}

private class SoraRenderer(private val env: FxEnv) : FxRenderer {
    private val blank = env.tuning.bool("blank")
    private val day = env.theme.isDaylight
    private val stars = List(SORA_COUNT) { SoraStar(it) }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val sprite: Bitmap = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ALPHA_8).also { bmp ->
        // 软点：alpha = smoothstep(0.5, 0.1, 到中心的距离)
        val px = ByteArray(SPRITE * SPRITE)
        for (y in 0 until SPRITE) for (x in 0 until SPRITE) {
            val dx = (x + .5f) / SPRITE - .5f
            val dy = (y + .5f) / SPRITE - .5f
            val t = ((sqrt(dx * dx + dy * dy) - .5f) / (.1f - .5f)).coerceIn(0f, 1f)
            px[y * SPRITE + x] = (t * t * (3 - 2 * t) * 255).toInt().toByte()
        }
        bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(px))
    }
    private val primaryFilter = PorterDuffColorFilter(Color.rgb(Color.red(env.theme.primary), Color.green(env.theme.primary), Color.blue(env.theme.primary)), PorterDuff.Mode.SRC_IN)
    private val accentFilter = PorterDuffColorFilter(Color.rgb(Color.red(env.theme.accent), Color.green(env.theme.accent), Color.blue(env.theme.accent)), PorterDuff.Mode.SRC_IN)
    private val dst = RectF()
    private var clock = 0.0
    private var lastWall = Double.NaN

    override val animatesWhenPaused get() = false

    override fun draw(canvas: Canvas, frame: FxFrame) {
        canvas.drawColor(if (day) Color.WHITE else Color.BLACK)
        if (blank) return
        // 时间只在播放时往前走（上游 paused 时停住）
        if (!frame.paused && !env.reduceMotion && !lastWall.isNaN()) clock += (frame.wallTime - lastWall).coerceIn(0.0, .1)
        lastWall = if (frame.paused) Double.NaN else frame.wallTime
        val w = env.width.toFloat()
        val h = env.height.toFloat()
        val aspect = w / h
        val hDp = h / env.density
        val margin = .05
        for (s in stars) {
            val blink = .3 + .7 * sin(clock * (1 + s.blinkRand * 2.5) + s.xRand * 6.283)
            if (blink < .01) continue
            val y = -.45 + s.yRand * .9
            var x = s.xRand + clock * s.speed
            x -= floor(x)
            x = x * (aspect + margin * 2) - (aspect * .5 + margin)
            val wave = sin(clock * .3 + s.yRand * 6.283) * .005
            val cx = ((x / (aspect * .5)) + 1) / 2 * w
            val cy = (1 - (y + wave) / .5) / 2 * h
            val sizePx = max(2.0, s.size * hDp * 3.5).toFloat() * env.density
            val r = sizePx / 2
            dst.set(cx.toFloat() - r, cy.toFloat() - r, cx.toFloat() + r, cy.toFloat() + r)
            paint.colorFilter = if (s.accent) accentFilter else primaryFilter
            paint.alpha = (blink.coerceAtMost(1.0) * 255).toInt()
            canvas.drawBitmap(sprite, null, dst, paint)
        }
    }

    override fun release() = sprite.recycle()
}
