package com.olbyine.music.ui.headphone

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/**
 * 自动抠图：
 * - 图本身带透明背景（PNG 渲染图）就直接用它的透明度；
 * - 否则从四条边往里做“漫水填充”：和边缘背景色接近、又和相邻像素连续的区域算背景，
 *   适合官方产品图常见的白底 / 纯色底 / 柔和渐变底；
 * - 抠完去掉零碎小块、边缘羽化 1 像素，再裁到主体外框。
 * 抠图失败（几乎全是背景或几乎没有背景）时保留原图，立体效果会变成一块“厚卡片”。
 */
object Cutout {
    fun process(src: Bitmap): Bitmap {
        val bmp = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val clear = px.count { Color.alpha(it) < 24 }
        val mask = BooleanArray(w * h)
        if (clear > px.size / 20) {
            for (i in px.indices) mask[i] = Color.alpha(px[i]) >= 24
        } else {
            val bg = floodBackground(px, w, h)
            val fg = px.size - bg.count { it }
            if (fg < px.size / 30 || fg > px.size * 97 / 100) return trim(bmp, BooleanArray(px.size) { true }, px, w, h)
            for (i in px.indices) mask[i] = !bg[i]
            removeSpecks(mask, w, h)
        }
        return trim(bmp, mask, px, w, h)
    }

    private fun dist(a: Int, b: Int): Int =
        abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))

    private fun floodBackground(px: IntArray, w: Int, h: Int): BooleanArray {
        val bg = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0
        // 每个种子记住它出发时的背景色，允许渐变底慢慢变化但不越过主体边缘
        val seedColor = IntArray(w * h)
        fun push(i: Int, ref: Int) {
            if (bg[i]) return
            val c = px[i]
            if (Color.alpha(c) < 24 || (dist(c, ref) < 60)) {
                bg[i] = true
                seedColor[i] = ref
                queue[tail++] = i
            }
        }
        for (x in 0 until w) { push(x, px[x]); push((h - 1) * w + x, px[(h - 1) * w + x]) }
        for (y in 0 until h) { push(y * w, px[y * w]); push(y * w + w - 1, px[y * w + w - 1]) }
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            val y = i / w
            val here = px[i]
            val ref = seedColor[i]
            fun step(j: Int) {
                if (bg[j]) return
                val c = px[j]
                // 和邻居很像（平滑过渡）并且和出发背景色不太远，才继续扩散
                if (Color.alpha(c) < 24 || (dist(c, here) < 18 && dist(c, ref) < 90)) {
                    bg[j] = true
                    seedColor[j] = ref
                    queue[tail++] = j
                }
            }
            if (x > 0) step(i - 1)
            if (x < w - 1) step(i + 1)
            if (y > 0) step(i - w)
            if (y < h - 1) step(i + w)
        }
        return bg
    }

    /** 只保留面积够大的前景块（主体），去掉阴影碎点、水印小字。 */
    private fun removeSpecks(mask: BooleanArray, w: Int, h: Int) {
        val label = IntArray(w * h)
        val sizes = ArrayList<Int>()
        val queue = IntArray(w * h)
        var next = 1
        for (s in mask.indices) {
            if (!mask[s] || label[s] != 0) continue
            var head = 0
            var tail = 0
            queue[tail++] = s
            label[s] = next
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                if (x > 0 && mask[i - 1] && label[i - 1] == 0) { label[i - 1] = next; queue[tail++] = i - 1 }
                if (x < w - 1 && mask[i + 1] && label[i + 1] == 0) { label[i + 1] = next; queue[tail++] = i + 1 }
                if (y > 0 && mask[i - w] && label[i - w] == 0) { label[i - w] = next; queue[tail++] = i - w }
                if (y < h - 1 && mask[i + w] && label[i + w] == 0) { label[i + w] = next; queue[tail++] = i + w }
            }
            sizes += tail
            next++
        }
        val biggest = sizes.maxOrNull() ?: return
        val keep = sizes.map { it >= biggest / 8 }
        for (i in mask.indices) if (mask[i]) mask[i] = keep[label[i] - 1]
    }

    private fun trim(bmp: Bitmap, mask: BooleanArray, px: IntArray, w: Int, h: Int): Bitmap {
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) {
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
        }
        if (maxX < 0) return bmp
        val pad = (maxOf(maxX - minX, maxY - minY) * 0.04f).toInt() + 2
        val ox = minX - pad
        val oy = minY - pad
        val ow = maxX - minX + 1 + pad * 2
        val oh = maxY - minY + 1 + pad * 2
        val out = IntArray(ow * oh)
        for (y in 0 until oh) for (x in 0 until ow) {
            val sx = x + ox
            val sy = y + oy
            if (sx !in 0 until w || sy !in 0 until h) continue
            val i = sy * w + sx
            if (!mask[i]) continue
            // 边缘羽化：四邻有背景的像素半透明
            val edge = (sx > 0 && !mask[i - 1]) || (sx < w - 1 && !mask[i + 1]) || (sy > 0 && !mask[i - w]) || (sy < h - 1 && !mask[i + w])
            val c = px[i]
            val a = if (edge) Color.alpha(c) / 2 else Color.alpha(c)
            out[y * ow + x] = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
        }
        return Bitmap.createBitmap(out, ow, oh, Bitmap.Config.ARGB_8888)
    }
}
