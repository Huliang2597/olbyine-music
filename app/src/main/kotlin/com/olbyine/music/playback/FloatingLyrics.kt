package com.olbyine.music.playback

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import androidx.media3.common.Player
import com.olbyine.music.ui.toLyricSong
import io.github.zennmn.lyrickt.LyricInkTheme
import io.github.zennmn.lyrickt.LyricTypography
import io.github.zennmn.lyrickt.NativeLyricsView
import com.olbyine.music.data.LyricsDocument
import kotlin.math.abs
import kotlin.math.exp

internal class FloatingLyrics(private val context: Context, private val player: () -> Player?) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val prefs: SharedPreferences = context.getSharedPreferences("native_settings", Context.MODE_PRIVATE)
    private var view: FloatingLyricsView? = null
    private var frame: FloatingLyricsFrame? = null
    private var lyricView: NativeLyricsView? = null
    private var params: WindowManager.LayoutParams? = null
    private val main = Handler(Looper.getMainLooper())

    /** 歌词由 LyricKt（与应用内歌词页同一个引擎）绘制；这里只负责把歌词和播放进度交给它。 */
    var document: LyricsDocument = LyricsDocument.Empty
        set(value) {
            if (field === value) return
            field = value
            prepare(value)
        }
    private var prepared: NativeLyricsView.PreparedSong? = null
    private var installedTrack: String? = null
    private var installedOnView = false
    private var prepareGeneration = 0
    private var lastSentPosition = Long.MIN_VALUE
    private var lastSentAt = 0L
    private var lastSentPlaying = false
    private var enabled = false
    private var mode = MODE_KARAOKE
    private var offsetMs = 0L
    private var showTranslation = true
    private var locked = false
    internal var palette = 0
        private set

    fun apply(enabled: Boolean, mode: String, locked: Boolean, offsetMs: Long, showTranslation: Boolean, palette: Int = 0) {
        this.enabled = enabled
        val styleChanged = this.palette != palette.coerceIn(0, PALETTES.lastIndex) || this.mode != mode ||
            this.showTranslation != showTranslation
        val offsetChanged = this.offsetMs != offsetMs
        this.palette = palette.coerceIn(0, PALETTES.lastIndex)
        this.mode = mode
        this.offsetMs = offsetMs
        this.showTranslation = showTranslation
        val lockChanged = this.locked != locked
        this.locked = locked
        refresh()
        if (lockChanged) applyLock()
        if (styleChanged) layoutLyrics()
        if (offsetChanged) syncLyrics(discontinuity = true)
        view?.requestLayout()
        view?.invalidate()
    }

    fun refresh() {
        val want = enabled && !appInFront && player()?.currentMediaItem != null && canDraw(context)
        if (want && view == null) show() else if (!want && view != null) hide()
        view?.wake()
    }

    fun release() = hide()

    @SuppressLint("RtlHardcoded")
    private fun show() {
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val width = runCatching { prefs.getInt(KEY_WIDTH, (metrics.widthPixels - 32 * density).toInt()) }.getOrDefault((metrics.widthPixels - 32 * density).toInt())
            .coerceIn((200 * density).toInt(), metrics.widthPixels)
        val layout = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = runCatching { prefs.getInt(KEY_X, (16 * density).toInt()) }.getOrDefault((16 * density).toInt())
            y = runCatching { prefs.getInt(KEY_Y, (metrics.heightPixels * .62f).toInt()) }.getOrDefault((metrics.heightPixels * .62f).toInt())
            title = "Olbyine Lite 桌面歌词"
        }
        // 三层：面板（窗口背景）→ LyricKt 歌词 → 透明的控制层（拖动、缩放、按钮都在这一层，歌词本身不接收触摸）
        val container = FloatingLyricsFrame(context)
        val lyrics = NativeLyricsView(context, FloatingInkTheme, true).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isFocusable = false
            isNestedScrollingEnabled = false
            setDistanceBlur(false, 0)
            playbackPositionReader = { if (playing()) position().coerceAtLeast(0L) else null }
        }
        val created = FloatingLyricsView(context, this)
        val fade = FloatingFadeFrame(context).apply {
            addView(lyrics, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        container.addView(fade, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 1, Gravity.TOP))
        container.addView(created, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        if (runCatching { windows.addView(container, layout) }.isFailure) return
        view = created
        frame = container
        lyricView = lyrics
        params = layout
        installedOnView = false
        created.scale = runCatching { prefs.getFloat(KEY_SCALE, 1f) }.getOrDefault(1f)
        layoutLyrics()
        applyLock()
        installIfReady()
        main.post(syncTick)
        created.wake()
    }

    private fun hide() {
        val current = frame ?: return
        main.removeCallbacks(syncTick)
        view?.stop()
        runCatching { windows.removeView(current) }
        view = null
        frame = null
        lyricView = null
        installedOnView = false
        params = null
    }

    private fun applyLock() {
        val layout = params ?: return
        val container = frame ?: return
        layout.flags = if (locked) layout.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else layout.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        view?.locked = locked
        container.locked = locked
        runCatching { windows.updateViewLayout(container, layout) }
    }

    internal fun moveBy(dx: Int, dy: Int) {
        val layout = params ?: return
        val metrics = context.resources.displayMetrics
        layout.x = (layout.x + dx).coerceIn(-layout.width / 2, metrics.widthPixels - layout.width / 2)
        layout.y = (layout.y + dy).coerceIn(0, metrics.heightPixels - (frame?.height ?: 0))
        frame?.let { runCatching { windows.updateViewLayout(it, layout) } }
    }

    internal fun resizeBy(dx: Int) {
        val layout = params ?: return
        val metrics = context.resources.displayMetrics
        layout.width = (layout.width + dx).coerceIn((180 * metrics.density).toInt(), metrics.widthPixels)
        frame?.let { runCatching { windows.updateViewLayout(it, layout) } }
    }

    /** 按缩放、模式、配色重新设置 LyricKt 的字号、可见区域和对齐位置。 */
    internal fun layoutLyrics() {
        val lyrics = lyricView ?: return
        val overlay = view ?: return
        val area = overlay.lyricAreaHeight().toInt().coerceAtLeast(1)
        val holder = lyrics.parent as? View ?: return
        val params = holder.layoutParams as FrameLayout.LayoutParams
        if (params.height != area || params.topMargin != overlay.lyricTop().toInt()) {
            params.height = area
            params.topMargin = overlay.lyricTop().toInt()
            holder.layoutParams = params
        }
        val s = overlay.scale
        val typography = LyricTypography(
            mainTextSizeSp = 21f * s,
            backgroundTextSizeSp = 21f * s * .65f,
            translationTextSizeSp = 13.5f * s,
            pronunciationTextSizeSp = 13.5f * s,
            lineSpacingDp = 8f * s,
            leftContentInsetDp = 14f,
            rightContentInsetDp = 14f,
        )
        // LyricKt 把当前行（含折行和翻译）的中心对齐到焦点，所以焦点放在歌词区正中，当前行始终完整显示，
        // 上下露出的相邻句由边缘渐隐淡出
        lyrics.setViewport(area * .5f, typography)
        lyrics.showAnnotations(showTranslation, false)
        val colors = PALETTES[palette]
        if (palette == PALETTES.lastIndex) lyrics.setLayerType(View.LAYER_TYPE_NONE, null)
        else lyrics.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply {
            colorFilter = android.graphics.PorterDuffColorFilter(colors[0], android.graphics.PorterDuff.Mode.SRC_IN)
        })
    }

    private fun prepare(value: LyricsDocument) {
        val generation = ++prepareGeneration
        if (value.lines.isEmpty()) {
            prepared = null
            lyricView?.setSong(null)
            installedOnView = false
            return
        }
        PREPARE.execute {
            val song = runCatching { NativeLyricsView.prepareSong(value.toLyricSong()) }.getOrNull()
            main.post {
                if (generation != prepareGeneration || song == null) return@post
                val sameTrack = prepared != null && value.trackId != null && value.trackId == installedTrack
                prepared = song
                val lyrics = lyricView
                if (lyrics != null && installedOnView && sameTrack) lyrics.replacePreparedSong(song)
                else {
                    installedOnView = false
                    installIfReady()
                }
                installedTrack = value.trackId
            }
        }
    }

    private fun installIfReady() {
        val lyrics = lyricView ?: return
        val song = prepared ?: return
        val position = position().coerceAtLeast(0L)
        lyrics.setPreparedSong(song, position, playing())
        installedOnView = true
        markSent(position)
    }

    private val syncTick = object : Runnable {
        override fun run() {
            syncLyrics(discontinuity = false)
            if (frame != null) main.postDelayed(this, 250L)
        }
    }

    /** 和应用内歌词页一样：只有暂停/播放切换或进度跳变（拖动、循环、切歌）时才通知 LyricKt，平时它自己按帧读进度。 */
    private fun syncLyrics(discontinuity: Boolean) {
        val lyrics = lyricView ?: return
        if (!installedOnView) return
        val position = position().coerceAtLeast(0L)
        val playing = playing()
        val now = android.os.SystemClock.elapsedRealtime()
        val expected = if (lastSentPlaying) lastSentPosition + (now - lastSentAt) else lastSentPosition
        val jumped = lastSentPosition == Long.MIN_VALUE || abs(position - expected) > 1_200L
        if (discontinuity || jumped || playing != lastSentPlaying) {
            lyrics.syncPlayback(position, playing, discontinuity = discontinuity || jumped)
            markSent(position)
        }
    }

    private fun markSent(position: Long) {
        lastSentPosition = position
        lastSentAt = android.os.SystemClock.elapsedRealtime()
        lastSentPlaying = playing()
    }

    internal fun save(scale: Float) {
        val layout = params ?: return
        prefs.edit().putInt(KEY_X, layout.x).putInt(KEY_Y, layout.y).putInt(KEY_WIDTH, layout.width).putFloat(KEY_SCALE, scale).apply()
    }

    internal fun position(): Long = (player()?.currentPosition ?: 0L) + offsetMs
    internal fun playing(): Boolean = player()?.isPlaying == true
    internal fun inListenTogetherRoom(): Boolean =
        (context.applicationContext as com.olbyine.music.OlbyineApplication).listenTogether.state.value.room != null

    internal fun refreshControls() { view?.wake() }
    internal fun karaoke(): Boolean = mode != MODE_SCROLL
    internal fun translations(): Boolean = showTranslation
    internal fun title(): String = player()?.currentMediaItem?.mediaMetadata?.let { meta ->
        meta.extras?.getString(LyricNotificationProvider.EXTRA_TITLE) ?: meta.title?.toString()
    }.orEmpty()

    internal fun togglePlay() {
        val p = player() ?: return
        if (p.isPlaying) p.pause() else { p.prepare(); p.play() }
        view?.wake()
    }

    internal fun next() {
        val together = (context.applicationContext as com.olbyine.music.OlbyineApplication).listenTogether
        if (together.state.value.room != null) return
        player()?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    }
    internal fun previous() {
        val together = (context.applicationContext as com.olbyine.music.OlbyineApplication).listenTogether
        if (together.state.value.room != null) return
        player()?.let { if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() else it.seekTo(0) }
    }

    internal fun switchMode() {
        mode = if (mode == MODE_SCROLL) MODE_KARAOKE else MODE_SCROLL
        prefs.edit().putString(KEY_MODE_LOCAL, mode).apply()
        onModeChanged?.invoke(mode)
        layoutLyrics()
        view?.invalidate()
    }

    internal fun lock() {
        locked = true
        applyLock()
        onLockChanged?.invoke(true)
    }

    internal fun close() {
        enabled = false
        hide()
        onClosed?.invoke()
    }

    var onModeChanged: ((String) -> Unit)? = null
    var onLockChanged: ((Boolean) -> Unit)? = null
    var onClosed: (() -> Unit)? = null

    companion object {
        val PALETTES = listOf(
            intArrayOf(0xFFB5EEFF.toInt(), 0xFF3D9BFF.toInt()),
            intArrayOf(0xFFFFC2DA.toInt(), 0xFFFF4F8B.toInt()),
            intArrayOf(0xFFFFEA9C.toInt(), 0xFFFFA81F.toInt()),
            intArrayOf(0xFFB4FFE0.toInt(), 0xFF1FCF97.toInt()),
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
        )
        val PALETTE_NAMES = listOf("晴空蓝", "樱花粉", "琥珀金", "薄荷绿", "纯白")
        const val MODE_KARAOKE = "karaoke"
        const val MODE_SCROLL = "scroll"
        private const val KEY_X = "float_lyrics_x"
        private const val KEY_Y = "float_lyrics_y"
        private const val KEY_WIDTH = "float_lyrics_width"
        private const val KEY_SCALE = "float_lyrics_scale"
        private const val KEY_MODE_LOCAL = "float_lyrics_mode_local"

        @Volatile var appInFront = false

        private val PREPARE = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "floating-lyrics-prepare") }

        @Volatile internal var active: FloatingLyrics? = null

        fun canDraw(context: Context): Boolean = Settings.canDrawOverlays(context)
    }
}

