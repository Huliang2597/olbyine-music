package com.olbyine.music.ui

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private const val REST_TILT = -24f
private const val MAX_TILT = 62f
private const val TEXTURE = 1024

@Composable
internal fun NeteaseAlbumShowcaseScreen(
    client: NeteaseClient,
    albumId: Long,
    title: String,
    coverUrl: String?,
    currentTrackId: String?,
    onBack: () -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
) {
    val (detail, retry) = rememberLoad(albumId) { client.albumDetail(albumId) }
    val album = detail.value
    val songs = album?.songs.orEmpty()
    val cover = (album?.coverUrl ?: coverUrl)?.substringBefore("?param=")
    val playingHere = songs.any { it.toTrack().id == currentTrackId } && LocalIsPlaying.current()
    var discOut by remember(albumId) { mutableStateOf(false) }
    LaunchedEffect(playingHere) { if (playingHere) discOut = true }
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(background)) {
        val heroGlass = rememberGlassLayer()
        // 模糊背景放大后会溢出，必须裁在自己的范围里，再整段渐变到页面底色
        Box(Modifier.fillMaxWidth().height(560.dp).clipToBounds().glassLayer(heroGlass).sharedRaster(heroGlass)) {
            UrlImage(
                cover?.let { "$it?param=200y200" },
                Modifier.fillMaxSize().graphicsLayer { scaleX = 1.4f; scaleY = 1.4f; alpha = .55f }.blur(72.dp),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(background.copy(alpha = .05f), background.copy(alpha = .5f), background))))
        }
        GlassFrom(heroGlass) {
        LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp + LocalOverlayMiniInset.current)) {
            item(key = "top") {
                Row(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
                }
            }
            item(key = "stage") {
                AlbumStage(
                    art = cover?.let { "$it?param=1024y1024" },
                    spineTitle = album?.name?.ifBlank { null } ?: title,
                    spineArtist = album?.artist.orEmpty(),
                    durations = remember(songs) { songs.map { it.durationMs } },
                    discOut = discOut,
                    spinning = playingHere,
                    onToggleDisc = { discOut = !discOut },
                )
            }
            item(key = "info") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        album?.name?.ifBlank { null } ?: title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (album != null) {
                        Text(album.artist, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        val date = album.publishTime.takeIf { it > 0 }?.let { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(it)) }
                        Text(
                            listOfNotNull(date, album.company.ifBlank { null }, album.kind.ifBlank { null }, "${songs.size} 首").joinToString(" · "),
                            Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Row(Modifier.padding(top = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("播放", { onPlay(songs, 0, false) }, icon = Icons.Rounded.PlayArrow, enabled = songs.isNotEmpty())
                        PillButton("随机", { onPlay(songs, 0, true) }, icon = Icons.Rounded.Shuffle, style = PillStyle.TONAL, enabled = songs.isNotEmpty())
                    }
                }
            }
            if (album == null) {
                item(key = "state") { LoadingOrError(detail.loading, detail.error, retry, Modifier.padding(24.dp)) }
            }
            itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                ShowcaseTrackRow(index, song, current = song.toTrack().id == currentTrackId, modifier = itemMotion()) { onPlay(songs, index, false) }
            }
            if (album != null && album.description.isNotBlank()) {
                item(key = "about") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp)) {
                        Overline("专辑介绍", Modifier.padding(bottom = 8.dp))
                        ExpandableText(album.description, collapsedLines = 4, muted = false)
                    }
                }
            }
        }
        }
    }
}

// 预先画好的贴图（按黑胶 LP 实物）：封套正面、书脊、上下边、开口边、白色内袋、唱片、唱片反光
private class AlbumTextures(
    val front: Bitmap,
    val spine: Bitmap,
    val inner: Bitmap,
    val disc: Bitmap,
    val sheen: Bitmap,
    val edge: Int,
    val topEdge: Int,
    val bottomEdge: Int,
    val openEdge: Int,
)

private fun averageColor(src: Bitmap, x: Int, y: Int, w: Int, h: Int): Int = runCatching {
    val part = Bitmap.createBitmap(src, x, y, max(1, w), max(1, h))
    Bitmap.createScaledBitmap(part, 1, 1, true).getPixel(0, 0) or (0xFF shl 24)
}.getOrDefault(0xFF3A3A3E.toInt())

