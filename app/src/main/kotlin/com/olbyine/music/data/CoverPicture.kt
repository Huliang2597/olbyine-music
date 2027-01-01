package com.olbyine.music.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import com.olbyine.music.data.tags.isPngImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** 用户选来当封面的图片：统一成各种播放器都认的 JPEG / PNG，方向摆正，太大的缩小 */
internal object CoverPicture {
    private const val MAX_EDGE = 1600
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_SOURCE = 64 * 1024 * 1024

    fun load(context: Context, uri: Uri): ByteArray {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                require(out.size() <= MAX_SOURCE) { "图片太大" }
            }
            out.toByteArray()
        }
        return tidy(requireNotNull(raw) { "图片打不开" })
    }

    fun tidy(raw: ByteArray): ByteArray {
        if (raw.size <= MAX_BYTES && isUsable(raw)) return raw
        val source = ImageDecoder.createSource(ByteBuffer.wrap(raw))
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val ratio = MAX_EDGE.toFloat() / maxOf(info.size.width, info.size.height)
            if (ratio < 1f) decoder.setTargetSize((info.size.width * ratio).roundToInt().coerceAtLeast(1), (info.size.height * ratio).roundToInt().coerceAtLeast(1))
        }
        // JPEG 没有透明，不垫白底会变成黑的
        val solid = if (!bitmap.hasAlpha()) bitmap else Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply {
                drawColor(Color.WHITE)
                drawBitmap(bitmap, 0f, 0f, null)
            }
        }
        val out = ByteArrayOutputStream()
        check(solid.compress(Bitmap.CompressFormat.JPEG, 92, out)) { "图片处理失败" }
        return out.toByteArray()
    }

    private fun isUsable(raw: ByteArray): Boolean {
        val jpeg = raw.size > 3 && raw[0] == 0xFF.toByte() && raw[1] == 0xD8.toByte()
        if (!jpeg && !isPngImage(raw)) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || maxOf(bounds.outWidth, bounds.outHeight) > MAX_EDGE) return false
        if (!jpeg) return true
        val turned = runCatching { ExifInterface(raw.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        return turned <= 1
    }
}
