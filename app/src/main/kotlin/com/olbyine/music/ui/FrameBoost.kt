package com.olbyine.music.ui

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PerformanceHintManager
import android.os.Process
import android.os.SystemClock
import android.os.WorkDuration
import android.view.FrameMetrics
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.olbyine.music.data.UserSettings
import com.olbyine.music.diagnostics.DiagnosticLogs
import com.olbyine.music.diagnostics.VerboseLog
import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import io.github.neoruaa.glasmio.glass.render.SyncOverlayWindowDynamicRange
import io.github.neoruaa.glasmio.glass.render.configureGlassDynamicRange
import io.github.zennmn.lyrickt.LyricWork
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 现在屏幕上是什么：弹窗打开的头一会儿多要点性能，记掉帧日志时也写清楚是在哪掉的 */
internal object FrameScene {
    @Volatile var page = ""
    @Volatile var popup = ""
        private set
    @Volatile var style = ""
    /** 歌词页露出来时是哪种歌词，没露出来是空的 */
    @Volatile var lyrics = ""
    @Volatile private var rushUntil = 0L
    private val open = LinkedHashMap<Any, String>()

    val rushing: Boolean get() = SystemClock.uptimeMillis() < rushUntil

    fun enter(token: Any, name: String) {
        open[token] = name
        popup = open.values.joinToString("+")
        rushUntil = SystemClock.uptimeMillis() + 900L
    }

    fun leave(token: Any) {
        open.remove(token)
        popup = open.values.joinToString("+")
    }
}

/** 弹窗、菜单在屏幕上时挂着，名字会写进掉帧日志 */
@Composable
internal fun MarkFrameScene(name: String) {
    DisposableEffect(name) {
        val token = Any()
        FrameScene.enter(token, name)
        onDispose { FrameScene.leave(token) }
    }
}

/**
 * 弹窗是另一个窗口，主界面要过的高刷新率它不会跟着有：很多系统按最上面那个窗口定刷新率，一弹窗就掉回 60。
 * 放在弹窗自己的内容里，照主界面补上，也让它的每一帧一起算进性能请求。同一个窗口里放着不起作用。
 */
@Composable
internal fun KeepWindowSmooth() {
    val view = LocalView.current
    SyncWindowHighlights(view)
    DisposableEffect(view) {
        val root = view.rootView
        val page = view.activityWindow()
        if (page == null || page.decorView === root) return@DisposableEffect onDispose { }
        val dialog = view.hostWindow()?.takeIf { it !== page }
        runCatching {
            if (dialog != null) {
                if (!dialog.attributes.sameRefresh(page.attributes)) {
                    dialog.attributes = dialog.attributes.apply { followRefresh(page.attributes) }
                }
            } else {
                val params = root.layoutParams as? WindowManager.LayoutParams
                if (params != null && root.isAttachedToWindow && !params.sameRefresh(page.attributes)) {
                    params.followRefresh(page.attributes)
                    root.context.getSystemService(WindowManager::class.java).updateViewLayout(root, params)
                }
            }
        }
        val boost = if (Build.VERSION.SDK_INT >= 31) FrameBoost.active else null
        if (boost != null && dialog != null && Build.VERSION.SDK_INT >= 31) boost.watch(dialog)
        onDispose {
            if (boost != null && dialog != null && Build.VERSION.SDK_INT >= 31) boost.unwatch(dialog)
        }
    }
}

/** 开了 HDR 高光时，弹窗的窗口也要跟着主界面切过去，不然里面的玻璃比外面暗 */
@Composable
private fun SyncWindowHighlights(view: android.view.View) {
    if (!LocalHdrHighlights.current) return
    val page = remember(view) { view.activityWindow() } ?: return
    if (page.decorView === view.rootView) return
    val dialog = remember(view, page) { view.hostWindow()?.takeIf { it !== page } }
    SyncOverlayWindowDynamicRange(page.decorView, dialog)
}

/** 新版 iOS 玻璃正在用 HDR 亮度画高光 */
internal val LocalHdrHighlights = staticCompositionLocalOf { false }

