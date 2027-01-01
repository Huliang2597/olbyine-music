package io.github.neoruaa.glasmio.glass.render

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Display
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap
import java.util.function.Consumer

/** A window request and display report, rather than proof of emitted HDR luminance. */
data class GlassDynamicRangeState(
    val hdrRequested: Boolean,
    val displaySupportsHdr: Boolean,
    /** Requested linear HDR/SDR luminance ratio; null when this platform cannot constrain it. */
    val requestedHeadroom: Float?,
    /** Current display report; null when unavailable. This can change with ambient conditions. */
    val availableHeadroom: Float?,
)

/**
 * Applies a host-owned HDR policy before the host builds its material layers.
 *
 * [desiredHeadroom] is a linear luminance ratio, not an sRGB channel value. No material gain is
 * selected here. A host opts in after its complete shader pipeline handles the destination color
 * space, and restores its previous window policy if this request is temporary. API 33-34 can
 * request HDR but cannot constrain the window's headroom with the API 35 control.
 * Zero selects Android's automatic policy. The native source clamp is not a bound on the
 * complete highlight result, because its recovered mask may exceed one before source-over.
 */
fun configureGlassDynamicRange(
    window: Window,
    hdrEnabled: Boolean,
    desiredHeadroom: Float = 0f,
): GlassDynamicRangeState {
    require(desiredHeadroom.isFinite() && (desiredHeadroom == 0f || desiredHeadroom in 1f..10_000f)) {
        "Desired HDR headroom must be zero (automatic) or finite and in [1, 10000]."
    }
    val display = window.glassDisplay()
    val requestHdr = hdrEnabled && isRuntimeShaderSupported() && display?.isHdr == true
    val previousColorMode = window.colorMode
    val previousHeadroom = if (Build.VERSION.SDK_INT >= 35) window.desiredHdrHeadroom else null
    val targetColorMode = if (requestHdr) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
    val targetHeadroom = if (requestHdr) desiredHeadroom else 1f
    window.colorMode = targetColorMode
    if (Build.VERSION.SDK_INT >= 35) {
        window.desiredHdrHeadroom = targetHeadroom
    }
    val decor = window.peekDecorView()
    if (decor != null) {
        notifyGlassWindowDynamicRangeChanged(decor)
        val switchedToHdr = requestHdr && (
            previousColorMode != targetColorMode ||
                (Build.VERSION.SDK_INT >= 35 && previousHeadroom != targetHeadroom)
            )
        if (switchedToHdr && decor.isAttachedToWindow) {
            GlassDynamicRangeObservers.scheduleWindowLayerRefresh(decor)
        }
    }
    return readGlassDynamicRange(window)
}

/** Read again after a display HDR/SDR-ratio callback; a requested mode is not a negotiated mode. */
fun readGlassDynamicRange(window: Window): GlassDynamicRangeState {
    val display = window.glassDisplay()
    return GlassDynamicRangeState(
        hdrRequested = window.colorMode == ActivityInfo.COLOR_MODE_HDR,
        displaySupportsHdr = display?.isHdr == true,
        requestedHeadroom = if (Build.VERSION.SDK_INT >= 35) window.desiredHdrHeadroom else null,
        availableHeadroom = display?.availableGlassHeadroom(),
    )
}