private fun buildTextures(cover: Bitmap?, title: String, artist: String, durations: List<Long>): AlbumTextures {
    val size = TEXTURE
    val random = Random(7)

    // —— 封套正面：封面印在纸板上，圆角、四角和边沿磨白、黑胶压出的圆形印痕、纸纹 ——
    val front = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(front).apply {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val corner = size * .014f
        clipPath(Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), corner, corner, Path.Direction.CW) })
        if (cover != null) drawBitmap(cover, null, android.graphics.Rect(0, 0, size, size), paint) else drawColor(0xFF2A2A2E.toInt())
        // 纸板的细纹
        val grain = Paint()
        repeat(14_000) {
            grain.color = if (it % 2 == 0) 0x0EFFFFFF else 0x10000000
            drawPoint(random.nextFloat() * size, random.nextFloat() * size, grain)
        }
        // 圆形印痕：唱片在里面放久了，封面上浮出一圈略亮的环
        val c = size / 2f
        val ringR = size * .462f
        paint.shader = RadialGradient(
            c, c, ringR + size * .03f,
            intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x10FFFFFF, 0x07FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, .86f, .925f, .965f, 1f), Shader.TileMode.CLAMP,
        )
        drawCircle(c, c, ringR + size * .03f, paint)
        paint.shader = null
        // 边沿磨白：四边一道很细的浅色，四角更明显
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * .006f
        paint.color = 0x1CFFFFFF
        drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), corner, corner, paint)
        paint.style = Paint.Style.FILL
        for ((x, y) in listOf(0f to 0f, size.toFloat() to 0f, 0f to size.toFloat(), size.toFloat() to size.toFloat())) {
            paint.shader = RadialGradient(x, y, size * .045f, 0x2AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            drawCircle(x, y, size * .045f, paint)
        }
        paint.shader = null
        // 靠书脊一侧是折出来的边：一条很窄的压痕
        paint.shader = LinearGradient(0f, 0f, size * .012f, 0f, 0x22000000, 0x00000000, Shader.TileMode.CLAMP)
        drawRect(0f, 0f, size * .012f, size.toFloat(), paint)
        paint.shader = null
    }

    val edge = cover?.let { Bitmap.createScaledBitmap(it, 1, 1, true).getPixel(0, 0) } ?: 0xFF3A3A3E.toInt()
    val topEdge = cover?.let { averageColor(it, 0, 0, it.width, max(1, it.height / 60)) } ?: edge
    val bottomEdge = cover?.let { averageColor(it, 0, it.height - max(1, it.height / 60), it.width, max(1, it.height / 60)) } ?: edge
    val openEdge = cover?.let { averageColor(it, it.width - max(1, it.width / 60), 0, max(1, it.width / 60), it.height) } ?: edge

    // —— 书脊：封面左边缘的颜色包过来（印刷时就是连着的），上面印一行小字 ——
    val spine = Bitmap.createBitmap(64, size, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(spine).apply {
        if (cover != null) {
            val strip = Bitmap.createBitmap(cover, 0, 0, max(1, cover.width / 90), cover.height)
            drawBitmap(strip, null, android.graphics.Rect(0, 0, 64, size), Paint(Paint.FILTER_BITMAP_FLAG))
        } else drawColor(edge)
        drawColor(0x1A000000)
        val back = averageColor(spine, 0, 0, 64, size)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (luminance(back) > .55f) 0xD9000000.toInt() else 0xE6FFFFFF.toInt()
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = .06f
        }
        val label = listOf(title, artist).filter { it.isNotBlank() }.joinToString("    ")
        val clipped = android.text.TextUtils.ellipsize(label, android.text.TextPaint(text), size * .82f, android.text.TextUtils.TruncateAt.END).toString()
        val width = text.measureText(clipped)
        rotate(90f)
        drawText(clipped, (size - width) / 2f, -24f, text)
    }

    // —— 白色纸内袋：圆角、中间开孔、纸纹和几道软折痕 ——
    val inner = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(inner).apply {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val corner = size * .02f
        clipPath(Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), corner, corner, Path.Direction.CW) })
        drawColor(0xFFEDEAE3.toInt())
        val grain = Paint()
        repeat(6_000) {
            grain.color = if (it % 2 == 0) 0x0CFFFFFF else 0x0C000000
            drawPoint(random.nextFloat() * size, random.nextFloat() * size, grain)
        }
        for (k in 0 until 3) {
            val x = size * (.25f + .25f * k + random.nextFloat() * .06f)
            paint.shader = LinearGradient(x - size * .04f, 0f, x + size * .04f, 0f, intArrayOf(0x00000000, 0x10000000, 0x0AFFFFFF, 0x00000000), floatArrayOf(0f, .48f, .52f, 1f), Shader.TileMode.CLAMP)
            drawRect(x - size * .04f, 0f, x + size * .04f, size.toFloat(), paint)
        }
        paint.shader = null
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        drawCircle(size / 2f, size / 2f, size * .165f, paint)
        paint.xfermode = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = 0x22000000
        drawCircle(size / 2f, size / 2f, size * .165f, paint)
    }

    // —— 唱片：引入边、音槽（曲目之间按时长留出间隔）、收尾槽、纸标、轴孔 ——
    val disc = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(disc).apply {
        val r = size / 2f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0C0C0E.toInt() }
        drawCircle(r, r, r, fill)
        // 引入边：最外一圈是没刻槽的光面，边上略微倒角
        fill.color = 0xFF17171A.toInt()
        drawCircle(r, r, r * .995f, fill)
        fill.color = 0xFF0E0E10.toInt()
        drawCircle(r, r, r * .972f, fill)
        val outer = r * .955f
        val inner0 = r * .43f
        val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.1f }
        var radius = outer
        while (radius > inner0) {
            val a = 6 + random.nextInt(10)
            groove.color = (a shl 24) or 0xFFFFFF
            drawCircle(r, r, radius, groove)
            radius -= r * .0047f
        }
        // 曲目间隔：比音槽更平更亮的一道窄环
        val total = durations.filter { it > 0 }.sum().toFloat()
        if (total > 0f && durations.size > 1) {
            var acc = 0f
            val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
            for (d in durations.dropLast(1)) {
                acc += max(0L, d).toFloat()
                val gr = outer - (outer - inner0) * (acc / total)
                band.strokeWidth = r * .009f
                band.color = 0xFF08080A.toInt()
                drawCircle(r, r, gr, band)
                band.strokeWidth = 1.3f
                band.color = 0x30FFFFFF
                drawCircle(r, r, gr + r * .0045f, band)
                drawCircle(r, r, gr - r * .0045f, band)
            }
        }
        // 收尾槽：光滑的一段，只有两三道宽距的线
        fill.color = 0xFF0A0A0C.toInt()
        drawCircle(r, r, inner0, fill)
        groove.strokeWidth = 1.4f
        groove.color = 0x1CFFFFFF
        for (k in 0 until 3) drawCircle(r, r, r * (.42f - k * .022f), groove)
        // 纸标：封面裁成圆，边上一圈压出的台阶
        val labelR = r * .335f
        if (cover != null) {
            save()
            clipPath(Path().apply { addCircle(r, r, labelR, Path.Direction.CW) })
            drawBitmap(cover, null, android.graphics.RectF(r - labelR, r - labelR, r + labelR, r + labelR), Paint(Paint.FILTER_BITMAP_FLAG))
            drawColor(0x14000000)
            restore()
        } else {
            fill.color = 0xFFB8452E.toInt()
            drawCircle(r, r, labelR, fill)
        }
        groove.strokeWidth = r * .008f
        groove.color = 0x50000000
        drawCircle(r, r, labelR, groove)
        groove.strokeWidth = 1.5f
        groove.color = 0x26FFFFFF
        drawCircle(r, r, labelR + r * .012f, groove)
        // 轴孔：真的打穿
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        drawCircle(r, r, r * .024f, hole)
        groove.strokeWidth = 2f
        groove.color = 0x40000000
        drawCircle(r, r, r * .026f, groove)
    }

    // —— 唱片反光：两道对称的窄光带（音槽的各向异性反光），纸标上弱一些 ——
    val sheen = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(sheen).apply {
        val r = size / 2f
        val colors = intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x30FFFFFF, 0x50FFFFFF, 0x30FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x30FFFFFF, 0x50FFFFFF, 0x30FFFFFF, 0x00FFFFFF, 0x00FFFFFF)
        val stops = floatArrayOf(0f, .06f, .1f, .125f, .15f, .19f, .56f, .6f, .625f, .65f, .69f, 1f)
        drawCircle(r, r, r * .99f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = SweepGradient(r, r, colors, stops) })
        val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT); color = 0xB0000000.toInt() }
        drawCircle(r, r, r * .345f, cut)
        cut.color = 0xFF000000.toInt()
        drawCircle(r, r, r * .026f, cut)
    }
    return AlbumTextures(front, spine, inner, disc, sheen, edge, topEdge, bottomEdge, openEdge)
}