/**
 * HDR 窗口里，系统画只有透明度的图片（字形、粒子）时会把画笔颜色换算两遍，白的变灰、彩色变暗。
 * 加一层什么都不改的颜色滤镜就会走只换算一遍的画法；没开 HDR 时不加，免得多花一步。
 */
internal object HdrInk {
    @Volatile var on = false
    private val keep = android.graphics.PorterDuffColorFilter(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.ADD)

    fun prepare(paint: android.graphics.Paint) {
        val filter = if (on) keep else null
        if (paint.colorFilter !== filter) paint.colorFilter = filter
    }
}

/** 按设置把 [view] 所在的窗口切进、切出 HDR。没开过就完全不碰窗口 */
@Composable
internal fun WindowHighlights(view: android.view.View, enabled: Boolean) {
    DisposableEffect(view, enabled) {
        val window = if (enabled) view.activityWindow() else null
        if (window != null) {
            configureGlassDynamicRange(window, hdrEnabled = true)
            HdrInk.on = true
        }
        onDispose {
            if (window != null) {
                configureGlassDynamicRange(window, hdrEnabled = false)
                HdrInk.on = false
            }
        }
    }
}

private fun WindowManager.LayoutParams.sameRefresh(page: WindowManager.LayoutParams): Boolean =
    preferredDisplayModeId == page.preferredDisplayModeId && preferredRefreshRate == page.preferredRefreshRate &&
        (Build.VERSION.SDK_INT < 35 || isFrameRatePowerSavingsBalanced == page.isFrameRatePowerSavingsBalanced)

internal fun WindowManager.LayoutParams.followRefresh(page: WindowManager.LayoutParams) {
    preferredDisplayModeId = page.preferredDisplayModeId
    preferredRefreshRate = page.preferredRefreshRate
    if (Build.VERSION.SDK_INT >= 35) isFrameRatePowerSavingsBalanced = page.isFrameRatePowerSavingsBalanced
}

/**
 * 每画完一帧就把实际用时报给系统（ADPF），让系统按需要给界面线程和渲染线程提频、换到大核。
 * 玻璃的活集中在一条渲染线程上，整机占用看着很低，系统自己判断不出要提频。
 * 画面不动时不出帧，也就不上报，频率会自己降回去。系统不支持就什么都不做。
 */
internal fun ComponentActivity.boostFrames() {
    if (Build.VERSION.SDK_INT < 31) return
    val manager = getSystemService(PerformanceHintManager::class.java)
    val boost = FrameBoost(window, manager, Process.myTid())
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = boost.start()
        override fun onStop(owner: LifecycleOwner) = boost.stop()
    })
}

/**
 * 着色器要在用它的线程上现编译，一页里几块玻璃同时第一次出现，界面线程会停几十毫秒。
 * 记下这次用到的，下次启动先在后台编好；刚装上还没有记录时，先备好每块玻璃都要用的那几个。
 * 记录放在更新安装后还在的目录里：更新后第一次打开照样能提前编好，不用重新卡一遍。
 */
internal fun ComponentActivity.prepareShaders(settings: UserSettings) {
    if (Build.VERSION.SDK_INT < 33) return
    val record = File(noBackupFilesDir, "shader-programs")
    val stamp = runCatching {
        val info = packageManager.getPackageInfo(packageName, 0)
        "${info.longVersionCode}-${info.lastUpdateTime}-${Build.VERSION.SDK_INT}-${Build.DISPLAY}"
    }.getOrNull() ?: return
    val glass = styleRendererFor(settings.uiStyle, settings.legacyGlassRenderer, false, Build.VERSION.SDK_INT) == StyleRenderer.GLASMIO
    val worker = CoroutineScope(Dispatchers.Default)
    val density = resources.displayMetrics.density
    worker.launch { ShaderPrograms.prepare(record, stamp, glass, ProgressiveBlur.programs(density)) }
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            worker.launch(Dispatchers.IO) { ShaderPrograms.save(record, stamp) }
        }
    })
}