/** Notifies attached glass consumers on [rootView] to re-read window color mode and headroom. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
fun notifyGlassWindowDynamicRangeChanged(rootView: View) {
    GlassDynamicRangeObservers.notifyWindowChanged(rootView)
}

/**
 * Aligns a modal [Dialog] or [Popup] window's color mode and HDR headroom with [hostView]'s window.
 *
 * For popups whose root view may not yet be attached during the initial effect pass, attaches an
 * attach listener so the window layout update still runs as soon as the popup window attaches.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
fun SyncOverlayWindowDynamicRange(
    hostView: View,
    dialogWindow: Window? = null,
) {
    val overlayView = LocalView.current
    val hostAttributes = hostView.rootView.layoutParams as? WindowManager.LayoutParams
    val hostColorMode = hostAttributes?.colorMode
    val hostHeadroom = if (Build.VERSION.SDK_INT >= 35) hostAttributes?.desiredHdrHeadroom else null
    DisposableEffect(overlayView, hostView, dialogWindow, hostColorMode, hostHeadroom) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return@DisposableEffect onDispose { }
        }
        var hdrSwitched = false
        var refreshScheduledAfterAttach = false
        var cancelRefresh: (() -> Unit)? = null

        fun scheduleRefreshIfAttached(root: View) {
            if (!hdrSwitched || refreshScheduledAfterAttach || !root.isAttachedToWindow) return
            refreshScheduledAfterAttach = true
            cancelRefresh?.invoke()
            cancelRefresh = GlassDynamicRangeObservers.scheduleWindowLayerRefresh(root)
        }

        fun apply() {
            val currentAttributes = (hostView.rootView.layoutParams as? WindowManager.LayoutParams) ?: hostAttributes
            val targetColorMode = currentAttributes?.colorMode ?: hostColorMode ?: return
            val targetHeadroom = if (Build.VERSION.SDK_INT >= 35) {
                currentAttributes?.desiredHdrHeadroom ?: hostHeadroom
            } else null
            if (dialogWindow != null) {
                val headroomChanged = Build.VERSION.SDK_INT >= 35 &&
                    targetHeadroom != null && dialogWindow.desiredHdrHeadroom != targetHeadroom
                if (dialogWindow.colorMode != targetColorMode || headroomChanged) {
                    dialogWindow.colorMode = targetColorMode
                    if (Build.VERSION.SDK_INT >= 35 && targetHeadroom != null) {
                        dialogWindow.desiredHdrHeadroom = targetHeadroom
                    }
                    if (targetColorMode == ActivityInfo.COLOR_MODE_HDR) {
                        hdrSwitched = true
                        refreshScheduledAfterAttach = false
                    }
                    dialogWindow.peekDecorView()?.let(::notifyGlassWindowDynamicRangeChanged)
                    notifyGlassWindowDynamicRangeChanged(overlayView.rootView)
                }
                scheduleRefreshIfAttached(dialogWindow.peekDecorView() ?: overlayView.rootView)
                return
            }
            val root = overlayView.rootView
            val params = root.layoutParams as? WindowManager.LayoutParams
            if (root !== hostView.rootView && root.isAttachedToWindow && params != null) {
                val headroomChanged = Build.VERSION.SDK_INT >= 35 &&
                    targetHeadroom != null && params.desiredHdrHeadroom != targetHeadroom
                if (params.colorMode != targetColorMode || headroomChanged) {
                    params.colorMode = targetColorMode
                    if (Build.VERSION.SDK_INT >= 35 && targetHeadroom != null) {
                        params.desiredHdrHeadroom = targetHeadroom
                    }
                    root.context.getSystemService(WindowManager::class.java)?.updateViewLayout(root, params)
                    if (targetColorMode == ActivityInfo.COLOR_MODE_HDR) {
                        hdrSwitched = true
                        refreshScheduledAfterAttach = false
                    }
                    notifyGlassWindowDynamicRangeChanged(root)
                }
                scheduleRefreshIfAttached(root)
            }
        }
        if (dialogWindow != null || overlayView.isAttachedToWindow || overlayView.rootView.isAttachedToWindow) {
            apply()
        }
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { apply() }
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        overlayView.addOnAttachStateChangeListener(listener)
        onDispose {
            cancelRefresh?.invoke()
            overlayView.removeOnAttachStateChangeListener(listener)
        }
    }
}

internal enum class GlassDynamicRangeEvent {
    Changed,
    Settled,
    WindowResumed,
    ForceLayerRecreate,
}

/**
 * Tracks the display headroom under which persistent HWUI compositing layers were allocated.
 *
 * On Android 14+ extended-range (`RGBA_8888` / `0x188a0000`) HDR windows, HWUI bakes the current
 * `Display.hdrSdrRatio` into the `SkColorSpace` of a `RenderNode`'s retained hardware layer when
 * that layer is first created (e.g. via `RenderEffect` or `CompositingStrategy.Offscreen`) and
 * does not reallocate it when `hdrSdrRatio` later ramps up from `1.0`. Recreating the layer when
 * headroom steps up — or after returning from a hidden window where HWUI discarded and reallocated
 * layers at `1.0` — restores full extended-range output without thrashing steady-state ramps.
 */
internal class NativeGlassLayerHeadroomTracker {
    private var initialized = false
    private var allocatedManaged = false
    private var allocatedHeadroom = 1f

    fun reset() {
        initialized = false
        allocatedManaged = false
        allocatedHeadroom = 1f
    }

    fun markWindowResumed() {
        if (initialized && allocatedManaged) {
            allocatedHeadroom = 1f
        }
    }

    fun onLayersAllocated(managed: Boolean, rawHeadroom: Float) {
        initialized = true
        allocatedManaged = managed
        allocatedHeadroom = if (managed) sanitizeHeadroom(rawHeadroom) else 1f
    }