@SuppressLint("ViewConstructor")
internal class FloatingLyricsView(context: Context, private val owner: FloatingLyrics) : View(context) {
    internal val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale
    var scale = 1f
        set(value) {
            field = value.coerceIn(.6f, 2.2f)
            requestLayout()
            owner.layoutLyrics()
        }
    var locked = false
        set(value) {
            field = value
            invalidate()
        }

    /** 没有歌词时显示歌名用 */
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 650, false)
        color = Color.argb(235, 255, 255, 255)
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()

    private var controls = 0f
    private var controlsUntil = 0L

    private var running = false
    private var lastFrame = 0L
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val dt = if (lastFrame == 0L) 1f / 60f else ((frameTimeNanos - lastFrame) / 1e9f).coerceIn(0f, .05f)
            lastFrame = frameTimeNanos
            step(dt)
            invalidate()
            val busy = owner.playing() || controls > .001f || controlsUntil > System.currentTimeMillis()
            if (busy) Choreographer.getInstance().postFrameCallback(this) else {
                running = false
                lastFrame = 0L
            }
        }
    }

    fun wake() {
        if (running || !isAttachedToWindow) {
            invalidate()
            return
        }
        running = true
        Choreographer.getInstance().postFrameCallback(frame)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frame)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        wake()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun step(dt: Float) {
        val wantControls = if (!locked && System.currentTimeMillis() < controlsUntil) 1f else 0f
        controls += (wantControls - controls) * (1f - exp(-dt * 14f))
        if (abs(wantControls - controls) < .002f) controls = wantControls
        if (wantControls != controls) requestLayout()
    }

    private val mainSize get() = 21f * scaledDensity * scale
    private val subSize get() = 13.5f * scaledDensity * scale
    private val pad get() = 12f * density
    private val controlsHeight get() = 40f * density

    /** 歌词区（交给 LyricKt）的位置和高度：单行模式一行主歌词 + 一行翻译/下一句，三行模式约三行 */
    internal fun lyricTop(): Float = pad * .25f
    /** 单行模式：够放主歌词折成两行再加一行翻译；三行模式：上下再各多露出一句 */
    internal fun lyricAreaHeight(): Float =
        if (owner.karaoke()) mainSize * 2.9f + subSize * 2f else mainSize * 5f + subSize * 2.6f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = lyricTop() + lyricAreaHeight() + pad * .5f + controlsHeight * controls
        setMeasuredDimension(width, height.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        // 歌词由下层的 LyricKt 绘制；没有歌词时这里显示歌名
        if (owner.document.lines.isEmpty()) {
            titlePaint.textSize = mainSize
            val text = ellipsize(owner.title().ifBlank { "♪" }, titlePaint, w - 28f * density)
            canvas.drawText(text, 14f * density, lyricTop() + mainSize * 1.1f, titlePaint)
        }
        if (controls > .01f) drawControls(canvas, w, h)
    }

    private fun ellipsize(text: String, paint: Paint, width: Float): String {
        if (paint.measureText(text) <= width) return text
        val count = paint.breakText(text, true, width - paint.measureText("…"), null)
        return text.take(count) + "…"
    }

    private val buttons: List<Int>
        get() = if (owner.inListenTogetherRoom()) listOf(CTRL_LOCK, CTRL_PLAY, CTRL_MODE, CTRL_CLOSE)
        else listOf(CTRL_LOCK, CTRL_PREV, CTRL_PLAY, CTRL_NEXT, CTRL_MODE, CTRL_CLOSE)

    private fun buttonCenters(w: Float, h: Float): List<Pair<Int, Float>> {
        val y = h - controlsHeight * controls / 2f
        val spacing = w / buttons.size
        return buttons.mapIndexed { i, id -> id to spacing * (i + .5f) }.also { lastControlsY = y }
    }

    private var lastControlsY = 0f

    private fun drawControls(canvas: Canvas, w: Float, h: Float) {
        val alpha = (controls * 255).toInt().coerceIn(0, 255)
        iconPaint.alpha = alpha
        strokePaint.alpha = alpha
        strokePaint.strokeWidth = 2f * density
        val s = 9f * density
        for ((id, cx) in buttonCenters(w, h)) {
            val cy = lastControlsY
            path.reset()
            when (id) {
                CTRL_PLAY -> if (owner.playing()) {
                    canvas.drawRoundRect(cx - s * .8f, cy - s, cx - s * .2f, cy + s, s * .2f, s * .2f, iconPaint)
                    canvas.drawRoundRect(cx + s * .2f, cy - s, cx + s * .8f, cy + s, s * .2f, s * .2f, iconPaint)
                } else {
                    path.moveTo(cx - s * .6f, cy - s); path.lineTo(cx + s, cy); path.lineTo(cx - s * .6f, cy + s); path.close()
                    canvas.drawPath(path, iconPaint)
                }
                CTRL_NEXT, CTRL_PREV -> {
                    val d = if (id == CTRL_NEXT) 1f else -1f
                    path.moveTo(cx - d * s * .8f, cy - s * .75f); path.lineTo(cx + d * s * .3f, cy); path.lineTo(cx - d * s * .8f, cy + s * .75f); path.close()
                    path.moveTo(cx - d * s * .05f, cy - s * .75f); path.lineTo(cx + d * s * 1.05f, cy); path.lineTo(cx - d * s * .05f, cy + s * .75f); path.close()
                    canvas.drawPath(path, iconPaint)
                }
                CTRL_LOCK -> {
                    canvas.drawRoundRect(cx - s * .75f, cy - s * .1f, cx + s * .75f, cy + s * .9f, s * .2f, s * .2f, iconPaint)
                    path.moveTo(cx - s * .45f, cy - s * .1f)
                    path.lineTo(cx - s * .45f, cy - s * .45f)
                    path.cubicTo(cx - s * .45f, cy - s * 1.05f, cx + s * .45f, cy - s * 1.05f, cx + s * .45f, cy - s * .45f)
                    path.lineTo(cx + s * .45f, cy - s * .1f)
                    canvas.drawPath(path, strokePaint)
                }
                CTRL_MODE -> {
                    if (owner.karaoke()) {
                        canvas.drawLine(cx - s, cy - s * .55f, cx + s, cy - s * .55f, strokePaint)
                        canvas.drawLine(cx - s, cy, cx + s * .6f, cy, strokePaint)
                        canvas.drawLine(cx - s, cy + s * .55f, cx + s * .2f, cy + s * .55f, strokePaint)
                    } else {
                        canvas.drawLine(cx - s, cy, cx + s, cy, strokePaint)
                        canvas.drawCircle(cx + s * .15f, cy, s * .32f, iconPaint)
                    }
                }
                CTRL_CLOSE -> {
                    canvas.drawLine(cx - s * .7f, cy - s * .7f, cx + s * .7f, cy + s * .7f, strokePaint)
                    canvas.drawLine(cx + s * .7f, cy - s * .7f, cx - s * .7f, cy + s * .7f, strokePaint)
                }
            }
        }
        val g = 6f * density
        strokePaint.strokeWidth = 1.6f * density
        canvas.drawLine(w - g * 2.2f, h - g, w - g, h - g * 2.2f, strokePaint)
        canvas.drawLine(w - g * 1.5f, h - g, w - g, h - g * 1.5f, strokePaint)
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var resizing = false
    private var scaled = false
    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            scale *= detector.scaleFactor
            scaled = true
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (locked) return false
        scaler.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX; downY = event.rawY
                lastX = downX; lastY = downY
                dragging = false
                scaled = false
                resizing = controls > .5f && event.x > width - 28f * density && event.y > height - 28f * density
                controlsUntil = System.currentTimeMillis() + 3_500
                wake()
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1 || scaled) return true
                val dx = event.rawX - lastX
                val dy = event.rawY - lastY
                if (!dragging && (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)) dragging = true
                if (dragging) {
                    if (resizing) owner.resizeBy(dx.toInt()) else owner.moveBy(dx.toInt(), dy.toInt())
                    lastX = event.rawX
                    lastY = event.rawY
                    controlsUntil = System.currentTimeMillis() + 3_500
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging || scaled) {
                    owner.save(scale)
                } else if (controls > .5f && event.y > height - controlsHeight * controls) {
                    val buttons = buttons
                    val slot = (event.x / width * buttons.size).toInt().coerceIn(0, buttons.lastIndex)
                    when (buttons[slot]) {
                        CTRL_PLAY -> owner.togglePlay()
                        CTRL_NEXT -> owner.next()
                        CTRL_PREV -> owner.previous()
                        CTRL_MODE -> { owner.switchMode(); requestLayout() }
                        CTRL_LOCK -> { controlsUntil = 0L; owner.lock() }
                        CTRL_CLOSE -> owner.close()
                    }
                    if (buttons[slot] != CTRL_LOCK) controlsUntil = System.currentTimeMillis() + 3_500
                }
                performClick()
                wake()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val CTRL_LOCK = 0
        const val CTRL_PREV = 1
        const val CTRL_PLAY = 2
        const val CTRL_NEXT = 3
        const val CTRL_MODE = 4
        const val CTRL_CLOSE = 5
    }

}