@RequiresApi(31)
internal class FrameBoost(
    private val window: Window,
    private val manager: PerformanceHintManager?,
    private val uiThread: Int,
) : Window.OnFrameMetricsAvailableListener {
    @Volatile private var listening = false
    /** 同时开着的弹窗窗口，和主界面用的是同一条界面线程、同一条渲染线程 */
    private val popups = java.util.concurrent.CopyOnWriteArraySet<Window>()

    // 下面这些只在 worker 线程上读写
    private var session: PerformanceHintManager.Session? = null
    private var target = 0L
    private var failures = 0
    private var heldVsync = 0L
    private var heldCpu = 0L
    private var heldGpu = 0L
    private val record = FrameRecord { runCatching { window.decorView.display?.refreshRate }.getOrNull() ?: 0f }

    fun start() {
        active = this
        if (listening) return
        listening = runCatching { window.addOnFrameMetricsAvailableListener(this, worker) }.isSuccess
    }

    fun watch(popup: Window) {
        if (popup !== window && popups.add(popup)) runCatching { popup.addOnFrameMetricsAvailableListener(this, worker) }
    }

    fun unwatch(popup: Window) {
        if (popups.remove(popup)) runCatching { popup.removeOnFrameMetricsAvailableListener(this) }
    }

    fun stop() {
        if (active === this) active = null
        if (!listening) return
        listening = false
        runCatching { window.removeOnFrameMetricsAvailableListener(this) }
        worker.post { close() }
    }

    override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropped: Int) {
        val recording = DiagnosticLogs.state.value.recording
        SlowWork.follow(recording)
        if (recording) record.add(metrics, window !== this.window, dropped)
        // 首帧包含整页的创建，不代表平时的负担
        if (!listening || manager == null || failures >= MAX_FAILURES || metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val cpu = CPU_STAGES.sumOf { metrics.getMetric(it).coerceAtLeast(0L) }
        val gpu = metrics.getMetric(FrameMetrics.GPU_DURATION).takeIf { it in 1L..LONGEST_FRAME } ?: 0L
        if (cpu !in 1L..LONGEST_FRAME) return
        val deadline = metrics.getMetric(FrameMetrics.DEADLINE).takeIf { it in SHORTEST_DEADLINE..LONGEST_DEADLINE } ?: DEFAULT_DEADLINE
        val started = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
        if (popups.isEmpty()) {
            heldVsync = 0L
            report(started, cpu, gpu, deadline)
            return
        }
        // 弹窗和主界面同一拍里各画各的，合起来才是这一拍真正的活，分开报系统会以为很闲
        if (started == heldVsync) {
            heldCpu += cpu
            heldGpu += gpu
            return
        }
        if (heldVsync != 0L) report(heldVsync, heldCpu, heldGpu, deadline)
        heldVsync = started
        heldCpu = cpu
        heldGpu = gpu
    }

    private fun report(started: Long, cpu: Long, gpu: Long, deadline: Long) {
        // 留三成余量，和系统渲染器自己用的比例一致：等真的超时了再提频就已经掉帧了。弹窗刚打开时活最重，再多留一些
        val wanted = deadline * (if (FrameScene.rushing) 4 else 7) / 10
        runCatching {
            val current = session ?: open(wanted) ?: return
            if (kotlin.math.abs(wanted - target) > target / 20) {
                current.updateTargetWorkDuration(wanted)
                target = wanted
            }
            if (Build.VERSION.SDK_INT >= 35 && gpu > 0L && started > 0L) {
                current.reportActualWorkDuration(WorkDuration().apply {
                    setWorkPeriodStartTimestampNanos(started)
                    setActualTotalDurationNanos(cpu + gpu)
                    setActualCpuDurationNanos(cpu)
                    setActualGpuDurationNanos(gpu)
                })
            } else {
                current.reportActualWorkDuration(cpu)
            }
        }.onFailure {
            failures++
            VerboseLog.w("OlbyineFrame", "Performance hint rejected", it)
            close()
        }
    }

    private fun open(wanted: Long): PerformanceHintManager.Session? {
        val manager = manager ?: return null
        val threads = intArrayOf(uiThread) + renderThreads()
        val created = if (threads.size > 1 && manager.preferredUpdateRateNanos >= 0L) manager.createHintSession(threads, wanted) else null
        if (created == null) failures = MAX_FAILURES
        session = created
        target = wanted
        return created
    }

    private fun close() {
        session?.let { runCatching { it.close() } }
        session = null
    }

    /** 渲染线程是系统建的，只能按名字从自己进程的线程表里找 */
    private fun renderThreads(): IntArray = File("/proc/self/task").listFiles().orEmpty().mapNotNull { task ->
        val name = runCatching { File(task, "comm").readText().trim() }.getOrNull() ?: return@mapNotNull null
        task.name.toIntOrNull()?.takeIf { name == "RenderThread" || name.startsWith("hwuiTask") }
    }.toIntArray()

    companion object {
        /** 正在前台的那个界面的 */
        @Volatile var active: FrameBoost? = null
            private set

        private const val MAX_FAILURES = 3
        private const val LONGEST_FRAME = 1_000_000_000L
        private const val SHORTEST_DEADLINE = 2_000_000L
        private const val LONGEST_DEADLINE = 50_000_000L
        private const val DEFAULT_DEADLINE = 11_000_000L

        private val CPU_STAGES = intArrayOf(
            FrameMetrics.INPUT_HANDLING_DURATION,
            FrameMetrics.ANIMATION_DURATION,
            FrameMetrics.LAYOUT_MEASURE_DURATION,
            FrameMetrics.DRAW_DURATION,
            FrameMetrics.SYNC_DURATION,
            FrameMetrics.COMMAND_ISSUE_DURATION,
            FrameMetrics.SWAP_BUFFERS_DURATION,
        )

        private val worker: Handler by lazy { Handler(HandlerThread("FrameBoost").apply { start() }.looper) }
    }
}