private fun blend(a: Int, b: Int, t: Float): Int {
    fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

private fun luminance(color: Int): Float =
    (.2126f * ((color shr 16) and 0xFF) + .7152f * ((color shr 8) and 0xFF) + .0722f * (color and 0xFF)) / 255f

@Composable
private fun AlbumStage(
    art: String?,
    spineTitle: String,
    spineArtist: String,
    durations: List<Long>,
    discOut: Boolean,
    spinning: Boolean,
    onToggleDisc: () -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val tilt = remember { Animatable(REST_TILT) }
    var dragging by remember { mutableStateOf(false) }
    val disc by animateFloatAsState(if (discOut) 1f else 0f, appleSpring<Float>(response = .6f, damping = .84f), label = "disc-out")
    val idle = rememberInfiniteTransition(label = "album-idle")
    val sway by idle.animateFloat(-1f, 1f, infiniteRepeatable(tween(4_200, easing = OlbyineTokens.Motion.easeInOut), RepeatMode.Reverse), label = "sway")
    val spin by idle.animateFloat(0f, 360f, infiniteRepeatable(tween(5_400, easing = LinearEasing)), label = "spin")
    val textures by produceState<AlbumTextures?>(null, art, spineTitle, spineArtist, durations) {
        val cover = art?.let { loadRemoteBitmap(it, TEXTURE) }
        value = withContext(Dispatchers.Default) { buildTextures(cover, spineTitle, spineArtist, durations) }
    }
    val renderer = remember { AlbumRenderer() }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(400.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false; scope.launch { tilt.animateTo(REST_TILT, appleSpring(response = .55f, damping = .7f)) } },
                    onDragCancel = { dragging = false; scope.launch { tilt.animateTo(REST_TILT, appleSpring(response = .55f, damping = .7f)) } },
                ) { change, amount ->
                    change.consume()
                    scope.launch { tilt.snapTo((tilt.value + amount * .3f).coerceIn(-MAX_TILT, MAX_TILT)) }
                }
            }
            .pointerInput(Unit) { detectTapGestures { onToggleDisc() } },
    ) {
        val sleevePx = with(androidx.compose.ui.platform.LocalDensity.current) { min(maxWidth.toPx() * .56f, 270.dp.toPx()) }
        Canvas(Modifier.fillMaxSize()) {
            val ry = tilt.value + if (reduce || dragging) 0f else sway * 6f
            val rx = if (reduce) -8f else -8f + sway * 2f
            drawIntoCanvas { canvas ->
                renderer.draw(
                    canvas.nativeCanvas, size.width / 2f, size.height * .44f, sleevePx,
                    ry, rx, disc, if (spinning && !reduce) spin else 0f, textures,
                )
            }
        }
    }
    Text(
        "左右拖动转动 · 轻点取出唱片",
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
        textAlign = TextAlign.Center,
    )
}