    fun needsLayerRecreation(managed: Boolean, rawHeadroom: Float, settled: Boolean = false): Boolean {
        val current = if (managed) sanitizeHeadroom(rawHeadroom) else 1f
        if (!initialized) {
            initialized = true
            allocatedManaged = managed
            allocatedHeadroom = current
            return false
        }
        if (!managed) {
            allocatedManaged = false
            allocatedHeadroom = 1f
            return false
        }
        if (!allocatedManaged) {
            return true
        }
        if (current < allocatedHeadroom) {
            allocatedHeadroom = current
            return false
        }
        if (allocatedHeadroom >= SufficientHeadroom) return false
        if (allocatedHeadroom <= 1.01f && current >= FirstStepHeadroom) return true
        if (current >= allocatedHeadroom * StepFactor) return true
        if (settled && current > allocatedHeadroom + SettleEpsilon) return true
        return false
    }

    private fun sanitizeHeadroom(raw: Float): Float =
        if (raw.isFinite() && raw >= 1f) raw else 1f

    companion object {
        // Peak native gamma highlight (1.2 -> ~1.55 linear) plus specular headroom fits under 2.0x.
        internal const val SufficientHeadroom = 2.0f
        internal const val FirstStepHeadroom = 1.15f
        internal const val StepFactor = 1.35f
        internal const val SettleEpsilon = 0.05f
    }
}

internal fun observeGlassDynamicRangeChanges(
    view: View,
    onChange: (GlassDynamicRangeEvent) -> Unit,
): () -> Unit = GlassDynamicRangeObservers.observe(view, onChange)

private object GlassDynamicRangeObservers {
    private const val HeadroomSettleDelayMs = 180L
    private const val WindowHiddenCheckDelayMs = 250L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowObservers = WeakHashMap<View, MutableSet<(GlassDynamicRangeEvent) -> Unit>>()
    private val displaySubscriptions = HashMap<Int, DisplaySubscription>()

    private class DisplaySubscription(
        val display: Display,
        val listeners: LinkedHashSet<(GlassDynamicRangeEvent) -> Unit>,
        val callback: Consumer<Display>,
        val settleRunnable: Runnable,
    )

    fun notifyWindowChanged(rootView: View, event: GlassDynamicRangeEvent = GlassDynamicRangeEvent.Changed) {
        val snapshot = windowObservers[rootView]?.toList() ?: return
        snapshot.forEach { it(event) }
    }

    /**
     * Waits two display frames so `ViewRootImpl.relayoutWindow()` has switched `ThreadedRenderer`
     * to the newly requested HDR color mode on RenderThread, then recreates retained HWUI layers
     * once so Frame 1 layers allocated under the previous SDR surface do not stay clamped.
     */
    fun scheduleWindowLayerRefresh(rootView: View): () -> Unit {
        var cancelled = false
        var activeCallback: Choreographer.FrameCallback? = null
        val choreographer = runCatching { Choreographer.getInstance() }.getOrNull()
        if (choreographer != null) {
            val secondFrame = Choreographer.FrameCallback {
                activeCallback = null
                if (!cancelled && rootView.isAttachedToWindow) {
                    notifyWindowChanged(rootView, GlassDynamicRangeEvent.ForceLayerRecreate)
                }
            }
            val firstFrame = Choreographer.FrameCallback {
                if (cancelled) {
                    activeCallback = null
                } else {
                    activeCallback = secondFrame
                    choreographer.postFrameCallback(secondFrame)
                }
            }
            activeCallback = firstFrame
            choreographer.postFrameCallback(firstFrame)
            return {
                cancelled = true
                activeCallback?.let(choreographer::removeFrameCallback)
                activeCallback = null
            }
        }
        val runnable = Runnable {
            if (!cancelled && rootView.isAttachedToWindow) {
                notifyWindowChanged(rootView, GlassDynamicRangeEvent.ForceLayerRecreate)
            }
        }
        rootView.post(runnable)
        return {
            cancelled = true
            rootView.removeCallbacks(runnable)
        }
    }