/**
 * 开着日志记录时盯着界面线程：一件事做得太久，就记下它当时停在哪段代码上，掉帧的原因直接写在日志里。
 * 不记录日志时完全不工作。
 */
private object SlowWork {
    private const val LONG = 14_000_000L
    private const val SAMPLES = 5
    @Volatile private var running = false
    /** 界面线程正在做的这件事是什么时候开始的，闲着时是 0 */
    @Volatile private var since = 0L

    fun follow(recording: Boolean) {
        if (recording == running) return
        running = recording
        val main = Looper.getMainLooper()
        Handler(main).post {
            main.setMessageLogging(if (running) android.util.Printer { line -> since = if (line.startsWith('>')) System.nanoTime() else 0L } else null)
            since = 0L
        }
        if (recording) Thread({ watch(main.thread) }, "SlowWork").apply { isDaemon = true }.start()
    }

    private fun watch(main: Thread) {
        while (running) {
            Thread.sleep(3L)
            val began = since
            if (began == 0L || System.nanoTime() - began < LONG) continue
            val seen = LinkedHashSet<String>()
            while (running && since == began) {
                if (seen.size < SAMPLES) seen += main.stackTrace.take(22).joinToString(" < ") { "${it.className}.${it.methodName}:${it.lineNumber}" }
                Thread.sleep(6L)
            }
            val took = (System.nanoTime() - began) / 1_000_000L
            if (seen.isEmpty()) continue
            VerboseLog.i("OlbyineFrame", "界面线程忙了约${took}毫秒 页面=${FrameScene.page}${FrameScene.lyrics}")
            seen.forEachIndexed { index, stack -> VerboseLog.i("OlbyineFrame", "  ${index + 1}) $stack") }
            // 一直卡时不用每一次都记
            Thread.sleep(200L)
        }
    }
}

/**
 * 开着日志记录时，把每一帧各步花了多少毫秒记下来。每秒一行汇总，掉得厉害的帧单独一行，
 * 从日志里就能看出是界面计算慢、渲染线程慢、显卡慢，还是在等系统。
 */