// 透视投影画一张黑胶 LP：约 5 mm 厚的纸板封套（书脊、上下边、开口边各自着色）、露出一截的白纸内袋、
// 有厚度的唱片从开口滑出；倒影是把整套模型按地面镜像再画一遍，不是只翻正面
private class AlbumRenderer {
    private val matrix = Matrix()
    private val path = Path()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fadeOut = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val px = FloatArray(8)
    private val py = FloatArray(8)
    private val pz = FloatArray(8)
    private val quad = FloatArray(8)
    private val src = FloatArray(8)

    // 当前这一遍的参数
    private var ry = 0f
    private var rx = 0f
    private var camera = 1f
    private var cx = 0f
    private var cy = 0f
    private var mirror = false
    private var floorY = 0f

    private class Face(val corners: IntArray, val nx: Float, val ny: Float, val nz: Float)

    // 顶点编号：bit0 = x 正，bit1 = y 正（向下），bit2 = z 正（朝向观察者）
    private val front = Face(intArrayOf(4, 5, 7, 6), 0f, 0f, 1f)
    private val spineFace = Face(intArrayOf(0, 4, 6, 2), -1f, 0f, 0f)
    private val openFace = Face(intArrayOf(5, 1, 3, 7), 1f, 0f, 0f)
    private val topFace = Face(intArrayOf(0, 1, 5, 4), 0f, -1f, 0f)
    private val bottomFace = Face(intArrayOf(6, 7, 3, 2), 0f, 1f, 0f)
    private val sides = listOf(spineFace, openFace, topFace, bottomFace)

