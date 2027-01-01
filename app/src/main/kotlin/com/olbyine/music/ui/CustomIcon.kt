package com.olbyine.music.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.net.Uri
import com.olbyine.music.MainActivity
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 用自己的图片做桌面图标。安卓不让应用换成任意图片的正式图标，只能请桌面放一个快捷方式。 */
internal object CustomIcon {
    private const val PREFIX = "olbyine-custom"
    private const val SIZE = 432
    /** 自适应图标只露出中间 72/108，图片放在这一块里才不会被切掉一圈 */
    private const val VISIBLE = SIZE * 2 / 3

    enum class Result { REPLACED, REQUESTED, UNSUPPORTED }

    fun render(context: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val shortest = minOf(info.size.width, info.size.height).coerceAtLeast(1)
            val scale = (SIZE.toFloat() / shortest).coerceAtMost(1f)
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return compose(decoded)
    }

    fun compose(image: Bitmap): Bitmap {
        val side = minOf(image.width, image.height)
        val left = (image.width - side) / 2
        val top = (image.height - side) / 2
        val crop = Rect(left, top, left + side, top + side)
        val icon = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(icon)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        // 外圈平时看不到，桌面做视差或形状偏大时用同一张图垫着，不露黑边
        canvas.drawBitmap(image, crop, Rect(0, 0, SIZE, SIZE), paint)
        val inset = (SIZE - VISIBLE) / 2
        canvas.drawBitmap(image, crop, Rect(inset, inset, SIZE - inset, SIZE - inset), paint)
        return icon
    }

    private fun pinned(manager: ShortcutManager): List<String> =
        manager.pinnedShortcuts.map { it.id }.filter { it.startsWith(PREFIX) }

    /** 桌面上已经有自定义图标就直接换图；[again] 为 true 时重新请求添加一个 */
    fun apply(context: Context, icon: Bitmap, again: Boolean): Pair<Result, String?> {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return Result.UNSUPPORTED to null
        val existing = pinned(manager)
        if (existing.isNotEmpty() && !again) {
            if (manager.updateShortcuts(existing.map { shortcut(context, it, icon) })) return Result.REPLACED to null
        }
        if (!manager.isRequestPinShortcutSupported) return Result.UNSUPPORTED to null
        val id = "$PREFIX-${System.currentTimeMillis()}"
        return if (manager.requestPinShortcut(shortcut(context, id, icon), null)) Result.REQUESTED to id else Result.UNSUPPORTED to null
    }

    /** 桌面真的放上了才返回 true */
    suspend fun awaitPinned(context: Context, id: String, timeoutMs: Long): Boolean {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        var waited = 0L
        while (waited < timeoutMs) {
            if (runCatching { id in pinned(manager) }.getOrDefault(false)) return true
            delay(300)
            waited += 300
        }
        return false
    }

    private fun shortcut(context: Context, id: String, icon: Bitmap): ShortcutInfo =
        ShortcutInfo.Builder(context, id)
            .setShortLabel("Olbyine")
            .setIcon(Icon.createWithAdaptiveBitmap(icon))
            .setIntent(Intent(Intent.ACTION_MAIN, null, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            .build()
}