@RequiresApi(31)
private class FrameRecord(private val refreshRate: () -> Float) {
    private var since = 0L
    private var frames = 0
    private var late = 0
    private var lost = 0
    private var detailed = 0
    private val sums = LongArray(STAGES.size)
    private var worst = 0L
    private var worstLine = ""
    private var place = ""
    private val lyricTotals = LongArray(6)

    fun add(metrics: FrameMetrics, popup: Boolean, dropped: Int) {
        val now = SystemClock.uptimeMillis()
        val here = "页面=${FrameScene.page}${FrameScene.lyrics} 风格=${FrameScene.style} 弹窗=${FrameScene.popup.ifEmpty { "无" }}"
        if (frames > 0 && (now - since >= 1_000L || here != place)) flush()
        if (frames == 0) {
            since = now
            place = here
        }
        frames++
        lost += dropped
        STAGES.forEachIndexed { index, (_, id) -> sums[index] += metrics.getMetric(id).coerceIn(0L, 10_000_000_000L) }
        val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val deadline = metrics.getMetric(FrameMetrics.DEADLINE)
        val over = deadline > 0L && total > deadline
        if (over) late++
        if (!over && total <= worst) return
        val line = buildString {
            append(if (popup) "弹窗窗口" else "主窗口")
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) append("首帧")
            append(" 共").append(ms(total)).append("/限").append(ms(deadline))
            for ((name, id) in STAGES) append(' ').append(name).append(ms(metrics.getMetric(id)))
        }
        if (total > worst) {
            worst = total
            worstLine = line
        }
        if (over && total > deadline * 3 / 2 && detailed < 12) {
            detailed++
            VerboseLog.i(TAG, "掉帧 $here | $line")
        }
    }

    private fun flush() {
        val average = STAGES.withIndex().joinToString(" ") { (index, stage) -> stage.first + ms(sums[index] / frames) }
        VerboseLog.i(TAG, "汇总 $place | ${frames}帧 超时$late 漏记$lost | 平均 $average | 最慢 $worstLine | 刷新率${refreshRate().roundToInt()}${lyricWork()}")
        frames = 0
        late = 0
        lost = 0
        detailed = 0
        sums.fill(0L)
        worst = 0L
        worstLine = ""
    }

    /** 这一秒里歌词引擎排了几行新歌词，有几个字是来不及提前画、当场画的 */
    private fun lyricWork(): String {
        val now = longArrayOf(LyricWork.rows.get(), LyricWork.rowNanos.get(), LyricWork.lateInks.get(), LyricWork.lateInkNanos.get(), LyricWork.earlyInks.get(), LyricWork.earlyRows.get())
        val step = LongArray(now.size) { now[it] - lyricTotals[it] }
        now.copyInto(lyricTotals)
        if (step.all { it == 0L }) return ""
        return " | 歌词 排行${step[0]}用${ms(step[1])} 提前排${step[5]}行 现画${step[2]}字用${ms(step[3])} 提前画${step[4]}字"
    }

    private fun ms(nanos: Long) = String.format(Locale.US, "%.1f", nanos / 1_000_000f)

    private companion object {
        const val TAG = "OlbyineFrame"
        val STAGES = listOf(
            "排队" to FrameMetrics.UNKNOWN_DELAY_DURATION,
            "输入" to FrameMetrics.INPUT_HANDLING_DURATION,
            "动画" to FrameMetrics.ANIMATION_DURATION,
            "布局" to FrameMetrics.LAYOUT_MEASURE_DURATION,
            "绘制" to FrameMetrics.DRAW_DURATION,
            "同步" to FrameMetrics.SYNC_DURATION,
            "提交" to FrameMetrics.COMMAND_ISSUE_DURATION,
            "交换" to FrameMetrics.SWAP_BUFFERS_DURATION,
            "显卡" to FrameMetrics.GPU_DURATION,
        )
    }
}