    fun draw(canvas: android.graphics.Canvas, cx: Float, cy: Float, s: Float, ryDeg: Float, rxDeg: Float, disc: Float, spin: Float, tex: AlbumTextures?) {
        ry = Math.toRadians(ryDeg.toDouble()).toFloat()
        rx = Math.toRadians(rxDeg.toDouble()).toFloat()
        camera = s * 3.4f
        this.cx = cx
        this.cy = cy
        val half = s / 2f
        floorY = half + s * .004f

        // 接触阴影：按封套底边投影的位置和宽度
        mirror = false
        val shift = -s * .2f * disc
        project(0, -half + shift, half, 0f)
        project(1, half + shift, half, 0f)
        val footX = (px[0] + px[1]) / 2f
        val footY = max(py[0], py[1])
        val footW = kotlin.math.abs(px[1] - px[0]) * .62f + s * .08f * disc
        shadow.shader = RadialGradient(footX, footY, footW, 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
        canvas.save()
        canvas.scale(1f, .12f, footX, footY)
        canvas.drawCircle(footX, footY, footW, shadow)
        canvas.restore()

        if (tex != null) {
            // 倒影：整套模型按地面镜像，再从地面往下淡出
            val top = footY - s * .02f
            val layer = canvas.saveLayer(0f, top, canvas.width.toFloat(), top + s * .7f, null)
            mirror = true
            drawModel(canvas, s, ryDeg, disc, spin, tex)
            mirror = false
            fadeOut.shader = LinearGradient(0f, footY, 0f, footY + s * .5f, 0x58000000, 0x00000000, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, top, canvas.width.toFloat(), top + s * .7f, fadeOut)
            canvas.restoreToCount(layer)
        }
        drawModel(canvas, s, ryDeg, disc, spin, tex)
    }

    private fun drawModel(canvas: android.graphics.Canvas, s: Float, ryDeg: Float, disc: Float, spin: Float, tex: AlbumTextures?) {
        val half = s / 2f
        val depth = s * .016f
        val shift = -s * .2f * disc
        jacket(half, depth, shift)

        val visible = sides.filter { facing(it) }.sortedBy { f -> f.corners.sumOf { pz[it].toDouble() } }
        for (face in visible) {
            val brightness = light(face)
            when {
                face === spineFace && tex != null -> mapBitmap(canvas, tex.spine, face)
                else -> {
                    fill.color = when {
                        tex == null -> 0xFF3A3A3E.toInt()
                        face === topFace -> blend(tex.topEdge, 0xFFF2EEE6.toInt(), .18f)
                        face === bottomFace -> blend(tex.bottomEdge, 0xFFF2EEE6.toInt(), .18f)
                        else -> blend(tex.openEdge, 0xFFF2EEE6.toInt(), .18f)
                    }
                    fillFace(canvas, face, fill)
                    if (face === openFace) {
                        // 开口：前后两层纸板之间的一道缝
                        jacketSlit(half, depth, shift)
                        fill.color = 0xE6070708.toInt()
                        fillQuad(canvas, fill)
                        jacket(half, depth, shift)
                    }
                }
            }
            shade.color = ((((1f - brightness) * 190).toInt().coerceIn(0, 255)) shl 24)
            fillFace(canvas, face, shade)
        }

        if (tex != null && disc > .001f) {
            // 内袋露出一截（在唱片后面），唱片从内袋里抽出来
            val out = s * .07f * disc
            val side = s * .965f
            planeQuad(shift + out, 0f, side / 2f, -depth * .1f)
            mapQuad(canvas, tex.inner)
            shade.color = ((((1f - light(front)) * 120).toInt().coerceIn(0, 255)) shl 24)
            fillQuad(canvas, shade)
            drawDisc(canvas, tex, s, half, shift, disc, spin, ryDeg)
            jacket(half, depth, shift)
        }

        if (tex != null) mapBitmap(canvas, tex.front, front) else {
            fill.color = 0xFF2A2A2E.toInt()
            fillFace(canvas, front, fill)
        }
        if (tex != null) {
            // 覆膜的镜面高光：跟着转角在封面上扫过；再加一层很淡的整体漫反光
            setMatrix(tex.front.width, tex.front.height, front)
            canvas.save()
            canvas.concat(matrix)
            val w = tex.front.width.toFloat()
            val c = w * (.5f - (ryDeg / MAX_TILT).coerceIn(-1f, 1f) * .9f)
            gloss.shader = LinearGradient(
                c - w * .42f, 0f, c + w * .42f, w,
                intArrayOf(0x00FFFFFF, 0x34FFFFFF, 0x0CFFFFFF, 0x00FFFFFF), floatArrayOf(0f, .46f, .58f, 1f), Shader.TileMode.CLAMP,
            )
            val corner = w * .014f
            canvas.drawRoundRect(0f, 0f, w, w, corner, corner, gloss)
            gloss.shader = LinearGradient(0f, 0f, 0f, w, 0x0CFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(0f, 0f, w, w, corner, corner, gloss)
            canvas.restore()
        }
        shade.color = ((((1f - light(front)) * 150).toInt().coerceIn(0, 255)) shl 24)
        if (tex != null) {
            setMatrix(tex.front.width, tex.front.height, front)
            canvas.save()
            canvas.concat(matrix)
            val w = tex.front.width.toFloat()
            canvas.drawRoundRect(0f, 0f, w, w, w * .014f, w * .014f, shade)
            canvas.restore()
        } else fillFace(canvas, front, shade)
    }

    private fun jacket(half: Float, depth: Float, shift: Float) {
        for (i in 0 until 8) {
            val x = (if (i and 1 != 0) half else -half) + shift
            val y = if (i and 2 != 0) half else -half
            val z = if (i and 4 != 0) depth / 2f else -depth / 2f
            project(i, x, y, z)
        }
    }

    private fun jacketSlit(half: Float, depth: Float, shift: Float) {
        val x = half + shift + .5f
        val y0 = -half * .985f
        val y1 = half * .985f
        val z = depth * .2f
        project(0, x, y0, z); project(1, x, y0, -z); project(2, x, y1, -z); project(3, x, y1, z)
        for (k in 0 until 4) { quad[k * 2] = px[k]; quad[k * 2 + 1] = py[k] }
    }

    /** 和封套平行的一个正方形（中心 x、y，半边长 h，深度 z），投影结果放进 quad。 */
    private fun planeQuad(x: Float, y: Float, h: Float, z: Float) {
        project(0, x - h, y - h, z); project(1, x + h, y - h, z); project(2, x + h, y + h, z); project(3, x - h, y + h, z)
        for (k in 0 until 4) { quad[k * 2] = px[k]; quad[k * 2 + 1] = py[k] }
    }

    private fun mapQuad(canvas: android.graphics.Canvas, bitmap: Bitmap, rotate: Float = 0f, alpha: Int = 255) {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        src[0] = 0f; src[1] = 0f; src[2] = w; src[3] = 0f; src[4] = w; src[5] = h; src[6] = 0f; src[7] = h
        matrix.setPolyToPoly(src, 0, quad, 0, 4)
        canvas.save()
        canvas.concat(matrix)
        if (rotate != 0f) canvas.rotate(rotate, w / 2f, h / 2f)
        bitmapPaint.alpha = alpha
        canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint)
        bitmapPaint.alpha = 255
        canvas.restore()
    }

    private fun fillQuad(canvas: android.graphics.Canvas, paint: Paint) {
        path.reset()
        path.moveTo(quad[0], quad[1])
        for (k in 1 until 4) path.lineTo(quad[k * 2], quad[k * 2 + 1])
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawDisc(canvas: android.graphics.Canvas, tex: AlbumTextures, s: Float, half: Float, shift: Float, disc: Float, spin: Float, ryDeg: Float) {
        val r = half * .95f
        val center = shift + s * .56f * disc
        val thick = s * .006f
        // 唱片边沿的厚度：后面先画一张深色的，前面再画带纹理的
        planeQuad(center, 0f, r, -thick)
        fill.color = 0xFF1C1C1F.toInt()
        canvas.save()
        val w = tex.disc.width.toFloat()
        src[0] = 0f; src[1] = 0f; src[2] = w; src[3] = 0f; src[4] = w; src[5] = w; src[6] = 0f; src[7] = w
        matrix.setPolyToPoly(src, 0, quad, 0, 4)
        canvas.concat(matrix)
        canvas.drawCircle(w / 2f, w / 2f, w / 2f, fill)
        canvas.restore()
        planeQuad(center, 0f, r, thick * .5f)
        mapQuad(canvas, tex.disc, rotate = spin)
        // 反光不跟着唱片转，而是跟着视角走
        mapQuad(canvas, tex.sheen, rotate = -ryDeg * 1.6f - 20f, alpha = 220)
        shade.color = ((((1f - light(front)) * 140).toInt().coerceIn(0, 255)) shl 24)
        canvas.save()
        matrix.setPolyToPoly(src, 0, quad, 0, 4)
        canvas.concat(matrix)
        canvas.drawCircle(w / 2f, w / 2f, w / 2f, shade)
        canvas.restore()
    }

    private fun project(i: Int, x: Float, yIn: Float, z: Float) {
        val y = if (mirror) 2f * floorY - yIn else yIn
        val x1 = x * cos(ry) + z * sin(ry)
        val z1 = -x * sin(ry) + z * cos(ry)
        val y2 = y * cos(rx) - z1 * sin(rx)
        val z2 = y * sin(rx) + z1 * cos(rx)
        val scale = camera / max(camera - z2, 1f)
        px[i] = cx + x1 * scale
        py[i] = cy + y2 * scale
        pz[i] = z2
    }

    private fun rotated(face: Face): Triple<Float, Float, Float> {
        val ny0 = if (mirror) -face.ny else face.ny
        val x1 = face.nx * cos(ry) + face.nz * sin(ry)
        val z1 = -face.nx * sin(ry) + face.nz * cos(ry)
        val y2 = ny0 * cos(rx) - z1 * sin(rx)
        val z2 = ny0 * sin(rx) + z1 * cos(rx)
        return Triple(x1, y2, z2)
    }

    // 背面剔除：投影后顶点仍是顺时针（面积为正）说明这一面朝向镜头；镜像时绕向反过来
    private fun facing(face: Face): Boolean {
        var area = 0f
        val c = face.corners
        for (k in 0 until 4) {
            val a = c[k]
            val b = c[(k + 1) % 4]
            area += px[a] * py[b] - px[b] * py[a]
        }
        return if (mirror) area < 0f else area > 0f
    }

    private fun light(face: Face): Float {
        val (nx, ny, nz) = rotated(face)
        val dot = nx * -.42f + ny * -.52f + nz * .74f
        return .5f + .5f * dot.coerceIn(0f, 1f)
    }

    private fun setMatrix(w: Int, h: Int, face: Face) {
        for (k in 0 until 4) {
            quad[k * 2] = px[face.corners[k]]
            quad[k * 2 + 1] = py[face.corners[k]]
        }
        src[0] = 0f; src[1] = 0f; src[2] = w.toFloat(); src[3] = 0f
        src[4] = w.toFloat(); src[5] = h.toFloat(); src[6] = 0f; src[7] = h.toFloat()
        matrix.setPolyToPoly(src, 0, quad, 0, 4)
    }

    private fun mapBitmap(canvas: android.graphics.Canvas, bitmap: Bitmap, face: Face) {
        setMatrix(bitmap.width, bitmap.height, face)
        canvas.save()
        canvas.concat(matrix)
        canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint)
        canvas.restore()
    }

    private fun fillFace(canvas: android.graphics.Canvas, face: Face, paint: Paint) {
        path.reset()
        val c = face.corners
        path.moveTo(px[c[0]], py[c[0]])
        for (k in 1 until 4) path.lineTo(px[c[k]], py[c[k]])
        path.close()
        canvas.drawPath(path, paint)
    }
}

@Composable
private fun ShowcaseTrackRow(index: Int, song: NeteaseSong, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = rowInk(current)
    LibraryListRow(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(softCorner(14.dp))
            .background(rowFill(selected = false, current = current))
            .clickable(enabled = !song.unavailable, onClick = onClick),
        PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            "${index + 1}",
            Modifier.widthIn(min = 28.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(song.title, style = libraryTitleStyle(), color = ink.copy(alpha = if (song.unavailable) .45f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            formatDuration(song.durationMs),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f),
        )
    }
}

/** 取远程封面并按 maxSize 降采样（走本仓库的封面磁盘缓存）。 */
private suspend fun loadRemoteBitmap(url: String, maxSize: Int): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val file = remoteArtworkFile(url) ?: return@runCatching null
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) sample *= 2
        android.graphics.BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
