package com.olbyine.music.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.olbyine.music.data.Track

internal object ShareCard {
    private const val W = 1080
    private const val H = 1500

    fun render(
        context: Context,
        track: Track,
        lyricLines: List<String>,
        link: String?,
        withWatermark: Boolean = true,
        lyricScale: Float = 1f,
    ): Bitmap {
        val cover = loadCover(context, track)
        val serif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        val all = lyricLines.map { it.trim() }.filter { it.isNotEmpty() }
        val shown = all.take(24)
        val truncated = all.size > shown.size
        val scale = lyricScale.coerceIn(0.7f, 1.6f)
        val lyricSize = (when {
            shown.size <= 2 -> 38f
            shown.size <= 4 -> 34f
            shown.size <= 6 -> 30f
            shown.size <= 9 -> 27f
            else -> 24f
        } * scale).coerceIn(15f, 64f)
        val lyricMaxLines = if (scale >= 1.25f) 3 else 2
        val lyricLayouts = when {
            shown.isEmpty() -> emptyList()
            shown.size == 1 -> listOf(layoutOf("「" + shown[0] + "」", lyricSize, serif, Color.argb(235, 255, 255, 255), lyricMaxLines))
            else -> shown.map { layoutOf(it, lyricSize, serif, Color.argb(235, 255, 255, 255), lyricMaxLines) }
        }
        val lyricGap = 8f * scale
        val lyricBlock = if (lyricLayouts.isEmpty()) 0f
        else lyricLayouts.sumOf { it.height.toDouble() }.toFloat() + lyricGap * (lyricLayouts.size - 1)
        val titleLayout = layoutOf(track.title, 64f, Typeface.DEFAULT_BOLD, Color.WHITE, 2)
        val artistText = listOf(track.artist, track.album)
            .filter { it.isNotBlank() && it != "未知专辑" }
            .joinToString(" · ")
        val artistLayout = if (artistText.isBlank()) null
        else layoutOf(artistText, 36f, Typeface.DEFAULT, Color.argb(200, 255, 255, 255), 1)
        val dotsReserve = if (truncated) lyricSize * 1.45f + lyricGap else 0f
        val height = (H + (lyricBlock + dotsReserve - 430f).coerceAtLeast(0f)).toInt().coerceAtMost(2800)
        val out = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (cover != null) {
            canvas.drawBitmap(backdrop(cover, height), 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawColor(Color.rgb(40, 34, 52))
        }
        canvas.drawRect(0f, 0f, W.toFloat(), height.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.argb(70, 0, 0, 0), Color.argb(190, 0, 0, 0), Shader.TileMode.CLAMP)
        })
        val footerTop = height - 240f
        val coverTop = 130f
        val textGap = 70f
        val lyricsGap = if (lyricLayouts.isEmpty()) 0f else 30f
        val textBlock = titleLayout.height + 10f + (artistLayout?.height ?: 0) + lyricsGap + lyricBlock + dotsReserve
        val size = (footerTop - coverTop - textGap - textBlock).coerceIn(420f, 760f)
        val left = (W - size) / 2f
        val rect = RectF(left, coverTop, left + size, coverTop + size)
        canvas.drawRoundRect(RectF(rect.left, rect.top + 18f, rect.right, rect.bottom + 18f), 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 0, 0, 0)
            maskFilter = android.graphics.BlurMaskFilter(36f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        })
        if (cover != null) {
            val save = canvas.save()
            val path = android.graphics.Path().apply { addRoundRect(rect, 40f, 40f, android.graphics.Path.Direction.CW) }
            canvas.clipPath(path)
            val src = android.graphics.Rect(0, 0, cover.width, cover.height).let { r ->
                val edge = minOf(r.width(), r.height())
                android.graphics.Rect((r.width() - edge) / 2, (r.height() - edge) / 2, (r.width() + edge) / 2, (r.height() + edge) / 2)
            }
            canvas.drawBitmap(cover, src, rect, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            canvas.restoreToCount(save)
        } else {
            canvas.drawRoundRect(rect, 40f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) })
        }
        var y = rect.bottom + textGap
        y = drawLayout(canvas, titleLayout, y)
        artistLayout?.let { y = drawLayout(canvas, it, y + 10f) }
        if (lyricLayouts.isNotEmpty()) {
            val limit = footerTop - (if (truncated) lyricSize * 1.45f + lyricGap else 0f)
            var lyricTop = y + lyricsGap
            var clipped = false
            for (layout in lyricLayouts) {
                if (lyricTop + layout.height > limit) {
                    clipped = true
                    break
                }
                drawLayout(canvas, layout, lyricTop)
                lyricTop += layout.height + lyricGap
            }
            if (clipped || truncated) {
                val more = layoutOf("…", lyricSize, serif, Color.argb(180, 255, 255, 255), 1)
                if (lyricTop + more.height <= footerTop) drawLayout(canvas, more, lyricTop)
            }
        }
        val footer = height - 210f
        if (link != null) {
            val qr = qr(link, 170)
            val qrLeft = W - 90f - 170f
            canvas.drawRoundRect(RectF(qrLeft - 12f, footer - 12f, qrLeft + 182f, footer + 182f), 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            canvas.drawBitmap(qr, qrLeft, footer, null)
        }
        if (withWatermark) {
            val brand = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 46f; typeface = Typeface.DEFAULT_BOLD }
            canvas.drawText("Olbyine", 90f, footer + 70f, brand)
        }
        if (withWatermark || link != null) {
            val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 255, 255, 255); textSize = 30f }
            canvas.drawText(when {
                link == null -> "正在用 Olbyine 听"
                link.contains("soundcloud.com") -> "扫码在 SoundCloud 收听"
                else -> "扫码在网易云音乐收听"
            }, 90f, footer + 124f, sub)
        }
        return out
    }

    private fun layoutOf(text: String, size: Float, typeface: Typeface, color: Int, lines: Int): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size; this.typeface = typeface }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, W - 180)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, top: Float): Float {
        canvas.save()
        canvas.translate(90f, top)
        layout.draw(canvas)
        canvas.restore()
        return top + layout.height
    }

    private fun backdrop(cover: Bitmap, height: Int): Bitmap {
        val targetRatio = W.toFloat() / height
        val coverRatio = cover.width.toFloat() / cover.height
        val cropW = if (coverRatio >= targetRatio) (cover.height * targetRatio).toInt() else cover.width
        val cropH = if (coverRatio >= targetRatio) cover.height else (cover.width / targetRatio).toInt()
        val cropped = Bitmap.createBitmap(
            cover,
            ((cover.width - cropW) / 2).coerceAtLeast(0),
            ((cover.height - cropH) / 2).coerceAtLeast(0),
            cropW.coerceAtLeast(1),
            cropH.coerceAtLeast(1),
        )
        val smallW = (W / 3).coerceAtLeast(1)
        val smallH = (height / 3).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(cropped, smallW, smallH, true)
        val blurred = boxBlur(small, 7)
        val out = Bitmap.createScaledBitmap(blurred, W, height, true)
        blurred.recycle()
        return out
    }

    private fun boxBlur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val buffer = IntArray(w * h)
        val scratch = IntArray(w * h)
        src.getPixels(buffer, 0, w, 0, 0, w, h)
        var current = buffer
        var target = scratch
        repeat(3) {
            blurLine(current, target, w, h, radius, true)
            blurLine(target, current, w, h, radius, false)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(current, 0, w, 0, 0, w, h)
        return out
    }

    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val length = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val window = radius * 2 + 1
        for (line in 0 until lines) {
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (offset in -radius..radius) {
                val color = src[indexOf(horizontal, line, offset.coerceIn(0, length - 1), w)]
                a += (color ushr 24) and 0xFF
                r += (color ushr 16) and 0xFF
                g += (color ushr 8) and 0xFF
                b += color and 0xFF
            }
            for (position in 0 until length) {
                dst[indexOf(horizontal, line, position, w)] =
                    ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val leaving = src[indexOf(horizontal, line, (position - radius).coerceIn(0, length - 1), w)]
                val entering = src[indexOf(horizontal, line, (position + radius + 1).coerceIn(0, length - 1), w)]
                a += ((entering ushr 24) and 0xFF) - ((leaving ushr 24) and 0xFF)
                r += ((entering ushr 16) and 0xFF) - ((leaving ushr 16) and 0xFF)
                g += ((entering ushr 8) and 0xFF) - ((leaving ushr 8) and 0xFF)
                b += (entering and 0xFF) - (leaving and 0xFF)
            }
        }
    }

    private fun indexOf(horizontal: Boolean, line: Int, position: Int, w: Int): Int =
        if (horizontal) line * w + position else position * w + line

    fun save(context: Context, bitmap: Bitmap, title: String): Uri? {
        val name = "Olbyine_" + title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40) + "_" + System.currentTimeMillis() + ".png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Olbyine")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val ok = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
        if (!ok) {
            resolver.delete(uri, null, null)
            return null
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    private class CachedCover(val key: String, val bitmap: Bitmap)

    private var coverCache: CachedCover? = null

    private fun loadCover(context: Context, track: Track): Bitmap? {
        val key = track.id + "\u0000" + (track.coverPath ?: "") + "\u0000" + (track.artworkUrl ?: "")
        coverCache?.let { if (it.key == key) return it.bitmap }
        val loaded = readCover(context, track) ?: return null
        coverCache = CachedCover(key, loaded)
        return loaded
    }

    private fun readCover(context: Context, track: Track): Bitmap? {
        track.coverPath?.let { path ->
            decode(java.io.File(path).takeIf { it.exists() }?.readBytes())?.let { return it }
        }
        embedded(context, track.uri)?.let { return it }
        val url = track.artworkUrl ?: return null
        return runCatching {
            val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout = 10_000
            connection.inputStream.use { decode(it.readBytes()) }.also { connection.disconnect() }
        }.getOrNull()
    }

    private fun embedded(context: Context, source: String): Bitmap? {
        if (source.isBlank()) return null
        if (com.olbyine.music.data.RemoteCovers.handles(source)) return decode(com.olbyine.music.data.RemoteCovers.bytes(source))
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            val parsed = Uri.parse(source)
            if (parsed.scheme == "file") retriever.setDataSource(parsed.path) else retriever.setDataSource(context, parsed)
            decode(retriever.embeddedPicture)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decode(bytes: ByteArray?): Bitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 900 && bounds.outHeight / (sample * 2) >= 900) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun qr(content: String, size: Int): Bitmap {
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
            content,
            com.google.zxing.BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(com.google.zxing.EncodeHintType.MARGIN to 0),
        )
        val pixels = IntArray(size * size) { index -> if (matrix[index % size, index / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