/** 悬浮歌词窗口的根布局：画圆角半透明面板，并把歌词裁在圆角内；锁定后面板变得很淡，只留一点衬底保证可读。 */
@SuppressLint("ViewConstructor")
internal class FloatingLyricsFrame(context: Context) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val panel = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = 22f * density
    }
    var locked = false
        set(value) {
            field = value
            applyPanel()
        }

    init {
        background = panel
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        applyPanel()
    }

    private fun applyPanel() {
        panel.setColor(if (locked) Color.argb(64, 16, 16, 20) else Color.argb(160, 16, 16, 20))
        panel.setStroke((.8f * density).toInt().coerceAtLeast(1), if (locked) Color.TRANSPARENT else Color.argb(38, 255, 255, 255))
    }
}

/** 悬浮窗里的 LyricKt 主题：系统字体，不要点按背景和署名角标。 */
private object FloatingInkTheme : LyricInkTheme {
    override fun typeface(context: Context, sizeSp: Float, weight: Int, exactWeight: Boolean): Typeface? = null
    override fun rowPressBackground(context: Context): android.graphics.drawable.Drawable? = null
    override fun attributionBadge(context: Context): android.graphics.drawable.Drawable? = null
}

/** 给歌词区上下边缘加柔和渐隐：当前行居中完整显示，露出来的上一句、下一句淡出，不会被生硬截断。 */
@SuppressLint("ViewConstructor")
internal class FloatingFadeFrame(context: Context) : FrameLayout(context) {
    private val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    private var maskHeight = -1

    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (maskHeight != height) {
            maskHeight = height
            mask.shader = android.graphics.LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                floatArrayOf(0f, .12f, .88f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        super.dispatchDraw(canvas)
        canvas.drawRect(0f, 0f, w, h, mask)
        canvas.restoreToCount(layer)
    }
}