    fun observe(view: View, onChange: (GlassDynamicRangeEvent) -> Unit): () -> Unit {
        var attachedRoot: View? = null
        var attachedDisplayId: Int? = null
        var attachedVto: ViewTreeObserver? = null
        var focusListener: ViewTreeObserver.OnWindowFocusChangeListener? = null
        var wasWindowHidden = false
        var disposed = false
        val checkHiddenRunnable = Runnable {
            if (!disposed && (!view.isAttachedToWindow || view.windowVisibility != View.VISIBLE)) {
                wasWindowHidden = true
            }
        }

        fun unbind() {
            mainHandler.removeCallbacks(checkHiddenRunnable)
            focusListener?.let { listener ->
                val vto = attachedVto?.takeIf { it.isAlive } ?: view.viewTreeObserver.takeIf { it.isAlive }
                vto?.removeOnWindowFocusChangeListener(listener)
                focusListener = null
                attachedVto = null
            }
            attachedRoot?.let { root ->
                windowObservers[root]?.let { set ->
                    set.remove(onChange)
                    if (set.isEmpty()) windowObservers.remove(root)
                }
                attachedRoot = null
            }
            attachedDisplayId?.let { id ->
                if (Build.VERSION.SDK_INT >= 34) {
                    unregisterDisplayListener(id, onChange)
                }
                attachedDisplayId = null
            }
        }

        fun bind() {
            if (disposed) return
            unbind()
            val root = view.rootView
            windowObservers.getOrPut(root) { LinkedHashSet() }.add(onChange)
            attachedRoot = root
            val vto = view.viewTreeObserver
            if (vto.isAlive) {
                val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                    if (disposed) return@OnWindowFocusChangeListener
                    if (!hasFocus) {
                        mainHandler.removeCallbacks(checkHiddenRunnable)
                        if (view.windowVisibility != View.VISIBLE) {
                            wasWindowHidden = true
                        } else {
                            mainHandler.postDelayed(checkHiddenRunnable, WindowHiddenCheckDelayMs)
                        }
                    } else {
                        mainHandler.removeCallbacks(checkHiddenRunnable)
                        if (wasWindowHidden) {
                            wasWindowHidden = false
                            onChange(GlassDynamicRangeEvent.WindowResumed)
                        } else {
                            onChange(GlassDynamicRangeEvent.Changed)
                        }
                    }
                }
                vto.addOnWindowFocusChangeListener(listener)
                attachedVto = vto
                focusListener = listener
            }
            if (Build.VERSION.SDK_INT >= 34) {
                val display = view.display
                if (display != null && display.isHdrSdrRatioAvailable) {
                    registerDisplayListener(view, display, onChange)
                    attachedDisplayId = display.displayId
                }
            }
        }

        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                wasWindowHidden = false
                bind()
                onChange(GlassDynamicRangeEvent.Changed)
            }

            override fun onViewDetachedFromWindow(v: View) {
                wasWindowHidden = true
                unbind()
            }
        }
        view.addOnAttachStateChangeListener(attachListener)
        if (view.isAttachedToWindow) bind()

        return {
            disposed = true
            view.removeOnAttachStateChangeListener(attachListener)
            unbind()
        }
    }

    @RequiresApi(34)
    private fun registerDisplayListener(view: View, display: Display, onChange: (GlassDynamicRangeEvent) -> Unit) {
        val id = display.displayId
        val existing = displaySubscriptions[id]
        if (existing != null) {
            existing.listeners.add(onChange)
            return
        }
        val listeners = LinkedHashSet<(GlassDynamicRangeEvent) -> Unit>().apply { add(onChange) }
        val settleRunnable = Runnable {
            displaySubscriptions[id]?.listeners?.toList()?.forEach { it(GlassDynamicRangeEvent.Settled) }
        }
        val callback = Consumer<Display> {
            displaySubscriptions[id]?.listeners?.toList()?.forEach { it(GlassDynamicRangeEvent.Changed) }
            mainHandler.removeCallbacks(settleRunnable)
            mainHandler.postDelayed(settleRunnable, HeadroomSettleDelayMs)
        }
        runCatching {
            display.registerHdrSdrRatioChangedListener(view.context.mainExecutor, callback)
            displaySubscriptions[id] = DisplaySubscription(display, listeners, callback, settleRunnable)
        }
    }

    @RequiresApi(34)
    private fun unregisterDisplayListener(displayId: Int, onChange: (GlassDynamicRangeEvent) -> Unit) {
        val subscription = displaySubscriptions[displayId] ?: return
        subscription.listeners.remove(onChange)
        if (subscription.listeners.isEmpty()) {
            displaySubscriptions.remove(displayId)
            mainHandler.removeCallbacks(subscription.settleRunnable)
            runCatching {
                subscription.display.unregisterHdrSdrRatioChangedListener(subscription.callback)
            }
        }
    }
}

/** Activity display context is available before its decor attaches during onCreate. */
private fun Window.glassDisplay(): Display? =
    peekDecorView()?.display ?: runCatching { context.display }.getOrNull()

private fun Display.availableGlassHeadroom(): Float? =
    if (Build.VERSION.SDK_INT >= 34 && isHdrSdrRatioAvailable) {
        hdrSdrRatio.takeIf { it.isFinite() && it >= 1f }
    } else null
